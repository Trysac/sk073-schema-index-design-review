# schema-index-design-review

Offline review of relational schemas (DDL files) and indexes against the queries you provide:
missing keys and constraints, redundant or unusable indexes, type choices. The `schemarev` CLI
reads two `.sql` files, never connects to a database and never executes the analysed code.
It ships with an agent skill in `skill/schema-index-design-review/`.

## Install

Requires Java 21 and Maven.

```sh
mvn -q package -DskipTests
```

Run the CLI from the jar (`schemarev` below stands for this command):

```sh
java -cp target/schema-index-design-review-0.1.0.jar io.github.trysac.schema_index_design_review.Cli
```

## Usage

```sh
schemarev scan --ddl FILE --queries FILE [--format json|md]
schemarev rules [--format json|md]
```

With `d.sql` containing `CREATE TABLE orders (id INT, price FLOAT);` and `q.sql` containing
`SELECT * FROM orders WHERE price > 10;`, `schemarev scan --ddl d.sql --queries q.sql --format md`
prints (start of the report):

```text
# Schema and index review

3 finding(s).

| Rule | Severity | Source | Table | Line | Message |
| --- | --- | --- | --- | --- | --- |
| SK073-R01 | error | ddl | orders | 1 | Table orders has no primary key. |
| SK073-R04 | warning | queries | orders | 1 | Query at line 1 filters or joins on price of table orders, but no index starts with these columns. |
| SK073-R06 | warning | ddl | orders | 1 | Column orders.price stores money in FLOAT, which rounds. |
```

See `docs/usage.md` for the flags and `docs/rules.md` for every rule (SK073-R01 to SK073-R07).

## Exit codes

| Code | Meaning |
| --- | --- |
| 0 | No findings |
| 1 | Findings were reported |
| 2 | Usage error (bad flags, unreadable or oversized file) |
