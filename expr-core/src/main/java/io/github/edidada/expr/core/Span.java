package io.github.edidada.expr.core;

/**
 * A source location: 1-based line, 1-based column and length in characters.
 */
public record Span(int line, int column, int length) {

    public static Span of(int line, int column) {
        return new Span(line, column, 1);
    }

    public static Span of(int line, int column, int length) {
        return new Span(line, column, Math.max(length, 1));
    }

    public static final Span NONE = new Span(0, 0, 0);

    public boolean isKnown() {
        return line > 0;
    }

    @Override
    public String toString() {
        return isKnown() ? (line + ":" + column) : "<unknown>";
    }
}
