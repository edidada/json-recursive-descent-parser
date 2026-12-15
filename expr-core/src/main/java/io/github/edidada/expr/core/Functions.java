package io.github.edidada.expr.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Built-in function library. Every function validates arity and argument types itself
 * and raises a structured {@link ExprException} tagged with the call site.
 *
 * <p>Functions that can grow a number ({@code sum}, {@code avg}, {@code abs}, rounding)
 * go through {@link Numbers}, so the magnitude budget applies to results, not just to
 * literals: {@code sum([1e300, 1e300, ...])} cannot outrun the scale limit.</p>
 */
public final class Functions {

    private Functions() {
    }

    public static Object invoke(String name, List<Object> args, Span span, String source, Limits limits) {
        try {
            return invoke0(name, args, span, source, limits);
        } catch (Numbers.NumberRangeException e) {
            throw fail("E_NUMBER_RANGE", e.getMessage(), span, source);
        }
    }

    private static Object invoke0(String name, List<Object> args, Span span, String source, Limits limits) {
        switch (name) {
            case "len": {
                arity(name, args, 1, span, source);
                return of(lengthOf(args.get(0), span, source));
            }
            case "upper": {
                arity(name, args, 1, span, source);
                return text(name, args.get(0), span, source).toUpperCase();
            }
            case "lower": {
                arity(name, args, 1, span, source);
                return text(name, args.get(0), span, source).toLowerCase();
            }
            case "trim": {
                arity(name, args, 1, span, source);
                return text(name, args.get(0), span, source).strip();
            }
            case "abs": {
                arity(name, args, 1, span, source);
                return Numbers.check(num(name, args.get(0), span, source).abs(), limits);
            }
            case "ceil": {
                arity(name, args, 1, span, source);
                return Numbers.check(num(name, args.get(0), span, source).setScale(0, RoundingMode.CEILING),
                        limits);
            }
            case "floor": {
                arity(name, args, 1, span, source);
                return Numbers.check(num(name, args.get(0), span, source).setScale(0, RoundingMode.FLOOR),
                        limits);
            }
            case "round": {
                arity(name, args, 1, span, source);
                return Numbers.check(num(name, args.get(0), span, source).setScale(0, RoundingMode.HALF_UP),
                        limits);
            }
            case "sum": {
                List<BigDecimal> numbers = numbers(name, args, span, source);
                BigDecimal total = BigDecimal.ZERO;
                for (BigDecimal n : numbers) {
                    total = Numbers.check(total.add(n), limits);
                }
                return total;
            }
            case "avg": {
                List<BigDecimal> numbers = numbers(name, args, span, source);
                if (numbers.isEmpty()) {
                    throw fail("E_EMPTY_ARGUMENT", "avg() of an empty array", span, source);
                }
                BigDecimal total = BigDecimal.ZERO;
                for (BigDecimal n : numbers) {
                    total = Numbers.check(total.add(n), limits);
                }
                // Same precision policy as `/`, so avg([1,2]) and (1+2)/2 agree in the tail digits.
                return Numbers.check(total.divide(BigDecimal.valueOf(numbers.size()), Numbers.PRECISION), limits)
                        .stripTrailingZeros();
            }
            case "min":
            case "max": {
                List<BigDecimal> numbers = numbers(name, args, span, source);
                if (numbers.isEmpty()) {
                    throw fail("E_EMPTY_ARGUMENT", name + "() needs at least one value", span, source);
                }
                BigDecimal best = numbers.get(0);
                for (BigDecimal n : numbers) {
                    if ("min".equals(name) ? n.compareTo(best) < 0 : n.compareTo(best) > 0) {
                        best = n;
                    }
                }
                return best;
            }
            case "keys": {
                arity(name, args, 1, span, source);
                return new ArrayList<Object>(asObject(name, args.get(0), span, source).keySet());
            }
            case "values": {
                arity(name, args, 1, span, source);
                return new ArrayList<Object>(asObject(name, args.get(0), span, source).values());
            }
            case "contains": {
                arity(name, args, 2, span, source);
                Object haystack = args.get(0);
                Object needle = args.get(1);
                if (haystack instanceof String s) {
                    return s.contains(text(name, needle, span, source));
                }
                if (haystack instanceof List<?> list) {
                    for (Object item : list) {
                        if (Values.deepEquals(item, needle)) {
                            return true;
                        }
                    }
                    return false;
                }
                throw fail("E_TYPE", "contains() expects a string or an array, got "
                        + Values.typeName(haystack), span, source);
            }
            case "startsWith":
            case "endsWith": {
                arity(name, args, 2, span, source);
                String haystack = text(name, args.get(0), span, source);
                String prefix = text(name, args.get(1), span, source);
                return "startsWith".equals(name) ? haystack.startsWith(prefix) : haystack.endsWith(prefix);
            }
            case "split": {
                arity(name, args, 2, span, source);
                String input = text(name, args.get(0), span, source);
                String separator = text(name, args.get(1), span, source);
                if (separator.isEmpty()) {
                    throw fail("E_ARGUMENT", "split() separator must not be empty", span, source);
                }
                List<Object> parts = new ArrayList<>();
                for (String part : input.split(java.util.regex.Pattern.quote(separator), -1)) {
                    parts.add(part);
                }
                return parts;
            }
            case "join": {
                arity(name, args, 2, span, source);
                Object first = args.get(0);
                String separator = text(name, args.get(1), span, source);
                if (!(first instanceof List<?> items)) {
                    throw fail("E_TYPE", "join() expects an array, got " + Values.typeName(first),
                            span, source);
                }
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < items.size(); i++) {
                    if (i > 0) {
                        sb.append(separator);
                    }
                    sb.append(text(name, items.get(i), span, source));
                }
                return sb.toString();
            }
            case "replace": {
                arity(name, args, 3, span, source);
                return text(name, args.get(0), span, source)
                        .replace(text(name, args.get(1), span, source),
                                text(name, args.get(2), span, source));
            }
            case "type": {
                arity(name, args, 1, span, source);
                return Values.typeName(args.get(0));
            }
            case "toNumber": {
                arity(name, args, 1, span, source);
                Object value = args.get(0);
                if (Values.isNumber(value)) {
                    return value;
                }
                if (value instanceof String s) {
                    try {
                        return Numbers.check(new BigDecimal(s.strip()), limits);
                    } catch (NumberFormatException e) {
                        throw fail("E_ARGUMENT", "toNumber(): '" + s + "' is not a number", span, source);
                    }
                }
                throw fail("E_TYPE", "toNumber() expects a number or a string, got "
                        + Values.typeName(value), span, source);
            }
            case "toString": {
                arity(name, args, 1, span, source);
                Object value = args.get(0);
                return value instanceof String s ? s : Values.toJson(value);
            }
            default:
                throw fail("E_UNKNOWN_FUNCTION", "unknown function '" + name + "'", span, source);
        }
    }

    private static int lengthOf(Object value, Span span, String source) {
        if (value instanceof String s) {
            return s.length();
        }
        if (value instanceof List<?> list) {
            return list.size();
        }
        if (value instanceof Map<?, ?> map) {
            return map.size();
        }
        if (value == null) {
            throw fail("E_TYPE", "len() of null", span, source);
        }
        throw fail("E_TYPE", "len() expects a string, array or object, got " + Values.typeName(value),
                span, source);
    }

    /** {@code sum(a)} and {@code sum(a, b, c)} are both accepted. */
    private static List<BigDecimal> numbers(String fn, List<Object> args, Span span, String source) {
        List<BigDecimal> out = new ArrayList<>();
        if (args.size() == 1 && args.get(0) instanceof List<?> list) {
            for (Object item : list) {
                out.add(num(fn, item, span, source));
            }
            return out;
        }
        if (args.isEmpty()) {
            throw fail("E_ARITY", fn + "() needs at least one argument, got 0", span, source);
        }
        for (Object arg : args) {
            out.add(num(fn, arg, span, source));
        }
        return out;
    }

    private static BigDecimal num(String fn, Object value, Span span, String source) {
        if (value instanceof BigDecimal d) {
            return d;
        }
        throw fail("E_TYPE", fn + "() expects a number, got " + Values.typeName(value), span, source);
    }

    private static String text(String fn, Object value, Span span, String source) {
        if (value instanceof String s) {
            return s;
        }
        throw fail("E_TYPE", fn + "() expects a string, got " + Values.typeName(value), span, source);
    }

    private static Map<String, Object> asObject(String fn, Object value, Span span, String source) {
        if (value instanceof Map<?, ?>) {
            return Values.map(value);
        }
        throw fail("E_TYPE", fn + "() expects an object, got " + Values.typeName(value), span, source);
    }

    private static void arity(String fn, List<Object> args, int expected, Span span, String source) {
        if (args.size() != expected) {
            throw fail("E_ARITY", fn + "() expects " + expected + " argument(s), got " + args.size(),
                    span, source);
        }
    }

    private static BigDecimal of(long value) {
        return BigDecimal.valueOf(value);
    }

    private static ExprException fail(String code, String message, Span span, String source) {
        return ExprException.eval(code, message, span, source);
    }
}
