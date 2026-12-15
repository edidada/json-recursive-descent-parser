package io.github.edidada.expr.recursive;

import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.ExpressionParser;
import io.github.edidada.expr.core.ast.Node;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecursiveDescentParserTest {

    private final ExpressionParser parser = new RecursiveDescentExpressionParser();

    private Node ast(String source) {
        return parser.parse(source).root();
    }

    private static Node num(String value) {
        return new Node.Literal(new BigDecimal(value));
    }

    @Test
    void honoursOperatorPrecedence() {
        assertEquals(new Node.Binary(Node.BinaryOp.ADD, num("1"),
                new Node.Binary(Node.BinaryOp.MUL, num("2"), num("3"))), ast("1 + 2 * 3"));
        assertEquals(new Node.Binary(Node.BinaryOp.MUL,
                new Node.Binary(Node.BinaryOp.ADD, num("1"), num("2")), num("3")), ast("(1 + 2) * 3"));
    }

    @Test
    void subtractionIsLeftAssociative() {
        assertEquals(new Node.Binary(Node.BinaryOp.SUB,
                new Node.Binary(Node.BinaryOp.SUB, num("1"), num("2")), num("3")), ast("1 - 2 - 3"));
    }

    @Test
    void parsesNavigationChains() {
        Node expected = new Node.Field(new Node.Index(new Node.Field(new Node.RootRef(), "items"), num("0")),
                "price");
        assertEquals(expected, ast("$.items[0].price"));
    }

    @Test
    void parsesLetAndConditional() {
        assertEquals(new Node.Let("x", num("1"),
                        new Node.Binary(Node.BinaryOp.ADD, new Node.Identifier("x"), num("1"))),
                ast("let x = 1; x + 1"));
        assertEquals(new Node.Conditional(new Node.Identifier("a"), num("1"), num("2")), ast("a ? 1 : 2"));
    }

    @Test
    void conditionalIsRightAssociative() {
        Node expected = new Node.Conditional(new Node.Identifier("a"), new Node.Identifier("b"),
                new Node.Conditional(new Node.Identifier("c"), new Node.Identifier("d"),
                        new Node.Identifier("e")));
        assertEquals(expected, ast("a ? b : c ? d : e"));
    }

    @Test
    void letIsAStatementNotAnOperand() {
        assertEquals(ExprException.Phase.PARSE,
                assertThrows(ExprException.class, () -> ast("1 + let x = 1; x")).phase());
        assertEquals(new Node.Let("x", num("1"), new Node.Identifier("x")), ast("let x = 1; x"));
    }

    @Test
    void parsesNullCheck() {
        assertEquals(new Node.NullCheck(new Node.Field(new Node.RootRef(), "a"), true), ast("$.a is not null"));
    }

    @Test
    void parsesObjectAndArrayLiterals() {
        assertEquals(new Node.ObjectLiteral(java.util.List.of(
                new Node.ObjectEntry("a", num("1")),
                new Node.ObjectEntry("b", new Node.ArrayLiteral(java.util.List.of(num("2")))))),
                ast("{a: 1, b: [2]}"));
    }

    @Test
    void skipsComments() {
        Node sum = new Node.Binary(Node.BinaryOp.ADD, num("1"), num("2"));
        assertEquals(sum, ast("1 + 2 // trailing"));
        assertEquals(sum, ast("/* lead */ 1 + 2"));
        assertEquals(sum, ast("# lead\n1 + 2"));
    }

    @Test
    void reportsMissingOperand() {
        ExprException error = assertThrows(ExprException.class, () -> ast("1 +"));
        assertEquals(ExprException.Phase.PARSE, error.phase());
        assertEquals(1, error.span().line());
        assertTrue(error.getMessage().contains("unexpected token"), error.getMessage());
    }

    @Test
    void reportsUnterminatedString() {
        ExprException error = assertThrows(ExprException.class, () -> ast("\"abc"));
        assertEquals("E_LEX", error.errorCode());
        assertEquals(1, error.span().line());
    }

    @Test
    void reportsUnterminatedBlockComment() {
        ExprException error = assertThrows(ExprException.class, () -> ast("1 /* abc"));
        assertEquals("E_LEX", error.errorCode());
    }

    @Test
    void reportsIllegalCharacter() {
        ExprException error = assertThrows(ExprException.class, () -> ast("1 @ 2"));
        assertEquals("E_LEX", error.errorCode());
        assertEquals(3, error.span().column());
    }

    @Test
    void reportsTrailingTokens() {
        ExprException error = assertThrows(ExprException.class, () -> ast("1 2"));
        assertEquals(ExprException.Phase.PARSE, error.phase());
    }

    @Test
    void tracksLineNumbers() {
        ExprException error = assertThrows(ExprException.class, () -> ast("1 +\n2 +"));
        assertEquals(2, error.span().line());
    }
}
