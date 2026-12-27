package com.orithos.modules.ai.chat;

import com.orithos.modules.ai.report.TenantContext;
import com.orithos.security.AdminAccess;
import com.orithos.security.AuthUser;
import com.orithos.security.CurrentUser;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * Administrator-only, vendor-scoped health metrics for compound answers.
 * Reads aggregates from the persisted chat history, never message text.
 */
@Service
public class AiCompoundMetricsService {

    private final AiChatHistoryMapper mapper;

    public AiCompoundMetricsService(AiChatHistoryMapper mapper) {
        this.mapper = mapper;
    }

    public AiCompoundMetricsResponse get(int requestedHours) {
        AdminAccess.requireAdmin();
        int hours = Math.max(1, Math.min(requestedHours, 24 * 7));
        AuthUser user = CurrentUser.get();
        long vendorId = user.vendorId() == null ? TenantContext.DEFAULT_VENDOR_ID : user.vendorId();
        return forVendor(vendorId, hours);
    }

    public AiCompoundMetricsResponse forVendor(long vendorId, int requestedHours) {
        int hours = Math.max(1, Math.min(requestedHours, 24 * 7));
        LocalDateTime generatedAt = LocalDateTime.now(ZoneOffset.UTC);
        LocalDateTime since = generatedAt.minusHours(hours);
        AiCompoundMetricsRow row = mapper.summarizeCompound(vendorId, since);
        if (row == null) row = new AiCompoundMetricsRow();
        return new AiCompoundMetricsResponse(
                hours,
                since,
                generatedAt,
                row.getAssistantTurns(),
                row.getCompoundTurns(),
                row.getDecomposedParts(),
                row.getAnsweredParts(),
                row.getRenderedParts(),
                rate(row.getCompoundTurns(), row.getAssistantTurns()),
                rate(row.getAnsweredParts(), row.getDecomposedParts()),
                rate(row.getRenderedParts(), row.getDecomposedParts())
        );
    }

    private static double rate(long numerator, long denominator) {
        if (denominator == 0) return 0;
        return Math.round(numerator * 10000.0 / denominator) / 100.0;
    }
}
