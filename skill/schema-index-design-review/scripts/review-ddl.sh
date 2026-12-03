#!/bin/sh
# Lite review of a DDL file (R01-R03). Usage: review-ddl.sh FILE.sql
# Prints file:line: RULE message. Exit 0 no findings, 1 findings, 2 usage error.
if [ "$#" -ne 1 ]; then
  echo "usage: review-ddl.sh FILE.sql" >&2
  exit 2
fi
if [ ! -r "$1" ]; then
  echo "error: cannot read the file" >&2
  exit 2
fi
dir=$(dirname "$0")
awk -v file="$1" -f "$dir/review-ddl.awk" "$1"
