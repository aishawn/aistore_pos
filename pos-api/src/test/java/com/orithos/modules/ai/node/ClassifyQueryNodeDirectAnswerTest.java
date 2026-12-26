package com.orithos.modules.ai.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.orithos.modules.ai.AiProperties;
import com.orithos.modules.ai.AssistantTenantContext;
import com.orithos.modules.ai.answer.DirectAnswerCapabilities;
import com.orithos.modules.ai.answer.DirectAnswerService;
import com.orithos.modules.ai.configstore.IntentConfigService;
import com.orithos.modules.ai.configstore.IntentSanitizeService;
import com.orithos.modules.ai.report.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ClassifyQueryNodeDirectAnswerTest {
    private static final TenantContext TENANT =
            new TenantContext(55L, 99L, 87L, List.of(87L), Set.of("ROLE_ADMIN", "perm:ai.report.query"));

    @AfterEach
    void clearTenant() {
        AssistantTenantContext.clear();
    }

    @Test
    void verifiedDirectAnswerIsReturnedBeforeTheOldForecastRefusalAndClassifier() {
        AssistantTenantContext.set(TENANT);
        ChatClient chat = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        DirectAnswerService answers = mock(DirectAnswerService.class);
        ClassifyQueryNode node = new ClassifyQueryNode(chat, config, sanitizer, properties);
        node.setDirectAnswerService(answers);
        when(answers.tryAnswer(any(), any())).thenReturn(Optional.of(new DirectAnswerService.Answer(
                DirectAnswerCapabilities.STORE_FORECAST,
                "门店级预测（2026-12-27）：P50 321 件；P80/P90 是计划上界，不是保证。",
                "forecast_store_sales", "2026-12-26T00:30:00Z", "store_sales_forecast",
                "2026-12-27", "2026-12-27", "Australia/Melbourne", "available")));
        OverAllState state = mock(OverAllState.class);
        when(state.value("question", String.class)).thenReturn(Optional.of("明天销量预测如何？"));

        Map<String, Object> result = node.apply(state);

        assertEquals(DirectAnswerCapabilities.STORE_FORECAST, result.get("intent"));
        assertEquals("forecast_store_sales", result.get("fast_path_id"));
        assertEquals("deterministic", result.get("route_source"));
        assertEquals("available", result.get("report_data_status"));
        assertEquals("2026-12-26T00:30:00Z", result.get("report_data_as_of"));
        assertEquals(false, result.get("llm_fallback"));
        verify(answers).tryAnswer(any(), any());
        verifyNoInteractions(chat, config, sanitizer, properties);
    }
}
