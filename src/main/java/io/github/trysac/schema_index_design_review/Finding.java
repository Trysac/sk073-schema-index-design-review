package io.github.trysac.schema_index_design_review;

/** One review finding. */
record Finding(
    String rule,
    String severity,
    String source,
    String table,
    int line,
    String message,
    String suggestion) {}
