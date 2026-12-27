package com.orithos.modules.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.modules.ai.dto.AssistantRequest;
import com.orithos.modules.ai.dto.AssistantResponse;
import com.orithos.modules.ai.report.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Prevents one logical assistant question from being executed twice when a
 * response is lost and the extension retries it.
 *
 * <p>The record is scoped to the authenticated vendor, user and outlet. A
 * client-supplied turn id is kept for a day; older clients without a turn id
 * use a short-lived fingerprint so automatic HTTP retries are deduplicated
 * without merging a deliberate repeat question later.</p>
 */
@Component
public class AssistantTurnIdempotencyService {

    private static final Logger log = LoggerFactory.getLogger(AssistantTurnIdempotencyService.class);
    private static final String KEY_PREFIX = "orithos:ai:turn:";
    private static final String PROCESSING = "PROCESSING";
    private static final String COMPLETED = "COMPLETED";
    private static final Duration PROCESSING_TTL = Duration.ofMinutes(15);
    private static final Duration COMPLETED_TTL = Duration.ofHours(24);
    private static final Duration LEGACY_COMPLETED_TTL = Duration.ofMinutes(2);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    public AssistantTurnIdempotencyService(StringRedisTemplate redis, ObjectMapper objectMapper) {
        this.redis = redis;
        this.objectMapper = objectMapper;
    }

    /**
     * Claim ownership of a turn, return a cached response, or reject a
     * conflicting reuse of the same turn id.
     */
    public Claim claim(TenantContext tenant, long outletId, AssistantRequest request) {
        boolean legacy = isBlank(request.clientTurnId());
        String fingerprint = fingerprint(request);
        String storageKey = storageKey(tenant, outletId, request.clientTurnId(), fingerprint, legacy);
        String ownerToken = UUID.randomUUID().toString();
        String processingJson = write(new TurnRecord(PROCESSING, fingerprint, ownerToken, null));

        try {
            for (int attempt = 0; attempt < 2; attempt++) {
                Boolean inserted = redis.opsForValue().setIfAbsent(storageKey, processingJson, PROCESSING_TTL);
                if (Boolean.TRUE.equals(inserted)) {
                    return new Claim(storageKey, ownerToken, legacy, null);
                }
                String existingJson = redis.opsForValue().get(storageKey);
                if (existingJson == null) {
                    // The previous owner's record expired between SETNX and GET.
                    continue;
                }
                TurnRecord existing = read(storageKey, existingJson);
                if (!fingerprint.equals(existing.fingerprint())) {
                    throw new BusinessException(40910,
                            "This request id was already used for a different question. Please start a new question.");
                }
                if (COMPLETED.equals(existing.status()) && existing.response() != null) {
                    return new Claim(storageKey, null, legacy, existing.response());
                }
                if (PROCESSING.equals(existing.status())) {
                    throw new BusinessException(40911,
                            "This question is still being answered. Please retry in a moment.");
                }
                // A record with an unknown state cannot safely prove whether
                // the turn ran. Fail closed until its TTL expires.
                throw unavailable();
            }
            throw unavailable();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("AI turn claim unavailable exceptionType={}", e.getClass().getSimpleName());
            throw unavailable();
        }
    }

    /** Store the completed response so a retry gets exactly the same answer. */
    public void complete(Claim claim, AssistantResponse response) {
        if (claim == null || claim.ownerToken() == null || response == null) {
            return;
        }
        try {
            String existingJson = redis.opsForValue().get(claim.storageKey());
            if (existingJson == null) {
                log.warn("AI turn completion skipped because claim expired turnKey={}", claim.storageKey());
                return;
            }
            TurnRecord existing = read(claim.storageKey(), existingJson);
            if (!claim.ownerToken().equals(existing.ownerToken()) || !PROCESSING.equals(existing.status())) {
                log.warn("AI turn completion skipped because ownership changed turnKey={}", claim.storageKey());
                return;
            }
            TurnRecord completed = new TurnRecord(COMPLETED, existing.fingerprint(),
                    existing.ownerToken(), response);
            redis.opsForValue().set(claim.storageKey(), write(completed),
                    claim.legacy() ? LEGACY_COMPLETED_TTL : COMPLETED_TTL);
        } catch (Exception e) {
            // The answer is already generated and persisted in chat history.
            // Keep the processing marker until its TTL instead of risking a
            // second execution; the user still receives this response.
            log.warn("AI turn completion unavailable exceptionType={}", e.getClass().getSimpleName());
        }
    }

    /** Release a failed turn so the same question can be retried immediately. */
    public void release(Claim claim) {
        if (claim == null || claim.ownerToken() == null) {
            return;
        }
        try {
            String existingJson = redis.opsForValue().get(claim.storageKey());
            if (existingJson == null) {
                return;
            }
            TurnRecord existing = read(claim.storageKey(), existingJson);
            if (claim.ownerToken().equals(existing.ownerToken()) && PROCESSING.equals(existing.status())) {
                redis.delete(claim.storageKey());
            }
        } catch (Exception e) {
            // The processing record expires on its own; never mask the original
            // assistant failure with a cleanup failure.
            log.warn("AI turn release unavailable exceptionType={}", e.getClass().getSimpleName());
        }
    }

    private String storageKey(TenantContext tenant, long outletId, String clientTurnId,
                              String fingerprint, boolean legacy) {
        String scope = tenant.vendorId() + ":" + tenant.userId() + ":" + outletId + ":";
        if (legacy) {
            return KEY_PREFIX + scope + "legacy:" + fingerprint;
        }
        return KEY_PREFIX + scope + "turn:" + sha256(clientTurnId);
    }

    private String fingerprint(AssistantRequest request) {
        StringBuilder canonical = new StringBuilder();
        appendField(canonical, request.threadId());
        appendField(canonical, request.question() == null ? "" : request.question().trim());
        appendField(canonical, request.surface());
        appendField(canonical, request.responseLanguage());
        appendField(canonical, request.responseLength());
        appendField(canonical, request.attentionCardId());
        return sha256(canonical.toString());
    }

    private static void appendField(StringBuilder target, String value) {
        if (value == null) {
            target.append("-1|");
        } else {
            target.append(value.length()).append(':').append(value).append('|');
        }
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private String write(TurnRecord value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw unavailable();
        }
    }

    private TurnRecord read(String key, String raw) {
        try {
            return objectMapper.readValue(raw, TurnRecord.class);
        } catch (Exception e) {
            log.warn("AI turn record unreadable turnKey={} exceptionType={}", key, e.getClass().getSimpleName());
            throw unavailable();
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static BusinessException unavailable() {
        return new BusinessException(50309,
                "AI request tracking is temporarily unavailable. Please try again.");
    }

    public record Claim(String storageKey, String ownerToken, boolean legacy, AssistantResponse response) {
        public boolean replay() {
            return response != null;
        }
    }

    public record TurnRecord(String status, String fingerprint, String ownerToken, AssistantResponse response) {
    }
}
