package io.github.edidada.expr.core;

import java.math.BigDecimal;
import java.math.MathContext;

/**
 * All arithmetic goes through here, for two reasons.
 *
 * <p><b>One precision policy.</b> Division needs a {@link MathContext}; addition does
 * not. Left to itself that produces two conventions in one language (the previous
 * {@code avg} used scale 16 while {@code /} used DECIMAL128, so {@code avg([1, 2])} and
 * {@code (1 + 2) / 2} could disagree in the tail digits). Every operation that can
 * produce a non-terminating expansion now uses {@link MathContext#DECIMAL128}, and
 * exact operations stay exact.</p>
 *
 * <p><b>Bounded magnitude.</b> {@code BigDecimal} is arbitrary precision, which in
 * practice means "as much memory as the exponent asks for". A literal like
 * {@code 1e999999999} passes the lexer and then explodes in
 * {@link BigDecimal#toPlainString()}. {@link #check} rejects values whose precision or
 * absolute scale exceeds the budget, so the failure happens where the value is created
 * and carries a source position.</p>
 */
public final class Numbers {

    /** The single precision policy: 34 significant digits, as used by IEEE 754 decimal128. */
    public static final MathContext PRECISION = MathContext.DECIMAL128;

    private Numbers() {
    }

    /** Parses a numeric literal and applies the magnitude guard. */
    public static BigDecimal literal(String text, Limits limits) {
        return check(new BigDecimal(text), limits);
    }

    public static BigDecimal check(BigDecimal value, Limits limits) {
        if (value.precision() > limits.maxNumberPrecision()) {
            throw new NumberRangeException("number has " + value.precision()
                    + " significant digits, the limit is " + limits.maxNumberPrecision());
        }
        long scale = value.scale();
        if (scale > limits.maxNumberScale() || scale < -limits.maxNumberScale()) {
            throw new NumberRangeException("number scale " + scale
                    + " is outside +/-" + limits.maxNumberScale());
        }
        return value;
    }

    public static BigDecimal add(BigDecimal left, BigDecimal right, Limits limits) {
        return check(left.add(right), limits);
    }

    public static BigDecimal subtract(BigDecimal left, BigDecimal right, Limits limits) {
        return check(left.subtract(right), limits);
    }

    public static BigDecimal multiply(BigDecimal left, BigDecimal right, Limits limits) {
        return check(left.multiply(right), limits);
    }

    public static BigDecimal divide(BigDecimal left, BigDecimal right, Limits limits) {
        return check(left.divide(right, PRECISION), limits);
    }

    public static BigDecimal remainder(BigDecimal left, BigDecimal right, Limits limits) {
        try {
            return check(left.remainder(right), limits);
        } catch (ArithmeticException e) {
            throw new NumberRangeException("remainder is not representable: " + e.getMessage());
        }
    }

    public static BigDecimal negate(BigDecimal value, Limits limits) {
        return check(value.negate(), limits);
    }

    /** Signals a value outside the numeric budget; the evaluator turns it into {@code E_NUMBER_RANGE}. */
    public static final class NumberRangeException extends RuntimeException {

        public NumberRangeException(String message) {
            super(message, null, false, false);
        }
    }
}
