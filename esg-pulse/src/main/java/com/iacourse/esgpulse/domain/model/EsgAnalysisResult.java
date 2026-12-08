package com.iacourse.esgpulse.domain.model;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

public record EsgAnalysisResult(
        @JsonPropertyDescription("Nom de l'entreprise analysée")
        String companyName,

        @JsonPropertyDescription("Variation globale exacte du score ESG (score courant - score précédent)")
        double overallDelta,

        @JsonPropertyDescription("Synthèse exécutive en 2 à 3 phrases maximum, factuelle et sans spéculation")
        String executiveSummary,

        @JsonPropertyDescription("Liste des facteurs explicatifs par pilier ESG")
        List<PillarDriver> drivers,

        @JsonPropertyDescription("Score de confiance strictement compris entre 0.0 et 1.0 selon la rubrique fournie")
        double confidenceScore,

        @JsonPropertyDescription("Justification explicite du score de confiance attribué")
        String confidenceJustification,

        @JsonPropertyDescription("Liste des zones d'ombre, données manquantes ou écarts non expliqués (liste vide si aucune)")
        List<String> dataGaps,

        @JsonPropertyDescription("Version du prompt utilisée pour générer cette analyse")
        String promptVersion
) {
}
