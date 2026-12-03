# Usage

The CLI is `schemarev`; from the built jar it runs as
`java -cp target/schema-index-design-review-0.1.0.jar io.github.trysac.schema_index_design_review.Cli`.

## Commands

- `schemarev scan --ddl FILE --queries FILE [--format json|md]` reviews the DDL against the
  SELECT queries. The default format is `json`.
- `schemarev rules [--format json|md]` lists the rules.
- `schemarev --help` prints the usage.

## Output

JSON is `{"count": N, "findings": [...]}`; each finding has `rule`, `severity`, `source` (`ddl` or
`queries`), `table`, `line`, `message` and `suggestion`. Markdown has a findings table, a
`Suggested DDL` block (never applied) and a note on the write cost of new indexes. Findings are
sorted by rule, source, line, table and message, so two runs on the same input are byte-identical.

## Exit codes

- `0` no findings.
- `1` at least one finding.
- `2` usage error: unknown command or flag, missing value, duplicate flag, bad format, unreadable
  file, or an input above 2000000 characters or with parentheses nested deeper than 64 levels.

The tool reads only the two files it is given: no network, no environment variables, no database.
