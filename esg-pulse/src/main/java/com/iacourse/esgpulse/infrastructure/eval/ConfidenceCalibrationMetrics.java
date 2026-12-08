package com.iacourse.esgpulse.infrastructure.eval;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
public class ConfidenceCalibrationMetrics {

    public static final double OVERCONFIDENCE_THRESHOLD = 0.80;
    private static final double[] BIN_EDGES = {0.0, 0.25, 0.50, 0.75, 1.0001};

    public CalibrationReport compute(List<CalibrationObservation> observations) {
        if (observations == null || observations.isEmpty()) {
            return new CalibrationReport(0, 0.0, 0.0, 0.0, 0.0, 0, List.of());
        }

        int n = observations.size();
        long passCount = observations.stream().filter(CalibrationObservation::actualCorrect).count();

        double brierSum = 0.0;
        int overconfidentErrors = 0;

        for (CalibrationObservation obs : observations) {
            double p = clamp(obs.predictedConfidence());
            double y = obs.actualCorrect() ? 1.0 : 0.0;
            brierSum += Math.pow(p - y, 2);

            if (!obs.actualCorrect() && p >= OVERCONFIDENCE_THRESHOLD) {
                overconfidentErrors++;
            }
        }

        List<CalibrationReport.CalibrationBin> bins = new ArrayList<>();
        double ece = 0.0;

        for (int i = 0; i < BIN_EDGES.length - 1; i++) {
            double low = BIN_EDGES[i];
            double high = BIN_EDGES[i + 1];
            String label = String.format(Locale.ROOT, "[%.2f, %.2f%s", low, Math.min(high, 1.0),
                    i == BIN_EDGES.length - 2 ? "]" : ")");

            List<CalibrationObservation> inBin = observations.stream()
                    .filter(o -> {
                        double p = clamp(o.predictedConfidence());
                        return p >= low && p < high;
                    })
                    .toList();

            if (!inBin.isEmpty()) {
                double avgConf = inBin.stream().mapToDouble(o -> clamp(o.predictedConfidence())).average().orElse(0.0);
                double avgAcc = inBin.stream().mapToDouble(o -> o.actualCorrect() ? 1.0 : 0.0).average().orElse(0.0);
                ece += ((double) inBin.size() / n) * Math.abs(avgAcc - avgConf);
                bins.add(new CalibrationReport.CalibrationBin(label, inBin.size(), round4(avgConf), round4(avgAcc)));
            }
        }

        return new CalibrationReport(
                n,
                round4((double) passCount / n),
                round4(brierSum / n),
                round4(ece),
                round4((double) overconfidentErrors / n),
                overconfidentErrors,
                List.copyOf(bins)
        );
    }

    public String formatReport(String label, CalibrationReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT,
                "=== EVAL & CALIBRATION REPORT [%s] (n=%d) ===%n", label, report.sampleCount()));
        sb.append(String.format(Locale.ROOT,
                "  Pass Rate          : %.1f%%%n", report.passRate() * 100.0));
        sb.append(String.format(Locale.ROOT,
                "  Brier Score        : %.4f  (cible < 0.15)%n", report.brierScore()));
        sb.append(String.format(Locale.ROOT,
                "  ECE                : %.4f  (cible < 0.10)%n", report.expectedCalibrationError()));
        sb.append(String.format(Locale.ROOT,
                "  Overconfidence >=80: %.1f%% (%d erreur(s) sur-confiante(s), cible = 0%%)%n",
                report.overconfidenceRate() * 100.0, report.overconfidentErrorCount()));
        for (CalibrationReport.CalibrationBin bin : report.bins()) {
            sb.append(String.format(Locale.ROOT,
                    "    Bin %s (n=%d) -> conf=%.2f vs accuracy=%.2f%n",
                    bin.rangeLabel(), bin.count(), bin.averageConfidence(), bin.observedAccuracy()));
        }
        return sb.toString();
    }

    private double clamp(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private double round4(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }
}
