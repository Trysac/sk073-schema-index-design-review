package io.github.trysac.schema_index_design_review;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Renders findings and the rule catalogue as JSON or Markdown. */
final class Report {
  private Report() {}

  /** Escapes and quotes a JSON string. */
  static String quote(String s) {
    StringBuilder sb = new StringBuilder(s.length() + 2);
    sb.append('"');
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '"') {
        sb.append('\\').append('"');
      } else if (c == '\\') {
        sb.append('\\').append('\\');
      } else if (c == '\n') {
        sb.append('\\').append('n');
      } else if (c == '\r') {
        sb.append('\\').append('r');
      } else if (c == '\t') {
        sb.append('\\').append('t');
      } else if (c < 0x20) {
        String hex = Integer.toHexString(c);
        sb.append('\\').append('u').append("0".repeat(4 - hex.length())).append(hex);
      } else {
        sb.append(c);
      }
    }
    return sb.append('"').toString();
  }

  static String json(List<Finding> findings) {
    StringBuilder sb = new StringBuilder("{\n  \"count\": ");
    sb.append(findings.size()).append(",\n  \"findings\": [");
    for (int i = 0; i < findings.size(); i++) {
      Finding f = findings.get(i);
      sb.append(i == 0 ? "\n" : ",\n");
      sb.append("    {\"rule\": ").append(quote(f.rule()));
      sb.append(", \"severity\": ").append(quote(f.severity()));
      sb.append(", \"source\": ").append(quote(f.source()));
      sb.append(", \"table\": ").append(quote(f.table()));
      sb.append(", \"line\": ").append(f.line());
      sb.append(", \"message\": ").append(quote(f.message()));
      sb.append(", \"suggestion\": ").append(quote(f.suggestion())).append('}');
    }
    sb.append(findings.isEmpty() ? "]" : "\n  ]").append("\n}\n");
    return sb.toString();
  }

  private static String cell(String s) {
    return s.replace("|", "\\|").replace("\n", " ");
  }

  static String markdown(List<Finding> findings) {
    StringBuilder sb = new StringBuilder("# Schema and index review\n\n");
    if (findings.isEmpty()) {
      return sb.append("No findings.\n").toString();
    }
    sb.append(findings.size()).append(" finding(s).\n\n");
    sb.append("| Rule | Severity | Source | Table | Line | Message |\n");
    sb.append("| --- | --- | --- | --- | --- | --- |\n");
    Set<String> ddl = new LinkedHashSet<>();
    for (Finding f : findings) {
      sb.append("| ").append(f.rule());
      sb.append(" | ").append(f.severity());
      sb.append(" | ").append(f.source());
      sb.append(" | ").append(cell(f.table()));
      sb.append(" | ").append(f.line());
      sb.append(" | ").append(cell(f.message())).append(" |\n");
      String s = f.suggestion();
      if (s.startsWith("CREATE ") || s.startsWith("DROP ") || s.startsWith("ALTER ")) {
        ddl.add(s);
      }
    }
    if (!ddl.isEmpty()) {
      sb.append("\n## Suggested DDL\n\nReview before applying; nothing was executed.\n\n");
      sb.append("```sql\n");
      for (String s : ddl) {
        sb.append(s).append('\n');
      }
      sb.append("```\n");
    }
    sb.append("\n## Notes\n\nEvery new index speeds up reads but adds write cost ");
    sb.append("(INSERT, UPDATE, DELETE) and storage: keep only indexes a listed query needs.\n");
    return sb.toString();
  }

  static String rulesJson() {
    StringBuilder sb = new StringBuilder("{\n  \"rules\": [");
    List<Rules.Rule> all = Rules.ALL;
    for (int i = 0; i < all.size(); i++) {
      Rules.Rule r = all.get(i);
      sb.append(i == 0 ? "\n" : ",\n");
      sb.append("    {\"id\": ").append(quote(r.id()));
      sb.append(", \"severity\": ").append(quote(r.severity()));
      sb.append(", \"title\": ").append(quote(r.title())).append('}');
    }
    return sb.append("\n  ]\n}\n").toString();
  }

  static String rulesMarkdown() {
    StringBuilder sb =
        new StringBuilder("# Rules\n\n| Rule | Severity | Title |\n| --- | --- | --- |\n");
    for (Rules.Rule r : Rules.ALL) {
      sb.append("| ").append(r.id()).append(" | ").append(r.severity());
      sb.append(" | ").append(r.title()).append(" |\n");
    }
    return sb.toString();
  }
}
