package io.github.edidada.expr.cli;

import io.github.edidada.expr.antlr.AntlrExpressionParser;
import io.github.edidada.expr.core.Evaluator;
import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.ExpressionParser;
import io.github.edidada.expr.core.Parsed;
import io.github.edidada.expr.core.Values;
import io.github.edidada.expr.core.ast.Node;
import io.github.edidada.expr.recursive.RecursiveDescentExpressionParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Differential testing without a hand-written corpus.
 *
 * <p>A fixed corpus only proves that the two front-ends agree on the inputs someone
 * thought of. This test generates expressions from the grammar's own vocabulary
 * (deterministic seed, so a failure is reproducible) and mutates known-good sources
 * character by character. Anything that one front-end accepts and the other rejects, or
 * accepts with a different tree, is a real grammar divergence.</p>
 */
class FuzzDifferentialTest {

    private static final String DOC = """
            {"a":{"b":1},"items":[{"sku":"A","price":10},{"sku":"B","price":20}],
             "nums":[1,2,3],"name":"ACME","tags":["vip","eu"],"level":4}
            """;

    private static final Object DOCUMENT = Evaluator.evaluate(
            new AntlrExpressionParser().parse(DOC), null);

    private final ExpressionParser antlr = new AntlrExpressionParser();
    private final ExpressionParser recursive = new RecursiveDescentExpressionParser();

    @Test
    void generatedExpressionsAgree() {
        Generator generator = new Generator(new Random(20261215L));
        for (int i = 0; i < 2000; i++) {
            String source = generator.next();
            compareFully(source);
        }
    }

    @Test
    void mutatedSourcesAgreeOnAcceptance() {
        String[] seeds = {
                "1 + 2 * 3", "$.items[0].price", "let x = 1; x + 1", "a ? 1 : 2",
                "{a: [1, 2], b: null}", "len($.tags) > 1 && $.level == 4", "\"abc\" =~ \"^a\"",
                "$.missing ?? 0", "-1 % 2", "sum($.nums) / 2"
        };
        String alphabet = "(){}[],.;:$+*/%=!<>~&|?\"'#\n abv019";
        Random random = new Random(42L);
        for (int i = 0; i < 1500; i++) {
            String mutated = mutate(seeds[random.nextInt(seeds.length)], alphabet, random);
            compareAcceptance(mutated);
        }
    }

    // ------------------------------------------------------------- helpers ---

    private void compareFully(String source) {
        Outcome generated = run(antlr, source);
        Outcome handwritten = run(recursive, source);
        assertEquals(generated.tag, handwritten.tag, () -> "accept/reject mismatch for: " + source);
        if (generated.tag != null) {
            return;
        }
        assertNotNull(generated.ast);
        assertEquals(generated.ast, handwritten.ast, () -> "AST mismatch for: " + source);
        assertTrue(Values.deepEquals(generated.value, handwritten.value),
                () -> "value mismatch for: " + source
                        + " -> antlr=" + Values.toJson(generated.value)
                        + ", recursive=" + Values.toJson(handwritten.value));
    }

    private void compareAcceptance(String source) {
        Outcome generated = run(antlr, source);
        Outcome handwritten = run(recursive, source);
        assertEquals(generated.tag == null, handwritten.tag == null,
                () -> "accept/reject mismatch for: " + quote(source));
        if (generated.tag == null) {
            assertEquals(generated.ast, handwritten.ast, () -> "AST mismatch for: " + quote(source));
        }
    }

    private static String quote(String source) {
        return source.replace("\n", "\\n");
    }

    private Outcome run(ExpressionParser parser, String source) {
        Parsed parsed;
        try {
            parsed = parser.parse(source);
        } catch (ExprException e) {
            assertEquals(ExprException.Phase.PARSE, e.phase());
            return new Outcome(null, null, "PARSE");
        }
        try {
            return new Outcome(parsed.root(), Evaluator.evaluate(parsed, DOCUMENT), null);
        } catch (ExprException e) {
            assertEquals(ExprException.Phase.EVAL, e.phase());
            return new Outcome(parsed.root(), null, e.errorCode());
        }
    }

    private record Outcome(Node ast, Object value, String tag) {
    }

    private static String mutate(String seed, String alphabet, Random random) {
        StringBuilder sb = new StringBuilder(seed);
        int edits = 1 + random.nextInt(3);
        for (int i = 0; i < edits && sb.length() > 0; i++) {
            int at = random.nextInt(sb.length());
            char c = alphabet.charAt(random.nextInt(alphabet.length()));
            switch (random.nextInt(3)) {
                case 0 -> sb.deleteCharAt(at);
                case 1 -> sb.insert(at, c);
                default -> sb.setCharAt(at, c);
            }
        }
        return sb.toString();
    }

    /**
     * Random expression generator over the operator table. Deliberately type-blind: most
     * generated programs are rejected at evaluation, and that is fine — the comparison is
     * "both front-ends must agree", not "the program must mean something".
     */
    private static final class Generator {

        private static final String[] ATOMS = {
                "true", "false", "null", "$", "$.a", "$.a.b", "$.name", "$.level", "$.items",
                "$.items[0]", "$.items[0].price", "$.missing.deep", "$.tags[1]", "$.nums[2]"
        };

        private static final String[] OPERATORS = {
                "+", "-", "*", "/", "%", "<", "<=", ">", ">=", "==", "!=", "=~", "!~", "&&", "||", "in", "??"
        };

        private static final String[] FUNCTIONS = {
                "len", "upper", "lower", "trim", "abs", "ceil", "floor", "round", "sum", "avg",
                "min", "max", "keys", "values", "contains", "startsWith", "endsWith", "split",
                "join", "replace", "type", "toNumber", "toString"
        };

        private static final String[] FIELDS = {"a", "b", "name", "level", "sku", "price", "tags", "x"};

        private final Random random;
        private int depthBudget = 4;
        private int bindings;

        private Generator(Random random) {
            this.random = random;
        }

        private String next() {
            return expression(4);
        }

        private String expression(int depth) {
            if (depth <= 0) {
                return atom();
            }
            switch (random.nextInt(16)) {
                case 0, 1, 2:
                    return atom();
                case 3:
                    return "(" + expression(depth - 1) + ")";
                case 4:
                    return "!" + expression(depth - 1);
                case 5:
                    return "-" + expression(depth - 1);
                case 6, 7, 8:
                    return expression(depth - 1) + " " + operator() + " " + expression(depth - 1);
                case 9:
                    return expression(depth - 1) + " ? " + expression(depth - 1) + " : "
                            + expression(depth - 1);
                case 10:
                    return "let v" + (bindings++) + " = " + expression(depth - 1) + "; "
                            + expression(depth - 1);
                case 11:
                    return "v" + Math.max(0, bindings - 1 - random.nextInt(2));
                case 12:
                    return call();
                case 13:
                    return "[" + joinExpressions(depth, 0, 3) + "]";
                case 14:
                    return "{" + objectEntries(depth) + "}";
                default:
                    return expression(depth - 1) + "." + FIELDS[random.nextInt(FIELDS.length)];
            }
        }

        private String atom() {
            switch (random.nextInt(6)) {
                case 0:
                    return Integer.toString(random.nextInt(200) - 50);
                case 1:
                    return random.nextInt(1000) + "." + random.nextInt(100);
                case 2:
                    return "\"" + randomFrom("abc", "ACME", "vip", "a b", "x-y") + "\"";
                default:
                    return ATOMS[random.nextInt(ATOMS.length)];
            }
        }

        private String operator() {
            return OPERATORS[random.nextInt(OPERATORS.length)];
        }

        private String call() {
            String function = FUNCTIONS[random.nextInt(FUNCTIONS.length)];
            int arity = random.nextInt(4);
            StringBuilder sb = new StringBuilder(function).append('(');
            for (int i = 0; i < arity; i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(expression(2));
            }
            return sb.append(')').toString();
        }

        private String objectEntries(int depth) {
            int count = random.nextInt(3);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < count; i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(random.nextBoolean() ? "k" + i : "\"k" + i + "\"");
                sb.append(": ").append(expression(depth - 1));
            }
            return sb.toString();
        }

        private String joinExpressions(int depth, int min, int max) {
            int count = min + random.nextInt(max - min + 1);
            List<String> parts = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                parts.add(expression(depth - 1));
            }
            return String.join(", ", parts);
        }

        private String randomFrom(String... values) {
            return values[random.nextInt(values.length)];
        }
    }
}
