package io.github.edidada.expr.cli;

import io.github.edidada.expr.antlr.AntlrExpressionParser;
import io.github.edidada.expr.core.AstPrinter;
import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.ExpressionParser;
import io.github.edidada.expr.core.Limits;
import io.github.edidada.expr.core.Program;
import io.github.edidada.expr.core.Span;
import io.github.edidada.expr.core.Values;
import io.github.edidada.expr.document.Documents;
import io.github.edidada.expr.recursive.RecursiveDescentExpressionParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Command line entry point.
 *
 * <p>The inline document and the expression go through the same front-end: JEX is a
 * superset of JSON. {@code --doc-file} chooses a document reader by file suffix:
 * {@code .xml}, {@code .toml}, {@code .yml}/{@code .yaml}, and JSON for everything else.</p>
 */
public final class Main {

    private static final String USAGE = """
            jex - query and transform JSON with a small expression language

            Usage:
              jex -e '<expression>' [-d '<json>'] [options]
              jex -f <expression-file> [-D <document-file>] [options]
              echo '<expression>' | jex [options]

            Options:
              -p, --parser <name>     antlr (default) or recursive
              -e, --expr <text>       expression to evaluate
              -f, --expr-file <path>  read the expression from a file (UTF-8)
              -d, --doc <json>        inline JSON/JEX document bound to '$'
              -D, --doc-file <path>   read document from a file (UTF-8); .xml .toml .yml .yaml or JSON
                  --ast               print the AST instead of the result
                  --pretty            pretty-print the result
              -h, --help              show this help

            Examples:
              jex -e '$.orders[0].amount * 1.13' -d '{"orders":[{"amount":100}]}'
              jex -e '$.order.lines.line[0].sku' -D order.xml
              jex -e '$.server.port' -D config.toml
              jex -e '$.service.name' -D config.yml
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
                expression = readFile(Path.of(expressionFile), Limits.EXPRESSION);
            }
            if (expression == null) {
                expression = read(System.in, Limits.EXPRESSION);
            }
            if (expression.isBlank()) {
                return usageError(err, "no expression given");
            }

            Object root = null;
            if (documentFile != null) {
                root = Documents.load(Path.of(documentFile), Limits.DOCUMENT);
            } else if (document != null && !document.isBlank()) {
                // A document is data, not a rule: same front-end, much larger budget.
                root = Program.compile(parser, document, Limits.DOCUMENT).evaluate(null);
            }

            Program program = Program.compile(parser, expression, Limits.EXPRESSION);
            if (printAst) {
                out.print(AstPrinter.print(program.ast()));
                return 0;
            }

            Object result = program.evaluate(root);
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

    private static String readFile(Path path, Limits limits) throws IOException {
        try (InputStream in = Files.newInputStream(path)) {
            return read(in, limits);
        }
    }

    /**
     * Reads at most {@code limits.maxSourceLength()} bytes. The CLI used to call
     * {@code readAllBytes()} and {@code readString()}, which accept whatever the caller
     * (or a pipe) sends; the limit is part of the same budget as the parse itself.
     */
    private static String read(InputStream in, Limits limits) throws IOException {
        byte[] data = in.readNBytes(limits.maxSourceLength() + 1);
        if (data.length > limits.maxSourceLength()) {
            throw ExprException.parse("E_LIMIT", "input is larger than "
                    + limits.maxSourceLength() + " bytes", Span.NONE, null);
        }
        return new String(data, StandardCharsets.UTF_8);
    }

    private static int usageError(PrintStream err, String message) {
        err.println(message);
        err.println();
        err.println(USAGE);
        return 1;
    }
}
