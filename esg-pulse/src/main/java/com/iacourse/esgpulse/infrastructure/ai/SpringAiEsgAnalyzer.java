package com.iacourse.esgpulse.infrastructure.ai;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.iacourse.esgpulse.domain.model.EsgAnalysisResult;
import com.iacourse.esgpulse.domain.model.EsgVariationInput;
import com.iacourse.esgpulse.domain.port.EsgAnalyzerPort;
import com.iacourse.esgpulse.infrastructure.ai.advisor.PromptAuditAdvisor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class SpringAiEsgAnalyzer implements EsgAnalyzerPort {

    static final double MAX_CONFIDENCE_WITH_DATA_GAPS = EsgAnalysisValidator.MAX_CONFIDENCE_WITH_DATA_GAPS;
    private static final ObjectMapper LENIENT_LLM_MAPPER = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_TRAILING_COMMA)
            .build();

    private final ChatClient chatClient;
    private final Resource analysisPrompt;
    private final String promptVersion;
    private final EsgAnalysisValidator validator;
    private final BeanOutputConverter<EsgAnalysisResult> outputConverter =
            new BeanOutputConverter<>(EsgAnalysisResult.class, LENIENT_LLM_MAPPER);

    public SpringAiEsgAnalyzer(
            ChatClient esgChatClient,
            Resource analysisPrompt,
            String promptVersion
    ) {
        this(esgChatClient, analysisPrompt, promptVersion, new EsgAnalysisValidator());
    }

    @Autowired
    public SpringAiEsgAnalyzer(
            ChatClient esgChatClient,
            @Value("${esg.ai.analysis-prompt}") Resource analysisPrompt,
            @Value("${esg.ai.prompt-version}") String promptVersion,
            EsgAnalysisValidator validator
    ) {
        this.chatClient = esgChatClient;
        this.analysisPrompt = analysisPrompt;
        this.promptVersion = promptVersion;
        this.validator = validator;
    }

    @Override
    public EsgAnalysisResult analyze(EsgVariationInput input) {
        Map<String, Object> params = buildPromptVariables(input);

        EsgAnalysisResult rawResult = chatClient.prompt()
                .advisors(spec -> spec.param(PromptAuditAdvisor.WORKFLOW_STEP_KEY, "FAST_PATH_SINGLE_CALL"))
                .options(GoogleGenAiChatOptions.builder()
                        .responseMimeType("application/json")
                        .build())
                .user(userSpec -> userSpec
                        .text(analysisPrompt)
                        .params(params))
                .call()
                .entity(outputConverter);

        return validator.validateAndNormalize(rawResult, input, promptVersion);
    }

    private Map<String, Object> buildPromptVariables(EsgVariationInput input) {
        var prev = input.previousSnapshot();
        var curr = input.currentSnapshot();

        return Map.ofEntries(
                Map.entry("promptVersion", promptVersion),
                Map.entry("companyId", curr.companyId()),
                Map.entry("companyName", curr.companyName()),
                Map.entry("sector", curr.sector()),
                Map.entry("previousPeriod", prev.period()),
                Map.entry("previousGlobal", prev.globalScore()),
                Map.entry("previousE", prev.environmentalScore()),
                Map.entry("previousS", prev.socialScore()),
                Map.entry("previousG", prev.governanceScore()),
                Map.entry("previousEvents", formatEvents(prev.keyEvents())),
                Map.entry("currentPeriod", curr.period()),
                Map.entry("currentGlobal", curr.globalScore()),
                Map.entry("currentE", curr.environmentalScore()),
                Map.entry("currentS", curr.socialScore()),
                Map.entry("currentG", curr.governanceScore()),
                Map.entry("currentEvents", formatEvents(curr.keyEvents())),
                Map.entry("overallDelta", input.overallDelta()),
                Map.entry("deltaE", input.environmentalDelta()),
                Map.entry("deltaS", input.socialDelta()),
                Map.entry("deltaG", input.governanceDelta()),
                Map.entry("dataQualityNotes",
                        input.dataQualityNotes() == null || input.dataQualityNotes().isBlank()
                                ? "Aucune remarque particulière"
                                : input.dataQualityNotes())
        );
    }

    private String formatEvents(List<String> events) {
        if (events == null || events.isEmpty()) {
            return "Aucun événement rapporté";
        }
        return String.join(" ; ", events);
    }
}
