package io.github.edidada.expr.core;

import java.math.BigDecimal;

/**
 * Lexeme decoding shared by both front-ends so that {@code "a\nb"} produces exactly
 * the same AST regardless of who parsed it.
 */
public final class Literals {

    private Literals() {
    }

    public static BigDecimal number(String text) {
        return new BigDecimal(text);
    }

    /**
     * Decodes a quoted literal, including its surrounding quotes.
     */
    public static String string(String rawLiteral) {
        if (rawLiteral == null || rawLiteral.length() < 2) {
            throw new IllegalArgumentException("not a string literal: " + rawLiteral);
        }
        char quote = rawLiteral.charAt(0);
        int end = rawLiteral.length();
        if (rawLiteral.charAt(end - 1) == quote) {
            end--;
        }
        StringBuilder out = new StringBuilder(end - 1);
        for (int i = 1; i < end; i++) {
            char c = rawLiteral.charAt(i);
            if (c != '\\') {
                out.append(c);
                continue;
            }
            i++;
            if (i >= end) {
                throw new IllegalArgumentException("dangling escape in string literal");
            }
            char esc = rawLiteral.charAt(i);
            switch (esc) {
                case '"' -> out.append('"');
                case '\'' -> out.append('\'');
                case '\\' -> out.append('\\');
                case '/' -> out.append('/');
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 't' -> out.append('\t');
                case 'u' -> {
                    if (i + 5 > rawLiteral.length()) {
                        throw new IllegalArgumentException("truncated unicode escape");
                    }
                    String hex = rawLiteral.substring(i + 1, i + 5);
                    out.append((char) Integer.parseInt(hex, 16));
                    i += 4;
                }
                default -> throw new IllegalArgumentException("unknown escape \\" + esc);
            }
        }
        return out.toString();
    }
}
