package io.github.edidada.expr.recursive;

import io.github.edidada.expr.core.AstGuard;
import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.ExpressionParser;
import io.github.edidada.expr.core.Limits;
import io.github.edidada.expr.core.Literals;
import io.github.edidada.expr.core.Numbers;
import io.github.edidada.expr.core.Parsed;
import io.github.edidada.expr.core.SourceGuard;
import io.github.edidada.expr.core.Span;
import io.github.edidada.expr.core.ast.Node;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The original hand-written recursive-descent parser, kept as the reference implementation.
 *
 * <p>One method per precedence level, lowest first. That is deliberately the most
 * readable shape, and exactly the shape that becomes a maintenance problem once the
 * operator table grows: adding a level means touching the chain, and every level is
 * duplicated in the grammar when you move to ANTLR. Comparing the two files side by side
 * is the point of this module.</p>
 *
 * <p><b>Stateless.</b> The public object holds nothing; every {@link #parse} call
 * creates a private {@link Session} that owns the token list, the cursor and the span
 * table. An earlier version kept that state in fields, which made a shared instance
 * corrupt itself under concurrency — and the class was already being used as a
 * stateless component (see {@code Workloads}).</p>
 */
public final class RecursiveDescentExpressionParser implements ExpressionParser {

    public static final String NAME = "recursive";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Parsed parse(String source, Limits limits) {
        String text = source == null ? "" : source;
        try {
            SourceGuard.check(text, limits);
            return new Session(text, limits).parse();
        } catch (StackOverflowError error) {
            throw ExprException.parse("E_DEPTH", "expression is too deeply nested to parse",
                    Span.NONE, text);
        }
    }

    /** All per-parse state. One instance per call, never shared. */
    private static final class Session {

        private final String source;
        private final Limits limits;
        private final Map<Node, Span> spans = new IdentityHashMap<>();
        private List<Token> tokens = List.of();
        private Token last;
        private int position;

        private Session(String source, Limits limits) {
            this.source = source;
            this.limits = limits;
        }

        private Parsed parse() {
            this.tokens = new Lexer(source).tokenize();
            Node root = let();
            Token trailing = peek();
            if (!trailing.is(TokenType.EOF)) {
                throw error("E_SYNTAX", "unexpected token '" + trailing.text() + "'", trailing);
            }
            AstGuard.check(root, limits, source, spans);
            return new Parsed(root, source, NAME, spans);
        }

        // --------------------------------------------------- precedence chain

        /** {@code let x = e; body} */
        private Node let() {
            Token start = peek();
            if (match(TokenType.LET)) {
                Token name = expect(TokenType.IDENT, "a variable name after 'let'");
                expect(TokenType.ASSIGN, "'='");
                Node binding = let();
                expect(TokenType.SEMI, "';'");
                Node body = let();
                return node(new Node.Let(name.text(), binding, body), start);
            }
            return conditional();
        }

        /** {@code cond ? whenTrue : whenFalse}, right associative. */
        private Node conditional() {
            Token start = peek();
            Node condition = coalesce();
            if (match(TokenType.QUESTION)) {
                Node whenTrue = let();
                expect(TokenType.COLON, "':'");
                Node whenFalse = let();
                return node(new Node.Conditional(condition, whenTrue, whenFalse), start);
            }
            return condition;
        }

        private Node coalesce() {
            Token start = peek();
            Node left = or();
            while (match(TokenType.COALESCE)) {
                Node right = or();
                left = node(new Node.Coalesce(left, right), start);
            }
            return left;
        }

        private Node or() {
            Token start = peek();
            Node left = and();
            while (match(TokenType.OR)) {
                Node right = and();
                left = node(new Node.Binary(Node.BinaryOp.OR, left, right), start);
            }
            return left;
        }

        private Node and() {
            Token start = peek();
            Node left = membership();
            while (match(TokenType.AND)) {
                Node right = membership();
                left = node(new Node.Binary(Node.BinaryOp.AND, left, right), start);
            }
            return left;
        }

        private Node membership() {
            Token start = peek();
            Node left = regex();
            while (match(TokenType.IN)) {
                Node right = regex();
                left = node(new Node.Binary(Node.BinaryOp.IN, left, right), start);
            }
            return left;
        }

        private Node regex() {
            Token start = peek();
            Node left = equality();
            while (true) {
                Node.BinaryOp op;
                if (match(TokenType.MATCH)) {
                    op = Node.BinaryOp.MATCH;
                } else if (match(TokenType.NOT_MATCH)) {
                    op = Node.BinaryOp.NOT_MATCH;
                } else {
                    return left;
                }
                Node right = equality();
                left = node(new Node.Binary(op, left, right), start);
            }
        }

        private Node equality() {
            Token start = peek();
            Node left = relational();
            while (true) {
                Node.BinaryOp op;
                if (match(TokenType.EQ)) {
                    op = Node.BinaryOp.EQ;
                } else if (match(TokenType.NE)) {
                    op = Node.BinaryOp.NE;
                } else {
                    return left;
                }
                Node right = relational();
                left = node(new Node.Binary(op, left, right), start);
            }
        }

        private Node relational() {
            Token start = peek();
            Node left = additive();
            while (true) {
                Node.BinaryOp op;
                if (match(TokenType.LT)) {
                    op = Node.BinaryOp.LT;
                } else if (match(TokenType.LE)) {
                    op = Node.BinaryOp.LE;
                } else if (match(TokenType.GT)) {
                    op = Node.BinaryOp.GT;
                } else if (match(TokenType.GE)) {
                    op = Node.BinaryOp.GE;
                } else {
                    return left;
                }
                Node right = additive();
                left = node(new Node.Binary(op, left, right), start);
            }
        }

        private Node additive() {
            Token start = peek();
            Node left = multiplicative();
            while (true) {
                Node.BinaryOp op;
                if (match(TokenType.PLUS)) {
                    op = Node.BinaryOp.ADD;
                } else if (match(TokenType.MINUS)) {
                    op = Node.BinaryOp.SUB;
                } else {
                    return left;
                }
                Node right = multiplicative();
                left = node(new Node.Binary(op, left, right), start);
            }
        }

        private Node multiplicative() {
            Token start = peek();
            Node left = unary();
            while (true) {
                Node.BinaryOp op;
                if (match(TokenType.STAR)) {
                    op = Node.BinaryOp.MUL;
                } else if (match(TokenType.SLASH)) {
                    op = Node.BinaryOp.DIV;
                } else if (match(TokenType.PERCENT)) {
                    op = Node.BinaryOp.MOD;
                } else {
                    return left;
                }
                Node right = unary();
                left = node(new Node.Binary(op, left, right), start);
            }
        }

        private Node unary() {
            Token start = peek();
            if (match(TokenType.BANG)) {
                return node(new Node.Unary(Node.UnaryOp.NOT, unary()), start);
            }
            if (match(TokenType.MINUS)) {
                return node(new Node.Unary(Node.UnaryOp.NEG, unary()), start);
            }
            return postfix();
        }

        /** Field access, indexing and the {@code is [not] null} postfix, tightest binding. */
        private Node postfix() {
            Token start = peek();
            Node node = primary();
            while (true) {
                if (match(TokenType.DOT)) {
                    Token field = expect(TokenType.IDENT, "a field name after '.'");
                    node = node(new Node.Field(node, field.text()), start);
                } else if (match(TokenType.LBRACKET)) {
                    Node index = let();
                    expect(TokenType.RBRACKET, "']'");
                    node = node(new Node.Index(node, index), start);
                } else if (match(TokenType.IS)) {
                    boolean negated = match(TokenType.NOT);
                    expect(TokenType.NULL, "'null' after 'is'");
                    node = node(new Node.NullCheck(node, negated), start);
                } else {
                    return node;
                }
            }
        }

        private Node primary() {
            Token token = peek();
            switch (token.type()) {
                case NUMBER -> {
                    advance();
                    return node(new Node.Literal(number(token)), token);
                }
                case STRING -> {
                    advance();
                    return node(new Node.Literal(Literals.string(token.text())), token);
                }
                case TRUE -> {
                    advance();
                    return node(new Node.Literal(Boolean.TRUE), token);
                }
                case FALSE -> {
                    advance();
                    return node(new Node.Literal(Boolean.FALSE), token);
                }
                case NULL -> {
                    advance();
                    return node(new Node.Literal(null), token);
                }
                case ROOT -> {
                    advance();
                    return node(new Node.RootRef(), token);
                }
                case IDENT -> {
                    advance();
                    if (match(TokenType.LPAREN)) {
                        List<Node> arguments = new ArrayList<>();
                        if (!check(TokenType.RPAREN)) {
                            do {
                                arguments.add(let());
                            } while (match(TokenType.COMMA));
                        }
                        expect(TokenType.RPAREN, "')'");
                        return node(new Node.Call(token.text(), arguments), token);
                    }
                    return node(new Node.Identifier(token.text()), token);
                }
                case LPAREN -> {
                    advance();
                    Node inner = let();
                    expect(TokenType.RPAREN, "')'");
                    return inner;
                }
                case LBRACKET -> {
                    return arrayLiteral(token);
                }
                case LBRACE -> {
                    return objectLiteral(token);
                }
                default -> throw error("E_SYNTAX", "unexpected token '" + token.text() + "'", token);
            }
        }

        private Node arrayLiteral(Token start) {
            advance();
            List<Node> elements = new ArrayList<>();
            if (!check(TokenType.RBRACKET)) {
                do {
                    elements.add(let());
                } while (match(TokenType.COMMA));
            }
            expect(TokenType.RBRACKET, "']'");
            return node(new Node.ArrayLiteral(elements), start);
        }

        private Node objectLiteral(Token start) {
            advance();
            List<Node.ObjectEntry> entries = new ArrayList<>();
            if (!check(TokenType.RBRACE)) {
                do {
                    Token keyToken = peek();
                    String key;
                    if (keyToken.is(TokenType.STRING)) {
                        advance();
                        key = Literals.string(keyToken.text());
                    } else if (keyToken.is(TokenType.IDENT)) {
                        advance();
                        key = keyToken.text();
                    } else {
                        throw error("E_SYNTAX", "expected a property name but found '" + keyToken.text() + "'",
                                keyToken);
                    }
                    expect(TokenType.COLON, "':'");
                    entries.add(new Node.ObjectEntry(key, let()));
                } while (match(TokenType.COMMA));
            }
            expect(TokenType.RBRACE, "'}'");
            return node(new Node.ObjectLiteral(entries), start);
        }

        private Object number(Token token) {
            try {
                return Numbers.literal(token.text(), limits);
            } catch (Numbers.NumberRangeException e) {
                throw error("E_NUMBER_RANGE", e.getMessage(), token);
            }
        }

        // ----------------------------------------------------------- cursor ---

        private Token peek() {
            return tokens.get(position);
        }

        private boolean check(TokenType type) {
            return peek().is(type);
        }

        private boolean match(TokenType type) {
            if (!check(type)) {
                return false;
            }
            advance();
            return true;
        }

        private Token advance() {
            Token token = tokens.get(position);
            if (token.type() != TokenType.EOF) {
                position++;
                last = token;
            }
            return token;
        }

        private Token expect(TokenType type, String what) {
            if (!check(type)) {
                Token found = peek();
                throw error("E_SYNTAX", "expected " + what + " but found '" + found.text() + "'", found);
            }
            return advance();
        }

        private <T extends Node> T node(T node, Token start) {
            int from = start.offset();
            int to = last == null ? from : last.offset() + last.text().length();
            spans.put(node, Span.of(start.line(), start.column(), Math.max(to - from, 1)));
            return node;
        }

        private ExprException error(String code, String message, Token token) {
            return ExprException.parse(code, message, token.span(), source);
        }
    }
}
