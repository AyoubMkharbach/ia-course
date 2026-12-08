package com.iacourse.esgpulse.infrastructure.data;

import com.iacourse.esgpulse.domain.model.CompanySummary;
import com.iacourse.esgpulse.domain.model.ControversySeverity;
import com.iacourse.esgpulse.domain.model.EsgControversy;
import com.iacourse.esgpulse.domain.model.EsgPillar;
import com.iacourse.esgpulse.domain.model.EsgScoreSnapshot;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class InMemoryEsgDataStore {

    private final Map<String, List<EsgScoreSnapshot>> scoreHistoryByCompany;
    private final Map<String, List<EsgControversy>> controversiesByCompany;

    public InMemoryEsgDataStore() {
        this.scoreHistoryByCompany = Map.of(
                "CORP-MAT-09", List.of(
                        new EsgScoreSnapshot("CORP-MAT-09", "Nordic Materials Group", "Industrial Materials", "2025-Q3",
                                75.5, 79.0, 74.0, 73.5, List.of("Audit environnemental annuel conforme")),
                        new EsgScoreSnapshot("CORP-MAT-09", "Nordic Materials Group", "Industrial Materials", "2025-Q4",
                                76.0, 80.0, 74.0, 74.0, List.of("Certification ISO 14001 renouvelée sur 3 sites européens")),
                        new EsgScoreSnapshot("CORP-MAT-09", "Nordic Materials Group", "Industrial Materials", "2026-Q1",
                                70.0, 62.0, 74.0, 74.0, List.of(
                                        "Lancement d'un programme interne de formation cybersécurité",
                                        "Nomination de deux administrateurs indépendants"))
                ),
                "CORP-GREEN-01", List.of(
                        new EsgScoreSnapshot("CORP-GREEN-01", "Helios Energy Europe", "Utilities & Renewables", "2025-Q4",
                                74.0, 78.0, 71.0, 73.0, List.of("Mise en service de deux parcs solaires (320 MW)")),
                        new EsgScoreSnapshot("CORP-GREEN-01", "Helios Energy Europe", "Utilities & Renewables", "2026-Q1",
                                67.5, 69.0, 64.5, 73.0, List.of("Amende réglementaire de 4.2 M€", "Grève de 12 jours sous-traitant"))
                ),
                "CORP-TECH-04", List.of(
                        new EsgScoreSnapshot("CORP-TECH-04", "Alba Cloud Systems", "Enterprise Software", "2025-Q4",
                                81.0, 82.0, 80.0, 81.0, List.of("Rapport carbone Scope 1 & 2 audité sans réserve")),
                        new EsgScoreSnapshot("CORP-TECH-04", "Alba Cloud Systems", "Enterprise Software", "2026-Q1",
                                82.0, 83.5, 81.0, 81.5, List.of("Transition 15% datacenters vers PPA renouvelables"))
                )
        );

        // 7 controverses pour CORP-MAT-09 afin de démontrer le Context Budgeting (pagination / troncature)
        this.controversiesByCompany = Map.of(
                "CORP-MAT-09", List.of(
                        new EsgControversy("CONT-2026-001", "CORP-MAT-09", EsgPillar.ENVIRONMENT, ControversySeverity.CRITICAL,
                                "2026-02-14", "Déversement accidentel de solvants industriels sur le site de Bergen",
                                "Fuite non déclarée pendant 72h dans un affluent local ; enquête ouverte par l'Agence norvégienne de l'environnement avec suspension temporaire de la licence ISO 14001 sur ce site.",
                                "Norwegian Environment Agency Report #NE-2026-441"),
                        new EsgControversy("CONT-2026-002", "CORP-MAT-09", EsgPillar.ENVIRONMENT, ControversySeverity.HIGH,
                                "2026-01-28", "Dépassement de 22% des quotas d'émissions Scope 1 en Finlande",
                                "Panne prolongée d'un système de filtration thermique sur l'usine de Tampere ayant entraîné un dépassement trimestriel des seuils autorisés.",
                                "EU ETS Quarterly Registry 2026-Q1"),
                        new EsgControversy("CONT-2025-019", "CORP-MAT-09", EsgPillar.SOCIAL, ControversySeverity.MEDIUM,
                                "2025-11-10", "Retard de mise en conformité ergonomie entrepôt Malmö",
                                "Avertissement administratif mineur résolu sous 30 jours.",
                                "Swedish Work Environment Authority"),
                        new EsgControversy("CONT-2025-014", "CORP-MAT-09", EsgPillar.ENVIRONMENT, ControversySeverity.LOW,
                                "2025-09-04", "Plainte riverains pour nuisances sonores nocturnes",
                                "Mesures acoustiques conformes après réorganisation des livraisons.",
                                "Municipal Environmental Bulletin"),
                        new EsgControversy("CONT-2025-011", "CORP-MAT-09", EsgPillar.GOVERNANCE, ControversySeverity.LOW,
                                "2025-08-19", "Publication tardive d'une annexe de rémunération",
                                "Retard de 5 jours corrigé sans sanction.",
                                "Nordic Corporate Governance Monitor"),
                        new EsgControversy("CONT-2025-008", "CORP-MAT-09", EsgPillar.SOCIAL, ControversySeverity.LOW,
                                "2025-06-12", "Taux d'absentéisme temporairement élevé sur un site logistique",
                                "Plan d'action interne déployé au T3 2025.",
                                "Internal HR Disclosure"),
                        new EsgControversy("CONT-2025-003", "CORP-MAT-09", EsgPillar.ENVIRONMENT, ControversySeverity.LOW,
                                "2025-04-02", "Écart mineur de déclaration de déchets non dangereux",
                                "Correction comptable sans impact réglementaire.",
                                "Annual Sustainability Addendum")
                ),
                "CORP-GREEN-01", List.of(
                        new EsgControversy("CONT-2026-010", "CORP-GREEN-01", EsgPillar.ENVIRONMENT, ControversySeverity.HIGH,
                                "2026-01-19", "Amende de 4.2 M€ pour rejets thermiques temporaires",
                                "Dépassement ponctuel de température de rejet sur une centrale en Espagne.",
                                "Spanish Ministry for Ecological Transition"),
                        new EsgControversy("CONT-2026-011", "CORP-GREEN-01", EsgPillar.SOCIAL, ControversySeverity.MEDIUM,
                                "2026-02-03", "Grève de 12 jours chez un sous-traitant de maintenance",
                                "Revendications portant sur les horaires de nuit et les primes de sécurité.",
                                "European Industrial Relations Observatory")
                ),
                "CORP-TECH-04", List.of()
        );
    }

    public List<CompanySummary> listCompanies() {
        return scoreHistoryByCompany.values().stream()
                .map(history -> {
                    EsgScoreSnapshot latest = history.getLast();
                    return new CompanySummary(
                            latest.companyId(),
                            latest.companyName(),
                            latest.sector(),
                            latest.period(),
                            latest.globalScore()
                    );
                })
                .sorted(Comparator.comparing(CompanySummary::companyId))
                .toList();
    }

    public Optional<List<EsgScoreSnapshot>> findScoreHistory(String companyId) {
        return Optional.ofNullable(scoreHistoryByCompany.get(companyId));
    }

    public Optional<CompanySummary> findCompany(String companyId) {
        return findScoreHistory(companyId).map(history -> {
            EsgScoreSnapshot latest = history.getLast();
            return new CompanySummary(
                    latest.companyId(),
                    latest.companyName(),
                    latest.sector(),
                    latest.period(),
                    latest.globalScore()
            );
        });
    }

    public Optional<List<EsgControversy>> findControversies(
            String companyId,
            EsgPillar pillarFilter,
            ControversySeverity minSeverity
    ) {
        List<EsgControversy> all = controversiesByCompany.get(companyId);
        if (all == null) {
            return Optional.empty();
        }
        List<EsgControversy> filtered = all.stream()
                .filter(c -> pillarFilter == null || c.pillar() == pillarFilter)
                .filter(c -> minSeverity == null || c.severity().rank() >= minSeverity.rank())
                .sorted(Comparator.comparingInt((EsgControversy c) -> c.severity().rank()).reversed()
                        .thenComparing(EsgControversy::date, Comparator.reverseOrder()))
                .toList();
        return Optional.of(filtered);
    }
}
