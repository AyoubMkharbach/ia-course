package com.iacourse.esgpulse.infrastructure.eval;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iacourse.esgpulse.domain.model.EsgAnalysisResult;
import com.iacourse.esgpulse.infrastructure.ai.EsgAnalysisValidator;
import com.iacourse.esgpulse.infrastructure.ai.SpringAiEsgAnalyzer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.evaluation.EvaluationRequest;
import org.springframework.ai.evaluation.EvaluationResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Benchmark live comparant les prompts v1 et v2 sur le Golden Dataset ESG
 * avec Evals déterministes + LLM-as-a-Judge (Spring AI Evaluator) + Calibration.
 *
 * Exécution : mvn test -Dtest=EsgGoldenDatasetLiveEvalIT
 */
@SpringBootTest
@Tag("live-eval")
class EsgGoldenDatasetLiveEvalIT {

    @Autowired
    private ChatClient esgChatClient;

    @Autowired
    private EsgAnalysisValidator validator;

    @Autowired
    private DeterministicEsgEvalScorer deterministicScorer;

    @Autowired
    private EsgFaithfulnessJudgeEvaluator faithfulnessJudge;

    @Autowired
    private ConfidenceCalibrationMetrics calibrationMetrics;

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${spring.ai.google.genai.api-key:not-configured}")
    private String apiKey;

    @Test
    void shouldBenchmarkV1VsV2OnGoldenDatasetAndEnforceCiQualityGate() throws IOException {
        Assumptions.assumeTrue(
                apiKey != null && !apiKey.isBlank() && !"not-configured".equals(apiKey),
                "Clé API Gemini non configurée : benchmark live ignoré."
        );

        List<EsgEvalCase> dataset = loadGoldenDataset();

        CalibrationReport v1Report = runSuite("prompt-v1", "prompts/esg-variation-analysis-v1.st", "v1", dataset);
        CalibrationReport v2Report = runSuite("prompt-v2", "prompts/esg-variation-analysis-v2.st", "v2", dataset);
        CalibrationReport v3Report = runSuite("prompt-v3", "prompts/esg-variation-analysis-v3.st", "v3", dataset);

        System.out.println("\n" + calibrationMetrics.formatReport("PROMPT V1", v1Report));
        System.out.println(calibrationMetrics.formatReport("PROMPT V2", v2Report));
        System.out.println(calibrationMetrics.formatReport("PROMPT V3", v3Report));

        // Quality Gates CI sur la version active (v3)
        assertThat(v3Report.passRate())
                .as("Le pass rate CI de v3 sur le Golden Dataset doit être >= 80%%")
                .isGreaterThanOrEqualTo(0.80);

        // Exercice 3 : tolérance zéro sur les erreurs sur-confiantes (>= 0.80)
        assertThat(v3Report.overconfidenceRate())
                .as("Tolérance zéro CI : aucune erreur avec confidenceScore >= 0.80 autorisée")
                .isEqualTo(0.0);
    }

    private CalibrationReport runSuite(
            String label,
            String promptPath,
            String promptVersion,
            List<EsgEvalCase> dataset
    ) {
        var analyzer = new SpringAiEsgAnalyzer(
                esgChatClient,
                new ClassPathResource(promptPath),
                promptVersion,
                validator
        );

        List<CalibrationObservation> observations = new ArrayList<>();

        for (EsgEvalCase evalCase : dataset) {
            try {
                EsgAnalysisResult result = analyzer.analyze(evalCase.input());
                DeterministicEvalOutcome det = deterministicScorer.evaluate(evalCase, result);

                // Couche 2 : LLM-as-a-Judge sur la fidélité factuelle via l'interface Spring AI Evaluator
                EvaluationResponse judgeResp = faithfulnessJudge.evaluate(new EvaluationRequest(
                        evalCase.description(),
                        List.of(new Document(evalCase.input().toString())),
                        result.toString()
                ));

                boolean fullyPassed = det.passed() && judgeResp.isPass();
                observations.add(new CalibrationObservation(evalCase.caseId(), result.confidenceScore(), fullyPassed));

                System.out.printf("[%s] %-28s | conf=%.2f | det=%-5s | judge=%-5s | issues=%s%n",
                        label, evalCase.caseId(), result.confidenceScore(),
                        det.passed() ? "PASS" : "FAIL",
                        judgeResp.isPass() ? "PASS" : "FAIL",
                        det.failures().isEmpty() ? (judgeResp.isPass() ? "-" : judgeResp.getFeedback()) : det.failures());
            } catch (RuntimeException ex) {
                observations.add(new CalibrationObservation(evalCase.caseId(), 0.0, false));
                System.out.printf("[%s] %-28s | CRASH | error=%s%n",
                        label, evalCase.caseId(), ex.getMessage());
            }
        }

        return calibrationMetrics.compute(observations);
    }

    private List<EsgEvalCase> loadGoldenDataset() throws IOException {
        try (var stream = new ClassPathResource("evals/esg-golden-dataset.json").getInputStream()) {
            return objectMapper.readValue(stream, new TypeReference<>() {});
        }
    }
}
