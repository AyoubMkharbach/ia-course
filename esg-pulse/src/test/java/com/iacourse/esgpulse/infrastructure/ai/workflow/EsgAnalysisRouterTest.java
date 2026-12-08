package com.iacourse.esgpulse.infrastructure.ai.workflow;

import com.iacourse.esgpulse.domain.model.AnalysisRoute;
import com.iacourse.esgpulse.domain.model.EsgScoreSnapshot;
import com.iacourse.esgpulse.domain.model.EsgVariationInput;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EsgAnalysisRouterTest {

    private final EsgAnalysisRouter router = new EsgAnalysisRouter();

    @Test
    void shouldRouteToFastPathWhenAllDeltasAreWithinThreshold() {
        var prev = new EsgScoreSnapshot("ID-1", "Alba", "Tech", "2025-Q4", 80.0, 80.0, 80.0, 80.0, List.of());
        var curr = new EsgScoreSnapshot("ID-1", "Alba", "Tech", "2026-Q1", 81.5, 82.0, 78.5, 81.0, List.of());

        assertThat(router.route(new EsgVariationInput(prev, curr, ""))).isEqualTo(AnalysisRoute.FAST_PATH);
    }

    @Test
    void shouldRouteToDeepAnalysisWhenSinglePillarDeltaExceedsThresholdEvenIfGlobalIsSmall() {
        // Global delta = 0.0, mais E baisse de -6.0 et S monte de +6.0 -> compensation cachée !
        var prev = new EsgScoreSnapshot("ID-2", "Helios", "Energy", "2025-Q4", 75.0, 80.0, 70.0, 75.0, List.of());
        var curr = new EsgScoreSnapshot("ID-2", "Helios", "Energy", "2026-Q1", 75.0, 74.0, 76.0, 75.0, List.of());

        assertThat(router.route(new EsgVariationInput(prev, curr, ""))).isEqualTo(AnalysisRoute.DEEP_ANALYSIS);
    }

    @Test
    void shouldRouteToDeepAnalysisWhenDataQualityNotesContainRiskSignalEvenWithSmallDeltas() {
        var prev = new EsgScoreSnapshot("ID-3", "Alba", "Tech", "2025-Q4", 80.0, 80.0, 80.0, 80.0, List.of());
        var curr = new EsgScoreSnapshot("ID-3", "Alba", "Tech", "2026-Q1", 80.5, 81.0, 80.0, 80.5, List.of());

        assertThat(router.route(new EsgVariationInput(prev, curr, "Données sociales encore préliminaires")))
                .isEqualTo(AnalysisRoute.DEEP_ANALYSIS);
        assertThat(router.route(new EsgVariationInput(prev, curr, "Rapport environnement non audité")))
                .isEqualTo(AnalysisRoute.DEEP_ANALYSIS);
    }
}
