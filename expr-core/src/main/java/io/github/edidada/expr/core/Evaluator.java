package io.github.edidada.expr.core;

import io.github.edidada.expr.core.ast.Node;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Tree-walking evaluator with strict typing and short-circuit logic.
 *
 * <p>Rules worth calling out:</p>
 * <ul>
 *   <li>{@code &&} / {@code ||} short-circuit and require boolean operands.</li>
 *   <li>{@code +} adds numbers, or concatenates when either side is a string.</li>
 *   <li>{@code ==} is structural; {@code 1 == 1.0} holds.</li>
 *   <li>Navigating through {@code null} yields {@code null}; navigating through the
 *       wrong container type is an error, so typos surface instead of silently
 *       producing null.</li>
 *   <li>{@code a / b} uses DECIMAL128 and rejects division by zero.</li>
 * </ul>
 */
public final class Evaluator {

    private final Parsed parsed;
    private final Object document;

    private Evaluator(Parsed parsed, Object document) {
        this.parsed = parsed;
        this.document = document;
    }

    public static Object evaluate(Parsed parsed, Object document) {
        return evaluate(parsed, document, Map.of());
    }

    public static Object evaluate(Parsed parsed, Object document, Map<String, Object> variables) {
        Evaluator evaluator = new Evaluator(parsed, document);
        return evaluator.eval(parsed.root(), variables);
    }

    private Object eval(Node node, Map<String, Object> env) {
        if (node instanceof Node.Literal literal) {
            return literal.value();
        }
        if (node instanceof Node.RootRef) {
            return document;
        }
        if (node instanceof Node.Identifier identifier) {
            if (env.containsKey(identifier.name())) {
                return env.get(identifier.name());
            }
            throw error("E_UNKNOWN_VARIABLE",
                    "unknown variable '" + identifier.name() + "'" + knownVariables(env), node);
        }
        if (node instanceof Node.Unary unary) {
            return evalUnary(unary, env);
        }
        if (node instanceof Node.Binary binary) {
            return evalBinary(binary, env);
        }
        if (node instanceof Node.Conditional conditional) {
            boolean condition = bool(eval(conditional.condition(), env), conditional.condition());
            return eval(condition ? conditional.whenTrue() : conditional.whenFalse(), env);
        }
        if (node instanceof Node.Coalesce coalesce) {
            Object left = eval(coalesce.left(), env);
            return left != null ? left : eval(coalesce.right(), env);
        }
        if (node instanceof Node.NullCheck check) {
            boolean isNull = eval(check.operand(), env) == null;
            return check.negated() ? !isNull : isNull;
        }
        if (node instanceof Node.Call call) {
            List<Object> args = new ArrayList<>(call.arguments().size());
            for (Node argument : call.arguments()) {
                args.add(eval(argument, env));
            }
            return Functions.invoke(call.name(), args, parsed.spanOf(call), parsed.source());
        }
        if (node instanceof Node.Field field) {
            return readField(field, env);
        }
        if (node instanceof Node.Index index) {
            return readIndex(index, env);
        }
        if (node instanceof Node.ArrayLiteral array) {
            List<Object> values = new ArrayList<>(array.elements().size());
            for (Node element : array.elements()) {
                values.add(eval(element, env));
            }
            return values;
        }
        if (node instanceof Node.ObjectLiteral object) {
            Map<String, Object> values = Values.newObject();
            for (Node.ObjectEntry entry : object.entries()) {
                values.put(entry.key(), eval(entry.value(), env));
            }
            return values;
        }
        if (node instanceof Node.Let let) {
            Object binding = eval(let.binding(), env);
            Map<String, Object> scope = new java.util.LinkedHashMap<>(env);
            scope.put(let.name(), binding);
            return eval(let.body(), scope);
        }
        throw error("E_INTERNAL", "unsupported node " + node.getClass().getSimpleName(), node);
    }

    private Object evalUnary(Node.Unary unary, Map<String, Object> env) {
        Object value = eval(unary.operand(), env);
        return switch (unary.op()) {
            case NOT -> !bool(value, unary.operand());
            case NEG -> number(value, unary.operand()).negate();
        };
    }

    private Object evalBinary(Node.Binary binary, Map<String, Object> env) {
        Node leftNode = binary.left();
        Node rightNode = binary.right();
        switch (binary.op()) {
            case AND: {
                boolean left = bool(eval(leftNode, env), leftNode);
                if (!left) {
                    return false;
                }
                return bool(eval(rightNode, env), rightNode);
            }
            case OR: {
                boolean left = bool(eval(leftNode, env), leftNode);
                if (left) {
                    return true;
                }
                return bool(eval(rightNode, env), rightNode);
            }
            case EQ:
                return Values.deepEquals(eval(leftNode, env), eval(rightNode, env));
            case NE:
                return !Values.deepEquals(eval(leftNode, env), eval(rightNode, env));
            default:
                break;
        }

        Object left = eval(leftNode, env);
        Object right = eval(rightNode, env);
        switch (binary.op()) {
            case ADD: {
                if (Values.isNumber(left) && Values.isNumber(right)) {
                    return Values.number(left).add(Values.number(right));
                }
                if (left instanceof String || right instanceof String) {
                    return asText(left) + asText(right);
                }
                throw error("E_TYPE", "cannot add " + Values.typeName(left) + " and "
                        + Values.typeName(right), binary);
            }
            case SUB:
                return number(left, leftNode).subtract(number(right, rightNode));
            case MUL:
                return number(left, leftNode).multiply(number(right, rightNode));
            case DIV: {
                BigDecimal divisor = number(right, rightNode);
                if (divisor.signum() == 0) {
                    throw error("E_DIVIDE_BY_ZERO", "division by zero", binary);
                }
                return number(left, leftNode).divide(divisor, MathContext.DECIMAL128);
            }
            case MOD: {
                BigDecimal divisor = number(right, rightNode);
                if (divisor.signum() == 0) {
                    throw error("E_DIVIDE_BY_ZERO", "modulo by zero", binary);
                }
                return number(left, leftNode).remainder(divisor);
            }
            case LT:
                return compare(left, right, binary) < 0;
            case LE:
                return compare(left, right, binary) <= 0;
            case GT:
                return compare(left, right, binary) > 0;
            case GE:
                return compare(left, right, binary) >= 0;
            case MATCH:
                return pattern(right, binary).matcher(text(left, leftNode)).find();
            case NOT_MATCH:
                return !pattern(right, binary).matcher(text(left, leftNode)).find();
            case IN:
                return contains(right, left, binary);
            default:
                throw error("E_INTERNAL", "unsupported operator " + binary.op(), binary);
        }
    }

    private Object readField(Node.Field field, Map<String, Object> env) {
        Object target = eval(field.target(), env);
        if (target == null) {
            return null;
        }
        if (target instanceof Map<?, ?> map) {
            return map.get(field.name());
        }
        throw error("E_TYPE", "cannot read field '" + field.name() + "' of "
                + Values.typeName(target), field);
    }

    private Object readIndex(Node.Index index, Map<String, Object> env) {
        Object target = eval(index.target(), env);
        Object key = eval(index.index(), env);
        if (target == null) {
            return null;
        }
        if (target instanceof List<?> list) {
            int position = intIndex(key, index);
            if (position < 0 || position >= list.size()) {
                throw error("E_INDEX_OUT_OF_BOUNDS", "index " + position + " is out of bounds for an array of size "
                        + list.size(), index);
            }
            return list.get(position);
        }
        if (target instanceof Map<?, ?> map) {
            return map.get(text(key, index));
        }
        throw error("E_TYPE", "cannot index into " + Values.typeName(target), index);
    }

    private boolean contains(Object container, Object needle, Node where) {
        if (container instanceof List<?> list) {
            for (Object item : list) {
                if (Values.deepEquals(item, needle)) {
                    return true;
                }
            }
            return false;
        }
        if (container instanceof String s) {
            return s.contains(text(needle, where));
        }
        if (container instanceof Map<?, ?> map) {
            return map.containsKey(text(needle, where));
        }
        throw error("E_TYPE", "right-hand side of 'in' must be an array, string or object, got "
                + Values.typeName(container), where);
    }

    private int intIndex(Object key, Node where) {
        BigDecimal value = number(key, where);
        try {
            return value.intValueExact();
        } catch (ArithmeticException e) {
            throw error("E_INDEX", "array index must be an integer, got " + value.toPlainString(), where);
        }
    }

    private Pattern pattern(Object regex, Node where) {
        String source = text(regex, where);
        try {
            return Pattern.compile(source);
        } catch (PatternSyntaxException e) {
            throw error("E_REGEX", "invalid regular expression: " + e.getDescription(), where);
        }
    }

    private int compare(Object left, Object right, Node where) {
        if (!Values.separable(left, right)) {
            throw error("E_TYPE", "cannot compare " + Values.typeName(left) + " with "
                    + Values.typeName(right), where);
        }
        return Values.compare(left, right);
    }

    private boolean bool(Object value, Node where) {
        if (value instanceof Boolean b) {
            return b;
        }
        throw error("E_TYPE", "expected a boolean but found " + Values.typeName(value), where);
    }

    private BigDecimal number(Object value, Node where) {
        if (value instanceof BigDecimal d) {
            return d;
        }
        throw error("E_TYPE", "expected a number but found " + Values.typeName(value), where);
    }

    private String text(Object value, Node where) {
        if (value instanceof String s) {
            return s;
        }
        throw error("E_TYPE", "expected a string but found " + Values.typeName(value), where);
    }

    /**
     * {@code +} concatenation: null renders as the empty string, everything else as JSON
     * so that numbers keep their decimal form.
     */
    private static String asText(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof String s) {
            return s;
        }
        return Values.toJson(value);
    }

    private String knownVariables(Map<String, Object> env) {
        return env.isEmpty() ? " (no variables are in scope)" : " (in scope: " + env.keySet() + ")";
    }

    private ExprException error(String code, String message, Node where) {
        return ExprException.eval(code, message, parsed.spanOf(where), parsed.source());
    }
}
