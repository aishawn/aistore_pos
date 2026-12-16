package com.orithos.modules.ai.sommelier;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.modules.ai.report.TenantContext;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WineKnowledgeClientTest {

    private static final String SECRET = "0123456789abcdefghijklmnopqrstuvwxyz012345";

    @Test
    void disabledKnowledgeReturnsEmptyProfileListWithoutCallingUpstream() {
        WineKnowledgeClient client = new WineKnowledgeClient(
                RestClient.builder(), new ObjectMapper(), "https://ai.invalid", "", "", false);

        Map<String, Object> response = client.listProfiles(null, "PENDING");

        assertEquals(List.of(), response.get("items"));
        assertEquals(false, response.get("available"));
        assertEquals("WINE_KNOWLEDGE_DISABLED", response.get("reason"));
    }

    @Test
    void upstreamFailureIsReportedAsUnavailableInsteadOfCrashingTheRequest() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/wine/profiles", exchange -> {
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
        });
        server.start();
        try {
            WineKnowledgeClient client = new WineKnowledgeClient(
                    RestClient.builder(), new ObjectMapper(),
                    "http://127.0.0.1:" + server.getAddress().getPort(), "service-token", SECRET, true);
            TenantContext tenant = new TenantContext(55L, 7L, 87L, List.of(87L), Set.of(TenantContext.PERM_QUERY));

            BusinessException error = assertThrows(BusinessException.class,
                    () -> client.listProfiles(tenant, "PENDING"));

            assertEquals(50301, error.getCode());
            assertTrue(error.getMessage().contains("temporarily unavailable"));
        } finally {
            server.stop(0);
        }
    }
}
