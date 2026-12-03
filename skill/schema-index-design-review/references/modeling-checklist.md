# Modeling checklist

- Every table has a primary key; prefer a stable surrogate or a truly unique natural key.
- Every foreign key column has an index that starts with it.
- No index repeats another or is the leading part of a wider one (unless it enforces uniqueness).
- Each query with WHERE or JOIN has an index whose first column is one it filters or joins on.
- In a composite index, put the columns your queries always filter first.
- Money is DECIMAL or integer minor units, never FLOAT; dates are DATE or TIMESTAMP, never text.
- Columns that every query requires are declared NOT NULL.
- New indexes slow writes: justify each one with a concrete query.
