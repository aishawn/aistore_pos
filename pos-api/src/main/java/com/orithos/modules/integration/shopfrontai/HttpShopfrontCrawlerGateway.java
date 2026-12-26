package com.orithos.modules.integration.shopfrontai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;

/** Uses the crawler's existing bearer-protected API; credentials never reach the browser. */
@Component
public class HttpShopfrontCrawlerGateway implements ShopfrontCrawlerGateway {
    private final ObjectMapper objectMapper;
    private final HttpClient http;
    private final String baseUrl;
    private final String token;

    public HttpShopfrontCrawlerGateway(
            ObjectMapper objectMapper,
            @Value("${app.shopfront.source-report-base-url:http://shopfront-crawler:8000}") String baseUrl,
            @Value("${app.shopfront.integration-token:}") String token) {
        this.objectMapper = objectMapper;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        this.token = token == null ? "" : token;
    }

    @Override
    public void ensureAiStore(String storeKey, String timezone, String shopfrontVendor) {
        request("PUT", "/api/stores/" + encode(storeKey) + "/ai-binding",
                Map.of("timezone", timezone, "vendor", shopfrontVendor));
    }

    @Override
    public void saveWebSession(String storeKey, String username, String password) {
        request("PUT", "/api/stores/" + encode(storeKey) + "/web-session",
                Map.of("username", username, "password", password));
    }

    @Override
    public JsonNode probeWebSession(String storeKey) {
        return request("POST", "/api/stores/" + encode(storeKey) + "/web-session/probe", null);
    }

    @Override
    public long triggerSourceOnlySync(String storeKey, LocalDate fromDate, LocalDate toDate,
                                      boolean fullInventorySnapshot) {
        return trigger(storeKey, fromDate, toDate, fullInventorySnapshot, false);
    }

    @Override
    public long triggerFastInitialSnapshot(String storeKey, LocalDate fromDate, LocalDate toDate) {
        return trigger(storeKey, fromDate, toDate, true, true);
    }

    private long trigger(String storeKey, LocalDate fromDate, LocalDate toDate,
                         boolean fullInventorySnapshot, boolean fastInitialSnapshot) {
        String path = "/api/stores/" + encode(storeKey) + "/sync"
                + "?from_date=" + fromDate
                + "&to_date=" + toDate
                + "&source_only=true"
                + (fullInventorySnapshot ? "&full_inventory_snapshot=true" : "")
                + (fastInitialSnapshot ? "&fast_initial_snapshot=true" : "");
        JsonNode result = request("POST", path, null);
        JsonNode jobId = result == null ? null : result.get("job_id");
        if (jobId == null || !jobId.canConvertToLong()) {
            throw new ShopfrontCrawlerException(502, "Shopfront sync did not return a job id.");
        }
        return jobId.asLong();
    }

    @Override
    public JsonNode syncStatus(String storeKey) {
        return request("GET", "/api/sync/status?store=" + encode(storeKey), null);
    }

    @Override
    public JsonNode exportProducts(String storeKey, int page, int size) {
        return request("GET", "/api/stores/" + encode(storeKey)
                + "/ai-export/products?page=" + page + "&size=" + size, null);
    }

    @Override
    public JsonNode exportInventory(String storeKey) {
        return request("GET", "/api/stores/" + encode(storeKey) + "/ai-export/inventory", null);
    }

    @Override
    public JsonNode exportSales(String storeKey, LocalDate fromDate, LocalDate toDate, int page, int size) {
        return request("GET", "/api/stores/" + encode(storeKey)
                + "/ai-export/sales?from_date=" + fromDate + "&to_date=" + toDate
                + "&page=" + page + "&size=" + size, null);
    }

    private JsonNode request(String method, String path, Object body) {
        if (baseUrl.isBlank() || token.isBlank()) {
            throw new ShopfrontCrawlerException(503,
                    "Shopfront crawler access is not configured on the POS server.");
        }
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(60))
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + token);
            if (body == null) {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                builder.header("Content-Type", "application/json")
                        .method(method, HttpRequest.BodyPublishers.ofString(
                                objectMapper.writeValueAsString(body), StandardCharsets.UTF_8));
            }
            HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode json = response.body() == null || response.body().isBlank()
                    ? null : objectMapper.readTree(response.body());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new ShopfrontCrawlerException(response.statusCode(), safeError(json, response.statusCode()));
            }
            return json;
        } catch (ShopfrontCrawlerException error) {
            throw error;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new ShopfrontCrawlerException(502, "Shopfront crawler request was interrupted.");
        } catch (Exception error) {
            throw new ShopfrontCrawlerException(502, "Shopfront crawler could not be reached.");
        }
    }

    private static String safeError(JsonNode json, int status) {
        String detail = json == null ? null : json.path("detail").asText(null);
        if (detail == null || detail.isBlank()) detail = "Shopfront crawler returned HTTP " + status + ".";
        return detail.length() > 500 ? detail.substring(0, 500) : detail;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
