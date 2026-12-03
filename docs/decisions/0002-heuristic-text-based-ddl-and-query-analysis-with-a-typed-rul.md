# Heuristic text-based DDL and query analysis with a typed rule catalogue

Status: accepted (generated, pending human review)

## Context

The CLI must review a DDL file against a queries file offline, without a database, without executing SQL and without third-party dependencies, and its output must be deterministic.

## Decision

Parse the SQL text with a small comment stripper, a quote- and parenthesis-aware splitter and anchored regular expressions into a Schema model (tables, columns, keys, indexes). Query analysis tokenizes SELECT statements, resolves aliases and attributes predicate columns to tables. Seven rules produce Finding records that are sorted by rule, source, line, table and message. Input size (2000000 characters) and parenthesis depth (64) are limited and raise the typed SchemarevException with a stable code.

## Consequences

The analysis is offline, dependency-free and byte-identical across runs. It is heuristic: dialect-specific syntax, nested subqueries and ambiguous bare column names can be missed, and each rule documents that caveat. A real SQL parser could replace the Sql and Schema classes later without changing the rules or the output.
