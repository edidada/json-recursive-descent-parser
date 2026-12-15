package io.github.edidada.expr.bench;

import io.github.edidada.expr.core.Evaluator;
import io.github.edidada.expr.core.Parsed;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

import java.util.concurrent.TimeUnit;

/**
 * Layer 2: evaluate an AST that was parsed once during setup.
 *
 * <p>This is the measurement that matters for a production integration, where the same
 * rule is compiled once and then executed against thousands of documents. Parsing cost
 * is amortised away, so the number here is pure evaluator throughput.</p>
 *
 * <p>Evaluation is front-end agnostic - both parsers produce the same {@code Node} tree -
 * so there is a single benchmark and the AST is built by the ANTLR front-end.</p>
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
@State(Scope.Benchmark)
public class EvaluateBenchmark {

    @Param({"arithmetic", "navigation", "functions", "conditional"})
    public String expression;

    private Parsed parsed;

    @Setup
    public void setUp() {
        parsed = Workloads.ANTLR.parse(Workloads.EXPRESSIONS.get(expression));
    }

    @Benchmark
    public void evaluate(Blackhole blackhole) {
        blackhole.consume(Evaluator.evaluate(parsed, Workloads.DOCUMENT));
    }
}