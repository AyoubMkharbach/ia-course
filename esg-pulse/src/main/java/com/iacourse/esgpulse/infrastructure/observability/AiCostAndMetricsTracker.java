package com.iacourse.esgpulse.infrastructure.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * Suivi FinOps & Observabilité des appels IA via Micrometer (prêt pour Prometheus / Grafana / OTel).
 * Enregistre latences, tokens consommés, coût estimé USD et tentatives bloquées par les guardrails.
 */
@Component
public class AiCostAndMetricsTracker {

    // Tarifs indicatifs ordre de grandeur modèles Flash Lite (USD / 1M tokens)
    private static final double INPUT_USD_PER_MILLION_TOKENS = 0.10;
    private static final double OUTPUT_USD_PER_MILLION_TOKENS = 0.40;

    private final MeterRegistry meterRegistry;
    private final AtomicLong totalCalls = new AtomicLong();
    private final AtomicLong totalPromptTokens = new AtomicLong();
    private final AtomicLong totalCompletionTokens = new AtomicLong();
    private final AtomicLong blockedSecurityRequests = new AtomicLong();
    private final AtomicLong redactedPiiCount = new AtomicLong();
    private final Map<String, StepAccumulator> stepStats = new ConcurrentHashMap<>();

    public AiCostAndMetricsTracker() {
        this(new SimpleMeterRegistry());
    }

    @Autowired
    public AiCostAndMetricsTracker(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    public void recordCall(String step, long latencyMs, int promptTokens, int completionTokens, boolean success) {
        String safeStep = step != null && !step.isBlank() ? step : "UNKNOWN";
        String status = success ? "success" : "error";

        Timer.builder("esg.ai.call.duration")
                .description("Latence des appels LLM ESG Pulse")
                .tag("step", safeStep)
                .tag("status", status)
                .register(meterRegistry)
                .record(latencyMs, TimeUnit.MILLISECONDS);

        if (promptTokens > 0) {
            Counter.builder("esg.ai.tokens.prompt")
                    .tag("step", safeStep)
                    .register(meterRegistry)
                    .increment(promptTokens);
        }
        if (completionTokens > 0) {
            Counter.builder("esg.ai.tokens.completion")
                    .tag("step", safeStep)
                    .register(meterRegistry)
                    .increment(completionTokens);
        }

        totalCalls.incrementAndGet();
        totalPromptTokens.addAndGet(Math.max(0, promptTokens));
        totalCompletionTokens.addAndGet(Math.max(0, completionTokens));

        stepStats.computeIfAbsent(safeStep, k -> new StepAccumulator())
                .record(latencyMs, Math.max(0, promptTokens), Math.max(0, completionTokens));
    }

    public void recordSecurityBlock(String ruleName) {
        Counter.builder("esg.ai.security.blocked")
                .description("Requêtes bloquées par le guardrail anti-prompt-injection")
                .tag("rule", ruleName)
                .register(meterRegistry)
                .increment();
        blockedSecurityRequests.incrementAndGet();
    }

    public void recordPiiRedaction(int count) {
        if (count <= 0) {
            return;
        }
        Counter.builder("esg.ai.security.pii.redacted")
                .description("Éléments PII masqués avant envoi au LLM")
                .register(meterRegistry)
                .increment(count);
        redactedPiiCount.addAndGet(count);
    }

    public AiObservabilitySummary snapshot() {
        long prompt = totalPromptTokens.get();
        long completion = totalCompletionTokens.get();
        double estimatedCostUsd = estimateCostUsd(prompt, completion);

        Map<String, StepMetrics> perStep = stepStats.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        e -> e.getValue().toSnapshot()
                ));

        return new AiObservabilitySummary(
                totalCalls.get(),
                prompt,
                completion,
                prompt + completion,
                Math.round(estimatedCostUsd * 1_000_000.0) / 1_000_000.0,
                blockedSecurityRequests.get(),
                redactedPiiCount.get(),
                perStep
        );
    }

    private double estimateCostUsd(long promptTokens, long completionTokens) {
        return (promptTokens / 1_000_000.0) * INPUT_USD_PER_MILLION_TOKENS
                + (completionTokens / 1_000_000.0) * OUTPUT_USD_PER_MILLION_TOKENS;
    }

    public record AiObservabilitySummary(
            long totalCalls,
            long totalPromptTokens,
            long totalCompletionTokens,
            long totalTokens,
            double estimatedCostUsd,
            long blockedSecurityRequests,
            long redactedPiiCount,
            Map<String, StepMetrics> byStep
    ) {
    }

    public record StepMetrics(
            long calls,
            long avgLatencyMs,
            long totalTokens
    ) {
    }

    private static final class StepAccumulator {
        private final AtomicLong calls = new AtomicLong();
        private final AtomicLong totalLatencyMs = new AtomicLong();
        private final AtomicLong totalTokens = new AtomicLong();

        private void record(long latencyMs, int promptTokens, int completionTokens) {
            calls.incrementAndGet();
            totalLatencyMs.addAndGet(latencyMs);
            totalTokens.addAndGet((long) promptTokens + completionTokens);
        }

        private StepMetrics toSnapshot() {
            long c = calls.get();
            return new StepMetrics(c, c == 0 ? 0 : totalLatencyMs.get() / c, totalTokens.get());
        }
    }
}
