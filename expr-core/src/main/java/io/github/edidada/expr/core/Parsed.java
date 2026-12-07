package io.github.edidada.expr.core;

import io.github.edidada.expr.core.ast.Node;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * The result of parsing: an AST plus a side table of source positions.
 *
 * <p>Positions are keyed by identity because two structurally identical nodes are
 * different occurrences in the source and must be reported at different columns.</p>
 */
public final class Parsed {

    private final Node root;
    private final String source;
    private final Map<Node, Span> spans;
    private final String parserName;

    public Parsed(Node root, String source, String parserName) {
        this(root, source, parserName, new IdentityHashMap<>());
    }

    public Parsed(Node root, String source, String parserName, Map<Node, Span> spans) {
        this.root = root;
        this.source = source;
        this.parserName = parserName;
        this.spans = new IdentityHashMap<>(spans);
    }

    public Node root() {
        return root;
    }

    public String source() {
        return source;
    }

    public String parserName() {
        return parserName;
    }

    public Span spanOf(Node node) {
        return spans.getOrDefault(node, Span.NONE);
    }

    public void putSpan(Node node, Span span) {
        if (node != null && span != null) {
            spans.put(node, span);
        }
    }

    public Map<Node, Span> spans() {
        return spans;
    }
}
