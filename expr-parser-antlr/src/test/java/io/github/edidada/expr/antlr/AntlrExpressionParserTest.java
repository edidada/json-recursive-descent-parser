package io.github.edidada.expr.antlr;

import io.github.edidada.expr.core.AstPrinter;
import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.ExpressionParser;
import io.github.edidada.expr.core.Literals;
import io.github.edidada.expr.core.ast.Node;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AntlrExpressionParserTest {

    private final ExpressionParser parser = new AntlrExpressionParser();

    private Node ast(String source) {
        return parser.parse(source).root();
    }

    private static Node num(String value) {
        return new Node.Literal(new BigDecimal(value));
    }

    private static Node str(String value) {
        return new Node.Literal(value);
    }

    @Test
    void multiplicationBindsTighterThanAddition() {
        Node expected = new Node.Binary(Node.BinaryOp.ADD, num("1"),
                new Node.Binary(Node.BinaryOp.MUL, num("2"), num("3")));
        assertEquals(expected, ast("1 + 2 * 3"));
    }

    @Test
    void subtractionIsLeftAssociative() {
        Node expected = new Node.Binary(Node.BinaryOp.SUB,
                new Node.Binary(Node.BinaryOp.SUB, num("1"), num("2")), num("3"));
        assertEquals(expected, ast("1 - 2 - 3"));
    }

    @Test
    void comparisonBindsTighterThanLogicalAnd() {
        Node expected = new Node.Binary(Node.BinaryOp.AND,
                new Node.Binary(Node.BinaryOp.GT, new Node.Identifier("a"), num("1")),
                new Node.Binary(Node.BinaryOp.LT, new Node.Identifier("b"), num("2")));
        assertEquals(expected, ast("a > 1 && b < 2"));
    }

    @Test
    void logicalOrIsLooserThanLogicalAnd() {
        Node expected = new Node.Binary(Node.BinaryOp.OR,
                new Node.Binary(Node.BinaryOp.AND, new Node.Identifier("a"), new Node.Identifier("b")),
                new Node.Identifier("c"));
        assertEquals(expected, ast("a && b || c"));
    }

    @Test
    void navigationBindsTighterThanArithmetic() {
        Node expected = new Node.Binary(Node.BinaryOp.MUL,
                new Node.Field(new Node.Index(new Node.Field(new Node.RootRef(), "items"), num("0")), "price"),
                num("2"));
        assertEquals(expected, ast("$.items[0].price * 2"));
    }

    @Test
    void nullCheckIsPostfix() {
        Node expected = new Node.NullCheck(new Node.Field(new Node.RootRef(), "a"), true);
        assertEquals(expected, ast("$.a is not null"));
        assertEquals(new Node.NullCheck(new Node.Field(new Node.RootRef(), "a"), false), ast("$.a is null"));
    }

    @Test
    void coalesceBindsTighterThanConditional() {
        Node expected = new Node.Conditional(
                new Node.Coalesce(new Node.Identifier("a"), new Node.Identifier("b")),
                new Node.Identifier("c"),
                new Node.Identifier("d"));
        assertEquals(expected, ast("a ?? b ? c : d"));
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
        assertEquals(new Node.Let("x", num("1"), new Node.Identifier("x")), ast("let x = 1; x"));
        assertEquals(ExprException.Phase.PARSE,
                assertThrows(ExprException.class, () -> ast("1 + let x = 1; x")).phase());
    }

    @Test
    void letBindsTheWholeRemainder() {
        Node expected = new Node.Let("x", num("1"),
                new Node.Binary(Node.BinaryOp.ADD, new Node.Identifier("x"), num("1")));
        assertEquals(expected, ast("let x = 1; x + 1"));
    }

    @Test
    void unaryNotAppliesToTheOperandOnly() {
        Node expected = new Node.Binary(Node.BinaryOp.AND,
                new Node.Unary(Node.UnaryOp.NOT, new Node.Identifier("a")), new Node.Identifier("b"));
        assertEquals(expected, ast("!a && b"));
    }

    @Test
    void commentsAreIgnored() {
        Node expected = new Node.Binary(Node.BinaryOp.ADD, num("1"), num("2"));
        assertEquals(expected, ast("1 + 2 // trailing\n"));
        assertEquals(expected, ast("1 /* inline */ + 2"));
        assertEquals(expected, ast("# hash comment\n1 + 2"));
    }

    @Test
    void stringEscapesAreDecodedInTheAst() {
        assertEquals(str("a\nb"), ast("\"a\\nb\""));
        assertEquals(str("it's"), ast("'it\\'s'"));
    }

    @Test
    void objectAndArrayLiteralsNest() {
        String source = "{a: 1, \"b\": [true, null]}";
        assertEquals(new Node.ObjectLiteral(java.util.List.of(
                new Node.ObjectEntry("a", num("1")),
                new Node.ObjectEntry("b", new Node.ArrayLiteral(java.util.List.of(
                        new Node.Literal(Boolean.TRUE),
                        new Node.Literal(null)))))), ast(source));
    }

    @Test
    void numbersKeepTheirDecimalForm() {
        assertEquals(new Node.Literal(Literals.number("100.50")), ast("100.50"));
        assertEquals(new Node.Literal(Literals.number("1.5e2")), ast("1.5e2"));
    }

    @Test
    void syntaxErrorCarriesLineAndColumn() {
        ExprException error = assertThrows(ExprException.class, () -> ast("1 +"));
        assertEquals(ExprException.Phase.PARSE, error.phase());
        assertEquals("E_SYNTAX", error.errorCode());
        assertEquals(1, error.span().line());
        assertTrue(error.render().contains("^"), error.render());
    }

    @Test
    void syntaxErrorOnSecondLineReportsTwice() {
        ExprException error = assertThrows(ExprException.class, () -> ast("1 +\n2 +"));
        assertEquals(2, error.span().line());
    }

    @Test
    void illegalCharacterIsRejected() {
        ExprException error = assertThrows(ExprException.class, () -> ast("1 @ 2"));
        assertEquals(ExprException.Phase.PARSE, error.phase());
    }

    @Test
    void printsReadableTree() {
        String printed = AstPrinter.print(ast("1 + 2"));
        assertTrue(printed.startsWith("Binary(ADD)"), printed);
        assertTrue(printed.contains("  Literal(1)"), printed);
    }
}
