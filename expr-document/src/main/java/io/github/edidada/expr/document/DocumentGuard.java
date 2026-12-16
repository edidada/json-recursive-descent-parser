package io.github.edidada.expr.document;

import io.github.edidada.expr.core.Limits;
import io.github.edidada.expr.core.Numbers;

import java.math.BigDecimal;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Validates the converted value tree against the runtime budget. */
final class DocumentGuard {

    private DocumentGuard() {
    }

    static Object validate(Object root, Limits limits, String source) {
        new Walker(limits, source).visit(root, 0, new IdentityHashMap<>());
        return root;
    }

    private static final class Walker {

        private final Limits limits;
        private final String source;
        private int nodes;

        Walker(Limits limits, String source) {
            this.limits = limits;
            this.source = source;
        }

        void visit(Object value, int depth, IdentityHashMap<Object, Boolean> visiting) {
            if (++nodes > limits.maxNodes()) {
                throw DocumentErrors.limit("document has more than " + limits.maxNodes() + " values", source);
            }
            if (value == null || value instanceof Boolean || value instanceof String) {
                return;
            }
            if (value instanceof BigDecimal number) {
                try {
                    Numbers.check(number, limits);
                } catch (Numbers.NumberRangeException e) {
                    throw DocumentErrors.fail("E_NUMBER_RANGE", e.getMessage(),
                            io.github.edidada.expr.core.Span.NONE, source);
                }
                return;
            }
            if (value instanceof Map<?, ?> map) {
                checkDepth(depth);
                enter(map, visiting);
                DocumentErrors.requireStringKeys(map, source);
                for (Object item : map.values()) {
                    visit(item, depth + 1, visiting);
                }
                visiting.remove(map);
                return;
            }
            if (value instanceof List<?> list) {
                checkDepth(depth);
                enter(list, visiting);
                for (Object item : list) {
                    visit(item, depth + 1, visiting);
                }
                visiting.remove(list);
                return;
            }
            throw DocumentErrors.type("unsupported document value type: " + DocumentErrors.describeType(value), source);
        }

        private void checkDepth(int depth) {
            // depth counts containers above this one; a scalar inside the deepest
            // container must not be mistaken for another nesting level.
            if (depth >= limits.maxNestingDepth()) {
                throw DocumentErrors.limit(
                        "document is nested more than " + limits.maxNestingDepth() + " levels deep", source);
            }
        }

        private void enter(Object container, IdentityHashMap<Object, Boolean> visiting) {
            if (visiting.put(container, Boolean.TRUE) != null) {
                throw DocumentErrors.syntax("recursive document structure is not supported", null, source);
            }
        }
    }
}