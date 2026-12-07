package io.github.edidada.expr.core;

/**
 * Front-end contract. Implementations turn source text into the shared AST.
 */
public interface ExpressionParser {

    /** Stable identifier used by the CLI ({@code antlr}, {@code recursive}). */
    String name();

    /**
     * @throws ExprException with {@link ExprException.Phase#PARSE} on invalid input
     */
    Parsed parse(String source);
}
