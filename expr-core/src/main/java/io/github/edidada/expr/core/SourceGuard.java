package io.github.edidada.expr.core;

/**
 * Pre-parse guard: the cheapest possible rejection of hostile input.
 *
 * <p>Both front-ends are recursive descent in one form or another, so deeply nested
 * input turns into stack depth. Catching that <em>before</em> the first token is
 * produced is the only way to keep the failure a normal {@link ExprException}: by the
 * time the parser is 40 000 frames deep, a {@code StackOverflowError} has already
 * escaped the abstraction.</p>
 *
 * <p>The scan skips string literals and comments, so {@code "((((("} is not mistaken for
 * five levels of nesting. An unterminated string or comment simply ends the scan — the
 * lexer will report it with a proper position.</p>
 */
public final class SourceGuard {

    private SourceGuard() {
    }

    public static void check(String source, Limits limits) {
        if (source == null) {
            return;
        }
        if (source.length() > limits.maxSourceLength()) {
            throw ExprException.parse("E_LIMIT",
                    "source is " + source.length() + " characters, the limit is "
                            + limits.maxSourceLength(), Span.NONE, source);
        }
        // Nesting can never exceed the number of characters, so short input needs no scan.
        if (source.length() > limits.maxNestingDepth()) {
            int depth = nestingDepth(source, limits.maxNestingDepth());
            if (depth > limits.maxNestingDepth()) {
                throw ExprException.parse("E_LIMIT",
                        "brackets are nested more than " + limits.maxNestingDepth() + " levels deep",
                        Span.NONE, source);
            }
        }
    }

    /**
     * @param stopEarly bail out as soon as the depth exceeds this value; the exact depth
     *                  of a pathological input is not worth scanning 4 MiB for
     */
    static int nestingDepth(String source, int stopEarly) {
        int depth = 0;
        int max = 0;
        char quote = 0;
        boolean lineComment = false;
        boolean blockComment = false;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if (lineComment) {
                if (c == '\n') {
                    lineComment = false;
                }
                continue;
            }
            if (blockComment) {
                if (c == '*' && i + 1 < source.length() && source.charAt(i + 1) == '/') {
                    blockComment = false;
                    i++;
                }
                continue;
            }
            if (quote != 0) {
                if (c == '\\') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                } else if (c == '\n') {
                    // Unterminated string: stop pretending to know the structure.
                    quote = 0;
                }
                continue;
            }
            switch (c) {
                case '"', '\'' -> quote = c;
                case '#' -> lineComment = true;
                case '/' -> {
                    if (i + 1 < source.length()) {
                        char next = source.charAt(i + 1);
                        if (next == '/') {
                            lineComment = true;
                            i++;
                        } else if (next == '*') {
                            blockComment = true;
                            i++;
                        }
                    }
                }
                case '(', '[', '{' -> {
                    depth++;
                    if (depth > max) {
                        max = depth;
                        if (max > stopEarly) {
                            return max;
                        }
                    }
                }
                case ')', ']', '}' -> {
                    if (depth > 0) {
                        depth--;
                    }
                }
                default -> {
                }
            }
        }
        return max;
    }
}
