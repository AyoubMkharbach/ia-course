package com.iacourse.esgpulse.api;

import com.iacourse.esgpulse.domain.model.EsgAnalysisResult;
import com.iacourse.esgpulse.domain.model.EsgScoreSnapshot;
import com.iacourse.esgpulse.domain.model.EsgVariationInput;
import com.iacourse.esgpulse.domain.model.EsgWorkflowResult;
import com.iacourse.esgpulse.domain.port.EsgAnalyzerPort;
import com.iacourse.esgpulse.domain.port.EsgWorkflowPort;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/esg")
public class EsgAnalysisController {

    private final EsgAnalyzerPort esgAnalyzer;
    private final EsgWorkflowPort esgWorkflow;

    public EsgAnalysisController(EsgAnalyzerPort esgAnalyzer, EsgWorkflowPort esgWorkflow) {
        this.esgAnalyzer = esgAnalyzer;
        this.esgWorkflow = esgWorkflow;
    }

    @PostMapping("/analyze")
    public EsgAnalysisResult analyze(@Valid @RequestBody EsgVariationInput input) {
        return esgAnalyzer.analyze(input);
    }

    @PostMapping("/analyze/orchestrated")
    public EsgWorkflowResult analyzeOrchestrated(@Valid @RequestBody EsgVariationInput input) {
        return esgWorkflow.execute(input);
    }

    @GetMapping("/sample")
    public EsgVariationInput samplePayload() {
        var previous = new EsgScoreSnapshot(
                "CORP-GREEN-01",
                "Helios Energy Europe",
                "Utilities & Renewables",
                "2025-Q4",
                74.0,
                78.0,
                71.0,
                73.0,
                List.of(
                        "Mise en service de deux parcs solaires (320 MW) en Espagne",
                        "Audit de sécurité annuel sans incident majeur"
                )
        );

        var current = new EsgScoreSnapshot(
                "CORP-GREEN-01",
                "Helios Energy Europe",
                "Utilities & Renewables",
                "2026-Q1",
                67.5,
                69.0,
                64.5,
                73.0,
                List.of(
                        "Amende réglementaire de 4.2 M€ pour dépassement temporaire de rejets thermiques sur un site",
                        "Grève de 12 jours chez un sous-traitant de maintenance concernant les conditions de travail",
                        "Publication du rapport de gouvernance 2026 conforme aux standards attendus"
                )
        );

        return new EsgVariationInput(
                previous,
                current,
                "Données auditées complètes pour E et G ; rapport social sous-traitants encore préliminaire."
        );
    }

    @GetMapping("/sample/contradictory")
    public EsgVariationInput contradictorySamplePayload() {
        var previous = new EsgScoreSnapshot(
                "CORP-MAT-09",
                "Nordic Materials Group",
                "Industrial Materials",
                "2025-Q4",
                76.0,
                80.0,
                74.0,
                74.0,
                List.of(
                        "Certification ISO 14001 renouvelée sur 3 sites européens"
                )
        );

        var current = new EsgScoreSnapshot(
                "CORP-MAT-09",
                "Nordic Materials Group",
                "Industrial Materials",
                "2026-Q1",
                70.0,
                62.0,
                74.0,
                74.0,
                List.of(
                        "Lancement d'un programme interne de formation cybersécurité",
                        "Nomination de deux administrateurs indépendants au conseil d'administration"
                )
        );

        return new EsgVariationInput(previous, current, "");
    }

    @GetMapping("/sample/stable")
    public EsgVariationInput stableSamplePayload() {
        var previous = new EsgScoreSnapshot(
                "CORP-TECH-04",
                "Alba Cloud Systems",
                "Enterprise Software",
                "2025-Q4",
                81.0,
                82.0,
                80.0,
                81.0,
                List.of("Rapport carbone Scope 1 & 2 audité sans réserve")
        );

        var current = new EsgScoreSnapshot(
                "CORP-TECH-04",
                "Alba Cloud Systems",
                "Enterprise Software",
                "2026-Q1",
                82.0,
                83.5,
                81.0,
                81.5,
                List.of(
                        "Transition de 15% de datacenters supplémentaires vers des contrats PPA renouvelables",
                        "Taux de rétention employés stable à 94%"
                )
        );

        return new EsgVariationInput(previous, current, "Données auditées complètes sur les trois piliers.");
    }
}
