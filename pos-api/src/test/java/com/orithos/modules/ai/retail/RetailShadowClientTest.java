package com.orithos.modules.ai.retail;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class RetailShadowClientTest {

    @Test
    void sendsReadOnlyHandoffGetWithScopeHeaders() throws Exception {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> tenant = new AtomicReference<>();
        AtomicReference<String> store = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            method.set(exchange.getRequestMethod());
            path.set(exchange.getRequestURI().getRawPath());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            tenant.set(exchange.getRequestHeaders().getFirst("X-Orithos-Tenant"));
            store.set(exchange.getRequestHeaders().getFirst("X-Orithos-Store"));
            byte[] body = "{\"code\":\"APPROVAL_REQUIRED\",\"message\":\"approval required\",\"detail\":{}}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(409, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            RetailShadowClient client = new RetailShadowClient(
                    "http://127.0.0.1:" + server.getAddress().getPort(), 1000, 2000);

            RetailShadowClient.Upstream result =
                    client.replenishmentHandoff("token", "skr", "main", "rec_1").get(5, TimeUnit.SECONDS);

            assertThat(result.status()).isEqualTo(409);
            assertThat(result.ok()).isFalse();
            assertThat(method.get()).isEqualTo("GET");
            assertThat(path.get()).isEqualTo("/v1/retail/recommendations/rec_1/replenishment-handoff");
            assertThat(authorization.get()).isEqualTo("Bearer token");
            assertThat(tenant.get()).isEqualTo("skr");
            assertThat(store.get()).isEqualTo("main");
        } finally {
            server.stop(0);
        }
    }
}
