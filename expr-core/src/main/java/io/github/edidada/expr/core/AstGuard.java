package io.github.edidada.expr.core;

import io.github.edidada.expr.core.ast.Node;

import java.util.List;
import java.util.Map;

/**
 * Post-parse validation: bounds the shape of the tree and enforces where {@code let}
 * may appear.
 *
 * <p>Nesting depth in the source and depth of the AST are not the same number. A flat
 * chain such as {@code 1 + 1 + 1 + ...} nests zero brackets but produces a left-deep
 * tree with one node per operator, and the evaluator walks that tree recursively. The
 * walk here is iterative over an array-backed stack, so counting a million nodes cannot
 * overflow and costs one branch per node.</p>
 *
 * <p><b>Why the {@code let} check lives here.</b> {@code let x = e; body} swallows the
 * rest of the expression, so it is a statement form, not an operand:
 * {@code 1 + let x = 2; x} must not parse. The grammar cannot express that without
 * wrapping the left-recursive rule in a helper rule, and that wrapper costs ANTLR its
 * SLL prediction on <em>every</em> expression (a 21-character formula went from 7 us to
 * 42 us). Enforcing it on the produced tree keeps the grammar flat, costs one pass that
 * already has to happen, and gives exactly the same accept/reject set as the hand-written
 * parser.</p>
 */
public final class AstGuard {

    private AstGuard() {
    }

    /**
     * @param spans used to point the {@code let} error at the offending keyword
     */
    public static void check(Node root, Limits limits, String source, Map<Node, Span> spans) {
        if (root == null) {
            return;
        }
        Frames frames = new Frames();
        frames.push(root, 1, true);
        int nodes = 0;
        while (!frames.isEmpty()) {
            Node node = frames.node();
            int depth = frames.depth();
            boolean statement = frames.statement();
            frames.pop();

            if (++nodes > limits.maxNodes()) {
                throw ExprException.parse("E_LIMIT",
                        "expression has more than " + limits.maxNodes() + " nodes", Span.NONE, source);
            }
            if (depth > limits.maxAstDepth()) {
                throw ExprException.parse("E_LIMIT",
                        "expression tree is deeper than " + limits.maxAstDepth() + " levels",
                        Span.NONE, source);
            }

            int inner = depth + 1;
            if (node instanceof Node.Let let) {
                if (!statement) {
                    throw ExprException.parse("E_SYNTAX",
                            "'let' is only allowed at the top level, in conditional branches, in an index, "
                                    + "in call arguments, or as an array/object element",
                            spans.get(node), source);
                }
                frames.push(let.binding(), inner, true);
                frames.push(let.body(), inner, true);
            } else if (node instanceof Node.Binary binary) {
                frames.push(binary.left(), inner, false);
                frames.push(binary.right(), inner, false);
            } else if (node instanceof Node.Conditional conditional) {
                frames.push(conditional.condition(), inner, false);
                frames.push(conditional.whenTrue(), inner, true);
                frames.push(conditional.whenFalse(), inner, true);
            } else if (node instanceof Node.Index index) {
                frames.push(index.target(), inner, false);
                frames.push(index.index(), inner, true);
            } else if (node instanceof Node.Call call) {
                frames.pushAll(call.arguments(), inner, true);
            } else if (node instanceof Node.ArrayLiteral array) {
                frames.pushAll(array.elements(), inner, true);
            } else if (node instanceof Node.ObjectLiteral object) {
                for (Node.ObjectEntry entry : object.entries()) {
                    frames.push(entry.value(), inner, true);
                }
            } else if (node instanceof Node.Coalesce coalesce) {
                frames.push(coalesce.left(), inner, false);
                frames.push(coalesce.right(), inner, false);
            } else if (node instanceof Node.Unary unary) {
                frames.push(unary.operand(), inner, false);
            } else if (node instanceof Node.NullCheck check) {
                frames.push(check.operand(), inner, false);
            } else if (node instanceof Node.Field field) {
                frames.push(field.target(), inner, false);
            }
        }
    }

    /** Array-backed stack: two ints of metadata per frame, no boxing, no per-node allocation. */
    private static final class Frames {

        private Node[] nodes = new Node[32];
        private int[] meta = new int[32];
        private int size;

        private void push(Node node, int depth, boolean statement) {
            if (node == null) {
                return;
            }
            if (size == nodes.length) {
                Node[] biggerNodes = new Node[nodes.length * 2];
                System.arraycopy(nodes, 0, biggerNodes, 0, nodes.length);
                nodes = biggerNodes;
                int[] biggerMeta = new int[meta.length * 2];
                System.arraycopy(meta, 0, biggerMeta, 0, meta.length);
                meta = biggerMeta;
            }
            nodes[size] = node;
            meta[size] = (depth << 1) | (statement ? 1 : 0);
            size++;
        }

        private void pushAll(List<Node> children, int depth, boolean statement) {
            for (Node child : children) {
                push(child, depth, statement);
            }
        }

        private boolean isEmpty() {
            return size == 0;
        }

        private Node node() {
            return nodes[size - 1];
        }

        private int depth() {
            return meta[size - 1] >>> 1;
        }

        private boolean statement() {
            return (meta[size - 1] & 1) == 1;
        }

        private void pop() {
            nodes[--size] = null;
        }
    }
}
