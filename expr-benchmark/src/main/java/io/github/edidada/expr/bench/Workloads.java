package io.github.edidada.expr.bench;

import io.github.edidada.expr.antlr.AntlrExpressionParser;
import io.github.edidada.expr.core.Evaluator;
import io.github.edidada.expr.core.ExpressionParser;
import io.github.edidada.expr.recursive.RecursiveDescentExpressionParser;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Shared fixtures for the benchmarks.
 *
 * <p>Every benchmark reads the same documents and the same expression texts, so the
 * numbers from different layers are directly comparable: parsing {@code navigation} in
 * {@link ParseBenchmark} and running it through {@link PipelineBenchmark} differ only by
 * the evaluation step in between.</p>
 */
public final class Workloads {

    private Workloads() {
    }

    public static final ExpressionParser ANTLR = new AntlrExpressionParser();
    public static final ExpressionParser RECURSIVE = new RecursiveDescentExpressionParser();

    /**
     * Four expression shapes, from a bare arithmetic formula to a {@code let} bound
     * conditional that builds an object.
     *
     * <p>They differ in how much work lands on the lexer, on the parser's precedence
     * chain and on the evaluator, which is what makes the per-layer split informative.</p>
     */
    public static final Map<String, String> EXPRESSIONS = expressions();

    private static Map<String, String> expressions() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("arithmetic", "1 + 2 * 3 - 4 / 2 % 3");
        map.put("navigation",
                "$.orders[7].lines[3].amount * $.orders[7].lines[3].qty"
                        + " + $.orders[7].customer.level");
        map.put("functions",
                "let bucket = $.orders[0].lines;"
                        + " {count: len(bucket), total: sum([1, 2, 3, 4, 5]),"
                        + " label: upper($.orders[0].customer.name)}");
        map.put("conditional",
                "let big = $.orders[3].total > 5000;"
                        + " big ? {id: $.orders[3].id, tier: \"gold\", score: $.orders[3].total * 1.13}"
                        + " : {id: $.orders[3].id, tier: \"std\", score: 0}");
        return Map.copyOf(map);
    }

    /** A document that is already in the runtime value model. */
    public static final Object DOCUMENT = parseDocument();

    private static Object parseDocument() {
        // JEX is a superset of JSON, so the CLI and the benchmarks both read documents
        // through the same expression front-end.
        return Evaluator.evaluate(ANTLR.parse(documentText(20, 5)), null);
    }

    /**
     * Builds a realistic sales order document: N orders, each with a customer, a total and
     * M order lines.
     */
    static String documentText(int orders, int lines) {
        StringBuilder sb = new StringBuilder(orders * lines * 64);
        sb.append("{\"tenant\":\"acme\",\"orders\":[");
        for (int o = 0; o < orders; o++) {
            if (o > 0) {
                sb.append(',');
            }
            sb.append("{\"id\":").append(1000 + o)
                    .append(",\"customer\":{\"name\":\"Customer").append(o)
                    .append("\",\"level\":").append(o % 5 + 1).append('}')
                    .append(",\"total\":").append(1200 + o * 137)
                    .append(",\"lines\":[");
            for (int l = 0; l < lines; l++) {
                if (l > 0) {
                    sb.append(',');
                }
                sb.append("{\"sku\":\"SKU-").append(o).append('-').append(l).append('"')
                        .append(",\"amount\":").append(100 + o * 3 + l).append(".50")
                        .append(",\"qty\":").append(l + 1).append('}');
            }
            sb.append("]}");
        }
        sb.append("]}");
        return sb.toString();
    }
}