package com.orithos.modules.ai.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.orithos.modules.ai.AiProperties;
import com.orithos.modules.ai.configstore.IntentConfigService;
import com.orithos.modules.ai.configstore.IntentSanitizeService;
import com.orithos.modules.ai.customer.CustomerDirectoryService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ClassifyQueryNodePurchaseRoutingTest {
    @Test
    void purchaseQuestionsAreHandledBeforeTheFuzzyCustomerDirectory() {
        ChatClient chat = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        CustomerDirectoryService customers = mock(CustomerDirectoryService.class);
        ClassifyQueryNode node = new ClassifyQueryNode(chat, config, sanitizer, properties, null,
                null, null, null, null, null, null, null, customers);

        for (String question : new String[]{"昨天采购花了多少钱？", "How much did we spend on purchases last month?",
                "上周哪个供应商采购金额最多？"}) {
            OverAllState state = mock(OverAllState.class);
            when(state.value("question", String.class)).thenReturn(Optional.of(question));
            Map<String, Object> result = node.apply(state);
            assertEquals("report_purchase_summary", result.get("intent"), question);
            assertEquals("report_purchase_summary", result.get("fast_path_id"), question);
        }

        OverAllState noPeriod = mock(OverAllState.class);
        when(noPeriod.value("question", String.class)).thenReturn(Optional.of("采购花了多少钱？"));
        Map<String, Object> clarify = node.apply(noPeriod);
        assertEquals("qa", clarify.get("intent"));
        assertEquals("query_agent_clarify", clarify.get("fast_path_id"));
        assertEquals("report_purchase_summary", clarify.get("continuity_intent"));

        for (String question : new String[]{"本月补货花了多少钱？", "昨天未收货采购金额是多少？"}) {
            OverAllState state = mock(OverAllState.class);
            when(state.value("question", String.class)).thenReturn(Optional.of(question));
            Map<String, Object> result = node.apply(state);
            assertEquals("report_adhoc", result.get("intent"), question);
        }
        verifyNoInteractions(customers);
    }
}
