package com.iacourse.esgpulse.domain.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record EsgVariationInput(
        @NotNull @Valid EsgScoreSnapshot previousSnapshot,
        @NotNull @Valid EsgScoreSnapshot currentSnapshot,
        String dataQualityNotes
) {
    public double overallDelta() {
        return round(currentSnapshot.globalScore() - previousSnapshot.globalScore());
    }

    public double environmentalDelta() {
        return round(currentSnapshot.environmentalScore() - previousSnapshot.environmentalScore());
    }

    public double socialDelta() {
        return round(currentSnapshot.socialScore() - previousSnapshot.socialScore());
    }

    public double governanceDelta() {
        return round(currentSnapshot.governanceScore() - previousSnapshot.governanceScore());
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
