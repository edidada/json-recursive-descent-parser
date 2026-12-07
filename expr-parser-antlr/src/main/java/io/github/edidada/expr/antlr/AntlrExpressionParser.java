package io.github.edidada.expr.antlr;

import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.ExpressionParser;
import io.github.edidada.expr.core.Parsed;
import io.github.edidada.expr.core.Span;
import io.github.edidada.expr.core.ast.Node;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;

import java.util.ArrayList;
import java.util.List;

/**
 * ANTLR-backed front-end.
 *
 * <p>Both the lexer and the parser get their default console listeners removed and a
 * single collecting listener installed, so syntax errors surface as one structured
 * {@link ExprException} carrying line/column instead of a wall of {@code line 1:5 ...}
 * text on stderr.</p>
 */
public final class AntlrExpressionParser implements ExpressionParser {

    public static final String NAME = "antlr";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Parsed parse(String source) {
        if (source == null) {
            throw ExprException.parse("E_EMPTY", "expression must not be null", Span.NONE, null);
        }
        CollectingErrorListener errors = new CollectingErrorListener(source);

        ExprLexer lexer = new ExprLexer(CharStreams.fromString(source));
        lexer.removeErrorListeners();
        lexer.addErrorListener(errors);

        CommonTokenStream tokens = new CommonTokenStream(lexer);
        ExprParser parser = new ExprParser(tokens);
        parser.removeErrorListeners();
        parser.addErrorListener(errors);

        ExprParser.ProgramContext tree = parser.program();
        if (!errors.isEmpty()) {
            throw errors.first();
        }

        AstBuilder builder = new AstBuilder();
        Node root = tree.accept(builder);
        if (root == null) {
            throw ExprException.parse("E_EMPTY", "empty expression", Span.NONE, source);
        }
        return new Parsed(root, source, name(), builder.spans());
    }

    private static final class CollectingErrorListener extends BaseErrorListener {

        private final String source;
        private final List<ExprException> errors = new ArrayList<>();

        private CollectingErrorListener(String source) {
            this.source = source;
        }

        @Override
        public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line,
                                int charPositionInLine, String msg, RecognitionException e) {
            Span span = Span.of(line, charPositionInLine + 1);
            if (offendingSymbol instanceof Token token && token.getText() != null && !token.getText().isEmpty()) {
                span = Span.of(line, charPositionInLine + 1, token.getText().length());
            }
            errors.add(ExprException.parse("E_SYNTAX", msg, span, source));
        }

        private boolean isEmpty() {
            return errors.isEmpty();
        }

        private ExprException first() {
            return errors.get(0);
        }
    }
}
