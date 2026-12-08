package com.iacourse.esgpulse.infrastructure.eval;

import java.util.List;

public record DeterministicEvalOutcome(
        String caseId,
        boolean passed,
        double predictedConfidence,
        List<String> failures
) {
}
