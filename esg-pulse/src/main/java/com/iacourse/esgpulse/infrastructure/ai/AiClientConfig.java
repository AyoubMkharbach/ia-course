package com.iacourse.esgpulse.infrastructure.ai;

import com.iacourse.esgpulse.infrastructure.ai.advisor.PromptAuditAdvisor;
import com.iacourse.esgpulse.infrastructure.security.SecurityGuardrailAdvisor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

@Configuration
public class AiClientConfig {

    @Bean
    public ChatClient esgChatClient(
            ChatClient.Builder builder,
            SecurityGuardrailAdvisor securityGuardrailAdvisor,
            PromptAuditAdvisor promptAuditAdvisor
    ) {
        return builder
                .defaultAdvisors(securityGuardrailAdvisor, promptAuditAdvisor)
                .build();
    }

    @Bean(name = "esgWorkflowExecutor")
    public Executor esgWorkflowExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(3);
        executor.setMaxPoolSize(6);
        executor.setQueueCapacity(24);
        executor.setThreadNamePrefix("esg-workflow-");
        executor.initialize();
        return executor;
    }
}
