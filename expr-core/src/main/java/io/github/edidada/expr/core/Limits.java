package io.github.edidada.expr.core;

/**
 * The resource budget attached to one parse or one evaluation.
 *
 * <p>JEX is meant to run on expressions and documents that arrive from outside the
 * process: query strings from an HTTP request, rule files uploaded by a tenant, JSON
 * payloads. Without an explicit budget, "how big / how deep / how long" is decided by
 * the caller of the library, and in practice nobody decides. This record makes the
 * decision explicit and defaulted.</p>
 *
 * <p>Two presets cover the two very different inputs the CLI feeds through the same
 * front-end:</p>
 * <ul>
 *   <li>{@link #EXPRESSION}: 8 KiB of source, 128 nesting levels, 20k AST nodes. An
 *       expression is a rule; a rule that needs more than this is generated code, and
 *       should be caught in review, not at runtime.</li>
 *   <li>{@link #DOCUMENT}: 4 MiB, 1M nodes. A document is data, so the ceiling is two
 *       orders of magnitude higher, but still finite.</li>
 * </ul>
 *
 * <p>The numeric guards exist because {@link java.math.BigDecimal} is only cheap while
 * its scale stays small: {@code 1e999999999} is a legal 11-character literal, and
 * {@link java.math.BigDecimal#toPlainString()} on it asks the JVM for a gigabyte of
 * text. {@code maxNumberPrecision} and {@code maxNumberScale} reject that class of
 * input at the point where the value is created.</p>
 */
public record Limits(
        int maxSourceLength,
        int maxNestingDepth,
        int maxAstDepth,
        int maxNodes,
        int maxEvalSteps,
        int maxNumberPrecision,
        int maxNumberScale,
        int maxPatternLength,
        int maxRegexReads) {

    /** A rule/expression that arrives from a request or a config file. */
    public static final Limits EXPRESSION =
            new Limits(8 * 1024, 128, 512, 20_000, 500_000, 512, 512, 512, 200_000);

    /** A JSON payload bound to {@code $}. Same code path, two orders of magnitude larger. */
    public static final Limits DOCUMENT =
            new Limits(4 * 1024 * 1024, 256, 1_024, 1_000_000, 5_000_000, 512, 512, 512, 1_000_000);

    public Limits {
        requirePositive(maxSourceLength, "maxSourceLength");
        requirePositive(maxNestingDepth, "maxNestingDepth");
        requirePositive(maxAstDepth, "maxAstDepth");
        requirePositive(maxNodes, "maxNodes");
        requirePositive(maxEvalSteps, "maxEvalSteps");
        requirePositive(maxNumberPrecision, "maxNumberPrecision");
        requirePositive(maxNumberScale, "maxNumberScale");
        requirePositive(maxPatternLength, "maxPatternLength");
        requirePositive(maxRegexReads, "maxRegexReads");
    }

    /** The default budget for an expression. */
    public static Limits defaults() {
        return EXPRESSION;
    }

    /** Same numbers, shorter source ceiling: used by the tests that build huge inputs on purpose. */
    public Limits withMaxSourceLength(int characters) {
        return new Limits(characters, maxNestingDepth, maxAstDepth, maxNodes, maxEvalSteps,
                maxNumberPrecision, maxNumberScale, maxPatternLength, maxRegexReads);
    }

    public Limits withMaxNodes(int nodes) {
        return new Limits(maxSourceLength, maxNestingDepth, maxAstDepth, nodes, maxEvalSteps,
                maxNumberPrecision, maxNumberScale, maxPatternLength, maxRegexReads);
    }

    public Limits withMaxAstDepth(int depth) {
        return new Limits(maxSourceLength, maxNestingDepth, depth, maxNodes, maxEvalSteps,
                maxNumberPrecision, maxNumberScale, maxPatternLength, maxRegexReads);
    }

    public Limits withMaxNestingDepth(int depth) {
        return new Limits(maxSourceLength, depth, maxAstDepth, maxNodes, maxEvalSteps,
                maxNumberPrecision, maxNumberScale, maxPatternLength, maxRegexReads);
    }

    public Limits withMaxEvalSteps(int steps) {
        return new Limits(maxSourceLength, maxNestingDepth, maxAstDepth, maxNodes, steps,
                maxNumberPrecision, maxNumberScale, maxPatternLength, maxRegexReads);
    }

    public Limits withMaxRegexReads(int reads) {
        return new Limits(maxSourceLength, maxNestingDepth, maxAstDepth, maxNodes, maxEvalSteps,
                maxNumberPrecision, maxNumberScale, maxPatternLength, reads);
    }

    public Limits withMaxNumberScale(int scale) {
        return new Limits(maxSourceLength, maxNestingDepth, maxAstDepth, maxNodes, maxEvalSteps,
                maxNumberPrecision, scale, maxPatternLength, maxRegexReads);
    }

    private static void requirePositive(int value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive, got " + value);
        }
    }
}
