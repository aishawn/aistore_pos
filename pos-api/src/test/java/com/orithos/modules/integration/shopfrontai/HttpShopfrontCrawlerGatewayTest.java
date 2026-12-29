package com.orithos.modules.integration.shopfrontai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HttpShopfrontCrawlerGatewayTest {
    private static HttpServer server(int status, String contentType, String body) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        return server;
    }

    private static HttpShopfrontCrawlerGateway gateway(HttpServer server) {
        return new HttpShopfrontCrawlerGateway(
                new ObjectMapper(),
                "http://127.0.0.1:" + server.getAddress().getPort(),
                "test-token");
    }

    @Test
    void proxyBadGatewayWithoutJsonShowsFriendlyUpdatingMessage() throws IOException {
        HttpServer server = server(502, "text/html", "<html><body>Bad gateway Error code 502</body></html>");
        try {
            ShopfrontCrawlerException error = assertThrows(ShopfrontCrawlerException.class,
                    () -> gateway(server).probeWebSession("demo"));
            assertEquals(502, error.status());
            assertEquals(HttpShopfrontCrawlerGateway.SERVICE_UPDATING_MESSAGE, error.getMessage());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void proxyServiceUnavailableWithRawDetailNeverReachesTheUser() throws IOException {
        HttpServer server = server(503, "application/json", "{\"detail\":\"upstream connect error or disconnect\"}");
        try {
            ShopfrontCrawlerException error = assertThrows(ShopfrontCrawlerException.class,
                    () -> gateway(server).probeWebSession("demo"));
            assertEquals(HttpShopfrontCrawlerGateway.SERVICE_UPDATING_MESSAGE, error.getMessage());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void realSignInFailureKeepsItsDetail() throws IOException {
        HttpServer server = server(401, "application/json", "{\"detail\":\"Shopfront rejected the credentials\"}");
        try {
            ShopfrontCrawlerException error = assertThrows(ShopfrontCrawlerException.class,
                    () -> gateway(server).probeWebSession("demo"));
            assertEquals(401, error.status());
            assertEquals("Shopfront rejected the credentials", error.getMessage());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void unreachableCrawlerShowsFriendlyUpdatingMessage() throws IOException {
        HttpServer server = server(200, "application/json", "{}");
        int port = server.getAddress().getPort();
        server.stop(0);
        HttpShopfrontCrawlerGateway gateway = new HttpShopfrontCrawlerGateway(
                new ObjectMapper(), "http://127.0.0.1:" + port, "test-token");
        ShopfrontCrawlerException error = assertThrows(ShopfrontCrawlerException.class,
                () -> gateway.probeWebSession("demo"));
        assertEquals(502, error.status());
        assertEquals(HttpShopfrontCrawlerGateway.SERVICE_UPDATING_MESSAGE, error.getMessage());
    }
}
