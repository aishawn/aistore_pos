package com.orithos.modules.ai.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.orithos.modules.ai.AiProperties;
import com.orithos.modules.ai.configstore.IntentConfigService;
import com.orithos.modules.ai.configstore.IntentSanitizeService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ClassifyQueryNodeCostCoverageTest {
    @Test
    void currentCostCoverageIsHandledBeforeTheEntityFastRouter() {
        ChatClient chat = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        ClassifyQueryNode node = new ClassifyQueryNode(chat, config, sanitizer, properties);
        for (String question : new String[]{"哪些商品没有成本？", "成本覆盖率怎么样？",
                "Which products are missing cost?"}) {
            OverAllState state = mock(OverAllState.class);
            when(state.value("question", String.class)).thenReturn(Optional.of(question));
            Map<String, Object> result = node.apply(state);
            assertEquals("report_cost_coverage", result.get("intent"), question);
            assertEquals("report_cost_coverage", result.get("fast_path_id"), question);
        }
        verifyNoInteractions(chat, config, sanitizer);
    }
}
