package com.orithos.modules.ai.forecast;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.report.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Freezes the official store-sales outlook once per store business date.
 * This service only writes forecast publication/audit data; it never changes a
 * sale, price, inventory quantity, purchase order or replenishment suggestion.
 */
@Service
public class StoreSalesForecastFinalizationService {
    private static final Logger log = LoggerFactory.getLogger(StoreSalesForecastFinalizationService.class);

    /** The two horizons offered by the store forecast UI and its grounded explanation. */
    public static final List<Integer> OFFICIAL_HORIZONS = List.of(7, 28);

    private final StoreSalesForecastService forecasts;
    private final StoreSalesForecastPublicationRepository publications;
    private final BusinessTimezoneService businessTimezone;
    private final JdbcTemplate jdbc;

    public StoreSalesForecastFinalizationService(StoreSalesForecastService forecasts,
                                                  StoreSalesForecastPublicationRepository publications,
                                                  BusinessTimezoneService businessTimezone,
                                                  JdbcTemplate jdbc) {
        this.forecasts = forecasts;
        this.publications = publications;
        this.businessTimezone = businessTimezone;
        this.jdbc = jdbc;
    }

    public List<HorizonResult> finalizeDaily(TenantContext tenant, String trigger,
                                              String actor, boolean forceRevision) {
        LocalDate publicationDate = businessTimezone.today(tenant.vendorId());
        List<HorizonResult> results = new ArrayList<>();
        for (int horizonDays : OFFICIAL_HORIZONS) {
            try {
                results.add(finalizeHorizon(tenant, horizonDays, publicationDate, trigger, actor, forceRevision));
            } catch (RuntimeException error) {
                log.warn("Store sales daily finalization failed vendorId={} outletId={} horizonDays={} causeType={}",
                        tenant.vendorId(), tenant.requireOutletId(), horizonDays, error.getClass().getSimpleName());
                results.add(new HorizonResult(horizonDays, "FAILED", null, publicationDate));
            }
        }
        return List.copyOf(results);
    }

    private HorizonResult finalizeHorizon(TenantContext tenant, int horizonDays, LocalDate publicationDate,
                                           String trigger, String actor, boolean forceRevision) {
        Optional<StoreSalesForecastPublicationRepository.StoredForecast> existing = publications.current(
                tenant.vendorId(), tenant.requireOutletId(), horizonDays, publicationDate);
        if (existing.isPresent() && !forceRevision) {
            StoreSalesForecastDtos.Publication current = existing.get().bundle().response().publication();
            return new HorizonResult(horizonDays, "EXISTING", current, publicationDate);
        }

        StoreSalesForecastService.ForecastBundle computed = forecasts.computeBundle(tenant, horizonDays);
        if (!"VALID".equals(computed.response().status())) {
            log.warn("Store sales daily finalization skipped invalid outlook vendorId={} outletId={} horizonDays={} status={}",
                    tenant.vendorId(), tenant.requireOutletId(), horizonDays, computed.response().status());
            return new HorizonResult(horizonDays, "SKIPPED_" + computed.response().status(), null, publicationDate);
        }
        StoreSalesForecastPublicationRepository.StoredForecast stored = publications.publish(
                tenant.vendorId(), tenant.requireOutletId(), horizonDays, publicationDate, computed,
                trigger, actor, forceRevision);
        StoreSalesForecastDtos.Publication publication = stored.bundle().response().publication();
        boolean created = existing.isEmpty()
                || publication.revision() > existing.get().bundle().response().publication().revision();
        if (created) {
            forecasts.persistSnapshot(tenant, stored.bundle().response(), stored.bundle().response().historyDaysUsed());
            log.info("Store sales daily final published vendorId={} outletId={} horizonDays={} publicationDate={} revision={} trigger={}",
                    tenant.vendorId(), tenant.requireOutletId(), horizonDays, publicationDate,
                    publication.revision(), trigger);
        }
        return new HorizonResult(horizonDays, created ? "CREATED" : "EXISTING", publication, publicationDate);
    }

    /**
     * Schedules enabled store mappings only. Empty/non-store outlets are never
     * candidates, and one store failure cannot block the others.
     */
    public List<StoreResult> finalizeEnabledStores(String trigger, String actor, boolean forceRevision) {
        List<Store> stores = jdbc.query("""
                SELECT DISTINCT o.id AS outlet_id, o.vendor_id
                FROM shopfront_store_mapping m
                JOIN outlet o ON m.outlet_id = o.id::text AND o.deleted_at IS NULL
                WHERE m.enabled = TRUE
                ORDER BY o.id
                """, (rs, rowNum) -> new Store(rs.getLong("vendor_id"), rs.getLong("outlet_id")));
        List<StoreResult> results = new ArrayList<>();
        for (Store store : stores) {
            TenantContext tenant = new TenantContext(store.vendorId(), 0L, store.outletId(),
                    List.of(store.outletId()), Set.of());
            try {
                results.add(new StoreResult(store.outletId(),
                        finalizeDaily(tenant, trigger, actor, forceRevision)));
            } catch (RuntimeException error) {
                log.warn("Store sales daily store failed vendorId={} outletId={} causeType={}",
                        store.vendorId(), store.outletId(), error.getClass().getSimpleName());
                results.add(new StoreResult(store.outletId(), List.of(new HorizonResult(
                        0, "FAILED", null, businessTimezone.today(store.vendorId())))));
            }
        }
        return List.copyOf(results);
    }

    public record HorizonResult(int horizonDays, String outcome,
                                StoreSalesForecastDtos.Publication publication, LocalDate requestedDate) { }

    public record StoreResult(long outletId, List<HorizonResult> horizons) { }

    private record Store(long vendorId, long outletId) { }
}
