package io.github.edidada.expr.document;

import io.github.edidada.expr.antlr.AntlrExpressionParser;
import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.Limits;
import io.github.edidada.expr.core.Program;

/**
 * Parses JSON documents with the ANTLR front-end under the document budget.
 *
 * <p>JSON is a subset of JEX, so a JSON file can contain any document literal the
 * expression language accepts, including comments and trailing commas.</p>
 */
final class JsonDocuments {

    private JsonDocuments() {
    }

    static Object parse(String source, Limits limits) {
        return Program.compile(new AntlrExpressionParser(), source, limits).evaluate(null);
    }
}