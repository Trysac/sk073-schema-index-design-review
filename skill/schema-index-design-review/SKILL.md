---
name: schema-index-design-review
description: "Review relational schemas (DDL files) and indexes against the queries you provide: missing keys and constraints, redundant or unusable indexes, type choices. Offline, file-based. Use when reviewing DDL or choosing indexes for a set of queries."
---

# Schema and index design review (Lite)

## When to use

- "review this schema", "design tables for...", "which indexes do I need?"
- A DDL is pasted together with queries, or a migration creates tables.

## Agent flow

1. Locate the DDL and the query files (`.sql`).
2. Run `sh scripts/review-ddl.sh DDL_FILE` for R01 (no primary key), R02 (foreign key without
   index) and R03 (duplicate or prefix index). Output is `file:line: RULE message`; exit 0 means
   no findings, 1 findings, 2 usage error.
3. Walk through `references/modeling-checklist.md` against the queries by hand.
4. Propose corrected DDL without applying it.
5. For each proposed index, cite the query that uses it.
6. Warn that every new index costs writes and storage.
7. Emit a Markdown report.

## Limits

The scripts are line based heuristics using only grep, sed and awk. They never connect to a
database and never run the analysed SQL. Use only on your own code.
