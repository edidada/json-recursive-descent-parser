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
 * Baseline: parsing a whole JSON document rather than an expression.
 *
 * <p>In an ERP integration the same grammar reads both the rule and the order payload, so
 * its throughput on a large, wide input is worth knowing. This is the only layer where
 * the document size dominates the measurement.</p>
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
@State(Scope.Benchmark)
public class DocumentBenchmark {

    /** orders x lines: 2x2 is a single order, 200x10 is a realistic export batch. */
    @Param({"2x2", "20x5", "200x10"})
    public String shape;

    private String document;

    @Setup
    public void setUp() {
        String[] parts = shape.split("x");
        document = Workloads.documentText(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
    }

    @Benchmark
    public void antlr(Blackhole blackhole) {
        blackhole.consume(Workloads.ANTLR.parse(document));
    }

    @Benchmark
    public void recursive(Blackhole blackhole) {
        blackhole.consume(Workloads.RECURSIVE.parse(document));
    }
}