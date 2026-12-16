package com.orithos.modules.ai.managerbrief;

import com.orithos.modules.ai.report.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * Pre-generates each day's manager brief for active stores. The brief service
 * skips stores that already have today's brief, so repeated checks are cheap
 * and the first manager view returns the stored brief without waiting for the
 * model explanations to finish.
 */
@Component
public class AiManagerDailyBriefWarmupScheduler {
    private static final Logger log = LoggerFactory.getLogger(AiManagerDailyBriefWarmupScheduler.class);
    private static final Set<String> SYSTEM_AUTHORITIES = Set.of("ROLE_ADMIN");

    private final JdbcTemplate jdbc;
    private final AiManagerDailyBriefService briefs;
    private final boolean enabled;
    private final boolean aiEnabled;

    public AiManagerDailyBriefWarmupScheduler(JdbcTemplate jdbc, AiManagerDailyBriefService briefs,
                                              @Value("${app.ai.manager-brief.warmup.enabled:true}") boolean enabled,
                                              @Value("${app.ai.enabled:false}") boolean aiEnabled) {
        this.jdbc = jdbc;
        this.briefs = briefs;
        this.enabled = enabled;
        this.aiEnabled = aiEnabled;
    }

    /**
     * Runs shortly after startup and then on a fixed delay. The business date is
     * computed inside {@link AiManagerDailyBriefService#warm(TenantContext)} per
     * vendor timezone, so this check does not depend on the server timezone.
     */
    @Scheduled(initialDelayString = "${app.ai.manager-brief.warmup.initial-delay-ms:60000}",
            fixedDelayString = "${app.ai.manager-brief.warmup.check-ms:600000}")
    public void warmTodayBriefs() {
        if (!enabled || !aiEnabled) return;
        List<Store> stores = jdbc.query("""
                SELECT o.id AS outlet_id, o.vendor_id,
                       (SELECT u.id FROM app_user u
                        WHERE u.vendor_id = o.vendor_id AND u.deleted_at IS NULL AND u.is_admin = 1
                        ORDER BY CASE WHEN u.outlet_id = o.id THEN 0 ELSE 1 END, u.id
                        LIMIT 1) AS user_id
                FROM outlet o
                WHERE o.deleted_at IS NULL AND o.vendor_id IS NOT NULL
                ORDER BY o.id
                """, (rs, rowNum) -> new Store(rs.getLong("vendor_id"), rs.getLong("outlet_id"),
                        rs.getObject("user_id", Long.class)));
        for (Store store : stores) {
            if (store.userId() == null || store.userId() <= 0) {
                log.warn("Manager daily brief warmup skipped vendorId={} outletId={}: no active admin user",
                        store.vendorId(), store.outletId());
                continue;
            }
            try {
                TenantContext tenant = new TenantContext(store.vendorId(), store.userId(), store.outletId(),
                        List.of(store.outletId()), SYSTEM_AUTHORITIES);
                if (briefs.warm(tenant)) {
                    log.info("Manager daily brief pre-generated vendorId={} outletId={}",
                            store.vendorId(), store.outletId());
                }
            } catch (RuntimeException error) {
                log.warn("Manager daily brief warmup failed vendorId={} outletId={} exceptionType={}",
                        store.vendorId(), store.outletId(), error.getClass().getSimpleName());
            }
        }
    }

    record Store(long vendorId, long outletId, Long userId) { }
}
