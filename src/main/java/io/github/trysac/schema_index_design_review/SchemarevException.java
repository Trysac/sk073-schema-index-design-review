package io.github.trysac.schema_index_design_review;

/** Base error of this library; the code is a stable machine-readable identifier. */
public final class SchemarevException extends IllegalArgumentException {
  private static final long serialVersionUID = 1L;

  private final String code;

  /**
   * Creates the error.
   *
   * @param code stable machine-readable code
   * @param message human-readable message, never containing secrets
   */
  public SchemarevException(String code, String message) {
    super(message);
    this.code = code;
  }

  /**
   * Returns the stable code.
   *
   * @return the code
   */
  public String code() {
    return code;
  }
}
