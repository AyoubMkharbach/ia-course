package com.iacourse.esgpulse.infrastructure.mcp;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class McpServerConfig {

    @Bean
    public ToolCallbackProvider esgMcpToolCallbackProvider(
            EsgReadTools esgReadTools,
            EsgActionTools esgActionTools
    ) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(esgReadTools, esgActionTools)
                .build();
    }
}
