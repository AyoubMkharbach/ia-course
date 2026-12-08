package com.iacourse.esgpulse.domain.model;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

public record EvaluationFeedback(
        @JsonPropertyDescription("true si l'analyse est factuelle, cohérente avec les deltas et correctement calibrée ; false uniquement en cas de défaut réel")
        boolean approved,

        @JsonPropertyDescription("Liste des défauts factuels, omissions majeures ou erreurs de calibration détectés (liste vide si approuvé)")
        List<String> issues,

        @JsonPropertyDescription("Instructions précises et concises pour corriger le brouillon (chaîne vide si approuvé)")
        String improvementInstructions
) {
}
