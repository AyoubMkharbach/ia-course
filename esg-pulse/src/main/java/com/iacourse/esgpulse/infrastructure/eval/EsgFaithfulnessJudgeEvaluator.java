package com.iacourse.esgpulse.infrastructure.eval;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.iacourse.esgpulse.infrastructure.ai.advisor.PromptAuditAdvisor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.evaluation.EvaluationRequest;
import org.springframework.ai.evaluation.EvaluationResponse;
import org.springframework.ai.evaluation.Evaluator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Implémentation métier de l'interface native Spring AI {@link Evaluator}
 * jouant le rôle de LLM-as-a-Judge sur la fidélité factuelle (faithfulness).
 */
@Component
public class EsgFaithfulnessJudgeEvaluator implements Evaluator {

    private final ChatClient chatClient;
    private final Resource judgePrompt;

    public EsgFaithfulnessJudgeEvaluator(
            ChatClient esgChatClient,
            @Value("${esg.ai.eval.faithfulness-prompt:classpath:/prompts/esg-judge-faithfulness-v1.st}") Resource judgePrompt
    ) {
        this.chatClient = esgChatClient;
        this.judgePrompt = judgePrompt;
    }

    @Override
    public EvaluationResponse evaluate(EvaluationRequest evaluationRequest) {
        String sourceContext = evaluationRequest.getDataList() == null
                ? evaluationRequest.getUserText()
                : evaluationRequest.getDataList().stream()
                        .map(Document::getText)
                        .collect(Collectors.joining("\n---\n"));

        FaithfulnessVerdict verdict = chatClient.prompt()
                .advisors(spec -> spec.param(PromptAuditAdvisor.WORKFLOW_STEP_KEY, "EVAL_JUDGE_FAITHFULNESS"))
                .user(u -> u.text(judgePrompt).params(Map.of(
                        "sourceContext", sourceContext != null ? sourceContext : "",
                        "candidateResponse", evaluationRequest.getResponseContent() != null
                                ? evaluationRequest.getResponseContent()
                                : ""
                )))
                .call()
                .entity(FaithfulnessVerdict.class);

        if (verdict == null) {
            return new EvaluationResponse(false, 0.0f, "Verdict null retourné par le juge LLM", Map.of());
        }

        List<String> claims = verdict.unsupportedClaims() != null ? verdict.unsupportedClaims() : List.of();
        return new EvaluationResponse(
                verdict.passed(),
                verdict.score(),
                verdict.feedback() != null ? verdict.feedback() : "",
                Map.of("unsupportedClaims", claims)
        );
    }

    public record FaithfulnessVerdict(
            @JsonPropertyDescription("true si toutes les affirmations sont fidèles au contexte source, false en cas d'invention/hallucination")
            boolean passed,

            @JsonPropertyDescription("Score de fidélité : 1.0 (parfait), 0.5 (imprécision mineure), 0.0 (hallucination avérée)")
            float score,

            @JsonPropertyDescription("Explication concise du verdict du juge")
            String feedback,

            @JsonPropertyDescription("Affirmations non supportées par le contexte source (liste vide si aucune)")
            List<String> unsupportedClaims
    ) {
    }
}
