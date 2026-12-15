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

    /**
     * Direct children in source order. One definition of the tree shape, so printers,
     * guards and tests cannot drift from each other.
     */
    static List<Node> children(Node node) {
        if (node instanceof Unary unary) {
            return List.of(unary.operand());
        }
        if (node instanceof Binary binary) {
            return List.of(binary.left(), binary.right());
        }
        if (node instanceof Conditional conditional) {
            return List.of(conditional.condition(), conditional.whenTrue(), conditional.whenFalse());
        }
        if (node instanceof Coalesce coalesce) {
            return List.of(coalesce.left(), coalesce.right());
        }
        if (node instanceof NullCheck check) {
            return List.of(check.operand());
        }
        if (node instanceof Call call) {
            return call.arguments();
        }
        if (node instanceof Field field) {
            return List.of(field.target());
        }
        if (node instanceof Index index) {
            return List.of(index.target(), index.index());
        }
        if (node instanceof ArrayLiteral array) {
            return array.elements();
        }
        if (node instanceof ObjectLiteral object) {
            List<Node> values = new java.util.ArrayList<>(object.entries().size());
            for (ObjectEntry entry : object.entries()) {
                values.add(entry.value());
            }
            return values;
        }
        if (node instanceof Let let) {
            return List.of(let.binding(), let.body());
        }
        return List.of();
    }
}
