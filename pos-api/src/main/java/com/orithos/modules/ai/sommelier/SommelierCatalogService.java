package com.orithos.modules.ai.sommelier;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.sommelier.mapper.SommelierProductMapper;
import com.orithos.modules.ai.sommelier.mapper.SommelierProductMapper.CatalogRow;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class SommelierCatalogService {

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {};

    /**
     * The full-outlet catalogue read is the slowest part of a recommendation
     * (thousands of rows with price, stock and profile columns). A short cache
     * keeps repeat questions fast without showing materially stale shelf data;
     * Shopfront stock itself is synced periodically, not live per sale.
     */
    static final long CATALOG_CACHE_TTL_MS = 30_000L;

    private record CachedCatalog(long loadedAt, List<WineCandidate> wines) {}

    private final Map<Long, CachedCatalog> catalogCache = new ConcurrentHashMap<>();
    private final Map<Long, CompletableFuture<List<WineCandidate>>> loadsInFlight = new ConcurrentHashMap<>();
    private final SommelierProductMapper mapper;
    private final ObjectMapper objectMapper;

    public SommelierCatalogService(
            SommelierProductMapper mapper,
            ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    public List<WineCandidate> listWines(Long outletId) {
        long key = outletId == null ? -1L : outletId;
        CachedCatalog cached = freshCatalog(key);
        if (cached != null) return cached.wines();

        // Coalesce concurrent full-catalogue reads for the same outlet. Building the
        // candidate list is CPU-heavy and takes longer than the cache TTL, so
        // without single-flight every concurrent question repeats the same work and
        // can exceed the gateway timeout.
        CompletableFuture<List<WineCandidate>> leader = new CompletableFuture<>();
        CompletableFuture<List<WineCandidate>> running = loadsInFlight.putIfAbsent(key, leader);
        if (running != null) {
            return running.join();
        }
        try {
            cached = freshCatalog(key);
            if (cached != null) {
                leader.complete(cached.wines());
                return cached.wines();
            }
            List<WineCandidate> wines = toCandidates(mapper.listCatalog(outletId), true);
            catalogCache.put(key, new CachedCatalog(System.currentTimeMillis(), wines));
            leader.complete(wines);
            return wines;
        } catch (RuntimeException | Error failure) {
            leader.completeExceptionally(failure);
            throw failure;
        } finally {
            loadsInFlight.remove(key, leader);
        }
    }

    private CachedCatalog freshCatalog(long key) {
        CachedCatalog cached = catalogCache.get(key);
        if (cached == null) return null;
        return System.currentTimeMillis() - cached.loadedAt() < CATALOG_CACHE_TTL_MS ? cached : null;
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
