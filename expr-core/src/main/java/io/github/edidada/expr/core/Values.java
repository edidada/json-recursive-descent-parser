package io.github.edidada.expr.core;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The runtime value model. Values are plain Java objects so they can be handed to any
 * JSON library without an adapter:
 *
 * <ul>
 *   <li>null -&gt; {@code null}</li>
 *   <li>boolean -&gt; {@link Boolean}</li>
 *   <li>number -&gt; {@link BigDecimal} (never double: money and IDs must survive round-trips)</li>
 *   <li>string -&gt; {@link String}</li>
 *   <li>array -&gt; {@link List}&lt;Object&gt;</li>
 *   <li>object -&gt; {@link Map}&lt;String, Object&gt; (insertion ordered)</li>
 * </ul>
 */
public final class Values {

    private Values() {
    }

    public static String typeName(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Boolean) {
            return "boolean";
        }
        if (value instanceof BigDecimal || value instanceof Integer || value instanceof Long) {
            return "number";
        }
        if (value instanceof String) {
            return "string";
        }
        if (value instanceof List) {
            return "array";
        }
        if (value instanceof Map) {
            return "object";
        }
        return value.getClass().getSimpleName();
    }

    public static boolean isNumber(Object value) {
        return value instanceof BigDecimal;
    }

    public static BigDecimal number(Object value) {
        return (BigDecimal) value;
    }

    @SuppressWarnings("unchecked")
    public static List<Object> list(Object value) {
        return (List<Object>) value;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    public static Map<String, Object> newObject() {
        return new LinkedHashMap<>();
    }

    public static List<Object> newArray() {
        return new ArrayList<>();
    }

    /**
     * Structural equality: numbers compare by value ({@code 1 == 1.0}), containers
     * compare element-wise and key order is irrelevant for objects.
     */
    public static boolean deepEquals(Object left, Object right) {
        if (left == right) {
            return true;
        }
        if (left == null || right == null) {
            return false;
        }
        if (isNumber(left) && isNumber(right)) {
            return number(left).compareTo(number(right)) == 0;
        }
        if (left instanceof List<?> a && right instanceof List<?> b) {
            if (a.size() != b.size()) {
                return false;
            }
            for (int i = 0; i < a.size(); i++) {
                if (!deepEquals(a.get(i), b.get(i))) {
                    return false;
                }
            }
            return true;
        }
        if (left instanceof Map<?, ?> a && right instanceof Map<?, ?> b) {
            if (a.size() != b.size()) {
                return false;
            }
            for (Map.Entry<?, ?> e : a.entrySet()) {
                if (!b.containsKey(e.getKey()) || !deepEquals(e.getValue(), b.get(e.getKey()))) {
                    return false;
                }
            }
            return true;
        }
        return left.equals(right);
    }

    /**
     * Total order for the relational operators: numbers by numeric value, strings by
     * natural order. Anything else is rejected by the caller.
     */
    public static int compare(Object left, Object right) {
        if (isNumber(left) && isNumber(right)) {
            return number(left).compareTo(number(right));
        }
        if (left instanceof String a && right instanceof String b) {
            return a.compareTo(b);
        }
        throw new IllegalArgumentException(
                "cannot compare " + typeName(left) + " with " + typeName(right));
    }

    public static boolean separable(Object left, Object right) {
        return (isNumber(left) && isNumber(right)) || (left instanceof String && right instanceof String);
    }

    public static String toJson(Object value) {
        StringBuilder sb = new StringBuilder();
        writeJson(value, sb, 0, -1);
        return sb.toString();
    }

    public static String toPrettyJson(Object value) {
        StringBuilder sb = new StringBuilder();
        writeJson(value, sb, 0, 2);
        return sb.toString();
    }

    private static void writeJson(Object value, StringBuilder sb, int depth, int indent) {
        if (value == null) {
            sb.append("null");
            return;
        }
        if (value instanceof BigDecimal d) {
            sb.append(d.stripTrailingZeros().toPlainString());
            return;
        }
        if (value instanceof Boolean || value instanceof Integer || value instanceof Long) {
            sb.append(value);
            return;
        }
        if (value instanceof String s) {
            quote(s, sb);
            return;
        }
        if (value instanceof List<?> list) {
            if (list.isEmpty()) {
                sb.append("[]");
                return;
            }
            sb.append('[');
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                newline(sb, depth + 1, indent);
                writeJson(list.get(i), sb, depth + 1, indent);
            }
            newline(sb, depth, indent);
            sb.append(']');
            return;
        }
        if (value instanceof Map<?, ?> map) {
            if (map.isEmpty()) {
                sb.append("{}");
                return;
            }
            sb.append('{');
            int i = 0;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (i++ > 0) {
                    sb.append(',');
                }
                newline(sb, depth + 1, indent);
                quote(String.valueOf(e.getKey()), sb);
                sb.append(indent > 0 ? ": " : ":");
                writeJson(e.getValue(), sb, depth + 1, indent);
            }
            newline(sb, depth, indent);
            sb.append('}');
            return;
        }
        quote(String.valueOf(value), sb);
    }

    private static void newline(StringBuilder sb, int depth, int indent) {
        if (indent <= 0) {
            return;
        }
        sb.append('\n');
        sb.append(" ".repeat(depth * indent));
    }

    private static void quote(String s, StringBuilder sb) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }
}
