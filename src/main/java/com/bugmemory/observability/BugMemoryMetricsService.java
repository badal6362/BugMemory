package com.bugmemory.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.DoubleAdder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Tracks per-stage retrieval latency, LLM token/cost consumption,
 * and citation-verifier pass/rejection telemetry using Micrometer.
 */
@Service
public class BugMemoryMetricsService {

    public record ObservabilitySnapshot(
            long searchCount,
            long weakMatchCount,
            double searchMeanMs,
            long llmCalls,
            long promptTokens,
            long completionTokens,
            double estimatedCostUsd,
            long verifierPassed,
            long verifierRejected,
            double verifierPassRate
    ) {
    }

    private static final double INPUT_USD_PER_1K = 0.00015;
    private static final double OUTPUT_USD_PER_1K = 0.00060;

    private final MeterRegistry registry;
    private final AtomicLong searchCount = new AtomicLong();
    private final AtomicLong weakMatchCount = new AtomicLong();
    private final DoubleAdder searchTotalMs = new DoubleAdder();
    private final AtomicLong llmCalls = new AtomicLong();
    private final AtomicLong promptTokens = new AtomicLong();
    private final AtomicLong completionTokens = new AtomicLong();
    private final DoubleAdder estimatedCostUsd = new DoubleAdder();
    private final AtomicLong verifierPassed = new AtomicLong();
    private final AtomicLong verifierRejected = new AtomicLong();

    @Autowired
    public BugMemoryMetricsService(ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this(meterRegistryProvider.getIfAvailable(SimpleMeterRegistry::new));
    }

    public BugMemoryMetricsService(MeterRegistry registry) {
        this.registry = registry;
    }

    public void recordStageLatency(String stageName, long durationNanos) {
        if (durationNanos < 0) {
            return;
        }
        Timer.builder("bugmemory.stage.latency")
                .tag("stage", stageName)
                .register(registry)
                .record(Duration.ofNanos(durationNanos));
    }

    public void recordSearchOutcome(boolean weakMatch, long totalDurationNanos) {
        searchCount.incrementAndGet();
        double ms = Math.max(0.0, totalDurationNanos / 1_000_000.0);
        searchTotalMs.add(ms);
        Timer.builder("bugmemory.search.total").register(registry).record(Duration.ofNanos(Math.max(0L, totalDurationNanos)));
        if (weakMatch) {
            weakMatchCount.incrementAndGet();
            Counter.builder("bugmemory.search.weak_match").register(registry).increment();
        }
    }

    public void recordLlmUsage(long inTokens, long outTokens, long durationNanos) {
        long safeIn = Math.max(0L, inTokens);
        long safeOut = Math.max(0L, outTokens);
        double cost = (safeIn / 1000.0) * INPUT_USD_PER_1K + (safeOut / 1000.0) * OUTPUT_USD_PER_1K;

        llmCalls.incrementAndGet();
        promptTokens.addAndGet(safeIn);
        completionTokens.addAndGet(safeOut);
        estimatedCostUsd.add(cost);

        Counter.builder("bugmemory.llm.tokens").tag("type", "prompt").register(registry).increment(safeIn);
        Counter.builder("bugmemory.llm.tokens").tag("type", "completion").register(registry).increment(safeOut);
        Counter.builder("bugmemory.llm.cost.usd").register(registry).increment(cost);
        Timer.builder("bugmemory.llm.stream").register(registry).record(Duration.ofNanos(Math.max(0L, durationNanos)));
    }

    public void recordVerifierOutcome(boolean verified, long durationNanos) {
        if (verified) {
            verifierPassed.incrementAndGet();
        } else {
            verifierRejected.incrementAndGet();
        }
        Counter.builder("bugmemory.verify.outcome")
                .tag("result", verified ? "PASS" : "REJECT")
                .register(registry)
                .increment();
        Timer.builder("bugmemory.verify.check").register(registry).record(Duration.ofNanos(Math.max(0L, durationNanos)));
    }

    public ObservabilitySnapshot snapshot() {
        long searches = searchCount.get();
        double meanMs = searches == 0 ? 0.0 : searchTotalMs.sum() / searches;
        long passed = verifierPassed.get();
        long rejected = verifierRejected.get();
        long verTotal = passed + rejected;
        double passRate = verTotal == 0 ? 1.0 : (double) passed / verTotal;

        return new ObservabilitySnapshot(
                searches,
                weakMatchCount.get(),
                Math.round(meanMs * 100.0) / 100.0,
                llmCalls.get(),
                promptTokens.get(),
                completionTokens.get(),
                Math.round(estimatedCostUsd.sum() * 1_000_000.0) / 1_000_000.0,
                passed,
                rejected,
                passRate
        );
    }
}
