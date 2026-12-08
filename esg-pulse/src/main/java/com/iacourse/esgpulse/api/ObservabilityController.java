package com.iacourse.esgpulse.api;

import com.iacourse.esgpulse.infrastructure.observability.AiCostAndMetricsTracker;
import com.iacourse.esgpulse.infrastructure.observability.AiCostAndMetricsTracker.AiObservabilitySummary;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/observability")
public class ObservabilityController {

    private final AiCostAndMetricsTracker metricsTracker;

    public ObservabilityController(AiCostAndMetricsTracker metricsTracker) {
        this.metricsTracker = metricsTracker;
    }

    @GetMapping("/ai-summary")
    public AiObservabilitySummary aiSummary() {
        return metricsTracker.snapshot();
    }
}
