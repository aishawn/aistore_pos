package com.orithos.modules.ai.decision;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.modules.ai.report.TenantContext;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiDecisionRepositoryTest {
    @Test
    void listReturnsShadowBusinessDateAndScopedFeedbackAudit() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ObjectMapper mapper = new ObjectMapper();
        TenantContext tenant = new TenantContext(55, 9, 87L, List.of(87L), Set.of());
        when(jdbc.queryForList(anyString(), eq(55L), eq(87L), eq("REPLENISHMENT"), eq(10)))
                .thenReturn(List.of(Map.of("shadowBusinessDate", LocalDate.parse("2026-12-02"),
                        "feedbackAudit", "[{\"action\":\"REJECTED\"}]")));

        AiDecisionRepository repository = new AiDecisionRepository(jdbc, mapper);

        List<Map<String, Object>> rows = repository.list(tenant, "REPLENISHMENT", 10);

        assertEquals(LocalDate.parse("2026-12-02"), rows.getFirst().get("shadowBusinessDate"));
        assertEquals("REJECTED", ((List<Map<String, Object>>) rows.getFirst().get("feedbackAudit"))
                .getFirst().get("action"));
        org.mockito.ArgumentCaptor<String> query = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(query.capture(), eq(55L), eq(87L), eq("REPLENISHMENT"), eq(10));
        assertTrue(query.getValue().contains("shadow_business_date AS \"shadowBusinessDate\""));
        assertTrue(query.getValue().contains("audit.vendor_id = snapshot.vendor_id"));
        assertTrue(query.getValue().contains("audit.outlet_id = snapshot.outlet_id"));
    }
}
