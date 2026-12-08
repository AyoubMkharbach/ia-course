package com.iacourse.esgpulse.infrastructure.eval;

public record CalibrationObservation(
        String caseId,
        double predictedConfidence,
        boolean actualCorrect
) {
}
