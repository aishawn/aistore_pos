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

class ClassifyQueryNodeInventoryHealthTest {
    @Test
    void inventoryHealthBeatsGenericStockAndCatalogueShortcuts() {
        ChatClient chat = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        ClassifyQueryNode node = new ClassifyQueryNode(chat, config, sanitizer, properties);

        for (String question : new String[]{
                "How many products have zero stock?", "有多少个商品缺少库存记录？", "现在库存健康怎么样？"}) {
            OverAllState state = mock(OverAllState.class);
            when(state.value("question", String.class)).thenReturn(Optional.of(question));

            Map<String, Object> result = node.apply(state);

            assertEquals("report_inventory_health", result.get("intent"), question);
            assertEquals("report_inventory_health", result.get("fast_path_id"), question);
            assertEquals("deterministic", result.get("route_source"), question);
        }
        verifyNoInteractions(chat, config, sanitizer);
    }
}
