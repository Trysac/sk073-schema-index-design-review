# review-ddl.awk - lite review of a DDL file.
# R01 table without primary key, R02 foreign key without index, R03 duplicate or prefix index.
# Heuristic and offline: it reads only the file it is given.
function trim(s) {
  gsub(/^[ \t\r]+/, "", s)
  gsub(/[ \t\r]+$/, "", s)
  return s
}
function norm(s) {
  s = tolower(s)
  gsub(/["`]/, "", s)
  sub(/^.*[.]/, "", s)
  return trim(s)
}
function colname(s,   w) {
  s = trim(s)
  split(s, w, /[ \t(]+/)
  return norm(w[1])
}
function collist(s,   parts, n, i, out) {
  n = split(s, parts, ",")
  out = ""
  for (i = 1; i <= n; i++) {
    if (trim(parts[i]) == "") continue
    out = out (out == "" ? "" : ",") colname(parts[i])
  }
  return out
}
function inner(s,   p, q) {
  p = index(s, "(")
  q = index(s, ")")
  if (p == 0 || q <= p) return ""
  return substr(s, p + 1, q - p - 1)
}
function addidx(tab, cols, nm, explicit, uniq, ln) {
  if (cols == "") return
  nidx++
  ixtab[nidx] = tab
  ixcols[nidx] = cols
  ixname[nidx] = nm
  ixexp[nidx] = explicit
  ixuni[nidx] = uniq
  ixline[nidx] = ln
}
function addfk(tab, cols, ln) {
  if (cols == "") return
  nfk++
  fktab[nfk] = tab
  fkcols[nfk] = cols
  fkline[nfk] = ln
}
function handle(text, ln,   low, s, p, depth, cur, n, i, c, item, name, it, col, w, uniq, nm, tab) {
  low = tolower(text)
  if (low ~ /^[ \t]*create[ \t]+(unique[ \t]+)?index/) {
    uniq = (low ~ /^[ \t]*create[ \t]+unique/)
    s = low
    sub(/^[ \t]*create[ \t]+(unique[ \t]+)?index[ \t]+(concurrently[ \t]+)?(if[ \t]+not[ \t]+exists[ \t]+)?/, "", s)
    nm = "(unnamed)"
    if (s !~ /^on[ \t]/) {
      split(s, w, /[ \t]+/)
      nm = norm(w[1])
      sub(/^[^ \t]+[ \t]+/, "", s)
    }
    sub(/^on[ \t]+(only[ \t]+)?/, "", s)
    p = index(s, "(")
    if (p == 0) return
    split(substr(s, 1, p - 1), w, /[ \t]+/)
    tab = norm(w[1])
    addidx(tab, collist(inner(substr(s, p))), nm, 1, uniq, ln)
    return
  }
  if (low !~ /^[ \t]*create[ \t]+([a-z]+[ \t]+)?table/) return
  s = low
  sub(/^[ \t]*create[ \t]+([a-z]+[ \t]+)?table[ \t]+(if[ \t]+not[ \t]+exists[ \t]+)?/, "", s)
  p = index(s, "(")
  if (p == 0) return
  split(substr(s, 1, p - 1), w, /[ \t]+/)
  name = norm(w[1])
  ntab++
  tabname[ntab] = name
  tabline[ntab] = ln
  hasprimary[name] = 0
  depth = 1
  cur = ""
  n = 0
  for (i = p + 1; i <= length(s); i++) {
    c = substr(s, i, 1)
    if (c == "(") depth++
    if (c == ")") {
      depth--
      if (depth == 0) {
        n++
        item[n] = cur
        break
      }
    }
    if (c == "," && depth == 1) {
      n++
      item[n] = cur
      cur = ""
      continue
    }
    cur = cur c
  }
  for (i = 1; i <= n; i++) {
    it = trim(item[i])
    if (it == "") continue
    if (it ~ /^(constraint[ \t]+[^ \t]+[ \t]+)?primary[ \t]+key/) {
      hasprimary[name] = 1
      addidx(name, collist(inner(it)), "primary key", 0, 1, ln)
      continue
    }
    if (it ~ /^(constraint[ \t]+[^ \t]+[ \t]+)?foreign[ \t]+key/) {
      addfk(name, collist(inner(it)), ln)
      continue
    }
    if (it ~ /^(constraint[ \t]+[^ \t]+[ \t]+)?unique/) {
      addidx(name, collist(inner(it)), "unique", 0, 1, ln)
      continue
    }
    if (it ~ /^(constraint|check|key|index|fulltext|spatial|exclude|like)([ \t(]|$)/) continue
    col = colname(it)
    if (it ~ /primary[ \t]+key/) {
      hasprimary[name] = 1
      addidx(name, col, "primary key", 0, 1, ln)
    } else if (it ~ /[ \t]unique([ \t,]|$)/) {
      addidx(name, col, "unique", 0, 1, ln)
    }
    if (it ~ /[ \t]references[ \t]/) addfk(name, col, ln)
  }
}
{
  line = $0
  sub(/--.*$/, "", line)
  while ((p = index(line, ";")) > 0) {
    part = substr(line, 1, p - 1)
    if (trim(buf part) != "") {
      if (start == 0) start = NR
      handle(buf " " part, start)
    }
    buf = ""
    start = 0
    line = substr(line, p + 1)
  }
  if (trim(line) != "") {
    if (start == 0) start = NR
    buf = buf " " line
  }
}
END {
  if (trim(buf) != "") handle(buf, start)
  found = 0
  for (k = 1; k <= ntab; k++) {
    if (!hasprimary[tabname[k]]) {
      print file ":" tabline[k] ": SK073-R01 table " tabname[k] " has no primary key"
      found = 1
    }
  }
  for (k = 1; k <= nfk; k++) {
    ok = 0
    for (j = 1; j <= nidx; j++) {
      if (ixtab[j] == fktab[k] && index(ixcols[j] ",", fkcols[k] ",") == 1) ok = 1
    }
    if (!ok) {
      print file ":" fkline[k] ": SK073-R02 foreign key (" fkcols[k] ") of " fktab[k] " has no supporting index"
      found = 1
    }
  }
  for (a = 1; a <= nidx; a++) {
    if (!ixexp[a] || ixuni[a]) continue
    for (b = 1; b <= nidx; b++) {
      if (a == b || ixtab[a] != ixtab[b]) continue
      pa = ixcols[a] ","
      pb = ixcols[b] ","
      if (index(pb, pa) != 1) continue
      if (pa == pb && !(b < a || ixuni[b] || !ixexp[b])) continue
      print file ":" ixline[a] ": SK073-R03 index " ixname[a] " on " ixtab[a] " (" ixcols[a] ") duplicates or is a prefix of " ixname[b]
      found = 1
      break
    }
  }
  exit found
}
