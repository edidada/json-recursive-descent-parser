package io.github.edidada.expr.recursive;

/**
 * Terminal kinds produced by {@link Lexer}. Kept flat so the parser can switch on it.
 */
public enum TokenType {
    NUMBER,
    STRING,
    IDENT,
    ROOT,

    LET,
    IN,
    IS,
    NOT,
    NULL,
    TRUE,
    FALSE,

    EQ,
    NE,
    LE,
    GE,
    LT,
    GT,
    MATCH,
    NOT_MATCH,
    AND,
    OR,
    COALESCE,
    ASSIGN,
    QUESTION,
    COLON,
    PLUS,
    MINUS,
    STAR,
    SLASH,
    PERCENT,
    BANG,

    LPAREN,
    RPAREN,
    LBRACKET,
    RBRACKET,
    LBRACE,
    RBRACE,
    COMMA,
    DOT,
    SEMI,

    EOF
}
