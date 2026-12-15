package io.github.edidada.expr.core;

import io.github.edidada.expr.core.ast.Node;
import org.junit.jupiter.api.Test;

import java.util.IdentityHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ParsedTest {

    @Test
    void spansAreFrozenAtConstruction() {
        Node root = new Node.Literal(1);
        Node other = new Node.Literal(2);
        Map<Node, Span> mutable = new IdentityHashMap<>();
        mutable.put(root, Span.of(1, 1, 5));

        Parsed parsed = new Parsed(root, "1 + 1", "test", mutable);
        mutable.clear();
        mutable.put(other, Span.of(9, 9, 9));

        assertEquals(Span.of(1, 1, 5), parsed.spanOf(root));
        assertEquals(Span.NONE, parsed.spanOf(other));
    }

    @Test
    void theSpanViewIsUnmodifiable() {
        Parsed parsed = new Parsed(new Node.Literal(1), "1", "test",
                Map.of(new Node.Literal(1), Span.of(1, 1)));
        assertThrows(UnsupportedOperationException.class, () -> parsed.spans().clear());
        assertThrows(UnsupportedOperationException.class, () -> parsed.spans().put(new Node.Literal(2), Span.NONE));
    }

    @Test
    void aNullSourceBecomesAnEmptyString() {
        assertEquals("", new Parsed(new Node.Literal(1), null, "test").source());
    }
}
