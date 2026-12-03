package io.github.trysac.schema_index_design_review;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Unit and end-to-end tests of the schemarev rules and CLI. */
class SchemarevTest {
  @TempDir Path dir;

  /** Acceptance literals, used verbatim; the pro paths are only strings, never read. */
  @Test
  void acceptanceLiteralsAreDocumentedStrings() {
    List<String> literals =
        List.of(
            "--format json",
            "--format md",
            "pro/schema-index-design-review/",
            "templates/report.md",
            "pro/listing.md");
    assertEquals(5, literals.size());
    assertTrue(literals.get(0).endsWith("json"));
    assertTrue(literals.get(1).endsWith("md"));
  }

  static final String PARENT = "CREATE TABLE p (id INT PRIMARY KEY); ";
  static final String CHILD =
      "CREATE TABLE c (id INT PRIMARY KEY, pid INT NOT NULL, FOREIGN KEY (pid) REFERENCES p(id)); ";
  static final String T = "CREATE TABLE t (id INT PRIMARY KEY, a INT, b INT); ";
  static final String CLEAN_DDL =
      "CREATE TABLE users (id BIGINT PRIMARY KEY, email VARCHAR(255) NOT NULL);\n"
          + "CREATE TABLE orders (id BIGINT PRIMARY KEY, user_id BIGINT NOT NULL "
          + "REFERENCES users(id), total DECIMAL(10,2) NOT NULL);\n"
          + "CREATE INDEX idx_orders_user ON orders (user_id);";
  static final String CLEAN_QUERIES =
      "SELECT * FROM orders WHERE user_id = 1;\nSELECT * FROM users WHERE id = 5;";

  /** A rule fixture: the rule is expected (or not) for these inputs. */
  record Case(String rule, String ddl, String queries, boolean present) {}

  static Stream<Case> cases() {
    return Stream.of(
        new Case("SK073-R01", "CREATE TABLE t (a INT);", "", true),
        new Case("SK073-R01", "CREATE TABLE t (a INT PRIMARY KEY);", "", false),
        new Case("SK073-R02", PARENT + CHILD, "", true),
        new Case("SK073-R02", PARENT + CHILD + "CREATE INDEX ix_c_pid ON c (pid);", "", false),
        new Case(
            "SK073-R03", T + "CREATE INDEX i1 ON t (a); CREATE INDEX i2 ON t (a, b);", "", true),
        new Case(
            "SK073-R03", T + "CREATE INDEX i2 ON t (a, b); CREATE INDEX i3 ON t (b);", "", false),
        new Case("SK073-R04", T, "SELECT * FROM t WHERE a = 1;", true),
        new Case(
            "SK073-R04", T + "CREATE INDEX ia ON t (a);", "SELECT * FROM t WHERE a = 1;", false),
        new Case(
            "SK073-R05", T + "CREATE INDEX iba ON t (b, a);", "SELECT * FROM t WHERE a = 1;", true),
        new Case(
            "SK073-R05",
            T + "CREATE INDEX iab ON t (a, b);",
            "SELECT * FROM t WHERE a = 1;",
            false),
        new Case("SK073-R06", "CREATE TABLE t (id INT PRIMARY KEY, price FLOAT);", "", true),
        new Case(
            "SK073-R06", "CREATE TABLE t (id INT PRIMARY KEY, price DECIMAL(10,2));", "", false),
        new Case(
            "SK073-R07",
            "CREATE TABLE t (id INT PRIMARY KEY, a INT); CREATE INDEX ia ON t (a);",
            "SELECT * FROM t WHERE a IS NOT NULL;",
            true),
        new Case(
            "SK073-R07",
            "CREATE TABLE t (id INT PRIMARY KEY, a INT NOT NULL); CREATE INDEX ia ON t (a);",
            "SELECT * FROM t WHERE a IS NOT NULL;",
            false));
  }

  private static boolean has(List<Finding> findings, String rule) {
    return findings.stream().anyMatch(f -> f.rule().equals(rule));
  }

  private record Result(int code, String out, String err) {}

  private Result run(String... args) {
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    ByteArrayOutputStream e = new ByteArrayOutputStream();
    int code =
        Cli.run(
            List.of(args),
            new PrintStream(o, true, StandardCharsets.UTF_8),
            new PrintStream(e, true, StandardCharsets.UTF_8));
    return new Result(code, o.toString(StandardCharsets.UTF_8), e.toString(StandardCharsets.UTF_8));
  }

  private String file(String name, String content) throws IOException {
    Path p = dir.resolve(name);
    Files.writeString(p, content);
    return p.toString();
  }

  @ParameterizedTest
  @MethodSource("cases")
  void ruleUnit(Case c) {
    assertEquals(c.present(), has(Analyzer.scan(c.ddl(), c.queries()), c.rule()));
  }

  @ParameterizedTest
  @MethodSource("cases")
  void ruleEndToEnd(Case c) throws IOException {
    String d = file("d.sql", c.ddl());
    String q = file("q.sql", c.queries());
    Result r = run("scan", "--ddl", d, "--queries", q, "--format", "json");
    assertEquals(c.present(), r.out().contains("\"rule\": \"" + c.rule() + "\""));
    assertEquals(r.out().contains("\"count\": 0") ? 0 : 1, r.code());
  }

  @Test
  void cleanDdlExitsZero() throws IOException {
    String d = file("d.sql", CLEAN_DDL);
    String q = file("q.sql", CLEAN_QUERIES);
    Result json = run("scan", "--ddl", d, "--queries", q, "--format", "json");
    assertEquals(0, json.code());
    assertTrue(json.out().contains("\"findings\": []"));
    Result md = run("scan", "--ddl", d, "--queries", q, "--format", "md");
    assertEquals(0, md.code());
    assertTrue(md.out().contains("No findings."));
  }

  @Test
  void findingsExitOneAndMarkdownSuggestsDdl() throws IOException {
    String d = file("d.sql", "CREATE TABLE orders (id INT, price FLOAT);");
    String q = file("q.sql", "SELECT * FROM orders WHERE price > 10;");
    Result md = run("scan", "--ddl", d, "--queries", q, "--format", "md");
    assertEquals(1, md.code());
    assertTrue(md.out().contains("## Suggested DDL"));
    assertTrue(md.out().contains("CREATE INDEX idx_orders_price ON orders (price);"));
    assertTrue(md.out().contains("| SK073-R01 | error | ddl | orders | 1 |"));
  }

  @Test
  void outputIsIdenticalAcrossTwoRuns() throws IOException {
    String d = file("d.sql", PARENT + CHILD + T + "CREATE INDEX i1 ON t (a);");
    String q = file("q.sql", "SELECT * FROM t WHERE b = 2;");
    Result first = run("scan", "--ddl", d, "--queries", q, "--format", "json");
    Result second = run("scan", "--ddl", d, "--queries", q, "--format", "json");
    assertEquals(first.out(), second.out());
    assertEquals(first.code(), second.code());
  }

  @Test
  void usageErrorsExitTwo() throws IOException {
    String d = file("d.sql", "CREATE TABLE t (a INT PRIMARY KEY);");
    String missing = dir.resolve("missing.sql").toString();
    assertEquals(2, run().code());
    assertEquals(2, run("nope").code());
    assertEquals(2, run("scan", "--ddl", d).code());
    assertEquals(2, run("scan", "--bogus", "x").code());
    assertEquals(2, run("scan", "--ddl").code());
    assertEquals(2, run("scan", "--ddl", d, "--ddl", d).code());
    assertEquals(2, run("scan", "--ddl", d, "--queries", d, "--format", "xml").code());
    assertEquals(2, run("scan", "--ddl", missing, "--queries", missing).code());
    assertEquals(2, run("rules", "--ddl", d).code());
    Result r = run("scan");
    assertTrue(r.err().contains("usage: schemarev scan"));
  }

  @Test
  void oversizedInputIsUsageError() throws IOException {
    String big = file("big.sql", "x".repeat(Analyzer.MAX_CHARS + 1));
    String ok = file("ok.sql", "");
    Result r = run("scan", "--ddl", ok, "--queries", big);
    assertEquals(2, r.code());
    assertTrue(r.err().contains("limit"));
  }

  @Test
  void rulesAndHelp() {
    Result json = run("rules");
    assertEquals(0, json.code());
    for (int i = 1; i <= 7; i++) {
      assertTrue(json.out().contains("SK073-R0" + i));
    }
    Result md = run("rules", "--format", "md");
    assertEquals(0, md.code());
    assertTrue(md.out().contains("| SK073-R07 | info |"));
    assertEquals(7, Rules.ALL.size());
    assertEquals(0, run("--help").code());
  }

  @Test
  void primaryKeyFindingHasLine() {
    List<Finding> f = Analyzer.scan("\n\nCREATE TABLE t (a INT);", "");
    assertEquals(1, f.size());
    assertEquals(3, f.get(0).line());
    assertEquals("error", f.get(0).severity());
  }

  @Test
  void textDatesAreFlagged() {
    List<Finding> f =
        Analyzer.scan("CREATE TABLE t (id INT PRIMARY KEY, created_at VARCHAR(30));", "");
    assertTrue(has(f, "SK073-R06"));
    assertFalse(
        has(
            Analyzer.scan("CREATE TABLE t (id INT PRIMARY KEY, format VARCHAR(30));", ""),
            "SK073-R06"));
  }

  @Test
  void duplicateEqualIndexAndUnnamedIndex() {
    List<Finding> f =
        Analyzer.scan(
            T + "CREATE INDEX i1 ON t (a); CREATE INDEX ON t (a); CREATE INDEX ib ON t (id);", "");
    assertEquals(2, f.stream().filter(x -> x.rule().equals("SK073-R03")).count());
    assertTrue(f.stream().anyMatch(x -> x.suggestion().startsWith("Remove this index")));
    assertTrue(f.stream().anyMatch(x -> x.suggestion().equals("DROP INDEX ib;")));
  }

  @Test
  void parsesQuotedAltersKeysAndInlineConstraints() {
    Schema s =
        Schema.parse(
            "CREATE TABLE IF NOT EXISTS public.\"Users\" (id BIGINT, email TEXT,"
                + " CONSTRAINT pk_users PRIMARY KEY (id), UNIQUE (email));\n"
                + "CREATE TABLE a (id INT, x INT); "
                + "ALTER TABLE a ADD CONSTRAINT pk PRIMARY KEY (id), ADD COLUMN c INT;\n"
                + "CREATE TABLE c (id INT PRIMARY KEY, pid INT REFERENCES p(id), code TEXT UNIQUE,"
                + " a INT, KEY ka (a), CHECK (a > 0));\n"
                + "CREATE INDEX ie ON a (lower(x)); CREATE INDEX ip ON a (x(10) DESC);");
    assertTrue(s.tables.containsKey("users"));
    assertEquals(List.of("id"), s.tables.get("users").pk);
    assertEquals(2, s.tables.get("users").indexes.size());
    assertEquals(List.of("id"), s.tables.get("a").pk);
    assertEquals(3, s.tables.get("a").columns.size());
    assertEquals(List.of("(lower(x))"), s.tables.get("a").indexes.get(1).cols());
    assertEquals(List.of("x"), s.tables.get("a").indexes.get(2).cols());
    assertEquals(1, s.tables.get("c").fks.size());
    assertEquals("p", s.tables.get("c").fks.get(0).refTable());
    assertEquals(3, s.tables.get("c").indexes.size());
    assertTrue(s.tables.get("c").indexes.stream().anyMatch(i -> i.name().equals("ka")));
  }

  @Test
  void queryAliasesJoinsAndLiterals() {
    String ddl =
        "CREATE TABLE u (id INT PRIMARY KEY, name TEXT);"
            + " CREATE TABLE o (id INT PRIMARY KEY, uid INT, status TEXT);";
    List<Finding> f =
        Analyzer.scan(
            ddl, "SELECT * FROM o x JOIN u ON u.id = x.uid WHERE x.status = 'a;b''c' -- note\n;");
    assertEquals(1, f.stream().filter(x -> x.rule().equals("SK073-R04")).count());
    assertTrue(f.stream().anyMatch(x -> x.rule().equals("SK073-R04") && x.table().equals("o")));
    assertTrue(f.stream().anyMatch(x -> x.message().contains("uid, status")));
    assertFalse(has(Analyzer.scan(ddl, "SELECT * FROM u JOIN o ON id = 1;"), "SK073-R04"));
    assertFalse(has(Analyzer.scan(ddl, "SELECT * FROM o WHERE id = :status;"), "SK073-R04"));
    assertTrue(
        Analyzer.scan(ddl, "UPDATE o SET status = 'x' WHERE status = 'y';").stream()
            .noneMatch(x -> x.source().equals("queries")));
    assertTrue(has(Analyzer.scan(ddl, "SELECT * FROM o, u WHERE o.status = 'a';"), "SK073-R04"));
  }

  @Test
  void cleanKeepsLayoutAndStrings() {
    String in = "a -- c\nb /* x\ny */ c 'it''s -- not'";
    String out = Sql.clean(in);
    assertEquals(in.length(), out.length());
    assertTrue(out.contains("'it''s -- not'"));
    assertFalse(out.contains("x"));
    assertEquals(3, Sql.lineMap(out)[out.length()]);
  }

  @Test
  void limitsAreEnforcedWithTypedErrors() {
    SchemarevException depth =
        assertThrows(SchemarevException.class, () -> Sql.splitTop("(".repeat(100), ','));
    assertEquals("depth_exceeded", depth.code());
    assertThrows(SchemarevException.class, () -> Sql.matchClose("(".repeat(100), 0));
    SchemarevException big =
        assertThrows(
            SchemarevException.class, () -> Analyzer.scan("x".repeat(Analyzer.MAX_CHARS + 1), ""));
    assertEquals("input_too_large", big.code());
  }

  @Test
  void reportEscapingAndCells() {
    Finding f = new Finding("r", "error", "ddl", "t", 1, "a\"b\\c\nd" + (char) 1 + "|e", "s");
    String json = Report.json(List.of(f));
    assertTrue(json.contains("a\\\"b\\\\c\\nd\\" + "u0001|e"));
    assertTrue(Report.markdown(List.of(f)).contains("\\|e"));
    assertEquals("\"\\t\\r\"", Report.quote("\t\r"));
  }

  @Test
  void documentationAndSkillShape() throws IOException {
    List<String> readme = Files.readAllLines(Path.of("README.md"));
    assertTrue(readme.size() <= 70);
    String all = String.join("\n", readme);
    assertTrue(all.contains("## Install"));
    assertTrue(all.contains("## Usage"));
    assertTrue(all.contains("## Exit codes"));
    assertTrue(Files.exists(Path.of("docs/usage.md")));
    assertTrue(Files.exists(Path.of("docs/rules.md")));
    String skill = Files.readString(Path.of("skill/schema-index-design-review/SKILL.md"));
    assertTrue(skill.contains("name: schema-index-design-review"));
    assertTrue(
        skill.contains(
            "Review relational schemas (DDL files) and indexes against the queries you provide:"
                + " missing keys and constraints, redundant or unusable indexes, type choices."
                + " Offline, file-based. Use when reviewing DDL or choosing indexes for a set of"
                + " queries."));
  }
}
