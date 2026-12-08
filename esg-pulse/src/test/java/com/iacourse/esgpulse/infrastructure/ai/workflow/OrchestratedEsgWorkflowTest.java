package com.iacourse.esgpulse.infrastructure.ai.workflow;

import com.iacourse.esgpulse.domain.model.AnalysisRoute;
import com.iacourse.esgpulse.domain.model.EsgAnalysisResult;
import com.iacourse.esgpulse.domain.model.EsgPillar;
import com.iacourse.esgpulse.domain.model.EsgScoreSnapshot;
import com.iacourse.esgpulse.domain.model.EsgVariationInput;
import com.iacourse.esgpulse.domain.model.EsgWorkflowResult;
import com.iacourse.esgpulse.domain.port.EsgAnalyzerPort;
import com.iacourse.esgpulse.infrastructure.ai.EsgAnalysisException;
import com.iacourse.esgpulse.infrastructure.ai.EsgAnalysisValidator;
import com.iacourse.esgpulse.infrastructure.ai.advisor.PromptAuditAdvisor;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.core.io.ClassPathResource;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrchestratedEsgWorkflowTest {

    @Mock
    private ChatModel chatModel;

    @Mock
    private EsgAnalyzerPort fastPathAnalyzer;

    private OrchestratedEsgWorkflow workflow;

    @BeforeEach
    void setUp() {
        ChatClient chatClient = ChatClient.builder(chatModel)
                .defaultAdvisors(new PromptAuditAdvisor())
                .build();
        Executor directExecutor = Runnable::run;

        workflow = new OrchestratedEsgWorkflow(
                new EsgAnalysisRouter(),
                fastPathAnalyzer,
                chatClient,
                new EsgAnalysisValidator(),
                directExecutor,
                new ClassPathResource("prompts/esg-pillar-analysis-v1.st"),
                new ClassPathResource("prompts/esg-synthesis-v1.st"),
                new ClassPathResource("prompts/esg-evaluator-v1.st"),
                2
        );
    }

    @Test
    void shouldUseFastPathWhenVariationsAreSmall() {
        var input = stableInput();
        var expected = new EsgAnalysisResult(
                "Alba Cloud Systems", 1.0, "Variation mineure positive.", List.of(),
                0.90, "Données complètes.", List.of(), "v2"
        );
        when(fastPathAnalyzer.analyze(input)).thenReturn(expected);

        EsgWorkflowResult result = workflow.execute(input);

        assertThat(result.route()).isEqualTo(AnalysisRoute.FAST_PATH);
        assertThat(result.evaluatorIterations()).isZero();
        assertThat(result.approvedByEvaluator()).isTrue();
        assertThat(result.analysis()).isEqualTo(expected);
        verify(fastPathAnalyzer).analyze(input);
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void shouldRunParallelPillarsAndApproveOnFirstIteration() {
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            String promptText = invocation.<Prompt>getArgument(0).getContents();
            if (promptText.contains("UNIQUEMENT sur le pilier : ENVIRONMENT")) {
                return response("""
                        {"pillar":"ENVIRONMENT","delta":-18.0,"summary":"Chute non expliquée","evidence":"Aucun événement E"}
                        """);
            }
            if (promptText.contains("UNIQUEMENT sur le pilier : SOCIAL")) {
                return response("""
                        {"pillar":"SOCIAL","delta":0.0,"summary":"Stable","evidence":"Aucun événement S"}
                        """);
            }
            if (promptText.contains("UNIQUEMENT sur le pilier : GOVERNANCE")) {
                return response("""
                        {"pillar":"GOVERNANCE","delta":0.0,"summary":"Stable","evidence":"Nouveaux administrateurs"}
                        """);
            }
            if (promptText.contains("synthèse globale finale")) {
                return response("""
                        {
                          "companyName": "Nordic Materials Group",
                          "overallDelta": -6.0,
                          "executiveSummary": "Baisse de 6.0 portée par un recul environnemental non expliqué.",
                          "drivers": [
                            {"pillar":"ENVIRONMENT","delta":-18.0,"summary":"Chute non expliquée","evidence":"Aucun événement E"}
                          ],
                          "confidenceScore": 0.40,
                          "confidenceJustification": "Écart E majeur non documenté.",
                          "dataGaps": ["Aucun événement n'explique la baisse E de -18.0"],
                          "promptVersion": "workflow-v1"
                        }
                        """);
            }
            return response("""
                    {"approved":true,"issues":[],"improvementInstructions":""}
                    """);
        });

        EsgWorkflowResult result = workflow.execute(contradictoryInput());

        assertThat(result.route()).isEqualTo(AnalysisRoute.DEEP_ANALYSIS);
        assertThat(result.evaluatorIterations()).isEqualTo(1);
        assertThat(result.approvedByEvaluator()).isTrue();
        assertThat(result.evaluatorIssues()).isEmpty();
        assertThat(result.analysis().promptVersion()).isEqualTo("workflow-v1");
        assertThat(result.analysis().drivers()).extracting(d -> d.pillar()).contains(EsgPillar.ENVIRONMENT);
        verifyNoInteractions(fastPathAnalyzer);
    }

    @Test
    void shouldRefineDraftWhenEvaluatorRejectsFirstIterationAndApproveSecond() {
        AtomicInteger synthesisCallCount = new AtomicInteger(0);
        AtomicInteger evaluatorCallCount = new AtomicInteger(0);
        List<String> synthesisPrompts = new CopyOnWriteArrayList<>();

        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            String promptText = invocation.<Prompt>getArgument(0).getContents();
            if (promptText.contains("UNIQUEMENT sur le pilier")) {
                return response("""
                        {"pillar":"ENVIRONMENT","delta":-18.0,"summary":"Chute E","evidence":"Aucun fait"}
                        """);
            }
            if (promptText.contains("synthèse globale finale")) {
                synthesisPrompts.add(promptText);
                int call = synthesisCallCount.incrementAndGet();
                if (call == 1) {
                    return response("""
                            {
                              "companyName": "Nordic Materials Group",
                              "overallDelta": -6.0,
                              "executiveSummary": "Brouillon v1 trop confiant.",
                              "drivers": [],
                              "confidenceScore": 0.80,
                              "confidenceJustification": "Semble cohérent.",
                              "dataGaps": [],
                              "promptVersion": "workflow-v1"
                            }
                            """);
                }
                return response("""
                        {
                          "companyName": "Nordic Materials Group",
                          "overallDelta": -6.0,
                          "executiveSummary": "Brouillon v2 corrigé : baisse E (-18.0) inexpliquée.",
                          "drivers": [],
                          "confidenceScore": 0.38,
                          "confidenceJustification": "Confiance abaissée suite à l'absence de preuve sur E.",
                          "dataGaps": ["Baisse E (-18.0) sans événement explicatif"],
                          "promptVersion": "workflow-v1"
                        }
                        """);
            }
            int evalCall = evaluatorCallCount.incrementAndGet();
            if (evalCall == 1) {
                return response("""
                        {
                          "approved": false,
                          "issues": ["Score de confiance 0.80 trop élevé alors que E chute de -18.0 sans explication"],
                          "improvementInstructions": "Ajoute l'écart E dans dataGaps et baisse confidenceScore sous 0.50."
                        }
                        """);
            }
            return response("""
                    {"approved":true,"issues":[],"improvementInstructions":""}
                    """);
        });

        EsgWorkflowResult result = workflow.execute(contradictoryInput());

        assertThat(result.route()).isEqualTo(AnalysisRoute.DEEP_ANALYSIS);
        assertThat(result.evaluatorIterations()).isEqualTo(2);
        assertThat(result.approvedByEvaluator()).isTrue();
        assertThat(result.analysis().confidenceScore()).isEqualTo(0.38);
        assertThat(synthesisPrompts).hasSize(2);
        assertThat(synthesisPrompts.get(1))
                .contains("RÉVISION DEMANDÉE PAR L'AUDITEUR QUALITÉ")
                .contains("baisse confidenceScore sous 0.50");
    }

    @Test
    void shouldStopAtMaxIterationsWhenEvaluatorNeverApproves() {
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            String promptText = invocation.<Prompt>getArgument(0).getContents();
            if (promptText.contains("UNIQUEMENT sur le pilier")) {
                return response("""
                        {"pillar":"ENVIRONMENT","delta":-18.0,"summary":"Chute E","evidence":"Aucun fait"}
                        """);
            }
            if (promptText.contains("synthèse globale finale")) {
                return response("""
                        {
                          "companyName": "Nordic Materials Group",
                          "overallDelta": -6.0,
                          "executiveSummary": "Brouillon toujours insuffisant.",
                          "drivers": [],
                          "confidenceScore": 0.70,
                          "confidenceJustification": "OK",
                          "dataGaps": [],
                          "promptVersion": "workflow-v1"
                        }
                        """);
            }
            return response("""
                    {
                      "approved": false,
                      "issues": ["Écart environnemental toujours omis dans dataGaps"],
                      "improvementInstructions": "Ajoute l'anomalie dans dataGaps."
                    }
                    """);
        });

        EsgWorkflowResult result = workflow.execute(contradictoryInput());

        assertThat(result.evaluatorIterations()).isEqualTo(2);
        assertThat(result.approvedByEvaluator()).isFalse();
        assertThat(result.evaluatorIssues())
                .containsExactly("Écart environnemental toujours omis dans dataGaps");
    }

    @Test
    void shouldFailWithEsgAnalysisExceptionWhenParallelPillarCallTimesOut() {
        ExecutorService asyncPool = Executors.newFixedThreadPool(3);
        try {
            ChatClient chatClient = ChatClient.builder(chatModel).build();
            var timedWorkflow = new OrchestratedEsgWorkflow(
                    new EsgAnalysisRouter(),
                    fastPathAnalyzer,
                    chatClient,
                    new EsgAnalysisValidator(),
                    asyncPool,
                    new ClassPathResource("prompts/esg-pillar-analysis-v1.st"),
                    new ClassPathResource("prompts/esg-synthesis-v1.st"),
                    new ClassPathResource("prompts/esg-evaluator-v1.st"),
                    2,
                    Duration.ofMillis(100)
            );

            when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
                Thread.sleep(600);
                return response("""
                        {"pillar":"ENVIRONMENT","delta":-18.0,"summary":"Trop lent","evidence":"Aucun"}
                        """);
            });

            assertThatThrownBy(() -> timedWorkflow.execute(contradictoryInput()))
                    .isInstanceOf(EsgAnalysisException.class)
                    .hasMessageContaining("Timeout dépassé");
        } finally {
            asyncPool.shutdownNow();
        }
    }

    private ChatResponse response(String json) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(json))));
    }

    private EsgVariationInput stableInput() {
        var prev = new EsgScoreSnapshot("CORP-TECH-04", "Alba Cloud Systems", "Software", "2025-Q4",
                81.0, 82.0, 80.0, 81.0, List.of("Audit OK"));
        var curr = new EsgScoreSnapshot("CORP-TECH-04", "Alba Cloud Systems", "Software", "2026-Q1",
                82.0, 83.5, 81.0, 81.5, List.of("PPA renouvelables"));
        return new EsgVariationInput(prev, curr, "Données auditées complètes.");
    }

    private EsgVariationInput contradictoryInput() {
        var prev = new EsgScoreSnapshot("CORP-MAT-09", "Nordic Materials Group", "Materials", "2025-Q4",
                76.0, 80.0, 74.0, 74.0, List.of("ISO 14001 renouvelée"));
        var curr = new EsgScoreSnapshot("CORP-MAT-09", "Nordic Materials Group", "Materials", "2026-Q1",
                70.0, 62.0, 74.0, 74.0, List.of("Formation cybersécurité", "Administrateurs indépendants"));
        return new EsgVariationInput(prev, curr, "");
    }
}
