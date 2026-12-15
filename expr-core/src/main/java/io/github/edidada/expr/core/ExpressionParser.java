package io.github.edidada.expr.core;

/**
 * Front-end contract. Implementations turn source text into the shared AST.
 *
 * <p>Implementations are required to be <b>stateless</b>: every call may run on a
 * different thread with a different budget, and the same instance may be shared as a
 * singleton. All per-parse state belongs to the call, not to the object.</p>
 */
public interface ExpressionParser {

    /** Stable identifier used by the CLI ({@code antlr}, {@code recursive}). */
    String name();

    /**
     * Parses with {@link Limits#EXPRESSION}.
     *
     * @throws ExprException with {@link ExprException.Phase#PARSE} on invalid input
     */
    default Parsed parse(String source) {
        return parse(source, Limits.EXPRESSION);
    }

    /**
     * Parses under an explicit budget.
     *
     * @throws ExprException with {@link ExprException.Phase#PARSE} on invalid or oversized input
     */
    Parsed parse(String source, Limits limits);
}
