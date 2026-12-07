package io.github.edidada.expr.cli;

import io.github.edidada.expr.antlr.AntlrExpressionParser;
import io.github.edidada.expr.core.AstPrinter;
import io.github.edidada.expr.core.Evaluator;
import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.ExpressionParser;
import io.github.edidada.expr.core.Parsed;
import io.github.edidada.expr.core.Values;
import io.github.edidada.expr.recursive.RecursiveDescentExpressionParser;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Command line entry point.
 *
 * <p>The document and the expression go through the same front-end: JEX is a superset of
 * JSON, so {@code --doc} accepts any literal the expression language accepts and the
 * CLI needs no separate JSON reader.</p>
 */
public final class Main {

    private static final String USAGE = """
            jex - query and transform JSON with a small expression language

            Usage:
              jex -e '<expression>' [-d '<json>'] [options]
              jex -f <expression-file> [-D <json-file>] [options]
              echo '<expression>' | jex [options]

            Options:
              -p, --parser <name>     antlr (default) or recursive
              -e, --expr <text>       expression to evaluate
              -f, --expr-file <path>  read the expression from a file (UTF-8)
              -d, --doc <json>        document bound to '$'
              -D, --doc-file <path>   read the document from a file (UTF-8)
                  --ast               print the AST instead of the result
                  --pretty            pretty-print the result
              -h, --help              show this help

            Examples:
              jex -e '$.orders[0].amount * 1.13' -d '{"orders":[{"amount":100}]}'
              jex -e 'let big = $.amount > 500; {id: $.id, big: big}' -d '{"id":7,"amount":900}'
              jex -e '[$.name, len($.tags)]' -p recursive -d '{"name":"x","tags":[1,2]}'
            """;

    private Main() {
    }

    public static void main(String[] args) {
        int code = run(args, System.out, System.err);
        if (code != 0) {
            System.exit(code);
        }
    }

    public static int run(String[] args, PrintStream out, PrintStream err) {
        String parserName = "antlr";
        String expression = null;
        String expressionFile = null;
        String document = null;
        String documentFile = null;
        boolean printAst = false;
        boolean pretty = false;

        try {
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                switch (arg) {
                    case "-h", "--help" -> {
                        out.println(USAGE);
                        return 0;
                    }
                    case "-p", "--parser" -> {
                        if (++i >= args.length) {
                            return usageError(err, "missing value for " + arg);
                        }
                        parserName = args[i];
                    }
                    case "-e", "--expr" -> {
                        if (++i >= args.length) {
                            return usageError(err, "missing value for " + arg);
                        }
                        expression = args[i];
                    }
                    case "-f", "--expr-file" -> {
                        if (++i >= args.length) {
                            return usageError(err, "missing value for " + arg);
                        }
                        expressionFile = args[i];
                    }
                    case "-d", "--doc" -> {
                        if (++i >= args.length) {
                            return usageError(err, "missing value for " + arg);
                        }
                        document = args[i];
                    }
                    case "-D", "--doc-file" -> {
                        if (++i >= args.length) {
                            return usageError(err, "missing value for " + arg);
                        }
                        documentFile = args[i];
                    }
                    case "--ast" -> printAst = true;
                    case "--pretty" -> pretty = true;
                    default -> {
                        return usageError(err, "unknown option '" + arg + "'");
                    }
                }
            }

            ExpressionParser parser;
            switch (parserName) {
                case "antlr" -> parser = new AntlrExpressionParser();
                case "recursive", "rd" -> parser = new RecursiveDescentExpressionParser();
                default -> {
                    return usageError(err, "unknown parser '" + parserName + "' (expected antlr or recursive)");
                }
            }

            if (expressionFile != null) {
                expression = Files.readString(Path.of(expressionFile), StandardCharsets.UTF_8);
            }
            if (documentFile != null) {
                document = Files.readString(Path.of(documentFile), StandardCharsets.UTF_8);
            }
            if (expression == null) {
                expression = new String(System.in.readAllBytes(), StandardCharsets.UTF_8);
            }
            if (expression.isBlank()) {
                return usageError(err, "no expression given");
            }

            Object root = null;
            if (document != null && !document.isBlank()) {
                root = Evaluator.evaluate(parser.parse(document), null);
            }

            Parsed parsed = parser.parse(expression);
            if (printAst) {
                out.print(AstPrinter.print(parsed.root()));
                return 0;
            }

            Object result = Evaluator.evaluate(parsed, root);
            out.println(pretty ? Values.toPrettyJson(result) : Values.toJson(result));
            return 0;
        } catch (ExprException e) {
            err.println(e.render());
            return 2;
        } catch (IOException e) {
            err.println("E_IO: " + e.getMessage());
            return 2;
        } catch (RuntimeException e) {
            err.println("E_INTERNAL: " + e);
            return 3;
        }
    }

    private static int usageError(PrintStream err, String message) {
        err.println(message);
        err.println();
        err.println(USAGE);
        return 1;
    }
}
