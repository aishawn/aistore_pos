package com.orithos.posapi;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.orithos.common.BusinessException;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class PosApiWebhookService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final byte[] key;
    private final HttpClient http = HttpClient.newHttpClient();
    private final SecureRandom random = new SecureRandom();

    public PosApiWebhookService(JdbcTemplate jdbc, ObjectMapper mapper,
                                @Value("${POS_API_WEBHOOK_ENCRYPTION_KEY:${TOKEN_ENCRYPTION_KEY:}}") String encryptionKey,
                                @Value("${JWT_SECRET:}") String jwtSecret) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.key = key(encryptionKey, jwtSecret);
    }

    public Registration create(long vendor, long token, String endpoint, Set<String> events) {
        if (key == null) throw new IllegalStateException("webhook_encryption_key_missing");
        validateEndpoint(endpoint);
        String secret = "whsec_" + randomHex(32);
        String cipher = encrypt(secret);
        String hash = sha256(secret);
        Number id = jdbc.queryForObject(
                "INSERT INTO pos_api_webhook(vendor_id,token_id,endpoint_url,secret_hash,secret_ciphertext,events) "
                        + "VALUES(?,?,?,?,?,?) RETURNING id",
                Number.class, vendor, token, endpoint, hash, cipher, String.join(",", events));
        return new Registration(id.longValue(), secret, events);
    }

    /** Legacy vendor-wide revoke, retained for callers of the former external API token service. */
    public void revoke(long vendor, long id) {
        jdbc.update("UPDATE pos_api_webhook SET active=false WHERE id=? AND vendor_id=?", id, vendor);
    }

    /** Revoke a webhook. A null token means a store-admin/session-owned registration. */
    public int revoke(long vendor, Long token, long id) {
        long filter = tokenFilter(token);
        return jdbc.update("UPDATE pos_api_webhook SET active=false "
                        + "WHERE id=? AND vendor_id=? AND (?=0 OR token_id=?)",
                id, vendor, filter, filter);
    }

    public List<RegistrationView> list(long vendor, Long token) {
        long filter = tokenFilter(token);
        return jdbc.query("SELECT id,endpoint_url,events,active,created_at FROM pos_api_webhook "
                        + "WHERE vendor_id=? AND (?=0 OR token_id=?) ORDER BY id DESC",
                (rs, rowNum) -> new RegistrationView(
                        rs.getLong("id"),
                        rs.getString("endpoint_url"),
                        splitEvents(rs.getString("events")),
                        rs.getBoolean("active"),
                        timestamp(rs.getTimestamp("created_at"))),
                vendor, filter, filter);
    }

    public List<DeliveryView> deliveries(long vendor, Long token, long webhookId, int limit) {
        long filter = tokenFilter(token);
        Long owned = jdbc.queryForObject("SELECT COUNT(*) FROM pos_api_webhook "
                        + "WHERE id=? AND vendor_id=? AND (?=0 OR token_id=?)",
                Long.class, webhookId, vendor, filter, filter);
        if (owned == null || owned == 0) {
            throw new BusinessException(40400, "Webhook not found.");
        }
        return jdbc.query("SELECT d.id,d.webhook_id,d.event_id,d.event_type,d.attempts,d.status,"
                        + "d.next_attempt_at,d.delivered_at FROM pos_api_webhook_delivery d "
                        + "WHERE d.webhook_id=? ORDER BY d.id DESC LIMIT ?",
                (rs, rowNum) -> new DeliveryView(
                        rs.getLong("id"),
                        rs.getLong("webhook_id"),
                        rs.getObject("event_id", UUID.class),
                        rs.getString("event_type"),
                        rs.getInt("attempts"),
                        rs.getString("status"),
                        timestamp(rs.getTimestamp("next_attempt_at")),
                        timestamp(rs.getTimestamp("delivered_at"))),
                webhookId, limit);
    }

    public TestDelivery sendTest(long vendor, Long token, long webhookId) {
        long filter = tokenFilter(token);
        List<Long> owned = jdbc.query("SELECT w.id FROM pos_api_webhook w "
                        + "LEFT JOIN api_access_token t ON t.id=w.token_id AND t.vendor_id=w.vendor_id "
                        + "WHERE w.id=? AND w.vendor_id=? AND (?=0 OR w.token_id=?) AND w.active=true "
                        + "AND (w.token_id=0 OR (t.id IS NOT NULL AND t.revoked_at IS NULL "
                        + "AND (t.expires_at IS NULL OR t.expires_at > CURRENT_TIMESTAMP)))",
                (rs, rowNum) -> rs.getLong("id"), webhookId, vendor, filter, filter);
        if (owned.isEmpty()) {
            throw new BusinessException(40400, "Webhook not found or inactive.");
        }
        UUID eventId = UUID.randomUUID();
        String json = eventJson(eventId, "webhook.test",
                Map.of("webhookId", webhookId, "message", "Orithos webhook test"));
        Number deliveryId = jdbc.queryForObject(
                "INSERT INTO pos_api_webhook_delivery(webhook_id,event_id,event_type,payload_json) "
                        + "VALUES(?,?,?,?) RETURNING id",
                Number.class, webhookId, eventId, "webhook.test", json);
        return new TestDelivery(deliveryId.longValue(), eventId, "webhook.test", "pending");
    }

    public void publish(long vendor, String event, Object payload) {
        publish(vendor, event, payload, UUID.randomUUID());
    }

    /** Enqueue an event with a caller-supplied event id so repeated workflows can be deduplicated. */
    public void publish(long vendor, String event, Object payload, UUID eventId) {
        try {
            var rows = jdbc.query("SELECT w.id,w.events FROM pos_api_webhook w "
                            + "LEFT JOIN api_access_token t ON t.id=w.token_id AND t.vendor_id=w.vendor_id "
                            + "WHERE w.vendor_id=? AND w.active=true "
                            + "AND (w.token_id=0 OR (t.id IS NOT NULL AND t.revoked_at IS NULL "
                            + "AND (t.expires_at IS NULL OR t.expires_at > CURRENT_TIMESTAMP)))",
                    (rs, rowNum) -> Map.entry(rs.getLong("id"), rs.getString("events")), vendor);
            UUID id = eventId == null ? UUID.randomUUID() : eventId;
            String json = eventJson(id, event, payload);
            for (var row : rows) {
                if (!matchesEvent(row.getValue(), event)) continue;
                jdbc.update("INSERT INTO pos_api_webhook_delivery(webhook_id,event_id,event_type,payload_json) "
                                + "VALUES(?,?,?,?) ON CONFLICT DO NOTHING",
                        row.getKey(), id, event, json);
            }
        } catch (Exception ignored) {
            // Webhook enqueueing must never break the originating store operation.
        }
    }

    public static UUID stableEventId(String event, Object key) {
        String value = (event == null ? "" : event) + ":" + (key == null ? "" : key);
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    static boolean matchesEvent(String configuredEvents, String event) {
        if (configuredEvents == null || event == null || event.isBlank()) return false;
        String expected = event.trim();
        for (String configured : configuredEvents.split(",", -1)) {
            String candidate = configured.trim();
            if ("*".equals(candidate) || candidate.equals(expected)) return true;
        }
        return false;
    }

    private void deliver(long id, String endpoint, String secret, UUID eventId, String body) {
        try {
            validateEndpoint(endpoint);
            var req = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("X-Orithos-Event", eventId.toString())
                    .header("X-Orithos-Signature", signatureHeader(secret, body))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            var res = http.send(req, HttpResponse.BodyHandlers.discarding());
            if (res.statusCode() / 100 == 2) {
                jdbc.update("UPDATE pos_api_webhook_delivery SET status='delivered',attempts=attempts+1,"
                                + "claimed_until=NULL,delivered_at=CURRENT_TIMESTAMP "
                                + "WHERE webhook_id=? AND event_id=?",
                        id, eventId);
            } else {
                retry(id, eventId);
            }
        } catch (Exception e) {
            retry(id, eventId);
        }
    }

    private void retry(long id, UUID eventId) {
        jdbc.update("UPDATE pos_api_webhook_delivery SET "
                        + "status=CASE WHEN attempts+1>=8 THEN 'failed' ELSE 'retry' END,"
                        + "attempts=attempts+1,claimed_until=NULL,"
                        + "next_attempt_at=CURRENT_TIMESTAMP + INTERVAL '5 minutes' "
                        + "WHERE webhook_id=? AND event_id=?",
                id, eventId);
    }

    private String encrypt(String value) {
        try {
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            byte[] encrypted = c.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return java.util.Base64.getEncoder().encodeToString(iv) + "."
                    + java.util.Base64.getEncoder().encodeToString(encrypted);
        } catch (Exception e) {
            throw new IllegalStateException("webhook_secret_encryption_failed");
        }
    }

    private String decrypt(String value) throws Exception {
        String[] p = value.split("\\.", 2);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                new GCMParameterSpec(128, java.util.Base64.getDecoder().decode(p[0])));
        return new String(c.doFinal(java.util.Base64.getDecoder().decode(p[1])), StandardCharsets.UTF_8);
    }

    @Scheduled(fixedDelay = 30000)
    public void retry() {
        if (key == null) return;
        var rows = jdbc.query("WITH due AS ("
                        + "SELECT d.id FROM pos_api_webhook_delivery d "
                        + "JOIN pos_api_webhook w ON w.id=d.webhook_id "
                        + "LEFT JOIN api_access_token t ON t.id=w.token_id AND t.vendor_id=w.vendor_id "
                        + "WHERE d.status IN ('pending','retry') AND d.attempts<8 "
                        + "AND d.next_attempt_at<=CURRENT_TIMESTAMP "
                        + "AND (d.claimed_until IS NULL OR d.claimed_until<CURRENT_TIMESTAMP) "
                        + "AND w.active=true "
                        + "AND (w.token_id=0 OR (t.id IS NOT NULL AND t.revoked_at IS NULL "
                        + "AND (t.expires_at IS NULL OR t.expires_at > CURRENT_TIMESTAMP))) "
                        + "ORDER BY d.next_attempt_at LIMIT 50 FOR UPDATE OF d SKIP LOCKED) "
                        + "UPDATE pos_api_webhook_delivery d SET claimed_until=CURRENT_TIMESTAMP + INTERVAL '2 minutes' "
                        + "FROM due WHERE d.id=due.id "
                        + "RETURNING d.id,d.webhook_id,d.event_id,d.payload_json",
                (rs, n) -> new Object[]{
                        rs.getLong(1), rs.getLong(2), rs.getObject(3, UUID.class), rs.getString(4)});
        for (Object[] row : rows) {
            try {
                var sub = jdbc.queryForObject("SELECT w.endpoint_url,w.secret_ciphertext FROM pos_api_webhook w "
                                + "LEFT JOIN api_access_token t ON t.id=w.token_id AND t.vendor_id=w.vendor_id "
                                + "WHERE w.id=? AND w.active=true "
                                + "AND (w.token_id=0 OR (t.id IS NOT NULL AND t.revoked_at IS NULL "
                                + "AND (t.expires_at IS NULL OR t.expires_at > CURRENT_TIMESTAMP)))",
                        (rs, n) -> new String[]{rs.getString(1), rs.getString(2)}, row[1]);
                deliver((long) row[1], sub[0], decrypt(sub[1]), (UUID) row[2], (String) row[3]);
            } catch (Exception e) {
                retry((long) row[1], (UUID) row[2]);
            }
        }
    }

    private void validateEndpoint(String value) {
        validateEndpoint(value, host -> java.net.InetAddress.getAllByName(host));
    }

    static void validateEndpoint(String value, HostResolver resolver) {
        try {
            URI uri = URI.create(value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getUserInfo() != null || uri.getPort() != -1 && uri.getPort() != 443) {
                throw new IllegalArgumentException("webhook_endpoint_invalid");
            }
            java.net.InetAddress[] addresses = resolver.resolve(uri.getHost());
            if (addresses == null || addresses.length == 0) {
                throw new IllegalArgumentException("webhook_endpoint_invalid");
            }
            for (var address : addresses) {
                if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                        || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                        || address.isMulticastAddress()) {
                    throw new IllegalArgumentException("webhook_endpoint_not_public");
                }
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("webhook_endpoint_invalid");
        }
    }

    static byte[] key(String raw, String fallback) {
        if (raw != null && !raw.isBlank()) return sha256Bytes(raw);
        if (fallback == null || fallback.isBlank()) return null;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(fallback.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal("orithos-webhook-secret-v1".getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] sha256Bytes(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String randomHex(int bytes) {
        byte[] b = new byte[bytes];
        random.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    private String sha256(String s) {
        return HexFormat.of().formatHex(sha256Bytes(s));
    }

    static String signatureHeader(String secret, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "sha256=" + java.util.Base64.getEncoder()
                    .encodeToString(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("webhook_signature_failed");
        }
    }

    private String eventJson(UUID id, String type, Object payload) {
        ObjectNode root = mapper.createObjectNode();
        root.put("id", id.toString());
        root.put("type", type);
        root.set("data", mapper.valueToTree(payload));
        return root.toString();
    }

    private static Set<String> splitEvents(String raw) {
        if (raw == null || raw.isBlank()) return Set.of();
        LinkedHashSet<String> events = new LinkedHashSet<>();
        for (String part : raw.split(",")) {
            String event = part.trim();
            if (!event.isEmpty()) events.add(event);
        }
        return Set.copyOf(events);
    }

    private static long tokenFilter(Long token) {
        return token == null ? 0L : token;
    }

    private static LocalDateTime timestamp(java.sql.Timestamp value) {
        return value == null ? null : value.toLocalDateTime();
    }

    @FunctionalInterface
    interface HostResolver {
        java.net.InetAddress[] resolve(String host) throws Exception;
    }

    public record Registration(long id, String secret, Set<String> events) {
    }

    public record RegistrationView(
            @Schema(description = "Webhook registration identifier.")
            long id,
            @Schema(description = "HTTPS endpoint that receives deliveries.")
            String endpointUrl,
            @Schema(description = "Subscribed event names.")
            Set<String> events,
            @Schema(description = "Whether the registration is active.")
            boolean active,
            @Schema(description = "Creation timestamp.")
            LocalDateTime createdAt) {
    }

    public record DeliveryView(
            @Schema(description = "Delivery row identifier.")
            long id,
            @Schema(description = "Webhook registration identifier.")
            long webhookId,
            @Schema(description = "Unique event identifier; also sent as X-Orithos-Event.")
            UUID eventId,
            @Schema(description = "Delivered event name.")
            String eventType,
            @Schema(description = "Number of delivery attempts.")
            int attempts,
            @Schema(description = "Delivery status: pending, retry, delivered, or failed.")
            String status,
            @Schema(description = "Next scheduled delivery attempt.")
            LocalDateTime nextAttemptAt,
            @Schema(description = "Successful delivery timestamp.")
            LocalDateTime deliveredAt) {
    }

    public record TestDelivery(
            @Schema(description = "Delivery row identifier.")
            long deliveryId,
            @Schema(description = "Unique event identifier.")
            UUID eventId,
            @Schema(description = "Event name, always webhook.test.")
            String eventType,
            @Schema(description = "Initial delivery status.")
            String status) {
    }
}
