package io.github.edidada.expr.core;

import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Regular expression support with a hard cost ceiling.
 *
 * <p>Java's regex engine has no timeout. A pattern like {@code (a+)+$} against
 * {@code "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaa!"} backtracks exponentially, and one such
 * expression pins a core for minutes. There is no API to interrupt it, so the only
 * portable defence is to make the engine charge rent for every character it reads:
 * wrapping the subject in a {@link CharSequence} whose {@code charAt} counts reads and
 * throws once the budget is gone. Exponential backtracking re-reads the same characters
 * millions of times, so it trips the budget almost immediately, while any linear scan
 * of a sane input never gets close.</p>
 *
 * <p>Compiled patterns are cached: a rule engine evaluates the same {@code =~} node on
 * every record, and recompiling the pattern per record was pure overhead.</p>
 */
public final class Patterns {

    private static final int CACHE_LIMIT = 256;

    private static final ConcurrentHashMap<String, Pattern> CACHE = new ConcurrentHashMap<>();

    private Patterns() {
    }

    public static Pattern compile(String source, Limits limits, Span span, String expression) {
        if (source.length() > limits.maxPatternLength()) {
            throw ExprException.eval("E_LIMIT", "regular expression is " + source.length()
                    + " characters, the limit is " + limits.maxPatternLength(), span, expression);
        }
        Pattern cached = CACHE.get(source);
        if (cached != null) {
            return cached;
        }
        Pattern compiled;
        try {
            compiled = Pattern.compile(source);
        } catch (PatternSyntaxException e) {
            throw ExprException.eval("E_REGEX", "invalid regular expression: " + e.getDescription(),
                    span, expression);
        }
        if (CACHE.size() >= CACHE_LIMIT) {
            CACHE.clear();
        }
        Pattern raced = CACHE.putIfAbsent(source, compiled);
        return raced == null ? compiled : raced;
    }

    /** {@code find()} under the read budget; exceeding it is a normal, located error. */
    public static boolean find(Pattern pattern, String text, Limits limits, Span span, String expression) {
        try {
            return pattern.matcher(new Budgeted(text, new Counter(limits.maxRegexReads()))).find();
        } catch (RegexBudgetExceeded e) {
            throw ExprException.eval("E_REGEX_BUDGET",
                    "regular expression exceeded the budget of " + limits.maxRegexReads()
                            + " character reads (catastrophic backtracking?)", span, expression);
        }
    }

    /** Thrown from {@link #charAt} to abort the engine; carries no stack trace on purpose. */
    static final class RegexBudgetExceeded extends RuntimeException {

        RegexBudgetExceeded() {
            super(null, null, false, false);
        }
    }

    private static final class Counter {

        private final int budget;
        private int reads;

        private Counter(int budget) {
            this.budget = budget;
        }

        private void charge() {
            if (++reads > budget) {
                throw new RegexBudgetExceeded();
            }
        }
    }

    static final class Budgeted implements CharSequence {

        private final CharSequence delegate;
        private final Counter counter;

        Budgeted(CharSequence delegate, Counter counter) {
            this.delegate = delegate;
            this.counter = counter;
        }

        @Override
        public int length() {
            return delegate.length();
        }

        @Override
        public char charAt(int index) {
            counter.charge();
            return delegate.charAt(index);
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return new Budgeted(delegate.subSequence(start, end), counter);
        }

        @Override
        public String toString() {
            return delegate.toString();
        }
    }
}
