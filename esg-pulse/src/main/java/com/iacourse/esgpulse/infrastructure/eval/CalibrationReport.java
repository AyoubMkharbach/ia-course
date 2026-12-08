package com.iacourse.esgpulse.infrastructure.eval;

import java.util.List;

public record CalibrationReport(
        int sampleCount,
        double passRate,
        double brierScore,
        double expectedCalibrationError,
        double overconfidenceRate,
        int overconfidentErrorCount,
        List<CalibrationBin> bins
) {
    public record CalibrationBin(
            String rangeLabel,
            int count,
            double averageConfidence,
            double observedAccuracy
    ) {
    }
}
