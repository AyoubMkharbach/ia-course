package com.iacourse.esgpulse.infrastructure.ai.advisor;

import com.iacourse.esgpulse.infrastructure.observability.AiCostAndMetricsTracker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
public class PromptAuditAdvisor implements CallAdvisor {

    public static final String WORKFLOW_STEP_KEY = "workflowStep";
    private static final Logger log = LoggerFactory.getLogger(PromptAuditAdvisor.class);

    private final AiCostAndMetricsTracker metricsTracker;

    public PromptAuditAdvisor() {
        this(new AiCostAndMetricsTracker());
    }

    @Autowired
    public PromptAuditAdvisor(AiCostAndMetricsTracker metricsTracker) {
        this.metricsTracker = metricsTracker;
    }

    @Override
    public String getName() {
        return "PromptAuditAdvisor";
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE - 10;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        String step = String.valueOf(request.context().getOrDefault(WORKFLOW_STEP_KEY, "SINGLE_CALL"));
        long startNanos = System.nanoTime();

        try {
            ChatClientResponse response = chain.nextCall(request);
            long latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

            Usage usage = extractUsage(response);
            String finishReason = extractFinishReason(response);
            if (usage != null) {
                int promptTokens = usage.getPromptTokens() != null ? usage.getPromptTokens() : 0;
                int completionTokens = usage.getCompletionTokens() != null ? usage.getCompletionTokens() : 0;
                metricsTracker.recordCall(step, latencyMs, promptTokens, completionTokens, true);
                log.info("[AI-AUDIT] step={} latencyMs={} finishReason={} promptTokens={} completionTokens={} totalTokens={}",
                        step, latencyMs, finishReason, promptTokens, completionTokens, usage.getTotalTokens());
            } else {
                metricsTracker.recordCall(step, latencyMs, 0, 0, true);
                log.info("[AI-AUDIT] step={} latencyMs={} finishReason={} usage=unavailable", step, latencyMs, finishReason);
            }
            return response;
        } catch (RuntimeException ex) {
            long latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            metricsTracker.recordCall(step, latencyMs, 0, 0, false);
            log.warn("[AI-AUDIT] step={} latencyMs={} status=FAILED error={}", step, latencyMs, ex.getMessage());
            throw ex;
        }
    }

    private Usage extractUsage(ChatClientResponse response) {
        if (response == null || response.chatResponse() == null || response.chatResponse().getMetadata() == null) {
            return null;
        }
        return response.chatResponse().getMetadata().getUsage();
    }

    private String extractFinishReason(ChatClientResponse response) {
        if (response == null || response.chatResponse() == null
                || response.chatResponse().getResult() == null
                || response.chatResponse().getResult().getMetadata() == null) {
            return "UNKNOWN";
        }
        String reason = response.chatResponse().getResult().getMetadata().getFinishReason();
        return reason != null ? reason : "UNKNOWN";
    }
}
