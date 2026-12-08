package com.iacourse.esgpulse.infrastructure.eval;

import com.iacourse.esgpulse.domain.model.EsgVariationInput;

import java.util.List;

public record EsgEvalCase(
        String caseId,
        String description,
        EsgVariationInput input,
        double expectedMinConfidence,
        double expectedMaxConfidence,
        boolean expectDataGaps,
        List<String> requiredKeywords,
        List<String> forbiddenKeywords
) {
}
