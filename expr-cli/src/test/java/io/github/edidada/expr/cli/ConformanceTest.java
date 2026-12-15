package io.github.edidada.expr.cli;

import io.github.edidada.expr.antlr.AntlrExpressionParser;
import io.github.edidada.expr.core.Evaluator;
import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.ExpressionParser;
import io.github.edidada.expr.core.Parsed;
import io.github.edidada.expr.core.Values;
import io.github.edidada.expr.core.ast.Node;
import io.github.edidada.expr.recursive.RecursiveDescentExpressionParser;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Differential test: the generated parser must agree with the hand-written one on the
 * AST it builds and on what evaluating that AST produces.
 *
 * <p>This is the safety net that made deleting the hand-written parser acceptable: the
 * grammar can be refactored freely as long as this corpus stays green.</p>
 */
class ConformanceTest {

    private static final String DOC = """
            {"a":{"b":1},"items":[{"sku":"A","price":10},{"sku":"B","price":20}],
             "nums":[1,2,3],"name":"ACME","tags":["vip","eu"],"level":4}
            """;

    private final ExpressionParser antlr = new AntlrExpressionParser();
    private final ExpressionParser recursive = new RecursiveDescentExpressionParser();

    static Stream<String> corpus() {
        return Stream.of(
                // literals
                "1", "1.5", "1e3", "100.50", "true", "false", "null", "\"text\"", "'single'",
                "[]", "[1, 2, 3]", "{}", "{a: 1, b: [2, 3]}", "{\"k\": $.a}",
                // arithmetic and precedence
                "1 + 2 * 3", "(1 + 2) * 3", "1 - 2 - 3", "2 * 3 % 4", "10 / 4", "-1 + 2",
                "1 / 3", "2 * (3 + 4) - 1", "0.1 + 0.2",
                // unary and logic
                "!true", "!false && true", "!!true", "true && false || true", "true || false && false",
                // comparison and equality
                "1 < 2", "1 <= 1", "2 > 3", "2 >= 2", "1 == 1.0", "1 != 2", "null == null",
                // coalesce, null check
                "a ?? b ?? 3", "null ?? 3", "$.a is null", "$.a is not null", "$.missing is null",
                // regex and membership
                "\"abc\" =~ \"^a\"", "\"abc\" !~ \"^z\"", "2 in [1,2,3]", "\"b\" in \"abc\"",
                "\"k\" in {k: 1}",
                // navigation
                "$", "$.a", "$.a.b", "$.items[0]", "$.items[0].sku", "$.missing.deep",
                "$.items[1].price * 2 + 1",
                // conditional and let
                "true ? 1 : 2", "false ? 1 : 2", "1 > 2 ? \"y\" : \"n\"",
                "let x = 1; x + 1", "let x = 1; let y = 2; x + y", "let x = $.a; x",
                // let is a statement form: fine at statement positions, rejected as an operand
                "$[let i = 0; i]", "len(let xs = [1,2]; xs)", "{a: let v = 1; v}",
                "[ let v = 1; v ]", "1 + let x = 1; x", "!let x = true; x",
                // functions
                "len($.items)", "sum($.nums)", "upper($.name)", "keys($)", "contains($.tags, \"x\")",
                "{n: $.name, c: len($.items)}", "join($.tags, \"/\")", "type($.a)",
                // comments
                "1 + 2 // trailing", "/* lead */ 1 + 2", "# lead\n1 + 2",
                // broken input: both front-ends must reject it
                "1 +", "1 @ 2", "(1 + 2", "[1,", "{a: }", "let x = 1 1", "$.", "a is", "1 ? 2",
                "\"unterminated", "/* unterminated", "", "   "
        );
    }

    private static final class Outcome {

        private final Node ast;
        private final Object value;
        private final String errorTag;

        private Outcome(Node ast, Object value, String errorTag) {
            this.ast = ast;
            this.value = value;
            this.errorTag = errorTag;
        }
    }

    private Outcome run(ExpressionParser parser, String source) {
        Parsed parsed;
        try {
            parsed = parser.parse(source);
        } catch (ExprException e) {
            assertEquals(ExprException.Phase.PARSE, e.phase());
            return new Outcome(null, null, "PARSE");
        }
        Object document = Evaluator.evaluate(antlr.parse(DOC), null);
        try {
            return new Outcome(parsed.root(), Evaluator.evaluate(parsed, document), null);
        } catch (ExprException e) {
            assertEquals(ExprException.Phase.EVAL, e.phase());
            return new Outcome(parsed.root(), null, e.errorCode());
        }
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("corpus")
    void frontEndsBuildTheSameTree(String source) {
        Outcome generated = run(antlr, source);
        Outcome handwritten = run(recursive, source);

        assertEquals(generated.errorTag, handwritten.errorTag,
                () -> "accept/reject mismatch for: " + source);
        if (generated.errorTag == null) {
            assertNotNull(generated.ast);
            assertEquals(generated.ast, handwritten.ast, () -> "AST mismatch for: " + source);
        }
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("corpus")
    void frontEndsComputeTheSameValue(String source) {
        Outcome generated = run(antlr, source);
        Outcome handwritten = run(recursive, source);

        assertEquals(generated.errorTag, handwritten.errorTag,
                () -> "error mismatch for: " + source);
        if (generated.errorTag == null) {
            assertTrue(Values.deepEquals(generated.value, handwritten.value),
                    () -> "value mismatch for: " + source
                            + " -> antlr=" + Values.toJson(generated.value)
                            + ", recursive=" + Values.toJson(handwritten.value));
        }
    }

    /**
     * Diagnostics must not depend on which front-end is selected. Both parsers now record
     * the span of the whole sub-expression, so the caret under {@code --ast} or in an
     * error message is the same width either way.
     */
    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("corpus")
    void frontEndsReportTheSameSpans(String source) {
        Parsed generated;
        Parsed handwritten;
        try {
            generated = antlr.parse(source);
            handwritten = recursive.parse(source);
        } catch (ExprException e) {
            return; // covered by the accept/reject test above
        }
        assertSameSpans(generated.root(), handwritten.root(), generated, handwritten, source);
    }

    private static void assertSameSpans(Node generated, Node handwritten, Parsed generatedParsed,
                                        Parsed handwrittenParsed, String source) {
        assertEquals(generatedParsed.spanOf(generated), handwrittenParsed.spanOf(handwritten),
                () -> "span mismatch on " + generated.getClass().getSimpleName() + " for: " + source);
        List<Node> generatedChildren = Node.children(generated);
        List<Node> handwrittenChildren = Node.children(handwritten);
        assertEquals(generatedChildren.size(), handwrittenChildren.size());
        for (int i = 0; i < generatedChildren.size(); i++) {
            assertSameSpans(generatedChildren.get(i), handwrittenChildren.get(i),
                    generatedParsed, handwrittenParsed, source);
        }
    }
}
