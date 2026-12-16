package io.github.edidada.expr.document;

import io.github.edidada.expr.core.Limits;
import io.github.edidada.expr.core.Span;
import org.tomlj.Toml;
import org.tomlj.TomlArray;
import org.tomlj.TomlParseError;
import org.tomlj.TomlParseOptions;
import org.tomlj.TomlParseResult;
import org.tomlj.TomlPosition;
import org.tomlj.TomlTable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Mapping from TOML to the JEX value model. */
final class TomlDocuments {

    private TomlDocuments() {
    }

    static Object parse(String source, Limits limits) {
        TomlParseOptions options = TomlParseOptions.defaults()
                .withMaxNestingDepth(Math.max(1, limits.maxNestingDepth()));
        TomlParseResult result = Toml.parse(source, options);
        if (result.hasErrors()) {
            TomlParseError first = result.errors().get(0);
            TomlPosition position = first.position();
            Span span = position == null
                    ? Span.NONE
                    : DocumentErrors.spanFromLineColumn(position.line(), position.column());
            String message = first.getMessage() == null ? first.toString() : first.getMessage();
            String lower = message == null ? "" : message.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("nesting") || lower.contains("nested")) {
                throw DocumentErrors.limit(message, source);
            }
            throw DocumentErrors.syntax(DocumentErrors.normalizeLineEndings(message), span, source);
        }
        Converter converter = new Converter(limits, source);
        return converter.convert(result, 1);
    }

    private static final class Converter {

        private final Limits limits;
        private final String source;
        private int produced;

        Converter(Limits limits, String source) {
            this.limits = limits;
            this.source = source;
        }

        Object convert(Object value, int depth) {
            if (depth > limits.maxNestingDepth()) {
                throw DocumentErrors.limit(
                        "TOML is nested more than " + limits.maxNestingDepth() + " levels deep", source);
            }
            if (++produced > limits.maxNodes()) {
                throw DocumentErrors.limit("TOML document has more than " + limits.maxNodes() + " values", source);
            }
            if (value == null || value instanceof String || value instanceof Boolean) {
                return value;
            }
            if (value instanceof Long || value instanceof Integer) {
                return BigDecimal.valueOf(((Number) value).longValue());
            }
            if (value instanceof Short || value instanceof Byte) {
                return BigDecimal.valueOf(((Number) value).longValue());
            }
            if (value instanceof BigInteger bigInteger) {
                return new BigDecimal(bigInteger);
            }
            if (value instanceof BigDecimal decimal) {
                return decimal;
            }
            if (value instanceof Double number) {
                if (!Double.isFinite(number)) {
                    throw DocumentErrors.syntax("TOML number must be finite, found " + number, null, source);
                }
                return BigDecimal.valueOf(number);
            }
            if (value instanceof Float number) {
                if (!Float.isFinite(number)) {
                    throw DocumentErrors.syntax("TOML number must be finite, found " + number, null, source);
                }
                return new BigDecimal(Float.toString(number));
            }
            if (value instanceof TomlTable table) {
                Map<String, Object> map = new LinkedHashMap<>();
                for (Map.Entry<String, Object> entry : table.entrySet()) {
                    map.put(entry.getKey(), convert(entry.getValue(), depth + 1));
                }
                return map;
            }
            if (value instanceof TomlArray array) {
                List<Object> list = new ArrayList<>(array.size());
                for (int i = 0; i < array.size(); i++) {
                    list.add(convert(array.get(i), depth + 1));
                }
                return list;
            }
            if (value instanceof OffsetDateTime || value instanceof LocalDateTime
                    || value instanceof LocalDate || value instanceof LocalTime) {
                return value.toString();
            }
            throw DocumentErrors.type("unsupported TOML value type: " + DocumentErrors.describeType(value), source);
        }
    }
}