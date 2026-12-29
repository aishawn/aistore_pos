package com.orithos.modules.ai.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.modules.ai.AiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RemoteAiGatewayToolTest {

    @Test
    @SuppressWarnings("unchecked")
    void completeWithToolsReadsTheCallResponseSpecOnce() {
        AiGatewayProperties gatewayProps = new AiGatewayProperties();
        gatewayProps.setEnabled(true);
        AiProperties aiProps = new AiProperties(true, "pos-assistant", "qwen3-asr-flash", "qwen-vl-plus",
                "qwen-flash", 0.1, 512, 20, 6, 120);
        ObjectProvider<ChatClient> clients = mock(ObjectProvider.class);
        ChatClient client = mock(ChatClient.class);
        when(clients.getIfAvailable()).thenReturn(client);
        ChatClient.ChatClientRequestSpec requestSpec = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec callSpec = mock(ChatClient.CallResponseSpec.class);
        when(client.prompt()).thenReturn(requestSpec);
        when(requestSpec.system(anyString())).thenReturn(requestSpec);
        when(requestSpec.user(anyString())).thenReturn(requestSpec);
        when(requestSpec.options(any(ChatOptions.class))).thenReturn(requestSpec);
        when(requestSpec.tools(any())).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callSpec);

        Usage usage = mock(Usage.class);
        when(usage.getPromptTokens()).thenReturn(12);
        when(usage.getCompletionTokens()).thenReturn(7);
        ChatResponse chatResponse = ChatResponse.builder()
                .generations(List.of(new Generation(new AssistantMessage("营业到晚上十点。"))))
                .metadata(ChatResponseMetadata.builder().usage(usage).build())
                .build();
        when(callSpec.chatResponse()).thenReturn(chatResponse);
        // In production the second read of the same spec threw
        // IllegalStateException("No CallAdvisors available to execute").
        when(callSpec.content()).thenThrow(new IllegalStateException("No CallAdvisors available to execute"));

        AiGatewayQuotaService quota = mock(AiGatewayQuotaService.class);
        AiGatewayUsageRecorder recorder = mock(AiGatewayUsageRecorder.class);
        RemoteAiGateway gateway = new RemoteAiGateway(clients, gatewayProps, quota, recorder,
                new ObjectMapper(), aiProps);
        AiTenantContext tenant = new AiTenantContext(55L, 1L, 7L, "test-correlation");

        AiCompletion<String> completion = gateway.completeWithTools(tenant, AiTask.RESPONSE,
                new PromptVersion("respond", "v1", ""), "几点关门", "你是店员助手", new Object[]{new Object()});

        assertEquals("营业到晚上十点。", completion.value());
        assertEquals(12, completion.inputTokens());
        assertEquals(7, completion.outputTokens());
        verify(callSpec, times(1)).chatResponse();
        verify(callSpec, never()).content();
    }
}
