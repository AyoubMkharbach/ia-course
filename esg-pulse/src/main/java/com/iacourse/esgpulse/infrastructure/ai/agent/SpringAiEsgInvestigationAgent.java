package com.iacourse.esgpulse.infrastructure.ai.agent;

import com.iacourse.esgpulse.domain.model.InvestigationReport;
import com.iacourse.esgpulse.domain.port.EsgInvestigationPort;
import com.iacourse.esgpulse.infrastructure.ai.advisor.PromptAuditAdvisor;
import com.iacourse.esgpulse.infrastructure.mcp.EsgActionTools;
import com.iacourse.esgpulse.infrastructure.mcp.EsgReadTools;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

@Service
public class SpringAiEsgInvestigationAgent implements EsgInvestigationPort {

    private final ChatClient chatClient;
    private final EsgReadTools readTools;
    private final EsgActionTools actionTools;
    private final Resource systemPrompt;

    public SpringAiEsgInvestigationAgent(
            ChatClient esgChatClient,
            EsgReadTools readTools,
            EsgActionTools actionTools,
            @Value("${esg.ai.agent.investigation-prompt}") Resource systemPrompt
    ) {
        this.chatClient = esgChatClient;
        this.readTools = readTools;
        this.actionTools = actionTools;
        this.systemPrompt = systemPrompt;
    }

    @Override
    public InvestigationReport investigate(String question, boolean readOnly) {
        String stepName = readOnly ? "INVESTIGATION_AGENT_READ_ONLY" : "INVESTIGATION_AGENT";

        // Principe du moindre privilège : en mode readOnly, les outils d'action ne sont
        // même pas exposés au LLM (défense structurelle, pas juste une consigne de prompt).
        Object[] exposedTools = readOnly
                ? new Object[]{readTools}
                : new Object[]{readTools, actionTools};

        return chatClient.prompt()
                .advisors(spec -> spec.param(PromptAuditAdvisor.WORKFLOW_STEP_KEY, stepName))
                .system(systemPrompt)
                .user(question)
                .tools(exposedTools)
                .call()
                .entity(InvestigationReport.class);
    }
}
