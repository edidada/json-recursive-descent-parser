package io.github.edidada.expr.cli;

import io.github.edidada.expr.antlr.AntlrExpressionParser;
import io.github.edidada.expr.core.Evaluator;
import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.ExpressionParser;
import io.github.edidada.expr.core.Values;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvaluationTest {

    private static final ExpressionParser PARSER = new AntlrExpressionParser();

    private static final String DOC = """
            {"name":"ACME","level":4,"amount":1200.5,"tags":["vip","eu"],
             "items":[{"sku":"A","price":10},{"sku":"B","price":20}],
             "owner":{"city":"Hefei"}}
            """;

    private Object eval(String expression) {
        Object document = Evaluator.evaluate(PARSER.parse(DOC), null);
        return Evaluator.evaluate(PARSER.parse(expression), document);
    }

    private String json(String expression) {
        return Values.toJson(eval(expression));
    }

    private ExprException error(String expression) {
        return assertThrows(ExprException.class, () -> eval(expression));
    }

    // ------------------------------------------------------------- arithmetic

    @Test
    void arithmeticKeepsDecimalPrecision() {
        assertEquals("7", json("1 + 2 * 3"));
        assertEquals("0.3", json("0.1 + 0.2"));
        assertEquals("2.5", json("10 / 4"));
        assertEquals("1", json("7 % 3"));
        assertEquals("1", json("-1 + 2"));
    }

    @Test
    void divisionByZeroIsAnError() {
        assertEquals("E_DIVIDE_BY_ZERO", error("1 / 0").errorCode());
        assertEquals("E_DIVIDE_BY_ZERO", error("1 % 0").errorCode());
    }

    @Test
    void plusConcatenatesWhenAStringIsInvolved() {
        assertEquals("\"a1\"", json("\"a\" + 1"));
        assertEquals("\"1a\"", json("1 + \"a\""));
    }

    @Test
    void mismatchedOperandsAreRejected() {
        assertEquals("E_TYPE", error("1 + true").errorCode());
        assertEquals("E_TYPE", error("\"a\" < 1").errorCode());
        assertEquals("E_TYPE", error("!1").errorCode());
    }

    // ----------------------------------------------------------- comparisons

    @Test
    void comparisonsAndEquality() {
        assertEquals("true", json("$.level >= 3"));
        assertEquals("true", json("$.amount == 1200.5"));
        assertEquals("true", json("1 == 1.0"));
        assertEquals("true", json("null == null"));
        assertEquals("true", json("{a: 1, b: 2} == {b: 2, a: 1}"));
        assertEquals("false", json("\"a\" == \"b\""));
    }

    // ------------------------------------------------------------- logic ----

    @Test
    void logicalOperatorsShortCircuit() {
        assertEquals("false", json("false && unknownVariable"));
        assertEquals("true", json("true || unknownVariable"));
        assertEquals("true", json("$.level > 3 && $.name == \"ACME\""));
    }

    // -------------------------------------------------------- control flow ---

    @Test
    void conditionalPicksABranch() {
        assertEquals("\"high\"", json("$.level > 3 ? \"high\" : \"low\""));
        assertEquals("\"low\"", json("$.level > 9 ? \"high\" : \"low\""));
    }

    @Test
    void coalesceFallsBackOnNull() {
        assertEquals("\"fallback\"", json("$.missing ?? \"fallback\""));
        assertEquals("4", json("$.level ?? 0"));
    }

    @Test
    void nullChecks() {
        assertEquals("true", json("$.missing is null"));
        assertEquals("false", json("$.missing is not null"));
        assertEquals("true", json("$.level is not null"));
    }

    @Test
    void letBindsAndShadows() {
        assertEquals("30", json("let total = $.items[0].price + $.items[1].price; total"));
        assertEquals("2", json("let x = 1; let x = 2; x"));
        assertEquals("\"ACME-4\"", json("let n = $.name; n + \"-\" + $.level"));
    }

    // ------------------------------------------------------------ navigation

    @Test
    void navigationThroughContainers() {
        assertEquals("\"Hefei\"", json("$.owner.city"));
        assertEquals("\"vip\"", json("$.tags[0]"));
        assertEquals("10", json("$.items[0].price"));
        assertEquals("null", json("$.missing.deep.path"));
    }

    @Test
    void outOfBoundsIsAnError() {
        assertEquals("E_INDEX_OUT_OF_BOUNDS", error("$.tags[9]").errorCode());
        assertEquals("E_INDEX", error("$.tags[1.5]").errorCode());
        assertEquals("E_TYPE", error("$.level[0]").errorCode());
    }

    // -------------------------------------------------------------- literals

    @Test
    void buildsArraysAndObjects() {
        assertEquals("[1,2,3]", json("[1, 2, 3]"));
        assertEquals("{\"n\":\"ACME\",\"count\":2}", json("{n: $.name, count: len($.tags)}"));
        assertEquals("{\"first\":{\"sku\":\"A\",\"price\":10}}", json("{first: $.items[0]}"));
    }

    // ------------------------------------------------------------- functions

    @Test
    void builtInFunctions() {
        assertEquals("2", json("len($.items)"));
        assertEquals("6", json("sum([1, 2, 3])"));
        assertEquals("\"ACME\"", json("upper($.name)"));
        assertEquals("\"acme\"", json("lower($.name)"));
        assertEquals("true", json("contains($.tags, \"eu\")"));
        assertEquals("[\"a\",\"b\"]", json("split(\"a,b\", \",\")"));
        assertEquals("\"vip-eu\"", json("join($.tags, \"-\")"));
        assertEquals("\"number\"", json("type($.amount)"));
        assertEquals("42.5", json("toNumber(\"42.5\")"));
        assertEquals("1", json("len(keys($.owner))"));
        assertEquals("15", json("avg([10, 20])"));
        assertEquals("1200.5", json("max($.amount, 1)"));
    }

    @Test
    void functionErrors() {
        assertEquals("E_UNKNOWN_FUNCTION", error("nope(1)").errorCode());
        assertEquals("E_ARITY", error("len()").errorCode());
        assertEquals("E_ARITY", error("len(1, 2)").errorCode());
        assertEquals("E_TYPE", error("len(1)").errorCode());
    }

    // ---------------------------------------------------------- regex and in

    @Test
    void regexMatching() {
        assertEquals("true", json("$.name =~ \"^AC\""));
        assertEquals("true", json("\"abc\" !~ \"^z\""));
        assertEquals("E_REGEX", error("\"abc\" =~ \"[\"").errorCode());
        assertEquals("E_TYPE", error("1 =~ \"a\"").errorCode());
    }

    @Test
    void membership() {
        assertEquals("true", json("\"eu\" in $.tags"));
        assertEquals("true", json("\"name\" in $"));
        assertEquals("true", json("\"bc\" in \"abcd\""));
        assertEquals("false", json("2 in [1, 3]"));
        assertEquals("E_TYPE", error("2 in 3").errorCode());
    }

    @Test
    void unknownVariablesAreReported() {
        ExprException e = error("$.level + missing");
        assertEquals("E_UNKNOWN_VARIABLE", e.errorCode());
        assertTrue(e.getMessage().contains("missing"), e.getMessage());
    }

    @Test
    void evaluationErrorsCarryTheSourcePosition() {
        ExprException e = error("1 +\n  2 / 0");
        assertEquals("E_DIVIDE_BY_ZERO", e.errorCode());
        assertTrue(e.span().isKnown(), "expected a source position");
        assertEquals(2, e.span().line());
        assertTrue(e.render().contains("E_DIVIDE_BY_ZERO"), e.render());
    }
}
