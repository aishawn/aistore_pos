package com.orithos.modules.ai.sommelier;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.sommelier.mapper.SommelierProductMapper;
import com.orithos.modules.ai.sommelier.mapper.SommelierProductMapper.CatalogRow;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.LongSupplier;

@Service
public class SommelierCatalogService {

    private static final Logger log = LoggerFactory.getLogger(SommelierCatalogService.class);
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {};

    /**
     * The full-outlet catalogue read is the slowest part of a recommendation
     * (thousands of rows with price, stock and profile columns). Shelf price and
     * stock come from the periodically synced Shopfront mirror, not from live
     * per-sale updates, so a couple of minutes of cache does not show materially
     * stale shelf data while removing the full read from most requests.
     */
    static final long CATALOG_CACHE_TTL_MS = 120_000L;

    /**
     * A snapshot older than the TTL is still served immediately while one
     * background refresh runs, but never past this hard age bound. Beyond it
     * the caller waits for a fresh read instead of receiving a very old shelf.
     */
    static final long MAX_STALE_SNAPSHOT_MS = 600_000L;

    private record CachedCatalog(long loadedAt, List<WineCandidate> wines) {}

    private final Map<Long, CachedCatalog> catalogCache = new ConcurrentHashMap<>();
    private final Map<Long, CompletableFuture<List<WineCandidate>>> loadsInFlight = new ConcurrentHashMap<>();
    private final SommelierProductMapper mapper;
    private final ObjectMapper objectMapper;
    private final LongSupplier clock;
    private final ExecutorService refreshExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "sommelier-catalog-refresh");
        thread.setDaemon(true);
        return thread;
    });

    @Autowired
    public SommelierCatalogService(
            SommelierProductMapper mapper,
            ObjectMapper objectMapper) {
        this(mapper, objectMapper, System::currentTimeMillis);
    }

    SommelierCatalogService(
            SommelierProductMapper mapper,
            ObjectMapper objectMapper,
            LongSupplier clock) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @PreDestroy
    void shutdown() {
        refreshExecutor.shutdownNow();
    }

    public List<WineCandidate> listWines(Long outletId) {
        long key = outletId == null ? -1L : outletId;
        CachedCatalog cached = catalogCache.get(key);
        if (cached != null) {
            long age = clock.getAsLong() - cached.loadedAt();
            if (age < CATALOG_CACHE_TTL_MS) return cached.wines();
            if (age < MAX_STALE_SNAPSHOT_MS) {
                refreshInBackground(key, outletId);
                return cached.wines();
            }
        }
        return loadCoalesced(key, outletId);
    }

    private void refreshInBackground(long key, Long outletId) {
        if (loadsInFlight.containsKey(key)) return;
        try {
            refreshExecutor.execute(() -> {
                try {
                    loadCoalesced(key, outletId);
                } catch (RuntimeException failure) {
                    log.warn("Sommelier catalogue background refresh failed outletId={} exceptionType={}",
                            key, failure.getClass().getSimpleName());
                }
            });
        } catch (RejectedExecutionException ignored) {
            // Service is shutting down; the next request will use the blocking path.
        }
    }

    // Coalesce concurrent full-catalogue reads for the same outlet. Building the
    // candidate list is CPU-heavy and takes longer than the cache TTL, so
    // without single-flight every concurrent question repeats the same work and
    // can exceed the gateway timeout.
    private List<WineCandidate> loadCoalesced(long key, Long outletId) {
        CompletableFuture<List<WineCandidate>> leader = new CompletableFuture<>();
        CompletableFuture<List<WineCandidate>> running = loadsInFlight.putIfAbsent(key, leader);
        if (running != null) {
            return running.join();
        }
        try {
            CachedCatalog cached = catalogCache.get(key);
            long now = clock.getAsLong();
            if (cached != null && now - cached.loadedAt() < CATALOG_CACHE_TTL_MS) {
                leader.complete(cached.wines());
                return cached.wines();
            }
            long startedNanos = System.nanoTime();
            List<WineCandidate> wines = toCandidates(mapper.listCatalog(outletId), true);
            catalogCache.put(key, new CachedCatalog(clock.getAsLong(), wines));
            log.info("Sommelier catalogue loaded outletId={} candidates={} elapsedMs={}",
                    key, wines.size(), (System.nanoTime() - startedNanos) / 1_000_000L);
            leader.complete(wines);
            return wines;
        } catch (RuntimeException | Error failure) {
            leader.completeExceptionally(failure);
            throw failure;
        } finally {
            loadsInFlight.remove(key, leader);
        }
    }

    /** Test hook: drop the short-lived catalogue snapshot. */
    void clearCatalogCache() {
        catalogCache.clear();
        loadsInFlight.clear();
    }

    public List<WineCandidate> listWines(TenantContext tenant) {
        Long outletId = tenant == null ? null : tenant.requireOutletId();
        return listWines(outletId);
    }

    public List<WineCandidate> search(Long outletId, String q) {
        if (q == null || q.isBlank()) return List.of();
        return toCandidates(mapper.searchCatalog(outletId, q.trim()), false);
    }

    public List<WineCandidate> search(TenantContext tenant, String q) {
        return search(tenant == null ? null : tenant.requireOutletId(), q);
    }

    public WineCandidate findById(Long id, Long outletId) {
        if (id == null) return null;
        List<WineCandidate> found = toCandidates(listOf(mapper.findById(id, outletId)), false);
        return found.isEmpty() ? null : found.get(0);
    }

    public WineCandidate findById(Long id, TenantContext tenant) {
        return findById(id, tenant == null ? null : tenant.requireOutletId());
    }

    private List<WineCandidate> toCandidates(List<CatalogRow> rows, boolean wineOnly) {
        if (rows == null || rows.isEmpty()) return List.of();
        List<WineCandidate> out = new ArrayList<>(rows.size());
        for (CatalogRow row : rows) {
            if (row == null || row.getId() == null) continue;
            WineLexicon.WineSignals signals = WineLexicon.wineSignals(
                    row.getName(), row.getCategoryName(), row.getFamilyName());
            if (wineOnly && signals.weightPackaged()) continue;
            boolean looksWine = !signals.knownNonWine()
                    && (signals.looksLikeWine() || row.getStoredWineType() != null);
            if (wineOnly && !looksWine) continue;
            out.add(toCandidate(row, looksWine));
        }
        return out;
    }

    private WineCandidate toCandidate(CatalogRow row, boolean looksWine) {
        WineProfile profile = storedProfile(row);
        if (profile == null) {
            profile = looksWine
                    ? WineLexicon.infer(row.getName(), row.getCategoryName(), row.getFamilyName(), row.getDescription())
                    : WineProfile.empty(WineLexicon.inferType(
                            WineLexicon.normalize(nullToEmpty(row.getName()) + " " + nullToEmpty(row.getCategoryName()))));
        }
        if (looksWine) {
            profile = mergeProductOrigin(profile, row);
        }
        BigDecimal list = nz(row.getPrice());
        BigDecimal promo = row.getPromoPrice();
        boolean onPromo = promo != null && promo.compareTo(BigDecimal.ZERO) > 0 && promo.compareTo(list) < 0;
        BigDecimal sell = onPromo ? promo : list;
        boolean track = row.getTrackInventory() == null || row.getTrackInventory();
        return new WineCandidate(
                row.getId(),
                row.getName(),
                row.getDescription(),
                row.getImage(),
                row.getCategoryName(),
                row.getFamilyName(),
                row.getBrandName(),
                list,
                sell,
                onPromo,
                nz(row.getStockQuantity()),
                track,
                row.getCaseQuantity() == null ? BigDecimal.ONE : row.getCaseQuantity(),
                profile,
                row.getBarcode(),
                row.getProductAbv()
        );
    }

    private static WineProfile mergeProductOrigin(WineProfile profile, CatalogRow row) {
        boolean inferred = profile.inferred();
        String region = preferOrigin(profile.region(), row.getProductRegion(), inferred);
        String vintage = preferOrigin(profile.vintage(), row.getProductVintage(), inferred);
        return new WineProfile(
                profile.wineType(),
                profile.varietal(),
                region,
                vintage,
                profile.dryness(),
                profile.body(),
                profile.fruitiness(),
                profile.oak(),
                profile.tannin(),
                profile.aromaTags(),
                profile.palateTags(),
                profile.foodTags(),
                profile.finishNote(),
                inferred
        );
    }

    private static String preferOrigin(String profileValue, String productValue, boolean inferred) {
        return inferred
                ? firstNonBlank(productValue, profileValue)
                : firstNonBlank(profileValue, productValue);
    }

    private static String firstNonBlank(String preferred, String fallback) {
        return preferred == null || preferred.isBlank() ? fallback : preferred;
    }

    private WineProfile storedProfile(CatalogRow row) {
        if (row.getStoredWineType() == null || row.getStoredWineType().isBlank()) return null;
        return new WineProfile(
                WineLexicon.hasExplicitRoseStyle(row.getName(), row.getCategoryName(), row.getFamilyName())
                        ? "rose"
                        : row.getStoredWineType().toLowerCase(),
                row.getStoredVarietal(),
                row.getStoredRegion(),
                row.getStoredVintage(),
                row.getStoredDryness(),
                row.getStoredBody(),
                row.getStoredFruitiness(),
                row.getStoredOak(),
                row.getStoredTannin(),
                parseTags(row.getStoredAromaTags()),
                parseTags(row.getStoredPalateTags()),
                parseTags(row.getStoredFoodTags()),
                row.getStoredFinishNote(),
                !"curated".equalsIgnoreCase(row.getStoredProfileSource())
        );
    }

    private List<String> parseTags(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try {
            List<String> parsed = objectMapper.readValue(raw, STRING_LIST);
            return parsed == null ? List.of() : parsed;
        } catch (Exception ignored) {
            String[] parts = raw.split("[,;]");
            List<String> out = new ArrayList<>();
            for (String p : parts) {
                String t = p.trim();
                if (!t.isEmpty()) out.add(t);
            }
            return out;
        }
    }

    private static List<CatalogRow> listOf(CatalogRow row) {
        return row == null ? List.of() : List.of(row);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
