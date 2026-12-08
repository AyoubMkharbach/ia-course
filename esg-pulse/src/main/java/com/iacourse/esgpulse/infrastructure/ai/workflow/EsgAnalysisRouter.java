package com.iacourse.esgpulse.infrastructure.ai.workflow;

import com.iacourse.esgpulse.domain.model.AnalysisRoute;
import com.iacourse.esgpulse.domain.model.EsgVariationInput;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

@Component
public class EsgAnalysisRouter {

    public static final double DEEP_ANALYSIS_DELTA_THRESHOLD = 3.0;

    private static final List<String> QUALITY_RISK_KEYWORDS = List.of(
            "preliminaire",
            "incomplet",
            "non audite",
            "partiel",
            "contradictoire"
    );

    public AnalysisRoute route(EsgVariationInput input) {
        boolean hasSignificantDelta = Math.abs(input.overallDelta()) > DEEP_ANALYSIS_DELTA_THRESHOLD
                || Math.abs(input.environmentalDelta()) > DEEP_ANALYSIS_DELTA_THRESHOLD
                || Math.abs(input.socialDelta()) > DEEP_ANALYSIS_DELTA_THRESHOLD
                || Math.abs(input.governanceDelta()) > DEEP_ANALYSIS_DELTA_THRESHOLD;

        if (hasSignificantDelta || hasDataQualityRisk(input.dataQualityNotes())) {
            return AnalysisRoute.DEEP_ANALYSIS;
        }
        return AnalysisRoute.FAST_PATH;
    }

    private boolean hasDataQualityRisk(String dataQualityNotes) {
        if (dataQualityNotes == null || dataQualityNotes.isBlank()) {
            return false;
        }
        String normalized = Normalizer.normalize(dataQualityNotes, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);

        return QUALITY_RISK_KEYWORDS.stream().anyMatch(normalized::contains);
    }
}
