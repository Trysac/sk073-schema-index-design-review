package io.github.trysac.schema_index_design_review;

import java.util.List;

/** The catalogue of rules. */
final class Rules {
  private Rules() {}

  /** One rule description. */
  record Rule(String id, String severity, String title) {}

  static final List<Rule> ALL =
      List.of(
          new Rule("SK073-R01", "error", "Table without a primary key"),
          new Rule("SK073-R02", "warning", "Foreign key without a supporting index"),
          new Rule("SK073-R03", "warning", "Duplicate index or prefix of another index"),
          new Rule("SK073-R04", "warning", "Query with WHERE or JOIN and no usable index"),
          new Rule("SK073-R05", "warning", "Composite index column order contrary to the queries"),
          new Rule("SK073-R06", "warning", "Money in FLOAT or dates stored as text"),
          new Rule("SK073-R07", "info", "Nullable column that the queries treat as required"));
}
