package com.iacourse.esgpulse.infrastructure.ai;

import com.iacourse.esgpulse.domain.model.EsgAnalysisResult;
import com.iacourse.esgpulse.domain.model.EsgVariationInput;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class EsgAnalysisValidator {

    private static final Logger log = LoggerFactory.getLogger(EsgAnalysisValidator.class);
    private static final double DELTA_TOLERANCE = 0.01;
    public static final double MAX_CONFIDENCE_WITH_DATA_GAPS = 0.84;

    public EsgAnalysisResult validateAndNormalize(
            EsgAnalysisResult result,
            EsgVariationInput input,
            String promptVersion
    ) {
        if (result == null) {
            throw new EsgAnalysisException("Le modèle n'a retourné aucune analyse structurée.");
        }
        if (result.confidenceScore() < 0.0 || result.confidenceScore() > 1.0) {
            throw new EsgAnalysisException(
                    "Score de confiance hors bornes [0.0, 1.0] : " + result.confidenceScore());
        }
        if (Math.abs(result.overallDelta() - input.overallDelta()) > DELTA_TOLERANCE) {
            throw new EsgAnalysisException(
                    "Incohérence sur overallDelta : attendu=" + input.overallDelta()
                            + ", reçu=" + result.overallDelta());
        }

        List<String> sanitizedDataGaps = result.dataGaps() == null
                ? List.of()
                : result.dataGaps().stream()
                        .filter(gap -> gap != null && !gap.isBlank())
                        .map(String::trim)
                        .toList();

        double normalizedConfidence = result.confidenceScore();
        String normalizedJustification = result.confidenceJustification() != null
                ? result.confidenceJustification()
                : "";

        if (!sanitizedDataGaps.isEmpty() && normalizedConfidence > MAX_CONFIDENCE_WITH_DATA_GAPS) {
            log.warn(
                    "Garde-fou ESG déclenché (companyId={}, promptVersion={}): confidenceScore={} plafonné à {} car {} dataGap(s) détecté(s).",
                    input.currentSnapshot().companyId(),
                    promptVersion,
                    normalizedConfidence,
                    MAX_CONFIDENCE_WITH_DATA_GAPS,
                    sanitizedDataGaps.size()
            );
            normalizedConfidence = MAX_CONFIDENCE_WITH_DATA_GAPS;
            normalizedJustification = normalizedJustification
                    + " [Score plafonné à " + MAX_CONFIDENCE_WITH_DATA_GAPS
                    + " par garde-fou déterministe : zones d'ombre présentes dans dataGaps]";
        }

        return new EsgAnalysisResult(
                result.companyName() != null ? result.companyName() : input.currentSnapshot().companyName(),
                input.overallDelta(),
                result.executiveSummary(),
                result.drivers() != null ? result.drivers() : List.of(),
                normalizedConfidence,
                normalizedJustification.trim(),
                sanitizedDataGaps,
                promptVersion
        );
    }
}
