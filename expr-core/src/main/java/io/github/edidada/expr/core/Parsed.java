package io.github.edidada.expr.core;

import io.github.edidada.expr.core.ast.Node;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * The result of parsing: an AST plus a side table of source positions.
 *
 * <p>Positions are keyed by identity because two structurally identical nodes are
 * different occurrences in the source and must be reported at different columns.</p>
 *
 * <p><b>Immutable by construction.</b> The constructor takes a private copy and the
 * accessor hands out an unmodifiable view, so a {@code Parsed} can be cached, shared
 * between threads and evaluated concurrently — which is the whole point of separating
 * "compile the rule once" from "run it per record". An earlier version exposed the
 * backing map and a public {@code putSpan}, which quietly made the object mutable and
 * the caching story wrong.</p>
 */
public final class Parsed {

    private final Node root;
    private final String source;
    private final Map<Node, Span> spans;
    private final String parserName;

    public Parsed(Node root, String source, String parserName) {
        this(root, source, parserName, Map.of());
    }

    public Parsed(Node root, String source, String parserName, Map<Node, Span> spans) {
        this.root = root;
        this.source = source == null ? "" : source;
        this.parserName = parserName;
        this.spans = spans.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new IdentityHashMap<>(spans));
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

    /** Read-only; identity-keyed. */
    public Map<Node, Span> spans() {
        return spans;
    }
}
