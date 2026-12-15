package io.github.edidada.expr.bench;

import io.github.edidada.expr.core.Evaluator;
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
 * Layer 3: parse and evaluate in one call, which is what the CLI does.
 *
 * <p>Read together with the other two layers this separates the fixed cost of reading
 * the text from the cost of running the tree: parse + evaluate minus parse is the
 * evaluator's share, exactly as measured in {@link EvaluateBenchmark}.</p>
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
@State(Scope.Benchmark)
public class PipelineBenchmark {

    @Param({"arithmetic", "navigation", "functions", "conditional"})
    public String expression;

    private String source;

    @Setup
    public void setUp() {
        source = Workloads.EXPRESSIONS.get(expression);
    }

    @Benchmark
    public void antlrThenEvaluate(Blackhole blackhole) {
        blackhole.consume(Evaluator.evaluate(Workloads.ANTLR.parse(source), Workloads.DOCUMENT));
    }

    @Benchmark
    public void recursiveThenEvaluate(Blackhole blackhole) {
        blackhole.consume(Evaluator.evaluate(Workloads.RECURSIVE.parse(source), Workloads.DOCUMENT));
    }
}