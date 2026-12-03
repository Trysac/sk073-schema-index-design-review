# Rules

All rules are heuristics over text: they do not execute SQL and do not know your data.

## SK073-R01

**What:** a table has no primary key (error). **Why:** rows cannot be addressed, replicated or
referenced safely. **Fix:** add a `PRIMARY KEY`. **Caveat:** tables whose key is added by an
unsupported statement form are reported.

## SK073-R02

**What:** a foreign key has no index whose leading columns are the key columns. **Why:** joins and
parent deletes scan the child table. **Fix:** `CREATE INDEX` on the foreign key columns.
**Caveat:** any column order of the leading columns counts as support.

## SK073-R03

**What:** a non-unique index duplicates another index or is a prefix of one. **Why:** it costs
writes and storage for no read benefit. **Fix:** drop it. **Caveat:** partial and expression
indexes are compared by column text only.

## SK073-R04

**What:** a SELECT filters or joins on columns of a table and no index starts with any of them.
**Why:** the database scans the table. **Fix:** add the suggested index and cite the query.
**Caveat:** columns in subqueries are attributed by alias; bare names that match several tables
are ignored; small tables may not need an index. New indexes cost writes.

## SK073-R05

**What:** a composite index contains the queried columns only after its first column. **Why:** the
index cannot serve the lookup. **Fix:** reorder the columns or add an index led by the queried
column. **Caveat:** skip scans in some engines can still use such an index.

## SK073-R06

**What:** a money-named column is FLOAT, REAL or DOUBLE, or a date-named column is text.
**Why:** binary floating point rounds; text dates sort and filter wrongly. **Fix:** DECIMAL or
minor units; DATE or TIMESTAMP. **Caveat:** names are matched by words such as price or `_at`.

## SK073-R07

**What:** a nullable column is used with `IS NOT NULL` by a query (info). **Why:** the query
treats the value as required. **Fix:** declare `NOT NULL` once the data allows it.
**Caveat:** only `IS NOT NULL` is taken as evidence.
