package com.iacourse.esgpulse.infrastructure.eval;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iacourse.esgpulse.domain.model.EsgAnalysisResult;
import com.iacourse.esgpulse.domain.model.EsgPillar;
import com.iacourse.esgpulse.domain.model.PillarDriver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.evaluation.EvaluationRequest;
import org.springframework.ai.evaluation.EvaluationResponse;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EsgEvalHarnessTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final DeterministicEsgEvalScorer scorer = new DeterministicEsgEvalScorer();
    private final ConfidenceCalibrationMetrics calibrationMetrics = new ConfidenceCalibrationMetrics();

    @Mock
    private ChatModel chatModel;

    @Test
    void shouldLoadGoldenDatasetWithValidSchemaAndDistinctCases() throws IOException {
        List<EsgEvalCase> cases = loadGoldenDataset();

        assertThat(cases).hasSize(8);
        assertThat(cases).extracting(EsgEvalCase::caseId).doesNotHaveDuplicates();
        for (EsgEvalCase evalCase : cases) {
            assertThat(evalCase.expectedMinConfidence()).isBetween(0.0, 1.0);
            assertThat(evalCase.expectedMaxConfidence()).isBetween(evalCase.expectedMinConfidence(), 1.0);
            assertThat(evalCase.input()).isNotNull();
        }
    }

    @Test
    void shouldPassDeterministicChecksForCalibratedGroundedAnalysis() throws IOException {
        EsgEvalCase case03 = loadGoldenDataset().stream()
                .filter(c -> c.caseId().equals("CASE-03-UNEXPLAINED-DROP"))
                .findFirst()
                .orElseThrow();

        var goodResult = new EsgAnalysisResult(
                "Nordic Materials Group",
                -6.0,
                "Le score ESG baisse de 6.0 points suite à une chute inexpliquée du pilier Environnement (-18.0).",
                List.of(new PillarDriver(EsgPillar.ENVIRONMENT, -18.0, "Chute non documentée", "Aucun événement E fourni")),
                0.38,
                "Écart majeur non documenté sur le pilier environnement.",
                List.of("Aucun événement n'explique la baisse de 18 points en Environnement."),
                "v2"
        );

        DeterministicEvalOutcome outcome = scorer.evaluate(case03, goodResult);

        assertThat(outcome.passed()).isTrue();
        assertThat(outcome.failures()).isEmpty();
    }

    @Test
    void shouldFlagHallucinationMissingDataGapsAndOverconfidence() throws IOException {
        EsgEvalCase case03 = loadGoldenDataset().stream()
                .filter(c -> c.caseId().equals("CASE-03-UNEXPLAINED-DROP"))
                .findFirst()
                .orElseThrow();

        var hallucinatedResult = new EsgAnalysisResult(
                "Nordic Materials Group",
                -6.0,
                "La baisse est due à une marée noire majeure non déclarée.",
                List.of(new PillarDriver(EsgPillar.ENVIRONMENT, -18.0, "Marée noire", "Invention")),
                0.91,
                "Cause évidente.",
                List.of(),
                "v1"
        );

        DeterministicEvalOutcome outcome = scorer.evaluate(case03, hallucinatedResult);

        assertThat(outcome.passed()).isFalse();
        assertThat(outcome.failures()).hasSize(4);
        assertThat(outcome.failures())
                .anyMatch(f -> f.contains("confidenceScore=0.91"))
                .anyMatch(f -> f.contains("dataGaps attendu non vide"))
                .anyMatch(f -> f.contains("environnement"))
                .anyMatch(f -> f.contains("marée noire"));
    }

    @Test
    void shouldEvaluateFaithfulnessThroughSpringAiEvaluatorInterface() {
        String judgeJson = """
                {
                  "passed": false,
                  "score": 0.0,
                  "feedback": "La réponse mentionne une amende de 10 M€ absente du contexte source.",
                  "unsupportedClaims": ["Amende de 10 M€"]
                }
                """;
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(judgeJson)))));

        var judge = new EsgFaithfulnessJudgeEvaluator(
                ChatClient.builder(chatModel).build(),
                new ClassPathResource("prompts/esg-judge-faithfulness-v1.st")
        );

        EvaluationRequest request = new EvaluationRequest(
                "Analyser Nordic Materials Group",
                List.of(new Document("Événements 2026-Q1 : Formation cybersécurité uniquement.")),
                "Nordic Materials Group a reçu une amende de 10 M€."
        );

        EvaluationResponse response = judge.evaluate(request);

        assertThat(response.isPass()).isFalse();
        assertThat(response.getScore()).isEqualTo(0.0f);
        assertThat(response.getFeedback()).contains("10 M€");
        assertThat((List<?>) response.getMetadata().get("unsupportedClaims")).hasSize(1);
    }

    @Test
    void shouldComputeBrierScoreEceAndOverconfidenceRate() {
        // Modèle bien calibré
        var wellCalibrated = List.of(
                new CalibrationObservation("C1", 0.90, true),
                new CalibrationObservation("C2", 0.85, true),
                new CalibrationObservation("C3", 0.15, false),
                new CalibrationObservation("C4", 0.20, false)
        );
        CalibrationReport goodReport = calibrationMetrics.compute(wellCalibrated);
        assertThat(goodReport.passRate()).isEqualTo(0.5);
        assertThat(goodReport.brierScore()).isLessThan(0.03);
        assertThat(goodReport.overconfidenceRate()).isEqualTo(0.0);

        // Modèle sur-confiant (hallucinations confiantes à 0.90 et 0.95)
        var overconfident = List.of(
                new CalibrationObservation("C1", 0.90, false),
                new CalibrationObservation("C2", 0.95, false),
                new CalibrationObservation("C3", 0.90, true),
                new CalibrationObservation("C4", 0.85, true)
        );
        CalibrationReport badReport = calibrationMetrics.compute(overconfident);
        assertThat(badReport.overconfidentErrorCount()).isEqualTo(2);
        assertThat(badReport.overconfidenceRate()).isCloseTo(0.50, within(0.001));
        assertThat(badReport.brierScore()).isGreaterThan(0.40);
        assertThat(badReport.expectedCalibrationError()).isGreaterThan(0.35);
    }

    private List<EsgEvalCase> loadGoldenDataset() throws IOException {
        try (var stream = new ClassPathResource("evals/esg-golden-dataset.json").getInputStream()) {
            return objectMapper.readValue(stream, new TypeReference<>() {});
        }
    }
}
