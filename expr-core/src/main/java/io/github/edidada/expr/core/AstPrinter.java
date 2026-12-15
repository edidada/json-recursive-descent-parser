package io.github.edidada.expr.core;

import io.github.edidada.expr.core.ast.Node;

/**
 * Renders the AST as an indented tree, used by {@code --ast} and by the tests that
 * document the shape each operator produces.
 */
public final class AstPrinter {

    private AstPrinter() {
    }

    public static String print(Node root) {
        StringBuilder sb = new StringBuilder();
        write(root, sb, 0);
        return sb.toString();
    }

    private static void write(Node node, StringBuilder sb, int depth) {
        sb.append("  ".repeat(depth));
        if (node instanceof Node.Literal literal) {
            sb.append("Literal(").append(literal.value() == null ? "null" : Values.toJson(literal.value()))
                    .append(')');
        } else if (node instanceof Node.Identifier identifier) {
            sb.append("Identifier(").append(identifier.name()).append(')');
        } else if (node instanceof Node.RootRef) {
            sb.append("RootRef($)");
        } else if (node instanceof Node.Unary unary) {
            sb.append("Unary(").append(unary.op()).append(')');
        } else if (node instanceof Node.Binary binary) {
            sb.append("Binary(").append(binary.op()).append(')');
        } else if (node instanceof Node.Conditional) {
            sb.append("Conditional(?:)");
        } else if (node instanceof Node.Coalesce) {
            sb.append("Coalesce(??)");
        } else if (node instanceof Node.NullCheck check) {
            sb.append(check.negated() ? "IsNotNull" : "IsNull");
        } else if (node instanceof Node.Call call) {
            sb.append("Call(").append(call.name()).append(')');
        } else if (node instanceof Node.Field field) {
            sb.append("Field(.").append(field.name()).append(')');
        } else if (node instanceof Node.Index) {
            sb.append("Index([])");
        } else if (node instanceof Node.ArrayLiteral array) {
            sb.append("ArrayLiteral(").append(array.elements().size()).append(')');
        } else if (node instanceof Node.ObjectLiteral object) {
            sb.append("ObjectLiteral(").append(object.entries().size()).append(')');
        } else if (node instanceof Node.Let let) {
            sb.append("Let(").append(let.name()).append(')');
        } else {
            sb.append(node);
        }
        sb.append('\n');

        for (Node child : Node.children(node)) {
            write(child, sb, depth + 1);
        }
    }
}
