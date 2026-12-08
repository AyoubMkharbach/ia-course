package com.iacourse.esgpulse.infrastructure.ai;

import com.iacourse.esgpulse.domain.model.EsgAnalysisResult;
import com.iacourse.esgpulse.domain.model.EsgScoreSnapshot;
import com.iacourse.esgpulse.domain.model.EsgVariationInput;
import com.iacourse.esgpulse.domain.port.EsgAnalyzerPort;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test d'intégration réel contre Google Gemini.
 * Exécuté uniquement si la variable d'environnement GEMINI_API_KEY est définie.
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY", matches = ".+")
class SpringAiEsgAnalyzerLiveIT {

    @Autowired
    private EsgAnalyzerPort esgAnalyzer;

    @Test
    void shouldAnalyzeRealVariationWithGemini() {
        var previous = new EsgScoreSnapshot(
                "CORP-GREEN-01", "Helios Energy Europe", "Utilities", "2025-Q4",
                74.0, 78.0, 71.0, 73.0,
                List.of("Mise en service de deux parcs solaires (320 MW)")
        );
        var current = new EsgScoreSnapshot(
                "CORP-GREEN-01", "Helios Energy Europe", "Utilities", "2026-Q1",
                67.5, 69.0, 64.5, 73.0,
                List.of(
                        "Amende réglementaire de 4.2 M€ pour rejets thermiques",
                        "Grève de 12 jours chez un sous-traitant de maintenance"
                )
        );

        EsgAnalysisResult result = esgAnalyzer.analyze(
                new EsgVariationInput(previous, current, "Rapport social sous-traitants encore préliminaire.")
        );

        assertThat(result.overallDelta()).isEqualTo(-6.5);
        assertThat(result.confidenceScore()).isBetween(0.0, 1.0);
        assertThat(result.executiveSummary()).isNotBlank();
        assertThat(result.drivers()).isNotEmpty();
        assertThat(result.promptVersion()).isEqualTo("v1");
    }
}
