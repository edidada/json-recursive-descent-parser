package io.github.edidada.expr.document;

import io.github.edidada.expr.core.Limits;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.Mark;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.representer.Representer;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Mapping from YAML to the JEX value model using SnakeYAML's SafeConstructor. */
final class YamlDocuments {

    /** Collection aliases are allowed (anchors are a YAML feature) but bounded. */
    private static final int MAX_ALIASES = 50;

    private YamlDocuments() {
    }

    static Object parse(String source, Limits limits) {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setAllowRecursiveKeys(false);
        options.setMaxAliasesForCollections(MAX_ALIASES);
        options.setNestingDepthLimit(Math.max(1, limits.maxNestingDepth() + 1));
        options.setCodePointLimit(Math.max(1, limits.maxSourceLength()));

        DumperOptions dumper = new DumperOptions();
        Yaml yaml = new Yaml(new SafeConstructor(options), new Representer(dumper), dumper, options);

        Converter converter = new Converter(limits, source);
        List<Object> documents = new ArrayList<>();
        try {
            for (Object document : yaml.loadAll(source)) {
                documents.add(converter.convert(document, 1));
            }
        } catch (MarkedYAMLException e) {
            throw toMarkedException(e, source);
        } catch (YAMLException e) {
            String message = DocumentErrors.normalizeLineEndings(e.getMessage());
            String lower = message.toLowerCase(Locale.ROOT);
            if (lower.contains("nesting depth") || lower.contains("aliases")
                    || lower.contains("code point limit") || lower.contains("exceed")) {
                throw DocumentErrors.limit(message, source);
            }
            throw DocumentErrors.syntax(message, null, source);
        }
        if (documents.isEmpty()) {
            return null;
        }
        return documents.size() == 1 ? documents.get(0) : documents;
    }

    private static RuntimeException toMarkedException(MarkedYAMLException e, String source) {
        Mark mark = e.getProblemMark() != null ? e.getProblemMark() : e.getContextMark();
        io.github.edidada.expr.core.Span span = mark == null
                ? io.github.edidada.expr.core.Span.NONE
                : DocumentErrors.spanFromLineColumn(mark.getLine() + 1L, mark.getColumn() + 1L);
        String problem = e.getProblem();
        String context = e.getContext();
        String message;
        if (problem != null && context != null && !context.isBlank()) {
            message = context + ": " + problem;
        } else if (problem != null) {
            message = problem;
        } else {
            message = DocumentErrors.normalizeLineEndings(e.getMessage());
        }
        return DocumentErrors.syntax(message, span, source);
    }

    private static final class Converter {

        private final Limits limits;
        private final String source;
        private final IdentityHashMap<Object, Boolean> visiting = new IdentityHashMap<>();
        private int produced;

        Converter(Limits limits, String source) {
            this.limits = limits;
            this.source = source;
        }

        Object convert(Object value, int depth) {
            if (depth > limits.maxNestingDepth()) {
                throw DocumentErrors.limit(
                        "YAML is nested more than " + limits.maxNestingDepth() + " levels deep", source);
            }
            if (++produced > limits.maxNodes()) {
                throw DocumentErrors.limit("YAML document has more than " + limits.maxNodes() + " values", source);
            }
            if (value == null || value instanceof String || value instanceof Boolean) {
                return value;
            }
            if (value instanceof Character ch) {
                return String.valueOf(ch);
            }
            if (value instanceof BigDecimal decimal) {
                return decimal;
            }
            if (value instanceof BigInteger bigInteger) {
                return new BigDecimal(bigInteger);
            }
            if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long) {
                return BigDecimal.valueOf(((Number) value).longValue());
            }
            if (value instanceof Double number) {
                if (!Double.isFinite(number)) {
                    throw DocumentErrors.syntax("YAML number must be finite, found " + number, null, source);
                }
                return BigDecimal.valueOf(number);
            }
            if (value instanceof Float number) {
                if (!Float.isFinite(number)) {
                    throw DocumentErrors.syntax("YAML number must be finite, found " + number, null, source);
                }
                return new BigDecimal(Float.toString(number));
            }
            if (value instanceof Number number) {
                try {
                    return new BigDecimal(number.toString());
                } catch (NumberFormatException e) {
                    throw DocumentErrors.type("unsupported YAML number: " + number, source);
                }
            }
            if (value instanceof Date date) {
                return Instant.ofEpochMilli(date.getTime()).toString();
            }
            if (value instanceof byte[] bytes) {
                return Base64.getEncoder().encodeToString(bytes);
            }
            if (value instanceof Map<?, ?> map) {
                return convertMap(map, depth);
            }
            if (value instanceof List<?> list) {
                return convertSequence(list, list, depth);
            }
            if (value instanceof Set<?> set) {
                return convertSequence(set, set, depth);
            }
            throw DocumentErrors.type("unsupported YAML value type: " + DocumentErrors.describeType(value), source);
        }

        private Object convertMap(Map<?, ?> map, int depth) {
            enter(map);
            try {
                Map<String, Object> result = new LinkedHashMap<>();
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    String key = keyToString(entry.getKey());
                    if (result.containsKey(key)) {
                        throw DocumentErrors.syntax("duplicate mapping key after string conversion: " + key, null, source);
                    }
                    result.put(key, convert(entry.getValue(), depth + 1));
                }
                return result;
            } finally {
                visiting.remove(map);
            }
        }

        private Object convertSequence(Object container, Iterable<?> items, int depth) {
            enter(container);
            try {
                List<Object> result = new ArrayList<>();
                for (Object item : items) {
                    result.add(convert(item, depth + 1));
                }
                return result;
            } finally {
                visiting.remove(container);
            }
        }

        private void enter(Object container) {
            if (visiting.put(container, Boolean.TRUE) != null) {
                throw DocumentErrors.syntax("recursive aliases are not supported", null, source);
            }
        }

        private String keyToString(Object key) {
            if (key == null) {
                return "null";
            }
            if (key instanceof String string) {
                return string;
            }
            if (key instanceof Boolean || key instanceof Number) {
                return key.toString();
            }
            if (key instanceof Date date) {
                return Instant.ofEpochMilli(date.getTime()).toString();
            }
            throw DocumentErrors.type("mapping keys must be scalar, found " + DocumentErrors.describeType(key), source);
        }
    }
}