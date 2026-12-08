package com.iacourse.esgpulse.infrastructure.ai;

import com.iacourse.esgpulse.domain.model.EsgAnalysisResult;
import com.iacourse.esgpulse.domain.model.EsgPillar;
import com.iacourse.esgpulse.domain.model.EsgScoreSnapshot;
import com.iacourse.esgpulse.domain.model.EsgVariationInput;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.io.ClassPathResource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SpringAiEsgAnalyzerTest {

    @Mock
    private ChatModel chatModel;

    private SpringAiEsgAnalyzer analyzer;

    @BeforeEach
    void setUp() {
        ChatClient chatClient = ChatClient.builder(chatModel).build();
        analyzer = new SpringAiEsgAnalyzer(
                chatClient,
                new ClassPathResource("prompts/esg-variation-analysis-v1.st"),
                "v1"
        );
    }

    @Test
    void shouldDeserializeStructuredOutputAndInjectCalculatedDeltasIntoPrompt() {
        String llmJson = """
                {
                  "companyName": "Helios Energy Europe",
                  "overallDelta": -6.5,
                  "executiveSummary": "Le score ESG recule de 6.5 points suite à une amende environnementale et une tension sociale.",
                  "drivers": [
                    {
                      "pillar": "ENVIRONMENT",
                      "delta": -9.0,
                      "summary": "Sanction réglementaire pour dépassement thermique",
                      "evidence": "Amende réglementaire de 4.2 M€"
                    }
                  ],
                  "confidenceScore": 0.78,
                  "confidenceJustification": "Événements clairs mais rapport social sous-traitants préliminaire.",
                  "dataGaps": ["Rapport social sous-traitants encore préliminaire"],
                  "promptVersion": "v1"
                }
                """;
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(llmJson)))));

        EsgVariationInput input = sampleInput();
        EsgAnalysisResult result = analyzer.analyze(input);

        assertThat(result.companyName()).isEqualTo("Helios Energy Europe");
        assertThat(result.overallDelta()).isEqualTo(-6.5);
        assertThat(result.confidenceScore()).isEqualTo(0.78);
        assertThat(result.promptVersion()).isEqualTo("v1");
        assertThat(result.drivers()).hasSize(1);
        assertThat(result.drivers().getFirst().pillar()).isEqualTo(EsgPillar.ENVIRONMENT);
        assertThat(result.dataGaps()).containsExactly("Rapport social sous-traitants encore préliminaire");

        ArgumentCaptor<Prompt> promptCaptor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(promptCaptor.capture());
        String sentPrompt = promptCaptor.getValue().getContents();
        assertThat(sentPrompt).contains("Helios Energy Europe");
        assertThat(sentPrompt).contains("-6.5");
        assertThat(sentPrompt).contains("-9.0");
    }

    @Test
    void shouldRejectOutOfRangeConfidenceScore() {
        String badJson = """
                {
                  "companyName": "Helios Energy Europe",
                  "overallDelta": -6.5,
                  "executiveSummary": "Synthèse test",
                  "drivers": [],
                  "confidenceScore": 1.4,
                  "confidenceJustification": "Trop confiant",
                  "dataGaps": [],
                  "promptVersion": "v1"
                }
                """;
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(badJson)))));

        assertThatThrownBy(() -> analyzer.analyze(sampleInput()))
                .isInstanceOf(EsgAnalysisException.class)
                .hasMessageContaining("hors bornes");
    }

    @Test
    void shouldRejectHallucinatedOverallDelta() {
        String badDeltaJson = """
                {
                  "companyName": "Helios Energy Europe",
                  "overallDelta": 12.0,
                  "executiveSummary": "Synthèse erronée",
                  "drivers": [],
                  "confidenceScore": 0.80,
                  "confidenceJustification": "OK",
                  "dataGaps": [],
                  "promptVersion": "v1"
                }
                """;
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(badDeltaJson)))));

        assertThatThrownBy(() -> analyzer.analyze(sampleInput()))
                .isInstanceOf(EsgAnalysisException.class)
                .hasMessageContaining("Incohérence sur overallDelta");
    }

    @Test
    void shouldClampConfidenceScoreWhenDataGapsArePresent() {
        String overconfidentJson = """
                {
                  "companyName": "Helios Energy Europe",
                  "overallDelta": -6.5,
                  "executiveSummary": "Synthèse cohérente malgré un rapport préliminaire.",
                  "drivers": [],
                  "confidenceScore": 0.92,
                  "confidenceJustification": "Les causes principales sont claires.",
                  "dataGaps": ["Rapport social sous-traitants encore préliminaire"],
                  "promptVersion": "v1"
                }
                """;
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(overconfidentJson)))));

        EsgAnalysisResult result = analyzer.analyze(sampleInput());

        assertThat(result.confidenceScore()).isEqualTo(SpringAiEsgAnalyzer.MAX_CONFIDENCE_WITH_DATA_GAPS);
        assertThat(result.confidenceJustification())
                .contains("Les causes principales sont claires.")
                .contains("garde-fou déterministe");
    }

    @Test
    void shouldSanitizeBlankDataGapsAndPreserveHighConfidence() {
        String cleanWithBlankGapJson = """
                {
                  "companyName": "Helios Energy Europe",
                  "overallDelta": -6.5,
                  "executiveSummary": "Synthèse complète et auditée.",
                  "drivers": [],
                  "confidenceScore": 0.92,
                  "confidenceJustification": "Toutes les données sont auditées.",
                  "dataGaps": ["   "],
                  "promptVersion": "v1"
                }
                """;
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(cleanWithBlankGapJson)))));

        EsgAnalysisResult result = analyzer.analyze(sampleInput());

        assertThat(result.dataGaps()).isEmpty();
        assertThat(result.confidenceScore()).isEqualTo(0.92);
        assertThat(result.confidenceJustification()).isEqualTo("Toutes les données sont auditées.");
    }

    @Test
    void shouldRenderV2FewShotPromptTemplateCleanlyAndStampPromptVersion() {
        ChatClient chatClient = ChatClient.builder(chatModel).build();
        var v2Analyzer = new SpringAiEsgAnalyzer(
                chatClient,
                new ClassPathResource("prompts/esg-variation-analysis-v2.st"),
                "v2"
        );

        String llmJson = """
                {
                  "companyName": "Helios Energy Europe",
                  "overallDelta": -6.5,
                  "executiveSummary": "Synthèse v2 factuelle.",
                  "drivers": [],
                  "confidenceScore": 0.76,
                  "confidenceJustification": "Cohérent malgré données sociales préliminaires.",
                  "dataGaps": ["Rapport social préliminaire"],
                  "promptVersion": "v2"
                }
                """;
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(llmJson)))));

        EsgAnalysisResult result = v2Analyzer.analyze(sampleInput());

        assertThat(result.promptVersion()).isEqualTo("v2");

        ArgumentCaptor<Prompt> promptCaptor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(promptCaptor.capture());
        String sentPrompt = promptCaptor.getValue().getContents();
        assertThat(sentPrompt).contains("EXEMPLE DE RÉFÉRENCE (1-SHOT");
        assertThat(sentPrompt).contains("Apex Logistics");
        assertThat(sentPrompt).contains("Helios Energy Europe");
        assertThat(sentPrompt).contains("v2");
    }

    @Test
    void shouldTolerateTrailingCommasInLlmJsonOutput() {
        String llmJsonWithTrailingComma = """
                {
                  "companyName": "Helios Energy Europe",
                  "overallDelta": -6.5,
                  "executiveSummary": "Synthèse avec virgule finale dans le JSON.",
                  "drivers": [
                    {
                      "pillar": "SOCIAL",
                      "delta": -6.5,
                      "summary": "Grève sous-traitant.",
                      "evidence": "Grève de 12 jours.",
                    }
                  ],
                  "confidenceScore": 0.78,
                  "confidenceJustification": "Données sociales préliminaires.",
                  "dataGaps": ["Rapport social préliminaire"],
                  "promptVersion": "v1"
                }
                """;
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(llmJsonWithTrailingComma)))));

        EsgAnalysisResult result = analyzer.analyze(sampleInput());

        assertThat(result.drivers()).hasSize(1);
        assertThat(result.confidenceScore()).isEqualTo(0.78);
    }

    private EsgVariationInput sampleInput() {
        var previous = new EsgScoreSnapshot(
                "CORP-GREEN-01", "Helios Energy Europe", "Utilities", "2025-Q4",
                74.0, 78.0, 71.0, 73.0,
                List.of("Mise en service de deux parcs solaires")
        );
        var current = new EsgScoreSnapshot(
                "CORP-GREEN-01", "Helios Energy Europe", "Utilities", "2026-Q1",
                67.5, 69.0, 64.5, 73.0,
                List.of("Amende réglementaire de 4.2 M€", "Grève de 12 jours chez un sous-traitant")
        );
        return new EsgVariationInput(previous, current, "Rapport social sous-traitants préliminaire");
    }
}
