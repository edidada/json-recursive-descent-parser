package io.github.edidada.expr.cli;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CliTest {

    private final ByteArrayOutputStream stdout = new ByteArrayOutputStream();
    private final ByteArrayOutputStream stderr = new ByteArrayOutputStream();

    private int run(String... args) {
        return Main.run(args,
                new PrintStream(stdout, true, StandardCharsets.UTF_8),
                new PrintStream(stderr, true, StandardCharsets.UTF_8));
    }

    private String out() {
        return stdout.toString(StandardCharsets.UTF_8).strip();
    }

    private void reset() {
        stdout.reset();
        stderr.reset();
    }

    private String err() {
        return stderr.toString(StandardCharsets.UTF_8).strip();
    }

    @Test
    void evaluatesAnExpression() {
        assertEquals(0, run("-e", "1 + 1"));
        assertEquals("2", out());
    }

    @Test
    void bindsTheDocumentToRoot() {
        assertEquals(0, run("-e", "$.a * 2", "-d", "{\"a\":21}"));
        assertEquals("42", out());
    }

    @Test
    void supportsBothFrontEnds() {
        assertEquals(0, run("-p", "recursive", "-e", "[1, 2, 3]"));
        assertEquals("[1,2,3]", out());

        reset();
        assertEquals(0, run("--parser", "antlr", "-e", "[1, 2, 3]"));
        assertEquals("[1,2,3]", out());
    }

    @Test
    void printsTheAstOnDemand() {
        assertEquals(0, run("-e", "1 + 2 * 3", "--ast"));
        assertTrue(out().startsWith("Binary(ADD)"), out());
        assertTrue(out().contains("Binary(MUL)"), out());
    }

    @Test
    void prettyPrintsOnDemand() {
        assertEquals(0, run("-e", "{a: 1}", "--pretty"));
        assertTrue(out().contains("\"a\": 1"), out());
    }

    @Test
    void reportsSyntaxErrorsWithExitCodeTwo() {
        assertEquals(2, run("-e", "1 +"));
        assertTrue(err().contains("E_SYNTAX"), err());
        assertTrue(err().contains("^"), err());
    }

    @Test
    void reportsEvaluationErrorsWithExitCodeTwo() {
        assertEquals(2, run("-e", "1 / 0"));
        assertTrue(err().contains("E_DIVIDE_BY_ZERO"), err());
    }

    @Test
    void unknownParserIsAUsageError() {
        assertEquals(1, run("-p", "yacc", "-e", "1"));
        assertTrue(err().contains("unknown parser"), err());
    }

    @Test
    void unknownOptionIsAUsageError() {
        assertEquals(1, run("--nope"));
        assertTrue(err().contains("unknown option"), err());
    }

    @Test
    void helpExitsZero() {
        assertEquals(0, run("--help"));
        assertTrue(out().contains("Usage:"), out());
    }

    @Test
    void missingValueIsAUsageError() {
        assertEquals(1, run("-e"));
        assertTrue(err().contains("missing value"), err());
    }

    @Test
    void readsTheExpressionFromAFile(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        java.nio.file.Path file = dir.resolve("query.jex");
        java.nio.file.Files.writeString(file, "let n = $.a; n + 1");
        assertEquals(0, run("-f", file.toString(), "-d", "{\"a\":1}"));
        assertEquals("2", out());
    }
}
