package io.github.trysac.schema_index_design_review;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The schemarev command line: {@code scan} reviews a DDL file against queries, {@code rules} lists
 * rules.
 */
public final class Cli {
  private static final String USAGE =
      """
          usage: schemarev scan --ddl FILE --queries FILE [--format json|md]
                 schemarev rules [--format json|md]
          """;
  private static final long MAX_BYTES = 2_000_000L;

  private Cli() {}

  /**
   * Entry point; exits with 0 (no findings), 1 (findings) or 2 (usage error).
   *
   * @param args the command line arguments
   */
  public static void main(String[] args) {
    System.exit(run(Arrays.asList(args), System.out, System.err));
  }

  /**
   * Runs the command line without touching the process.
   *
   * @param args the arguments, starting with the command
   * @param out where reports go
   * @param err where usage errors go
   * @return the exit code: 0 no findings, 1 findings, 2 usage error
   */
  public static int run(List<String> args, PrintStream out, PrintStream err) {
    if (args.isEmpty()) {
      return usage(err, "missing command");
    }
    String cmd = args.get(0);
    if (cmd.equals("--help") || cmd.equals("-h")) {
      out.print(USAGE);
      out.flush();
      return 0;
    }
    boolean scan = cmd.equals("scan");
    if (!scan && !cmd.equals("rules")) {
      return usage(err, "unknown command");
    }
    try {
      Set<String> allowed = scan ? Set.of("--ddl", "--queries", "--format") : Set.of("--format");
      Map<String, String> opts = parseFlags(args.subList(1, args.size()), allowed);
      String format = opts.getOrDefault("--format", "json");
      if (!format.equals("json") && !format.equals("md")) {
        return usage(err, "--format must be json or md");
      }
      boolean json = format.equals("json");
      if (!scan) {
        out.print(json ? Report.rulesJson() : Report.rulesMarkdown());
        out.flush();
        return 0;
      }
      if (!opts.containsKey("--ddl") || !opts.containsKey("--queries")) {
        return usage(err, "scan needs --ddl and --queries");
      }
      List<Finding> findings = Analyzer.scan(read(opts.get("--ddl")), read(opts.get("--queries")));
      out.print(json ? Report.json(findings) : Report.markdown(findings));
      out.flush();
      return findings.isEmpty() ? 0 : 1;
    } catch (IOException | InvalidPathException e) {
      return usage(err, "cannot read an input file");
    } catch (SchemarevException e) {
      return usage(err, e.getMessage());
    }
  }

  private static Map<String, String> parseFlags(List<String> args, Set<String> allowed) {
    Map<String, String> opts = new HashMap<>();
    for (int i = 0; i < args.size(); i += 2) {
      String flag = args.get(i);
      if (!allowed.contains(flag)) {
        throw new SchemarevException("usage", "unknown argument");
      }
      if (i + 1 >= args.size()) {
        throw new SchemarevException("usage", "missing value for " + flag);
      }
      if (opts.containsKey(flag)) {
        throw new SchemarevException("usage", "duplicate " + flag);
      }
      opts.put(flag, args.get(i + 1));
    }
    return opts;
  }

  private static String read(String file) throws IOException {
    Path p = Path.of(file);
    if (Files.size(p) > MAX_BYTES) {
      throw new SchemarevException(
          "input_too_large", "file exceeds the " + MAX_BYTES + " byte limit");
    }
    return Files.readString(p, StandardCharsets.UTF_8);
  }

  private static int usage(PrintStream err, String message) {
    err.print("error: " + message + "\n" + USAGE);
    err.flush();
    return 2;
  }
}
