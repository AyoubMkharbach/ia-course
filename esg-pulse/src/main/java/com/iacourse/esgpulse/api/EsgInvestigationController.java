package com.iacourse.esgpulse.api;

import com.iacourse.esgpulse.domain.model.InvestigationReport;
import com.iacourse.esgpulse.domain.port.EsgInvestigationPort;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/esg")
public class EsgInvestigationController {

    private final EsgInvestigationPort investigationAgent;

    public EsgInvestigationController(EsgInvestigationPort investigationAgent) {
        this.investigationAgent = investigationAgent;
    }

    @PostMapping("/investigate")
    public InvestigationReport investigate(@Valid @RequestBody InvestigationRequest request) {
        return investigationAgent.investigate(request.question(), Boolean.TRUE.equals(request.readOnly()));
    }

    public record InvestigationRequest(@NotBlank String question, Boolean readOnly) {
    }
}
