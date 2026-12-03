package io.github.trysac.schema_index_design_review;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.AlphaChars;
import net.jqwik.api.constraints.StringLength;

/** Property tests of the analyzer. */
class SchemarevPropertiesTest {

  @Property
  void scanNeverFailsWithAnUntypedError(@ForAll @StringLength(max = 120) String text) {
    try {
      Analyzer.scan(text, text);
    } catch (SchemarevException e) {
      assertEquals("depth_exceeded", e.code());
    }
  }

  @Property
  void scanIsDeterministic(@ForAll @StringLength(max = 120) String text) {
    try {
      assertEquals(Analyzer.scan(text, text), Analyzer.scan(text, text));
    } catch (SchemarevException e) {
      assertEquals("depth_exceeded", e.code());
    }
  }

  @Property
  void everyTableWithoutKeyIsReported(
      @ForAll @AlphaChars @StringLength(min = 1, max = 8) String name) {
    long count =
        Analyzer.scan("CREATE TABLE " + name + " (a INT);", "").stream()
            .filter(f -> f.rule().equals("SK073-R01"))
            .count();
    assertEquals(1L, count);
  }
}
