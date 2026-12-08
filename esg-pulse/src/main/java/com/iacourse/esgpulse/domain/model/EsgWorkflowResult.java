package com.iacourse.esgpulse.domain.model;

import java.util.List;

public record EsgWorkflowResult(
        EsgAnalysisResult analysis,
        AnalysisRoute route,
        int evaluatorIterations,
        boolean approvedByEvaluator,
        List<String> evaluatorIssues
) {
}
