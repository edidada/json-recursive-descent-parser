package io.github.edidada.expr.core;

/**
 * The single exception type surfaced to callers. A {@link Phase} distinguishes a
 * syntax error (raised by a parser front-end) from a typing/runtime error (raised
 * by the {@link Evaluator}), so the CLI can render both the same way.
 */
public class ExprException extends RuntimeException {

    public enum Phase {
        PARSE, EVAL
    }

    private final Phase phase;
    private final Span span;
    private final String source;
    private final String errorCode;

    public ExprException(Phase phase, String errorCode, String message, Span span, String source) {
        super(message);
        this.phase = phase;
        this.errorCode = errorCode;
        this.span = span == null ? Span.NONE : span;
        this.source = source;
    }

    public static ExprException parse(String errorCode, String message, Span span, String source) {
        return new ExprException(Phase.PARSE, errorCode, message, span, source);
    }

    public static ExprException eval(String errorCode, String message, Span span, String source) {
        return new ExprException(Phase.EVAL, errorCode, message, span, source);
    }

    public Phase phase() {
        return phase;
    }

    public Span span() {
        return span;
    }

    public String source() {
        return source;
    }

    public String errorCode() {
        return errorCode;
    }

    /**
     * Renders a compact, editor-style diagnostic: header line, source line and a caret.
     */
    public String render() {
        StringBuilder sb = new StringBuilder();
        sb.append(phase).append(' ').append(errorCode).append(": ").append(getMessage());
        if (span.isKnown()) {
            sb.append(" (line ").append(span.line()).append(", column ").append(span.column()).append(')');
        }
        if (source != null && span.isKnown()) {
            String line = lineAt(source, span.line());
            if (!line.isEmpty()) {
                sb.append(System.lineSeparator()).append(line);
                sb.append(System.lineSeparator());
                int pad = Math.max(0, Math.min(span.column() - 1, line.length()));
                sb.append(" ".repeat(pad));
                sb.append("^".repeat(Math.max(1, Math.min(span.length(), line.length() - pad))));
            }
        }
        return sb.toString();
    }

    private static String lineAt(String text, int lineNo) {
        int current = 1;
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            if (current == lineNo) {
                int end = text.indexOf('\n', start);
                if (end < 0) {
                    end = text.length();
                }
                return text.substring(start, end).replace("\r", "");
            }
            if (text.charAt(i) == '\n') {
                current++;
                start = i + 1;
            }
        }
        return current == lineNo ? text.substring(start).replace("\r", "") : "";
    }
}
