package io.github.edidada.expr.core;

import io.github.edidada.expr.core.ast.Node;

import java.util.Map;

/**
 * A compiled expression: parse once, evaluate many times, share across threads.
 *
 * <p>This is the shape a rule engine actually needs. {@link Parsed} is immutable, the
 * {@link Evaluator} is per-call, and the budget travels with the program — so one
 * instance can serve concurrent requests without synchronization, and the AST is built
 * once instead of once per record. It also gives the CLI and the benchmarks a single
 * entry point instead of "parse, then remember to call the static evaluator".</p>
 */
public final class Program {

    private final Parsed parsed;
    private final Limits limits;

    private Program(Parsed parsed, Limits limits) {
        this.parsed = parsed;
        this.limits = limits;
    }

    /** Compiles with {@link Limits#EXPRESSION}. */
    public static Program compile(ExpressionParser parser, String source) {
        return compile(parser, source, Limits.EXPRESSION);
    }

    public static Program compile(ExpressionParser parser, String source, Limits limits) {
        try {
            return new Program(parser.parse(source, limits), limits);
        } catch (StackOverflowError error) {
            throw ExprException.parse("E_DEPTH", "expression is too deeply nested to parse",
                    Span.NONE, source);
        }
    }

    public Object evaluate(Object document) {
        return evaluate(document, Map.of());
    }

    public Object evaluate(Object document, Map<String, Object> variables) {
        return Evaluator.evaluate(parsed, document, variables, limits);
    }

    public Node ast() {
        return parsed.root();
    }

    public Parsed parsed() {
        return parsed;
    }

    public String source() {
        return parsed.source();
    }

    public String parserName() {
        return parsed.parserName();
    }

    public Limits limits() {
        return limits;
    }
}
