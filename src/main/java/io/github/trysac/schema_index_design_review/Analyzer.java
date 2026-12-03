package io.github.trysac.schema_index_design_review;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Applies the review rules to a DDL text and a queries text. */
final class Analyzer {
  static final int MAX_CHARS = 2_000_000;
  private static final String QPART = "(?:[A-Za-z_][A-Za-z_0-9$]*|\"[^\"]*\"|`[^`]*`)";
  private static final Pattern TOKEN =
      Pattern.compile(
          "'[^']*(?:''[^']*)*'|"
              + QPART
              + "(?:[.]"
              + QPART
              + ")*|\\d+(?:[.]\\d+)?|<>|!=|<=|>=|\\S");
  private static final Pattern UNSAFE = Pattern.compile("[^A-Za-z0-9_]");
  private static final Comparator<Finding> ORDER =
      Comparator.comparing(Finding::rule)
          .thenComparing(Finding::source)
          .thenComparingInt(Finding::line)
          .thenComparing(Finding::table)
          .thenComparing(Finding::message);
  private static final Set<String> MONEY =
      Set.of(
          "price",
          "amount",
          "cost",
          "total",
          "balance",
          "salary",
          "fee",
          "tax",
          "discount",
          "revenue",
          "payment",
          "money",
          "budget");
  private static final Set<String> FLOATS = Set.of("float", "float4", "float8", "double", "real");
  private static final Set<String> TEXTS =
      Set.of(
          "varchar",
          "char",
          "text",
          "character",
          "nvarchar",
          "nchar",
          "string",
          "varchar2",
          "tinytext",
          "mediumtext",
          "longtext",
          "clob");
  private static final List<String> DATE_SUFFIXES =
      List.of("_date", "_at", "_time", "_timestamp", "_datetime");
  private static final Set<String> DATE_NAMES = Set.of("date", "timestamp", "datetime");
  private static final Set<String> ALIAS_STOP =
      Set.of(
          "where",
          "join",
          "inner",
          "left",
          "right",
          "full",
          "outer",
          "cross",
          "on",
          "group",
          "order",
          "limit",
          "having",
          "union",
          "natural",
          "using",
          "offset",
          "fetch",
          "window",
          "for",
          "intersect",
          "except",
          "set",
          "returning",
          "lateral");
  private static final Set<String> TERMINATORS =
      Set.of(
          "group",
          "order",
          "limit",
          "having",
          "union",
          "offset",
          "fetch",
          "intersect",
          "except",
          "join",
          "inner",
          "left",
          "right",
          "full",
          "cross",
          "natural",
          "from",
          "select",
          "window",
          "returning");

  private Analyzer() {}

  /** A query token; ident is true for identifiers and keywords. */
  record Tok(String text, boolean ident) {}

  /** A resolved table column. */
  record Ref(String table, String column) {}

  /**
   * Reviews a DDL text against a queries text.
   *
   * @param ddl the DDL text
   * @param queries the queries text
   * @return the findings in a stable order
   */
  static List<Finding> scan(String ddl, String queries) {
    if (ddl.length() > MAX_CHARS || queries.length() > MAX_CHARS) {
      throw new SchemarevException(
          "input_too_large", "input exceeds the " + MAX_CHARS + " character limit");
    }
    Schema schema = Schema.parse(ddl);
    List<Finding> out = new ArrayList<>();
    for (Schema.Table t : schema.tables.values()) {
      noPrimaryKey(t, out);
      unindexedForeignKeys(t, out);
      duplicateIndexes(t, out);
      columnTypes(t, out);
    }
    Map<String, Integer> required = new LinkedHashMap<>();
    String cleaned = Sql.clean(queries);
    for (Sql.Stmt s : Sql.statements(cleaned, Sql.lineMap(cleaned))) {
      reviewQuery(schema, s, out, required);
    }
    requiredColumns(schema, required, out);
    out.sort(ORDER);
    return out;
  }

  static String createIndexSql(String table, List<String> cols) {
    String name = UNSAFE.matcher("idx_" + table + "_" + String.join("_", cols)).replaceAll("_");
    return "CREATE INDEX " + name + " ON " + table + " (" + String.join(", ", cols) + ");";
  }

  private static void noPrimaryKey(Schema.Table t, List<Finding> out) {
    if (t.pk.isEmpty()) {
      out.add(
          new Finding(
              "SK073-R01",
              "error",
              "ddl",
              t.name,
              t.line,
              "Table " + t.name + " has no primary key.",
              "Declare a PRIMARY KEY on " + t.name + " (a surrogate id or a natural unique key)."));
    }
  }

  private static void unindexedForeignKeys(Schema.Table t, List<Finding> out) {
    for (Schema.Fk fk : t.fks) {
      int n = fk.cols().size();
      Set<String> want = new HashSet<>(fk.cols());
      boolean supported = false;
      for (Schema.Index ix : t.indexes) {
        if (ix.plain()
            && ix.cols().size() >= n
            && new HashSet<>(ix.cols().subList(0, n)).equals(want)) {
          supported = true;
          break;
        }
      }
      if (!supported) {
        out.add(
            new Finding(
                "SK073-R02",
                "warning",
                "ddl",
                t.name,
                fk.line(),
                "Foreign key ("
                    + String.join(", ", fk.cols())
                    + ") of "
                    + t.name
                    + " references "
                    + fk.refTable()
                    + " and has no supporting index.",
                createIndexSql(t.name, fk.cols())));
      }
    }
  }

  private static boolean isPrefix(List<String> shorter, List<String> longer) {
    return longer.size() >= shorter.size() && longer.subList(0, shorter.size()).equals(shorter);
  }

  private static void duplicateIndexes(Schema.Table t, List<Finding> out) {
    List<Schema.Index> all = t.indexes;
    for (int a = 0; a < all.size(); a++) {
      Schema.Index ia = all.get(a);
      if (!ia.explicit() || ia.unique()) {
        continue;
      }
      for (int b = 0; b < all.size(); b++) {
        Schema.Index ib = all.get(b);
        if (a == b || !ia.variant().equals(ib.variant()) || !isPrefix(ia.keys(), ib.keys())) {
          continue;
        }
        boolean equal = ia.cols().size() == ib.cols().size();
        boolean keep = b < a || ib.unique() || !ib.explicit();
        if (equal && !keep) {
          continue;
        }
        String shape = "index " + ia.name() + " on " + t.name + " (" + join(ia.cols()) + ") ";
        String message =
            equal
                ? shape + "duplicates index " + ib.name() + "."
                : shape
                    + "is a prefix of index "
                    + ib.name()
                    + " ("
                    + join(ib.cols())
                    + "), so it is redundant for reads.";
        String suggestion =
            ia.name().equals("(unnamed)")
                ? "Remove this index; it adds write cost without helping reads."
                : "DROP INDEX " + ia.name() + ";";
        out.add(
            new Finding(
                "SK073-R03",
                "warning",
                "ddl",
                t.name,
                ia.line(),
                Character.toUpperCase(message.charAt(0)) + message.substring(1),
                suggestion));
        break;
      }
    }
  }

  private static String join(List<String> cols) {
    return String.join(", ", cols);
  }

  private static boolean isMoney(String name) {
    for (String m : MONEY) {
      if (name.equals(m)
          || name.startsWith(m + "_")
          || name.endsWith(m)
          || name.contains("_" + m + "_")) {
        return true;
      }
    }
    return false;
  }

  private static boolean isDate(String name) {
    if (DATE_NAMES.contains(name)) {
      return true;
    }
    for (String suffix : DATE_SUFFIXES) {
      if (name.endsWith(suffix)) {
        return true;
      }
    }
    return false;
  }

  private static void columnTypes(Schema.Table t, List<Finding> out) {
    for (Schema.Column c : t.columns) {
      String where = t.name + "." + c.name();
      if (FLOATS.contains(c.type()) && isMoney(c.name())) {
        out.add(
            new Finding(
                "SK073-R06",
                "warning",
                "ddl",
                t.name,
                c.line(),
                "Column "
                    + where
                    + " stores money in "
                    + c.type().toUpperCase(Locale.ROOT)
                    + ", which rounds.",
                "Use DECIMAL(19, 4) or an integer count of minor units."));
      } else if (TEXTS.contains(c.type()) && isDate(c.name())) {
        out.add(
            new Finding(
                "SK073-R06",
                "warning",
                "ddl",
                t.name,
                c.line(),
                "Column " + where + " stores a date or time as text.",
                "Use a DATE or TIMESTAMP column so ordering and range filters work."));
      }
    }
  }

  private static List<Tok> tokenize(String text) {
    List<Tok> toks = new ArrayList<>();
    Matcher m = TOKEN.matcher(text);
    while (m.find()) {
      String raw = m.group();
      char c = raw.charAt(0);
      if (c == '\'') {
        toks.add(new Tok("'", false));
      } else if (Character.isLetter(c) || c == '_' || c == '"' || c == '`') {
        toks.add(new Tok(raw.replace("\"", "").replace("`", "").toLowerCase(Locale.ROOT), true));
      } else {
        toks.add(new Tok(raw, false));
      }
    }
    return toks;
  }

  private static String lastPart(String name) {
    return name.substring(name.lastIndexOf('.') + 1);
  }

  private static void reviewQuery(
      Schema schema, Sql.Stmt stmt, List<Finding> out, Map<String, Integer> required) {
    List<Tok> toks = tokenize(stmt.text());
    if (toks.isEmpty()) {
      return;
    }
    String first = toks.get(0).text();
    if (!first.equals("select") && !first.equals("with")) {
      return;
    }
    Map<String, String> aliases = new HashMap<>();
    List<String> refs = new ArrayList<>();
    collectTables(toks, aliases, refs);
    Map<String, Set<String>> predicates = new LinkedHashMap<>();
    collectPredicates(schema, stmt.line(), toks, aliases, refs, predicates, required);
    for (Map.Entry<String, Set<String>> e : predicates.entrySet()) {
      Schema.Table t = schema.tables.get(e.getKey());
      List<String> cols = new ArrayList<>(e.getValue());
      Schema.Index buried = null;
      boolean usable = false;
      for (Schema.Index ix : t.indexes) {
        if (!ix.plain()) {
          continue;
        }
        if (cols.contains(ix.cols().get(0))) {
          usable = true;
          break;
        }
        if (buried == null && buriedIn(ix, cols)) {
          buried = ix;
        }
      }
      if (usable) {
        continue;
      }
      String prefix = "Query at line " + stmt.line() + " ";
      if (buried == null) {
        out.add(
            new Finding(
                "SK073-R04",
                "warning",
                "queries",
                t.name,
                stmt.line(),
                prefix
                    + "filters or joins on "
                    + join(cols)
                    + " of table "
                    + t.name
                    + ", but no index starts with these columns.",
                createIndexSql(t.name, cols)));
      } else {
        out.add(
            new Finding(
                "SK073-R05",
                "warning",
                "queries",
                t.name,
                stmt.line(),
                prefix
                    + "uses "
                    + join(cols)
                    + " of table "
                    + t.name
                    + ", but composite index "
                    + buried.name()
                    + " ("
                    + join(buried.cols())
                    + ") lists them after its first column, so it cannot serve this lookup.",
                createIndexSql(t.name, cols)));
      }
    }
  }

  private static boolean buriedIn(Schema.Index ix, List<String> cols) {
    for (int p = 1; p < ix.cols().size(); p++) {
      if (cols.contains(ix.cols().get(p))) {
        return true;
      }
    }
    return false;
  }

  private static void collectTables(
      List<Tok> toks, Map<String, String> aliases, List<String> refs) {
    int n = toks.size();
    for (int i = 0; i < n; i++) {
      String kw = toks.get(i).text();
      if (!kw.equals("from") && !kw.equals("join")) {
        continue;
      }
      int j = i + 1;
      boolean more = true;
      while (more && j < n && toks.get(j).ident()) {
        String table = lastPart(toks.get(j).text());
        j++;
        if (j < n && toks.get(j).text().equals("as")) {
          j++;
        }
        String alias = table;
        if (j < n && toks.get(j).ident() && !ALIAS_STOP.contains(toks.get(j).text())) {
          alias = lastPart(toks.get(j).text());
          j++;
        }
        aliases.put(alias, table);
        aliases.putIfAbsent(table, table);
        if (!refs.contains(table)) {
          refs.add(table);
        }
        more = kw.equals("from") && j < n && toks.get(j).text().equals(",");
        if (more) {
          j++;
        }
      }
    }
  }

  private static void collectPredicates(
      Schema schema,
      int line,
      List<Tok> toks,
      Map<String, String> aliases,
      List<String> refs,
      Map<String, Set<String>> predicates,
      Map<String, Integer> required) {
    int n = toks.size();
    boolean in = false;
    for (int k = 0; k < n; k++) {
      Tok t = toks.get(k);
      String x = t.text();
      if (!t.ident()) {
        continue;
      }
      if (x.equals("where") || x.equals("on")) {
        in = true;
        continue;
      }
      if (TERMINATORS.contains(x)) {
        in = false;
        continue;
      }
      if (!in || follows(toks, k + 1, "(")) {
        continue;
      }
      if (k > 0 && (follows(toks, k - 1, "as") || follows(toks, k - 1, ":"))) {
        continue;
      }
      Ref ref = resolve(x, schema, aliases, refs);
      if (ref == null) {
        continue;
      }
      predicates.computeIfAbsent(ref.table(), key -> new LinkedHashSet<>()).add(ref.column());
      if (follows(toks, k + 1, "is")
          && follows(toks, k + 2, "not")
          && follows(toks, k + 3, "null")) {
        required.putIfAbsent(ref.table() + "." + ref.column(), line);
      }
    }
  }

  private static boolean follows(List<Tok> toks, int index, String text) {
    return index < toks.size() && toks.get(index).text().equals(text);
  }

  private static Ref resolve(
      String x, Schema schema, Map<String, String> aliases, List<String> refs) {
    int dot = x.lastIndexOf('.');
    if (dot >= 0) {
      String table = aliases.get(lastPart(x.substring(0, dot)));
      String col = x.substring(dot + 1);
      Schema.Table t = table == null ? null : schema.tables.get(table);
      if (t != null && t.hasColumn(col)) {
        return new Ref(table, col);
      }
      return null;
    }
    Ref found = null;
    for (String table : refs) {
      Schema.Table t = schema.tables.get(table);
      if (t != null && t.hasColumn(x)) {
        if (found != null) {
          return null;
        }
        found = new Ref(table, x);
      }
    }
    return found;
  }

  private static void requiredColumns(
      Schema schema, Map<String, Integer> required, List<Finding> out) {
    for (Map.Entry<String, Integer> e : required.entrySet()) {
      int dot = e.getKey().indexOf('.');
      Schema.Table t = schema.tables.get(e.getKey().substring(0, dot));
      String col = e.getKey().substring(dot + 1);
      for (Schema.Column c : t.columns) {
        if (c.name().equals(col) && !c.notNull() && !t.pk.contains(col)) {
          out.add(
              new Finding(
                  "SK073-R07",
                  "info",
                  "ddl",
                  t.name,
                  c.line(),
                  "Column "
                      + t.name
                      + "."
                      + col
                      + " is nullable but the query at line "
                      + e.getValue()
                      + " requires it with IS NOT NULL.",
                  "ALTER TABLE " + t.name + " ALTER COLUMN " + col + " SET NOT NULL;"));
        }
      }
    }
  }
}
