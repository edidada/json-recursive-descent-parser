package io.github.edidada.expr.recursive;

import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.Span;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Hand-written scanner: single pass, tracks line/column, produces a flat token list.
 *
 * <p>Two-character operators are matched before their one-character prefixes, which is
 * the hand-rolled equivalent of ANTLR's maximal-munch rule. Keywords are looked up in a
 * fixed map, equivalent to declaring them before {@code ID} in the grammar.</p>
 */
final class Lexer {

    private static final Map<String, TokenType> KEYWORDS = new LinkedHashMap<>();

    static {
        KEYWORDS.put("let", TokenType.LET);
        KEYWORDS.put("in", TokenType.IN);
        KEYWORDS.put("is", TokenType.IS);
        KEYWORDS.put("not", TokenType.NOT);
        KEYWORDS.put("null", TokenType.NULL);
        KEYWORDS.put("true", TokenType.TRUE);
        KEYWORDS.put("false", TokenType.FALSE);
    }

    private final String source;
    private final int length;
    private final List<Token> tokens = new ArrayList<>();
    private int index;
    private int line = 1;
    private int column = 1;

    Lexer(String source) {
        this.source = source == null ? "" : source;
        this.length = this.source.length();
    }

    List<Token> tokenize() {
        while (index < length) {
            char c = source.charAt(index);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '\u000B' || c == '\u000C') {
                advance();
            } else if (c == '#' || (c == '/' && peek(1) == '/')) {
                skipLineComment();
            } else if (c == '/' && peek(1) == '*') {
                skipBlockComment();
            } else if (isDigit(c)) {
                number();
            } else if (c == '"' || c == '\'') {
                string();
            } else if (isIdentStart(c)) {
                identifier();
            } else {
                operatorOrPunctuation(c);
            }
        }
        tokens.add(new Token(TokenType.EOF, "<eof>", line, column, index));
        return tokens;
    }

    // ------------------------------------------------------------- scanners ---

    private void skipLineComment() {
        while (index < length && source.charAt(index) != '\n') {
            advance();
        }
    }

    private void skipBlockComment() {
        int startLine = line;
        int startColumn = column;
        advance();
        advance();
        while (index < length) {
            if (source.charAt(index) == '*' && peek(1) == '/') {
                advance();
                advance();
                return;
            }
            advance();
        }
        throw ExprException.parse("E_LEX", "unterminated block comment",
                Span.of(startLine, startColumn, 2), source);
    }

    private void number() {
        int start = index;
        int startLine = line;
        int startColumn = column;
        while (index < length && isDigit(source.charAt(index))) {
            advance();
        }
        if (index + 1 < length && source.charAt(index) == '.' && isDigit(source.charAt(index + 1))) {
            advance();
            while (index < length && isDigit(source.charAt(index))) {
                advance();
            }
        }
        if (index < length && (source.charAt(index) == 'e' || source.charAt(index) == 'E')) {
            int lookahead = index + 1;
            if (lookahead < length && (source.charAt(lookahead) == '+' || source.charAt(lookahead) == '-')) {
                lookahead++;
            }
            if (lookahead < length && isDigit(source.charAt(lookahead))) {
                advance();
                if (source.charAt(index) == '+' || source.charAt(index) == '-') {
                    advance();
                }
                while (index < length && isDigit(source.charAt(index))) {
                    advance();
                }
            }
        }
        add(TokenType.NUMBER, source.substring(start, index), startLine, startColumn, start);
    }

    private void string() {
        int start = index;
        int startLine = line;
        int startColumn = column;
        char quote = source.charAt(index);
        advance();
        while (index < length) {
            char c = source.charAt(index);
            if (c == '\\') {
                advance();
                if (index < length) {
                    advance();
                }
                continue;
            }
            if (c == quote) {
                advance();
                add(TokenType.STRING, source.substring(start, index), startLine, startColumn, start);
                return;
            }
            if (c == '\n') {
                break;
            }
            advance();
        }
        throw ExprException.parse("E_LEX", "unterminated string literal",
                Span.of(startLine, startColumn, Math.max(index - start, 1)), source);
    }

    private void identifier() {
        int start = index;
        int startLine = line;
        int startColumn = column;
        while (index < length && isIdentPart(source.charAt(index))) {
            advance();
        }
        String text = source.substring(start, index);
        TokenType keyword = KEYWORDS.get(text);
        add(keyword == null ? TokenType.IDENT : keyword, text, startLine, startColumn, start);
    }

    private void operatorOrPunctuation(char c) {
        int start = index;
        int startLine = line;
        int startColumn = column;
        char next = peek(1);

        TokenType two = switch (c) {
            case '=' -> next == '=' ? TokenType.EQ : next == '~' ? TokenType.MATCH : null;
            case '!' -> next == '=' ? TokenType.NE : next == '~' ? TokenType.NOT_MATCH : null;
            case '<' -> next == '=' ? TokenType.LE : null;
            case '>' -> next == '=' ? TokenType.GE : null;
            case '&' -> next == '&' ? TokenType.AND : null;
            case '|' -> next == '|' ? TokenType.OR : null;
            case '?' -> next == '?' ? TokenType.COALESCE : null;
            default -> null;
        };
        if (two != null) {
            advance();
            advance();
            add(two, source.substring(start, index), startLine, startColumn, start);
            return;
        }

        TokenType single = switch (c) {
            case '=' -> TokenType.ASSIGN;
            case '<' -> TokenType.LT;
            case '>' -> TokenType.GT;
            case '!' -> TokenType.BANG;
            case '?' -> TokenType.QUESTION;
            case ':' -> TokenType.COLON;
            case '+' -> TokenType.PLUS;
            case '-' -> TokenType.MINUS;
            case '*' -> TokenType.STAR;
            case '/' -> TokenType.SLASH;
            case '%' -> TokenType.PERCENT;
            case '(' -> TokenType.LPAREN;
            case ')' -> TokenType.RPAREN;
            case '[' -> TokenType.LBRACKET;
            case ']' -> TokenType.RBRACKET;
            case '{' -> TokenType.LBRACE;
            case '}' -> TokenType.RBRACE;
            case ',' -> TokenType.COMMA;
            case '.' -> TokenType.DOT;
            case ';' -> TokenType.SEMI;
            case '$' -> TokenType.ROOT;
            default -> null;
        };
        if (single == null) {
            throw ExprException.parse("E_LEX", "unexpected character '" + c + "'",
                    Span.of(startLine, startColumn), source);
        }
        advance();
        add(single, String.valueOf(c), startLine, startColumn, start);
    }

    // -------------------------------------------------------------- helpers ---

    private void add(TokenType type, String text, int tokenLine, int tokenColumn, int tokenOffset) {
        tokens.add(new Token(type, text, tokenLine, tokenColumn, tokenOffset));
    }

    private char peek(int ahead) {
        int at = index + ahead;
        return at < length ? source.charAt(at) : '\0';
    }

    private void advance() {
        if (source.charAt(index) == '\n') {
            line++;
            column = 1;
        } else {
            column++;
        }
        index++;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isIdentStart(char c) {
        return c == '_' || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private static boolean isIdentPart(char c) {
        return isIdentStart(c) || isDigit(c);
    }
}
