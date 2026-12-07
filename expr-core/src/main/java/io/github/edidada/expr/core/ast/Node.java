package io.github.edidada.expr.core.ast;

import java.util.List;

/**
 * Immutable AST shared by every parser front-end.
 *
 * <p>The tree carries no source positions: positions live in {@code Parsed} as a side
 * table. That keeps {@code equals} purely structural, which is what the differential
 * test between the ANTLR front-end and the hand-written one relies on.</p>
 */
public sealed interface Node {

    enum UnaryOp {
        NOT, NEG
    }

    enum BinaryOp {
        ADD, SUB, MUL, DIV, MOD,
        LT, LE, GT, GE,
        EQ, NE,
        AND, OR,
        MATCH, NOT_MATCH,
        IN
    }

    /** A JSON scalar: {@code BigDecimal}, {@code String}, {@code Boolean} or {@code null}. */
    record Literal(Object value) implements Node {
    }

    /** A variable bound by {@code let} or supplied by the caller. */
    record Identifier(String name) implements Node {
    }

    /** {@code $} - the document being queried. */
    record RootRef() implements Node {
    }

    record Unary(UnaryOp op, Node operand) implements Node {
    }

    record Binary(BinaryOp op, Node left, Node right) implements Node {
    }

    /** {@code cond ? a : b} */
    record Conditional(Node condition, Node whenTrue, Node whenFalse) implements Node {
    }

    /** {@code a ?? b} - yields {@code b} when {@code a} is null. */
    record Coalesce(Node left, Node right) implements Node {
    }

    /** {@code a is null} / {@code a is not null}. */
    record NullCheck(Node operand, boolean negated) implements Node {
    }

    record Call(String name, List<Node> arguments) implements Node {
        public Call {
            arguments = List.copyOf(arguments);
        }
    }

    /** {@code a.b} */
    record Field(Node target, String name) implements Node {
    }

    /** {@code a[i]} */
    record Index(Node target, Node index) implements Node {
    }

    record ArrayLiteral(List<Node> elements) implements Node {
        public ArrayLiteral {
            elements = List.copyOf(elements);
        }
    }

    record ObjectLiteral(List<ObjectEntry> entries) implements Node {
        public ObjectLiteral {
            entries = List.copyOf(entries);
        }
    }

    record ObjectEntry(String key, Node value) {
    }

    /** {@code let x = e in body} */
    record Let(String name, Node binding, Node body) implements Node {
    }
}
