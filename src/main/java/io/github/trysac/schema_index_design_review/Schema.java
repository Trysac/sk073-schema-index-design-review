package io.github.trysac.schema_index_design_review;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Heuristic model of the tables, columns, keys and indexes declared in a DDL text. */
final class Schema {
  private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.DOTALL;
  private static final String CONSTRAINT = "(?:constraint\\s+" + Sql.ID + "\\s+)?";
  private static final Pattern CREATE_TABLE =
      Pattern.compile(
          "^create\\s+(?:(?:global\\s+|local\\s+)?(?:temp|temporary|unlogged)\\s+)?table\\s+"
              + "(?:if\\s+not\\s+exists\\s+)?("
              + Sql.QID
              + ")\\s*\\(",
          FLAGS);
  private static final Pattern ALTER_TABLE =
      Pattern.compile(
          "^alter\\s+table\\s+(?:if\\s+exists\\s+)?(?:only\\s+)?(" + Sql.QID + ")\\s+(.*)$", FLAGS);
  private static final Pattern ADD = Pattern.compile("^add\\s+(?:column\\s+)?(.*)$", FLAGS);
  private static final Pattern CREATE_INDEX =
      Pattern.compile(
          "^create\\s+(unique\\s+)?index\\s+(?:concurrently\\s+)?(?:if\\s+not\\s+exists\\s+)?"
              + "(?:("
              + Sql.QID
              + ")\\s+)?on\\s+(?:only\\s+)?("
              + Sql.QID
              + ")\\s*(?:using\\s+(\\w+)\\s*)?\\(",
          FLAGS);
  private static final Pattern WHERE = Pattern.compile("\\bwhere\\b", FLAGS);
  private static final Pattern PK =
      Pattern.compile("^" + CONSTRAINT + "primary\\s+key\\s*\\(([^)]*)\\)", FLAGS);
  private static final Pattern FK =
      Pattern.compile(
          "^"
              + CONSTRAINT
              + "foreign\\s+key\\s*(?:"
              + Sql.ID
              + "\\s*)?\\(([^)]*)\\)\\s*references\\s+("
              + Sql.QID
              + ")",
          FLAGS);
  private static final Pattern UNIQUE =
      Pattern.compile(
          "^"
              + CONSTRAINT
              + "unique\\b(?:\\s+(?:key|index))?\\s*(?:"
              + Sql.ID
              + "\\s*)?\\(([^)]*)\\)",
          FLAGS);
  private static final Pattern KEY =
      Pattern.compile("^(?:key|index)\\s+(?:(" + Sql.ID + ")\\s*)?\\(([^)]*)\\)", FLAGS);
  private static final Pattern SKIP =
      Pattern.compile("^(?:constraint|check|exclude|fulltext|spatial|like|period)\\b", FLAGS);
  private static final Pattern COLUMN = Pattern.compile("^(" + Sql.ID + ")\\s*(.*)$", FLAGS);
  private static final Pattern TYPE = Pattern.compile("^[A-Za-z_]+");
  private static final Pattern NOT_NULL = Pattern.compile("\\bnot\\s+null\\b", FLAGS);
  private static final Pattern INLINE_PK = Pattern.compile("\\bprimary\\s+key\\b", FLAGS);
  private static final Pattern INLINE_REF =
      Pattern.compile("\\breferences\\s+(" + Sql.QID + ")", FLAGS);
  private static final Pattern INLINE_UNIQUE = Pattern.compile("\\bunique\\b", FLAGS);

  /** A column. */
  record Column(String name, String type, boolean notNull, int line) {}

  /** An index, implicit (primary key, unique) or explicit. */
  record Index(
      String name,
      List<String> cols,
      List<String> keys,
      String variant,
      boolean unique,
      boolean explicit,
      int line) {
    /** True for a plain btree index over whole rows (no WHERE, no non-btree method). */
    boolean plain() {
      return variant.isEmpty();
    }
  }

  /** A foreign key. */
  record Fk(List<String> cols, String refTable, int line) {}

  /** A table. */
  static final class Table {
    final String name;
    final int line;
    final List<Column> columns = new ArrayList<>();
    final List<String> pk = new ArrayList<>();
    final List<Index> indexes = new ArrayList<>();
    final List<Fk> fks = new ArrayList<>();

    Table(String name, int line) {
      this.name = name;
      this.line = line;
    }

    boolean hasColumn(String column) {
      for (Column c : columns) {
        if (c.name().equals(column)) {
          return true;
        }
      }
      return false;
    }
  }

  final Map<String, Table> tables = new LinkedHashMap<>();

  private Schema() {}

  /** Parses a DDL text; unknown statements are ignored. */
  static Schema parse(String ddl) {
    String cleaned = Sql.clean(ddl);
    int[] lines = Sql.lineMap(cleaned);
    List<Sql.Stmt> stmts = Sql.statements(cleaned, lines);
    Schema schema = new Schema();
    for (Sql.Stmt s : stmts) {
      schema.createTable(s, lines);
    }
    for (Sql.Stmt s : stmts) {
      schema.alterTable(s);
      schema.createIndex(s);
    }
    return schema;
  }

  private void createTable(Sql.Stmt s, int[] lines) {
    Matcher m = CREATE_TABLE.matcher(s.text());
    if (!m.find()) {
      return;
    }
    int bodyStart = m.end();
    int close = Sql.matchClose(s.text(), bodyStart);
    String body = s.text().substring(bodyStart, close);
    Table t = new Table(Sql.ident(m.group(1)), s.line());
    tables.put(t.name, t);
    for (Sql.Part part : Sql.splitTop(body, ',')) {
      int abs = s.offset() + bodyStart + part.offset() + Sql.lead(part.text());
      parseItem(t, part.text(), lines[Math.min(abs, lines.length - 1)]);
    }
  }

  private void alterTable(Sql.Stmt s) {
    Matcher m = ALTER_TABLE.matcher(s.text());
    if (!m.find()) {
      return;
    }
    Table t = tables.get(Sql.ident(m.group(1)));
    if (t == null) {
      return;
    }
    for (Sql.Part part : Sql.splitTop(m.group(2), ',')) {
      Matcher add = ADD.matcher(part.text().strip());
      if (add.find()) {
        parseItem(t, add.group(1), s.line());
      }
    }
  }

  private void createIndex(Sql.Stmt s) {
    Matcher m = CREATE_INDEX.matcher(s.text());
    if (!m.find()) {
      return;
    }
    Table t = tables.get(Sql.ident(m.group(3)));
    if (t == null) {
      return;
    }
    int close = Sql.matchClose(s.text(), m.end());
    String inner = s.text().substring(m.end(), close);
    List<String> cols = Sql.indexColumns(inner);
    String name = m.group(2) == null ? "(unnamed)" : Sql.ident(m.group(2));
    String method = m.group(4) == null ? "" : m.group(4).toLowerCase(Locale.ROOT);
    if (method.equals("btree")) {
      method = "";
    }
    String tail = close < s.text().length() ? s.text().substring(close + 1) : "";
    Matcher wm = WHERE.matcher(tail);
    String predicate = wm.find() ? Sql.normalize(tail.substring(wm.start())) : "";
    String variant = method.isEmpty() && predicate.isEmpty() ? "" : method + "|" + predicate;
    addIndex(t, name, cols, Sql.indexKeys(inner), variant, m.group(1) != null, true, s.line());
  }

  private static void addIndex(
      Table t, String name, List<String> cols, boolean unique, boolean explicit, int line) {
    addIndex(t, name, cols, cols, "", unique, explicit, line);
  }

  private static void addIndex(
      Table t,
      String name,
      List<String> cols,
      List<String> keys,
      String variant,
      boolean unique,
      boolean explicit,
      int line) {
    if (!cols.isEmpty()) {
      t.indexes.add(
          new Index(name, List.copyOf(cols), List.copyOf(keys), variant, unique, explicit, line));
    }
  }

  private static void setPk(Table t, List<String> cols, int line) {
    t.pk.clear();
    t.pk.addAll(cols);
    t.indexes.removeIf(i -> i.name().equals("primary key"));
    addIndex(t, "primary key", cols, true, false, line);
  }

  private static void parseItem(Table t, String item, int line) {
    String s = item.strip();
    if (s.isEmpty()) {
      return;
    }
    Matcher pk = PK.matcher(s);
    if (pk.find()) {
      setPk(t, Sql.columnList(pk.group(1)), line);
      return;
    }
    Matcher fk = FK.matcher(s);
    if (fk.find()) {
      List<String> cols = Sql.columnList(fk.group(1));
      if (!cols.isEmpty()) {
        t.fks.add(new Fk(List.copyOf(cols), Sql.ident(fk.group(2)), line));
      }
      return;
    }
    Matcher uq = UNIQUE.matcher(s);
    if (uq.find()) {
      addIndex(t, "unique", Sql.columnList(uq.group(1)), true, false, line);
      return;
    }
    Matcher key = KEY.matcher(s);
    if (key.find()) {
      String name = key.group(1) == null ? "(unnamed)" : Sql.ident(key.group(1));
      addIndex(
          t,
          name,
          Sql.indexColumns(key.group(2)),
          Sql.indexKeys(key.group(2)),
          "",
          false,
          true,
          line);
      return;
    }
    if (SKIP.matcher(s).find()) {
      return;
    }
    parseColumn(t, s, line);
  }

  private static void parseColumn(Table t, String s, int line) {
    Matcher cm = COLUMN.matcher(s);
    if (!cm.find()) {
      return;
    }
    String name = Sql.ident(cm.group(1));
    String rest = cm.group(2).strip();
    Matcher tm = TYPE.matcher(rest);
    String type = tm.find() ? tm.group().toLowerCase(Locale.ROOT) : "";
    t.columns.add(new Column(name, type, NOT_NULL.matcher(rest).find(), line));
    boolean inlinePk = INLINE_PK.matcher(rest).find();
    if (inlinePk) {
      setPk(t, List.of(name), line);
    } else if (INLINE_UNIQUE.matcher(rest).find()) {
      addIndex(t, "unique", List.of(name), true, false, line);
    }
    Matcher rm = INLINE_REF.matcher(rest);
    if (rm.find()) {
      t.fks.add(new Fk(List.of(name), Sql.ident(rm.group(1)), line));
    }
  }
}
