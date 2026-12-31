package com.orithos.modules.ai.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.orithos.modules.ai.AiProperties;
import com.orithos.modules.ai.configstore.IntentConfigService;
import com.orithos.modules.ai.configstore.IntentSanitizeService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.Optional;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ClassifyQueryNodeDailySalesTest {
    @Test
    void explicitDailySalesPeriodRoutesBeforeTheClassifierWhileMissingPeriodClarifies() {
        ChatClient chat = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        ClassifyQueryNode node = new ClassifyQueryNode(chat, config, sanitizer, properties);
        for (String question : new String[]{
                "上周哪一天营业额最高？", "最近7天每天销售趋势",
                "最近7天哪一天卖得最好？", "上周哪天卖得最差？",
                "Which day sold the best last week?"}) {
            OverAllState state = mock(OverAllState.class);
            when(state.value("question", String.class)).thenReturn(Optional.of(question));
            Map<String, Object> result = node.apply(state);
            assertEquals("report_sales_by_day", result.get("intent"), question);
            assertEquals("report_sales_by_day", result.get("fast_path_id"), question);
        }
        verifyNoInteractions(chat, config, sanitizer);
    }
}
