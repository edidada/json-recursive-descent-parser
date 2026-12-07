package io.github.edidada.expr.recursive;

import io.github.edidada.expr.core.Span;

/**
 * A lexeme with its 1-based position. {@code offset} is the raw index into the source
 * and is used to slice the original text when reporting errors.
 */
public record Token(TokenType type, String text, int line, int column, int offset) {

    public Span span() {
        return Span.of(line, column, text.length());
    }

    public boolean is(TokenType other) {
        return type == other;
    }

    @Override
    public String toString() {
        return type + "('" + text + "')@" + line + ":" + column;
    }
}
