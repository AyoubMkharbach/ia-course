package com.iacourse.esgpulse.infrastructure.ai.workflow;

import com.iacourse.esgpulse.domain.model.AnalysisRoute;
import com.iacourse.esgpulse.domain.model.EsgAnalysisResult;
import com.iacourse.esgpulse.domain.model.EsgPillar;
import com.iacourse.esgpulse.domain.model.EsgVariationInput;
import com.iacourse.esgpulse.domain.model.EsgWorkflowResult;
import com.iacourse.esgpulse.domain.model.EvaluationFeedback;
import com.iacourse.esgpulse.domain.model.PillarDriver;
import com.iacourse.esgpulse.domain.port.EsgAnalyzerPort;
import com.iacourse.esgpulse.domain.port.EsgWorkflowPort;
import com.iacourse.esgpulse.infrastructure.ai.EsgAnalysisException;
import com.iacourse.esgpulse.infrastructure.ai.EsgAnalysisValidator;
import com.iacourse.esgpulse.infrastructure.ai.advisor.PromptAuditAdvisor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

@Service
public class OrchestratedEsgWorkflow implements EsgWorkflowPort {

    private static final Logger log = LoggerFactory.getLogger(OrchestratedEsgWorkflow.class);
    private static final String WORKFLOW_PROMPT_VERSION = "workflow-v1";

    private final EsgAnalysisRouter router;
    private final EsgAnalyzerPort fastPathAnalyzer;
    private final ChatClient chatClient;
    private final EsgAnalysisValidator validator;
    private final Executor workflowExecutor;
    private final Resource pillarPrompt;
    private final Resource synthesisPrompt;
    private final Resource evaluatorPrompt;
    private final int maxEvaluatorIterations;
    private final Duration pillarTimeout;

    public OrchestratedEsgWorkflow(
            EsgAnalysisRouter router,
            EsgAnalyzerPort fastPathAnalyzer,
            ChatClient esgChatClient,
            EsgAnalysisValidator validator,
            Executor workflowExecutor,
            Resource pillarPrompt,
            Resource synthesisPrompt,
            Resource evaluatorPrompt,
            int maxEvaluatorIterations
    ) {
        this(router, fastPathAnalyzer, esgChatClient, validator, workflowExecutor,
                pillarPrompt, synthesisPrompt, evaluatorPrompt, maxEvaluatorIterations, Duration.ofSeconds(15));
    }

    @Autowired
    public OrchestratedEsgWorkflow(
            EsgAnalysisRouter router,
            EsgAnalyzerPort fastPathAnalyzer,
            ChatClient esgChatClient,
            EsgAnalysisValidator validator,
            @Qualifier("esgWorkflowExecutor") Executor workflowExecutor,
            @Value("${esg.ai.workflow.pillar-prompt}") Resource pillarPrompt,
            @Value("${esg.ai.workflow.synthesis-prompt}") Resource synthesisPrompt,
            @Value("${esg.ai.workflow.evaluator-prompt}") Resource evaluatorPrompt,
            @Value("${esg.ai.workflow.max-evaluator-iterations:2}") int maxEvaluatorIterations,
            @Value("${esg.ai.workflow.pillar-timeout-seconds:15}") long pillarTimeoutSeconds
    ) {
        this(router, fastPathAnalyzer, esgChatClient, validator, workflowExecutor,
                pillarPrompt, synthesisPrompt, evaluatorPrompt, maxEvaluatorIterations,
                Duration.ofSeconds(Math.max(1, pillarTimeoutSeconds)));
    }

    OrchestratedEsgWorkflow(
            EsgAnalysisRouter router,
            EsgAnalyzerPort fastPathAnalyzer,
            ChatClient esgChatClient,
            EsgAnalysisValidator validator,
            Executor workflowExecutor,
            Resource pillarPrompt,
            Resource synthesisPrompt,
            Resource evaluatorPrompt,
            int maxEvaluatorIterations,
            Duration pillarTimeout
    ) {
        this.router = router;
        this.fastPathAnalyzer = fastPathAnalyzer;
        this.chatClient = esgChatClient;
        this.validator = validator;
        this.workflowExecutor = workflowExecutor;
        this.pillarPrompt = pillarPrompt;
        this.synthesisPrompt = synthesisPrompt;
        this.evaluatorPrompt = evaluatorPrompt;
        this.maxEvaluatorIterations = Math.max(1, maxEvaluatorIterations);
        this.pillarTimeout = pillarTimeout;
    }

    @Override
    public EsgWorkflowResult execute(EsgVariationInput input) {
        AnalysisRoute route = router.route(input);
        log.info("ESG Workflow démarré (companyId={}, route={})",
                input.currentSnapshot().companyId(), route);

        if (route == AnalysisRoute.FAST_PATH) {
            EsgAnalysisResult fastResult = fastPathAnalyzer.analyze(input);
            return new EsgWorkflowResult(fastResult, AnalysisRoute.FAST_PATH, 0, true, List.of());
        }

        // 1. PARALLELIZATION : analyse spécialisée simultanée des 3 piliers E, S, G
        List<PillarDriver> pillarDrivers = analyzePillarsInParallel(input);

        // 2. EVALUATOR-OPTIMIZER : synthèse suivie d'une boucle critique bornée
        EsgAnalysisResult currentDraft = null;
        EvaluationFeedback lastFeedback = null;
        int iterationsUsed = 0;

        for (int iteration = 1; iteration <= maxEvaluatorIterations; iteration++) {
            iterationsUsed = iteration;

            EsgAnalysisResult rawDraft = synthesize(input, pillarDrivers, currentDraft, lastFeedback, iteration);
            currentDraft = validator.validateAndNormalize(rawDraft, input, WORKFLOW_PROMPT_VERSION);

            lastFeedback = evaluateDraft(input, currentDraft, iteration);
            if (lastFeedback != null && lastFeedback.approved()) {
                log.info("ESG Workflow approuvé par l'Evaluator à l'itération {}/{}",
                        iteration, maxEvaluatorIterations);
                return new EsgWorkflowResult(
                        currentDraft,
                        AnalysisRoute.DEEP_ANALYSIS,
                        iterationsUsed,
                        true,
                        List.of()
                );
            }

            List<String> issues = sanitizeIssues(lastFeedback);
            log.warn("ESG Workflow rejeté par l'Evaluator (itération {}/{}): {}",
                    iteration, maxEvaluatorIterations, issues);
        }

        return new EsgWorkflowResult(
                currentDraft,
                AnalysisRoute.DEEP_ANALYSIS,
                iterationsUsed,
                false,
                sanitizeIssues(lastFeedback)
        );
    }

    private List<PillarDriver> analyzePillarsInParallel(EsgVariationInput input) {
        List<CompletableFuture<PillarDriver>> futures = List.of(
                CompletableFuture.supplyAsync(() -> analyzePillar(input, EsgPillar.ENVIRONMENT), workflowExecutor),
                CompletableFuture.supplyAsync(() -> analyzePillar(input, EsgPillar.SOCIAL), workflowExecutor),
                CompletableFuture.supplyAsync(() -> analyzePillar(input, EsgPillar.GOVERNANCE), workflowExecutor)
        );

        CompletableFuture<Void> allDone = CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new));
        try {
            allDone.get(pillarTimeout.toMillis(), TimeUnit.MILLISECONDS);
            return futures.stream()
                    .map(CompletableFuture::join)
                    .toList();
        } catch (TimeoutException ex) {
            futures.forEach(future -> future.cancel(true));
            throw new EsgAnalysisException(
                    "Timeout dépassé lors de l'analyse parallèle des piliers ESG (> "
                            + pillarTimeout.toMillis() + " ms)", ex);
        } catch (InterruptedException ex) {
            futures.forEach(future -> future.cancel(true));
            Thread.currentThread().interrupt();
            throw new EsgAnalysisException("Analyse parallèle des piliers ESG interrompue", ex);
        } catch (ExecutionException ex) {
            futures.forEach(future -> future.cancel(true));
            throw new EsgAnalysisException("Échec lors de l'analyse parallèle d'un pilier ESG", ex.getCause());
        }
    }

    private PillarDriver analyzePillar(EsgVariationInput input, EsgPillar pillar) {
        var prev = input.previousSnapshot();
        var curr = input.currentSnapshot();

        double prevScore = switch (pillar) {
            case ENVIRONMENT -> prev.environmentalScore();
            case SOCIAL -> prev.socialScore();
            case GOVERNANCE -> prev.governanceScore();
        };
        double currScore = switch (pillar) {
            case ENVIRONMENT -> curr.environmentalScore();
            case SOCIAL -> curr.socialScore();
            case GOVERNANCE -> curr.governanceScore();
        };
        double delta = switch (pillar) {
            case ENVIRONMENT -> input.environmentalDelta();
            case SOCIAL -> input.socialDelta();
            case GOVERNANCE -> input.governanceDelta();
        };

        Map<String, Object> params = Map.ofEntries(
                Map.entry("pillar", pillar.name()),
                Map.entry("companyName", curr.companyName()),
                Map.entry("sector", curr.sector()),
                Map.entry("previousPeriod", prev.period()),
                Map.entry("currentPeriod", curr.period()),
                Map.entry("previousPillarScore", prevScore),
                Map.entry("currentPillarScore", currScore),
                Map.entry("pillarDelta", delta),
                Map.entry("previousEvents", formatEvents(prev.keyEvents())),
                Map.entry("currentEvents", formatEvents(curr.keyEvents())),
                Map.entry("dataQualityNotes", safeQualityNotes(input))
        );

        PillarDriver raw = chatClient.prompt()
                .advisors(spec -> spec.param(PromptAuditAdvisor.WORKFLOW_STEP_KEY, "PILLAR_" + pillar.name()))
                .user(u -> u.text(pillarPrompt).params(params))
                .call()
                .entity(PillarDriver.class);

        // On garantit de façon déterministe le pilier et le delta exact
        return new PillarDriver(
                pillar,
                delta,
                raw != null ? raw.summary() : "Analyse indisponible",
                raw != null ? raw.evidence() : "Aucune preuve fournie"
        );
    }

    private EsgAnalysisResult synthesize(
            EsgVariationInput input,
            List<PillarDriver> drivers,
            EsgAnalysisResult previousDraft,
            EvaluationFeedback feedback,
            int iteration
    ) {
        var prev = input.previousSnapshot();
        var curr = input.currentSnapshot();

        String pillarSummaries = drivers.stream()
                .map(d -> "- " + d.pillar() + " (delta " + d.delta() + ") : " + d.summary()
                        + " | Preuve : " + d.evidence())
                .collect(Collectors.joining("\n"));

        String revisionSection = "";
        if (previousDraft != null && feedback != null) {
            revisionSection = """
                    RÉVISION DEMANDÉE PAR L'AUDITEUR QUALITÉ (itération %d) :
                    - Brouillon précédent : %s (confidenceScore=%.2f, dataGaps=%s)
                    - Défauts relevés : %s
                    - Instructions de correction : %s
                    Corrige ces points précisément sans introduire de faits externes.
                    """.formatted(
                    iteration,
                    previousDraft.executiveSummary(),
                    previousDraft.confidenceScore(),
                    previousDraft.dataGaps(),
                    sanitizeIssues(feedback),
                    feedback.improvementInstructions() != null ? feedback.improvementInstructions() : ""
            );
        }

        Map<String, Object> params = Map.ofEntries(
                Map.entry("promptVersion", WORKFLOW_PROMPT_VERSION),
                Map.entry("companyId", curr.companyId()),
                Map.entry("companyName", curr.companyName()),
                Map.entry("sector", curr.sector()),
                Map.entry("previousPeriod", prev.period()),
                Map.entry("currentPeriod", curr.period()),
                Map.entry("previousGlobal", prev.globalScore()),
                Map.entry("currentGlobal", curr.globalScore()),
                Map.entry("overallDelta", input.overallDelta()),
                Map.entry("dataQualityNotes", safeQualityNotes(input)),
                Map.entry("pillarSummaries", pillarSummaries),
                Map.entry("revisionSection", revisionSection)
        );

        return chatClient.prompt()
                .advisors(spec -> spec.param(PromptAuditAdvisor.WORKFLOW_STEP_KEY, "SYNTHESIS_ITER_" + iteration))
                .user(u -> u.text(synthesisPrompt).params(params))
                .call()
                .entity(EsgAnalysisResult.class);
    }

    private EvaluationFeedback evaluateDraft(
            EsgVariationInput input,
            EsgAnalysisResult draft,
            int iteration
    ) {
        var prev = input.previousSnapshot();
        var curr = input.currentSnapshot();

        String formattedDrivers = draft.drivers().stream()
                .map(d -> d.pillar() + " (" + d.delta() + "): " + d.summary() + " [preuve: " + d.evidence() + "]")
                .collect(Collectors.joining(" ; "));

        Map<String, Object> params = Map.ofEntries(
                Map.entry("companyName", curr.companyName()),
                Map.entry("previousPeriod", prev.period()),
                Map.entry("currentPeriod", curr.period()),
                Map.entry("overallDelta", input.overallDelta()),
                Map.entry("deltaE", input.environmentalDelta()),
                Map.entry("deltaS", input.socialDelta()),
                Map.entry("deltaG", input.governanceDelta()),
                Map.entry("previousEvents", formatEvents(prev.keyEvents())),
                Map.entry("currentEvents", formatEvents(curr.keyEvents())),
                Map.entry("dataQualityNotes", safeQualityNotes(input)),
                Map.entry("draftSummary", draft.executiveSummary() != null ? draft.executiveSummary() : ""),
                Map.entry("draftDrivers", formattedDrivers),
                Map.entry("draftConfidence", draft.confidenceScore()),
                Map.entry("draftConfidenceJustification",
                        draft.confidenceJustification() != null ? draft.confidenceJustification() : ""),
                Map.entry("draftDataGaps", draft.dataGaps().toString())
        );

        return chatClient.prompt()
                .advisors(spec -> spec.param(PromptAuditAdvisor.WORKFLOW_STEP_KEY, "EVALUATOR_ITER_" + iteration))
                .user(u -> u.text(evaluatorPrompt).params(params))
                .call()
                .entity(EvaluationFeedback.class);
    }

    private List<String> sanitizeIssues(EvaluationFeedback feedback) {
        if (feedback == null || feedback.issues() == null) {
            return List.of();
        }
        return feedback.issues().stream()
                .filter(i -> i != null && !i.isBlank())
                .map(String::trim)
                .toList();
    }

    private String formatEvents(List<String> events) {
        if (events == null || events.isEmpty()) {
            return "Aucun événement rapporté";
        }
        return String.join(" ; ", events);
    }

    private String safeQualityNotes(EsgVariationInput input) {
        return input.dataQualityNotes() == null || input.dataQualityNotes().isBlank()
                ? "Aucune remarque particulière"
                : input.dataQualityNotes();
    }
}
