package io.github.trysac.schema_index_design_review;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lexical helpers: comment stripping, top-level splitting and identifier normalisation. */
final class Sql {
  static final int MAX_DEPTH = 64;
  private static final String Q = "\"";
  static final String ID = "(?:" + Q + "[^" + Q + "]*" + Q + "|`[^`]*`|[\\w$]+)";
  static final String QID = ID + "(?:[.]" + ID + ")*";
  private static final Pattern LEAD = Pattern.compile("^\\s*(" + QID + ")");
  private static final Pattern PREFIX_LEN = Pattern.compile("\\(\\s*\\d+\\s*\\)");
  private static final Pattern WS = Pattern.compile("\\s+");

  private Sql() {}

  /** A piece of text and its offset in the parent text. */
  record Part(int offset, String text) {}

  /** A statement: absolute offset of its first character, its line and its text. */
  record Stmt(int offset, int line, String text) {}

  /** Blanks comments with spaces, keeping every newline and the total length. */
  static String clean(String text) {
    int n = text.length();
    StringBuilder sb = new StringBuilder(n);
    int i = 0;
    while (i < n) {
      char c = text.charAt(i);
      char next = i + 1 < n ? text.charAt(i + 1) : ' ';
      if (c == '\'') {
        sb.append(c);
        i++;
        while (i < n) {
          char d = text.charAt(i);
          sb.append(d);
          i++;
          if (d == '\'') {
            if (i < n && text.charAt(i) == '\'') {
              sb.append('\'');
              i++;
            } else {
              break;
            }
          }
        }
      } else if (c == '-' && next == '-') {
        while (i < n && text.charAt(i) != '\n') {
          sb.append(' ');
          i++;
        }
      } else if (c == '/' && next == '*') {
        sb.append("  ");
        i += 2;
        while (i < n && !(text.charAt(i) == '*' && i + 1 < n && text.charAt(i + 1) == '/')) {
          sb.append(text.charAt(i) == '\n' ? '\n' : ' ');
          i++;
        }
        if (i < n) {
          sb.append("  ");
          i += 2;
        }
      } else {
        sb.append(c);
        i++;
      }
    }
    return sb.toString();
  }

  /** Splits at a separator outside parentheses and quotes; nesting is limited to MAX_DEPTH. */
  static List<Part> splitTop(String s, char sep) {
    List<Part> parts = new ArrayList<>();
    int depth = 0;
    int start = 0;
    char quote = 0;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (quote != 0) {
        if (c == quote) {
          quote = 0;
        }
      } else if (c == '\'' || c == '"' || c == '`') {
        quote = c;
      } else if (c == '(') {
        depth++;
        checkDepth(depth);
      } else if (c == ')') {
        if (depth > 0) {
          depth--;
        }
      } else if (c == sep && depth == 0) {
        parts.add(new Part(start, s.substring(start, i)));
        start = i + 1;
      }
    }
    parts.add(new Part(start, s.substring(start)));
    return parts;
  }

  private static void checkDepth(int depth) {
    if (depth > MAX_DEPTH) {
      throw new SchemarevException(
          "depth_exceeded", "parenthesis nesting exceeds " + MAX_DEPTH + " levels");
    }
  }

  /** Returns the index of the parenthesis closing a group opened just before from. */
  static int matchClose(String s, int from) {
    int depth = 1;
    char quote = 0;
    for (int i = from; i < s.length(); i++) {
      char c = s.charAt(i);
      if (quote != 0) {
        if (c == quote) {
          quote = 0;
        }
      } else if (c == '\'' || c == '"' || c == '`') {
        quote = c;
      } else if (c == '(') {
        depth++;
        checkDepth(depth);
      } else if (c == ')') {
        depth--;
        if (depth == 0) {
          return i;
        }
      }
    }
    return s.length();
  }

  /** Maps every offset (0..length) to its 1-based line number. */
  static int[] lineMap(String s) {
    int[] lines = new int[s.length() + 1];
    lines[0] = 1;
    for (int i = 0; i < s.length(); i++) {
      lines[i + 1] = lines[i] + (s.charAt(i) == '\n' ? 1 : 0);
    }
    return lines;
  }

  /** Number of leading whitespace characters. */
  static int lead(String s) {
    int i = 0;
    while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
      i++;
    }
    return i;
  }

  /** Splits cleaned text into non-blank statements. */
  static List<Stmt> statements(String cleaned, int[] lines) {
    List<Stmt> out = new ArrayList<>();
    for (Part p : splitTop(cleaned, ';')) {
      String t = p.text();
      int lead = lead(t);
      if (lead == t.length()) {
        continue;
      }
      int abs = p.offset() + lead;
      out.add(new Stmt(abs, lines[abs], t.substring(lead)));
    }
    return out;
  }

  /** Normalises an identifier: quotes and schema prefix removed, lower case. */
  static String ident(String raw) {
    String s = raw.strip().replace("\"", "").replace("`", "");
    int dot = s.lastIndexOf('.');
    if (dot >= 0) {
      s = s.substring(dot + 1);
    }
    return s.strip().toLowerCase(Locale.ROOT);
  }

  /** Leading identifiers of a comma separated column list. */
  static List<String> columnList(String inner) {
    List<String> cols = new ArrayList<>();
    for (Part p : splitTop(inner, ',')) {
      Matcher m = LEAD.matcher(p.text());
      if (m.find()) {
        cols.add(ident(m.group(1)));
      }
    }
    return cols;
  }

  /** Columns of an index; an expression becomes a distinct parenthesised name. */
  static List<String> indexColumns(String inner) {
    List<String> cols = new ArrayList<>();
    for (Part p : splitTop(inner, ',')) {
      String t = p.text().strip();
      if (t.isEmpty()) {
        continue;
      }
      Matcher m = LEAD.matcher(t);
      if (!m.find()) {
        cols.add(exprName(t));
        continue;
      }
      String rest = t.substring(m.end()).stripLeading();
      if (rest.startsWith("(") && !PREFIX_LEN.matcher(rest).lookingAt()) {
        cols.add(exprName(t));
      } else {
        cols.add(ident(m.group(1)));
      }
    }
    return cols;
  }

  /** Like indexColumns but keeps sort direction, prefix length and collation in each key. */
  static List<String> indexKeys(String inner) {
    List<String> keys = new ArrayList<>();
    for (Part p : splitTop(inner, ',')) {
      String t = p.text().strip();
      if (t.isEmpty()) {
        continue;
      }
      Matcher m = LEAD.matcher(t);
      if (!m.find()) {
        keys.add(exprName(t));
        continue;
      }
      String rest = t.substring(m.end()).stripLeading();
      if (rest.startsWith("(") && !PREFIX_LEN.matcher(rest).lookingAt()) {
        keys.add(exprName(t));
      } else {
        String tail = WS.matcher(rest.toLowerCase(Locale.ROOT)).replaceAll(" ");
        tail = WS.matcher(tail.replaceAll("\\basc\\b", "")).replaceAll(" ").strip();
        keys.add(tail.isEmpty() ? ident(m.group(1)) : ident(m.group(1)) + " " + tail);
      }
    }
    return keys;
  }

  /** Collapses whitespace and lower-cases a text fragment. */
  static String normalize(String t) {
    return WS.matcher(t.toLowerCase(Locale.ROOT)).replaceAll(" ").strip();
  }

  private static String exprName(String t) {
    return "(" + WS.matcher(t.toLowerCase(Locale.ROOT)).replaceAll(" ") + ")";
  }
}
