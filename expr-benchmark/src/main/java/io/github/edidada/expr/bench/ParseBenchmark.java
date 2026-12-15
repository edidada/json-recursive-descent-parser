package io.github.edidada.expr.bench;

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
 * Layer 1: source text to AST. No evaluation, no document.
 *
 * <p>The comparison that motivates the whole repository: hand-written recursive descent
 * against the ANTLR generated parser, on identical input. Everything the generated
 * parser does - lexing into tokens, allocating the parse tree, then the visitor copying
 * it into the shared AST - is charged to this layer, so this is where ANTLR's overhead
 * shows up. Layers 2 and 3 are where it stops mattering.</p>
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
@State(Scope.Benchmark)
public class ParseBenchmark {

    @Param({"arithmetic", "navigation", "functions", "conditional"})
    public String expression;

    private String source;

    @Setup
    public void setUp() {
        source = Workloads.EXPRESSIONS.get(expression);
    }

    @Benchmark
    public void antlr(Blackhole blackhole) {
        blackhole.consume(Workloads.ANTLR.parse(source));
    }

    @Benchmark
    public void recursive(Blackhole blackhole) {
        blackhole.consume(Workloads.RECURSIVE.parse(source));
    }
}