package com.iacourse.esgpulse.infrastructure.ai.agent;

import com.iacourse.esgpulse.infrastructure.data.InMemoryEsgDataStore;
import com.iacourse.esgpulse.infrastructure.hitl.PendingApprovalStore;
import com.iacourse.esgpulse.infrastructure.mcp.EsgActionTools;
import com.iacourse.esgpulse.infrastructure.mcp.EsgReadTools;
import com.iacourse.esgpulse.infrastructure.rag.Bm25LexicalIndex;
import com.iacourse.esgpulse.infrastructure.rag.EsgReportCorpus;
import com.iacourse.esgpulse.infrastructure.rag.HybridEsgRetriever;
import com.iacourse.esgpulse.infrastructure.rag.LocalHashedEmbeddingModel;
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
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.core.io.ClassPathResource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SpringAiEsgInvestigationAgentTest {

    @Mock
    private ChatModel chatModel;

    private SpringAiEsgInvestigationAgent agent;

    @BeforeEach
    void setUp() {
        var dataStore = new InMemoryEsgDataStore();
        var docs = new EsgReportCorpus().loadDocuments();
        var vectorStore = SimpleVectorStore.builder(new LocalHashedEmbeddingModel()).build();
        vectorStore.add(docs);
        var retriever = new HybridEsgRetriever(vectorStore, new Bm25LexicalIndex(docs));

        var readTools = new EsgReadTools(dataStore, retriever);
        var actionTools = new EsgActionTools(dataStore, new PendingApprovalStore());
        ChatClient chatClient = ChatClient.builder(chatModel).build();

        agent = new SpringAiEsgInvestigationAgent(
                chatClient,
                readTools,
                actionTools,
                new ClassPathResource("prompts/esg-investigation-agent-v1.st")
        );
    }

    @Test
    void shouldExposeOnlyReadToolsWhenReadOnlyModeIsEnabled() {
        stubValidReportResponse();

        agent.investigate("Enquête sur Nordic Materials Group", true);

        List<String> exposedToolNames = captureExposedToolNames();
        assertThat(exposedToolNames)
                .containsExactlyInAnyOrder("listCompanies", "getEsgScoreHistory", "searchControversies", "searchEsgReports")
                .doesNotContain("requestComplianceAlert");
    }

    @Test
    void shouldExposeReadAndActionToolsWhenReadOnlyModeIsDisabled() {
        stubValidReportResponse();

        agent.investigate("Enquête sur Nordic Materials Group", false);

        List<String> exposedToolNames = captureExposedToolNames();
        assertThat(exposedToolNames)
                .containsExactlyInAnyOrder(
                        "listCompanies",
                        "getEsgScoreHistory",
                        "searchControversies",
                        "searchEsgReports",
                        "requestComplianceAlert"
                );
    }

    private void stubValidReportResponse() {
        String json = """
                {
                  "companyId": "CORP-MAT-09",
                  "companyName": "Nordic Materials Group",
                  "rootCauseSummary": "Fuite de solvants à Bergen.",
                  "keyFindings": ["CONT-2026-001"],
                  "confidenceScore": 0.90,
                  "pendingApprovalId": null,
                  "recommendedNextStep": "Revue analyste."
                }
                """;
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(json)))));
    }

    private List<String> captureExposedToolNames() {
        ArgumentCaptor<Prompt> promptCaptor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(promptCaptor.capture());

        var options = (ToolCallingChatOptions) promptCaptor.getValue().getOptions();
        assertThat(options).isNotNull();
        return options.getToolCallbacks().stream()
                .map(cb -> cb.getToolDefinition().name())
                .toList();
    }
}
