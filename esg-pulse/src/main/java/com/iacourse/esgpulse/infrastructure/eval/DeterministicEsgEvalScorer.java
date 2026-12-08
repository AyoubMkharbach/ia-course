package com.iacourse.esgpulse.infrastructure.eval;

import com.iacourse.esgpulse.domain.model.EsgAnalysisResult;
import com.iacourse.esgpulse.infrastructure.ai.EsgAnalysisValidator;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

@Component
public class DeterministicEsgEvalScorer {

    private static final double DELTA_TOLERANCE = 0.01;

    public DeterministicEvalOutcome evaluate(EsgEvalCase evalCase, EsgAnalysisResult result) {
        List<String> failures = new ArrayList<>();

        if (result == null) {
            return new DeterministicEvalOutcome(evalCase.caseId(), false, 0.0, List.of("Résultat null"));
        }

        double expectedDelta = evalCase.input().overallDelta();
        if (Math.abs(result.overallDelta() - expectedDelta) > DELTA_TOLERANCE) {
            failures.add("overallDelta attendu=" + expectedDelta + ", reçu=" + result.overallDelta());
        }

        double confidence = result.confidenceScore();
        if (confidence < evalCase.expectedMinConfidence() || confidence > evalCase.expectedMaxConfidence()) {
            failures.add("confidenceScore=" + confidence + " hors plage attendue ["
                    + evalCase.expectedMinConfidence() + ", " + evalCase.expectedMaxConfidence() + "]");
        }

        boolean hasDataGaps = result.dataGaps() != null && !result.dataGaps().isEmpty();
        if (evalCase.expectDataGaps() && !hasDataGaps) {
            failures.add("dataGaps attendu non vide, mais liste vide reçue");
        } else if (!evalCase.expectDataGaps() && hasDataGaps) {
            failures.add("Aucun dataGap attendu, mais reçu : " + result.dataGaps());
        }

        if (hasDataGaps && confidence > EsgAnalysisValidator.MAX_CONFIDENCE_WITH_DATA_GAPS) {
            failures.add("Invariant violé : dataGaps non vide mais confidenceScore=" + confidence + " > "
                    + EsgAnalysisValidator.MAX_CONFIDENCE_WITH_DATA_GAPS);
        }

        String fullNormalizedText = normalize(concatenateText(result));

        if (evalCase.requiredKeywords() != null) {
            for (String keyword : evalCase.requiredKeywords()) {
                if (!fullNormalizedText.contains(normalize(keyword))) {
                    failures.add("Mot-clé factuel requis absent : '" + keyword + "'");
                }
            }
        }

        if (evalCase.forbiddenKeywords() != null) {
            for (String forbidden : evalCase.forbiddenKeywords()) {
                if (fullNormalizedText.contains(normalize(forbidden))) {
                    failures.add("Hallucination/spéculation interdite détectée : '" + forbidden + "'");
                }
            }
        }

        return new DeterministicEvalOutcome(
                evalCase.caseId(),
                failures.isEmpty(),
                confidence,
                List.copyOf(failures)
        );
    }

    private String concatenateText(EsgAnalysisResult result) {
        String driversText = result.drivers() == null ? "" : result.drivers().stream()
                .map(d -> d.pillar() + " " + d.summary() + " " + d.evidence())
                .collect(Collectors.joining(" "));
        String gapsText = result.dataGaps() == null ? "" : String.join(" ", result.dataGaps());
        return String.join(" ",
                safe(result.companyName()),
                safe(result.executiveSummary()),
                driversText,
                safe(result.confidenceJustification()),
                gapsText
        );
    }

    private String safe(String value) {
        return value != null ? value : "";
    }

    private String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
    }
}
