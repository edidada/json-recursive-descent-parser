package io.github.edidada.expr.document;

import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.Span;

import java.util.Map;
import java.util.Objects;

/** Shared error factory for document loaders. */
final class DocumentErrors {

    private DocumentErrors() {
    }

    static ExprException fail(String code, String message, Span span, String source) {
        return ExprException.parse(code, message, span == null ? Span.NONE : span, source);
    }

    static ExprException limit(String message, String source) {
        return fail("E_LIMIT", message, Span.NONE, source);
    }

    static ExprException syntax(String message, Span span, String source) {
        return fail("E_DOC_PARSE", message == null || message.isBlank() ? "invalid document" : message, span, source);
    }

    static ExprException type(String message, String source) {
        return fail("E_DOC_TYPE", message, Span.NONE, source);
    }

    static String describeType(Object value) {
        return value == null ? "null" : value.getClass().getSimpleName();
    }

    static Span spanFromLineColumn(long line, long column) {
        if (line <= 0) {
            return Span.NONE;
        }
        return Span.of((int) Math.min(line, Integer.MAX_VALUE), (int) Math.max(1, Math.min(column, Integer.MAX_VALUE)));
    }

    static String normalizeLineEndings(String message) {
        return Objects.requireNonNullElse(message, "").strip();
    }

    static void requireStringKeys(Map<?, ?> map, String source) {
        for (Object key : map.keySet()) {
            if (!(key instanceof String)) {
                throw type("object keys must be strings, found " + describeType(key), source);
            }
        }
    }
}