package com.orithos.modules.integration.shopfrontai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    /** Shown instead of raw gateway text while a deploy/restart makes the crawler unreachable. */
    public static final String SERVICE_UPDATING_MESSAGE =
            "Orithos is updating or temporarily unavailable. Please wait a moment and try again.";
    private static final Logger log = LoggerFactory.getLogger(HttpShopfrontCrawlerGateway.class);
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
    public long triggerSalesOnlySync(String storeKey, LocalDate fromDate, LocalDate toDate) {
        return trigger(storeKey, fromDate, toDate, false, false, true);
    }

    @Override
    public long triggerFastInitialSnapshot(String storeKey, LocalDate fromDate, LocalDate toDate) {
        return trigger(storeKey, fromDate, toDate, true, true);
    }

    private long trigger(String storeKey, LocalDate fromDate, LocalDate toDate,
                         boolean fullInventorySnapshot, boolean fastInitialSnapshot) {
        return trigger(storeKey, fromDate, toDate, fullInventorySnapshot, fastInitialSnapshot, false);
    }

    private long trigger(String storeKey, LocalDate fromDate, LocalDate toDate,
                         boolean fullInventorySnapshot, boolean fastInitialSnapshot, boolean salesOnly) {
        String path = "/api/stores/" + encode(storeKey) + "/sync"
                + "?from_date=" + fromDate
                + "&to_date=" + toDate
                + "&source_only=true"
                + (fullInventorySnapshot ? "&full_inventory_snapshot=true" : "")
                + (fastInitialSnapshot ? "&fast_initial_snapshot=true" : "")
                + (salesOnly ? "&sales_only=true" : "");
        JsonNode result = request("POST", path, null);
        JsonNode jobId = result == null ? null : result.get("job_id");
        if (jobId == null || !jobId.canConvertToLong()) {
            throw new ShopfrontCrawlerException(502, "Shopfront sync didn't start. Please try again in a moment.");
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
            throw new ShopfrontCrawlerException(502, SERVICE_UPDATING_MESSAGE);
        } catch (Exception error) {
            log.warn("Shopfront crawler request {} {} could not be completed: {}", method, path, error.toString());
            throw new ShopfrontCrawlerException(502, SERVICE_UPDATING_MESSAGE);
        }
    }

    /**
     * 502/503/504 mean the crawler is restarting (e.g. a Dokploy deploy) or its
     * proxy is unavailable. Never surface the raw gateway text to store staff;
     * keep the detail in the server log instead.
     */
    private static String safeError(JsonNode json, int status) {
        if (status == 502 || status == 503 || status == 504) {
            String raw = json == null ? null : json.path("detail").asText(null);
            log.warn("Shopfront crawler returned HTTP {}: {}", status,
                    raw == null || raw.isBlank() ? "(no detail)" : raw.length() > 500 ? raw.substring(0, 500) : raw);
            return SERVICE_UPDATING_MESSAGE;
        }
        String detail = json == null ? null : json.path("detail").asText(null);
        if (detail == null || detail.isBlank()) detail = "Shopfront sync didn't complete. Please try again in a moment.";
        return detail.length() > 500 ? detail.substring(0, 500) : detail;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
