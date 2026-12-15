package io.github.edidada.expr.cli;

import io.github.edidada.expr.antlr.AntlrExpressionParser;
import io.github.edidada.expr.core.Evaluator;
import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.ExpressionParser;
import io.github.edidada.expr.core.Limits;
import io.github.edidada.expr.core.Parsed;
import io.github.edidada.expr.core.Program;
import io.github.edidada.expr.core.Values;
import io.github.edidada.expr.recursive.RecursiveDescentExpressionParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The boundary between "a library you call from your own code" and "a service that
 * parses what strangers send you".
 *
 * <p>Every test here corresponds to one line of the review table: concurrency, source
 * and tree budgets, regex backtracking, numeric magnitude, and stack depth.</p>
 */
class SafetyTest {

    private static final String DOC = "{\"items\":[{\"sku\":\"A\",\"price\":10}],\"level\":4}";

    private static Stream<ExpressionParser> frontEnds() {
        return Stream.of(new AntlrExpressionParser(), new RecursiveDescentExpressionParser());
    }

    // ---------------------------------------------------------- concurrency ---

    @Test
    void oneInstanceParsesConcurrently() throws Exception {
        int threads = 8;
        int iterations = 400;
        ExpressionParser shared = new RecursiveDescentExpressionParser();
        String source = "let x = $.items[0].price * 2; {sku: $.items[0].sku, total: x, ok: x > 10}";
        Object expectedValue = Evaluator.evaluate(
                new RecursiveDescentExpressionParser().parse(source),
                Evaluator.evaluate(new AntlrExpressionParser().parse(DOC), null));
        Parsed expected = new RecursiveDescentExpressionParser().parse(source);

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<String>> jobs = new ArrayList<>();
            for (int i = 0; i < threads * iterations; i++) {
                jobs.add(() -> {
                    Parsed parsed = shared.parse(source);
                    if (!parsed.root().equals(expected.root())) {
                        return "AST mismatch";
                    }
                    if (!parsed.spanOf(parsed.root()).equals(expected.spanOf(expected.root()))) {
                        return "span mismatch: " + parsed.spanOf(parsed.root())
                                + " vs " + expected.spanOf(expected.root());
                    }
                    Object value = Evaluator.evaluate(parsed,
                            Evaluator.evaluate(new AntlrExpressionParser().parse(DOC), null));
                    return Values.deepEquals(value, expectedValue) ? "ok" : "value mismatch " + Values.toJson(value);
                });
            }
            for (Future<String> future : pool.invokeAll(jobs)) {
                assertEquals("ok", future.get());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aCompiledProgramIsSharedAcrossThreads() throws Exception {
        Program program = Program.compile(new AntlrExpressionParser(), "$.level * 2");
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Object>> jobs = new ArrayList<>();
            for (int i = 0; i < 200; i++) {
                int level = i;
                jobs.add(() -> program.evaluate(Evaluator.evaluate(
                        new AntlrExpressionParser().parse("{\"level\":" + level + "}"), null)));
            }
            List<Future<Object>> results = pool.invokeAll(jobs);
            for (int i = 0; i < results.size(); i++) {
                assertEquals(String.valueOf(i * 2), Values.toJson(results.get(i).get()));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // -------------------------------------------------------------- budgets ---

    @ParameterizedTest(name = "{0}")
    @MethodSource("frontEnds")
    void oversizedSourceIsRejected(ExpressionParser parser) {
        Limits limits = Limits.EXPRESSION.withMaxSourceLength(64);
        ExprException error = assertThrows(ExprException.class,
                () -> parser.parse("1" + " + 1".repeat(200), limits));
        assertEquals("E_LIMIT", error.errorCode());
        assertTrue(error.getMessage().contains("characters"), error.getMessage());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("frontEnds")
    void deepNestingIsRejectedBeforeItBecomesAStackOverflow(ExpressionParser parser) {
        String deep = "(".repeat(50_000) + "1" + ")".repeat(50_000);
        ExprException error = assertThrows(ExprException.class, () -> parser.parse(deep));
        assertEquals("E_LIMIT", error.errorCode());
        assertEquals(ExprException.Phase.PARSE, error.phase());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("frontEnds")
    void deepNestingInsideAStringLiteralIsNotCounted(ExpressionParser parser) {
        String source = "\"" + "(".repeat(500) + "\"";
        Parsed parsed = parser.parse(source);
        assertEquals(new io.github.edidada.expr.core.ast.Node.Literal("(".repeat(500)), parsed.root());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("frontEnds")
    void nodeBudgetIsEnforced(ExpressionParser parser) {
        Limits tight = Limits.EXPRESSION.withMaxNodes(8);
        ExprException error = assertThrows(ExprException.class,
                () -> parser.parse("[1, 2, 3, 4, 5, 6, 7, 8, 9, 10]", tight));
        assertEquals("E_LIMIT", error.errorCode());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("frontEnds")
    void flatButDeepOperatorChainsAreRejected(ExpressionParser parser) {
        String chain = "1" + " + 1".repeat(400);
        // 401 nodes deep: no brackets at all, so only the AST depth guard can see it.
        ExprException error = assertThrows(ExprException.class,
                () -> parser.parse(chain, Limits.EXPRESSION.withMaxAstDepth(64)));
        assertEquals("E_LIMIT", error.errorCode());
        // ...and the same shape is fine inside the default budget: 401 literals + 400 operators.
        assertEquals(801, countNodes(parser.parse(chain).root()));
    }

    @Test
    void evaluationStepBudgetIsEnforced() {
        Program program = Program.compile(new AntlrExpressionParser(), "1 + 1",
                Limits.EXPRESSION.withMaxEvalSteps(2));
        ExprException error = assertThrows(ExprException.class, () -> program.evaluate(null));
        assertEquals("E_LIMIT", error.errorCode());
        assertEquals(ExprException.Phase.EVAL, error.phase());
    }

    // ---------------------------------------------------------------- regex ---

    @Test
    void catastrophicBacktrackingFailsFast() {
        // JDK 17 already optimizes some textbook blow-ups such as (a+)+$; this one still
        // backtracks exponentially, which is what the read budget is there for.
        String subject = "a".repeat(50);
        String expression = "\"" + subject + "\" =~ \"(.*a){20}a\"";
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            ExprException error = assertThrows(ExprException.class,
                    () -> Program.compile(new AntlrExpressionParser(), expression).evaluate(null));
            assertEquals("E_REGEX_BUDGET", error.errorCode());
        });
    }

    @Test
    void legacyLinearPatternsStillMatch() {
        assertEquals("true", Values.toJson(Program.compile(new AntlrExpressionParser(),
                "\"ACME-42\" =~ \"^[A-Z]+-[0-9]+$\"").evaluate(null)));
    }

    @Test
    void oversizedPatternIsRejected() {
        Limits limits = Limits.EXPRESSION;
        ExprException error = assertThrows(ExprException.class, () -> Program.compile(
                new AntlrExpressionParser(),
                "\"x\" =~ \"" + "a".repeat(limits.maxPatternLength() + 1) + "\"").evaluate(null));
        assertEquals("E_LIMIT", error.errorCode());
    }

    // --------------------------------------------------------------- numbers ---

    @ParameterizedTest(name = "{0}")
    @MethodSource("frontEnds")
    void hugeExponentIsRejectedAtTheLiteral(ExpressionParser parser) {
        ExprException error = assertThrows(ExprException.class, () -> parser.parse("1e999999999"));
        assertEquals("E_NUMBER_RANGE", error.errorCode());
    }

    @Test
    void magnitudeIsGuardedOnResultsToo() {
        ExprException error = assertThrows(ExprException.class, () -> Program.compile(
                new AntlrExpressionParser(), "1e-300 * 1e-300").evaluate(null));
        assertEquals("E_NUMBER_RANGE", error.errorCode());
    }

    @Test
    void normalArithmeticStaysExact() {
        assertEquals("0.3", Values.toJson(Program.compile(new AntlrExpressionParser(),
                "0.1 + 0.2").evaluate(null)));
        assertEquals("0.3333333333333333333333333333333333", Values.toJson(
                Program.compile(new AntlrExpressionParser(), "1 / 3").evaluate(null)));
        assertEquals("1.5", Values.toJson(Program.compile(new AntlrExpressionParser(),
                "avg([1, 2])").evaluate(null)));
    }

    // ------------------------------------------------------------------ cli ---

    @Test
    void theCliRejectsOversizedInput() {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        java.io.ByteArrayOutputStream err = new java.io.ByteArrayOutputStream();
        int code = Main.run(new String[]{"-e", "(".repeat(50_000) + "1" + ")".repeat(50_000)},
                new java.io.PrintStream(out, true, java.nio.charset.StandardCharsets.UTF_8),
                new java.io.PrintStream(err, true, java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(2, code);
        assertTrue(err.toString(java.nio.charset.StandardCharsets.UTF_8).contains("E_LIMIT"),
                err.toString(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static int countNodes(io.github.edidada.expr.core.ast.Node node) {
        if (node instanceof io.github.edidada.expr.core.ast.Node.Unary unary) {
            return 1 + countNodes(unary.operand());
        }
        if (node instanceof io.github.edidada.expr.core.ast.Node.Binary binary) {
            return 1 + countNodes(binary.left()) + countNodes(binary.right());
        }
        return 1;
    }
}
