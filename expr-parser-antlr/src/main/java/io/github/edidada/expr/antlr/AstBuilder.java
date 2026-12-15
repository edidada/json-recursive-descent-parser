package io.github.edidada.expr.antlr;

import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.Limits;
import io.github.edidada.expr.core.Literals;
import io.github.edidada.expr.core.Numbers;
import io.github.edidada.expr.core.Span;
import io.github.edidada.expr.core.ast.Node;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Maps the ANTLR parse tree onto the shared, parser-independent AST.
 *
 * <p>Keeping this layer separate is what makes the two front-ends interchangeable: the
 * generated {@code ExprParser} is an implementation detail that leaks no further than
 * this class, and every consumer (evaluator, CLI, tests) sees only {@link Node}.</p>
 *
 * <p>Spans cover the whole sub-expression (first token to last token), which is the same
 * convention the hand-written parser uses, so a diagnostic does not change width when
 * the front-end is switched.</p>
 */
public final class AstBuilder extends ExprBaseVisitor<Node> {

    private final Map<Node, Span> spans = new IdentityHashMap<>();
    private final Limits limits;
    private final String source;

    public AstBuilder(Limits limits, String source) {
        this.limits = limits;
        this.source = source;
    }

    public Map<Node, Span> spans() {
        return spans;
    }

    // ------------------------------------------------------------- entry point

    @Override
    public Node visitProgram(ExprParser.ProgramContext ctx) {
        return visit(ctx.expression());
    }

    // -------------------------------------------------------------- expression

    @Override
    public Node visitNullCheckExpr(ExprParser.NullCheckExprContext ctx) {
        return at(new Node.NullCheck(visit(ctx.expression()), ctx.NOT() != null), ctx);
    }

    @Override
    public Node visitUnaryExpr(ExprParser.UnaryExprContext ctx) {
        Node.UnaryOp op = ctx.BANG() != null ? Node.UnaryOp.NOT : Node.UnaryOp.NEG;
        return at(new Node.Unary(op, visit(ctx.expression())), ctx);
    }

    @Override
    public Node visitMultiplicativeExpr(ExprParser.MultiplicativeExprContext ctx) {
        Node.BinaryOp op = ctx.STAR() != null ? Node.BinaryOp.MUL
                : ctx.SLASH() != null ? Node.BinaryOp.DIV
                : Node.BinaryOp.MOD;
        return at(new Node.Binary(op, visit(ctx.expression(0)), visit(ctx.expression(1))), ctx);
    }

    @Override
    public Node visitAdditiveExpr(ExprParser.AdditiveExprContext ctx) {
        Node.BinaryOp op = ctx.PLUS() != null ? Node.BinaryOp.ADD : Node.BinaryOp.SUB;
        return at(new Node.Binary(op, visit(ctx.expression(0)), visit(ctx.expression(1))), ctx);
    }

    @Override
    public Node visitRelationalExpr(ExprParser.RelationalExprContext ctx) {
        Node.BinaryOp op;
        if (ctx.LT() != null) {
            op = Node.BinaryOp.LT;
        } else if (ctx.LE() != null) {
            op = Node.BinaryOp.LE;
        } else if (ctx.GT() != null) {
            op = Node.BinaryOp.GT;
        } else {
            op = Node.BinaryOp.GE;
        }
        return at(new Node.Binary(op, visit(ctx.expression(0)), visit(ctx.expression(1))), ctx);
    }

    @Override
    public Node visitEqualityExpr(ExprParser.EqualityExprContext ctx) {
        Node.BinaryOp op = ctx.EQ() != null ? Node.BinaryOp.EQ : Node.BinaryOp.NE;
        return at(new Node.Binary(op, visit(ctx.expression(0)), visit(ctx.expression(1))), ctx);
    }

    @Override
    public Node visitRegexExpr(ExprParser.RegexExprContext ctx) {
        Node.BinaryOp op = ctx.MATCH() != null ? Node.BinaryOp.MATCH : Node.BinaryOp.NOT_MATCH;
        return at(new Node.Binary(op, visit(ctx.expression(0)), visit(ctx.expression(1))), ctx);
    }

    @Override
    public Node visitMembershipExpr(ExprParser.MembershipExprContext ctx) {
        return at(new Node.Binary(Node.BinaryOp.IN, visit(ctx.expression(0)), visit(ctx.expression(1))), ctx);
    }

    @Override
    public Node visitLogicalAndExpr(ExprParser.LogicalAndExprContext ctx) {
        return at(new Node.Binary(Node.BinaryOp.AND, visit(ctx.expression(0)), visit(ctx.expression(1))), ctx);
    }

    @Override
    public Node visitLogicalOrExpr(ExprParser.LogicalOrExprContext ctx) {
        return at(new Node.Binary(Node.BinaryOp.OR, visit(ctx.expression(0)), visit(ctx.expression(1))), ctx);
    }

    @Override
    public Node visitCoalesceExpr(ExprParser.CoalesceExprContext ctx) {
        return at(new Node.Coalesce(visit(ctx.expression(0)), visit(ctx.expression(1))), ctx);
    }

    @Override
    public Node visitConditionalExpr(ExprParser.ConditionalExprContext ctx) {
        return at(new Node.Conditional(visit(ctx.expression(0)), visit(ctx.expression(1)),
                visit(ctx.expression(2))), ctx);
    }

    @Override
    public Node visitLetExpr(ExprParser.LetExprContext ctx) {
        return at(new Node.Let(ctx.ID().getText(), visit(ctx.expression(0)), visit(ctx.expression(1))), ctx);
    }

    @Override
    public Node visitPrimaryExpression(ExprParser.PrimaryExpressionContext ctx) {
        return visit(ctx.primary());
    }

    // ----------------------------------------------------------------- primary

    @Override
    public Node visitFieldPrimary(ExprParser.FieldPrimaryContext ctx) {
        return at(new Node.Field(visit(ctx.primary()), ctx.ID().getText()), ctx);
    }

    @Override
    public Node visitIndexPrimary(ExprParser.IndexPrimaryContext ctx) {
        return at(new Node.Index(visit(ctx.primary()), visit(ctx.expression())), ctx);
    }

    @Override
    public Node visitLiteralPrimary(ExprParser.LiteralPrimaryContext ctx) {
        return visit(ctx.literal());
    }

    @Override
    public Node visitCallPrimary(ExprParser.CallPrimaryContext ctx) {
        List<Node> args = new ArrayList<>();
        if (ctx.arguments() != null) {
            for (ExprParser.ExpressionContext argument : ctx.arguments().expression()) {
                args.add(visit(argument));
            }
        }
        return at(new Node.Call(ctx.ID().getText(), args), ctx);
    }

    @Override
    public Node visitIdentifierPrimary(ExprParser.IdentifierPrimaryContext ctx) {
        return at(new Node.Identifier(ctx.ID().getText()), ctx);
    }

    @Override
    public Node visitRootPrimary(ExprParser.RootPrimaryContext ctx) {
        return at(new Node.RootRef(), ctx);
    }

    @Override
    public Node visitParenPrimary(ExprParser.ParenPrimaryContext ctx) {
        return visit(ctx.expression());
    }

    @Override
    public Node visitArrayPrimary(ExprParser.ArrayPrimaryContext ctx) {
        return visit(ctx.arrayLiteral());
    }

    @Override
    public Node visitObjectPrimary(ExprParser.ObjectPrimaryContext ctx) {
        return visit(ctx.objectLiteral());
    }

    // ---------------------------------------------------------------- literals

    @Override
    public Node visitLiteral(ExprParser.LiteralContext ctx) {
        Object value;
        if (ctx.STRING() != null) {
            value = Literals.string(ctx.STRING().getText());
        } else if (ctx.NUMBER() != null) {
            try {
                value = Numbers.literal(ctx.NUMBER().getText(), limits);
            } catch (Numbers.NumberRangeException e) {
                throw ExprException.parse("E_NUMBER_RANGE", e.getMessage(), span(ctx), source);
            }
        } else if (ctx.TRUE() != null) {
            value = Boolean.TRUE;
        } else if (ctx.FALSE() != null) {
            value = Boolean.FALSE;
        } else {
            value = null;
        }
        return at(new Node.Literal(value), ctx);
    }

    @Override
    public Node visitArrayLiteral(ExprParser.ArrayLiteralContext ctx) {
        List<Node> elements = new ArrayList<>();
        for (ExprParser.ExpressionContext element : ctx.expression()) {
            elements.add(visit(element));
        }
        return at(new Node.ArrayLiteral(elements), ctx);
    }

    @Override
    public Node visitObjectLiteral(ExprParser.ObjectLiteralContext ctx) {
        List<Node.ObjectEntry> entries = new ArrayList<>();
        for (ExprParser.PairContext pair : ctx.pair()) {
            String key = pair.STRING() != null
                    ? Literals.string(pair.STRING().getText())
                    : pair.ID().getText();
            entries.add(new Node.ObjectEntry(key, visit(pair.expression())));
        }
        return at(new Node.ObjectLiteral(entries), ctx);
    }

    // ----------------------------------------------------------------- helpers

    private <T extends Node> T at(T node, ParserRuleContext ctx) {
        spans.put(node, span(ctx));
        return node;
    }

    private static Span span(ParserRuleContext ctx) {
        Token start = ctx.getStart();
        Token stop = ctx.getStop();
        if (start == null) {
            return Span.NONE;
        }
        int length = stop == null ? 1 : stop.getStopIndex() - start.getStartIndex() + 1;
        return Span.of(start.getLine(), start.getCharPositionInLine() + 1, Math.max(length, 1));
    }
}
