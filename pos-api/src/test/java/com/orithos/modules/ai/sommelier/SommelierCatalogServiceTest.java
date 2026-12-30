package com.orithos.modules.ai.sommelier;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.sommelier.mapper.SommelierProductMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SommelierCatalogServiceTest {

    @Test
    void explicitProductOriginOverridesNameInferenceButRemainsInferred() {
        SommelierProductMapper mapper = mock(SommelierProductMapper.class);
        SommelierProductMapper.CatalogRow row = new SommelierProductMapper.CatalogRow();
        row.setId(8L);
        row.setName("Barossa Shiraz 2022");
        row.setCategoryName("Wine");
        row.setProductRegion("McLaren Vale");
        row.setProductVintage("2021");
        when(mapper.listCatalog(1L)).thenReturn(List.of(row));
        SommelierCatalogService service = new SommelierCatalogService(mapper, new ObjectMapper());

        WineProfile profile = service.listWines(1L).getFirst().profile();

        assertEquals("McLaren Vale", profile.region());
        assertEquals("2021", profile.vintage());
        assertTrue(profile.inferred());
    }

    @Test
    void curatedProfileOriginOverridesExplicitProductOrigin() {
        SommelierProductMapper mapper = mock(SommelierProductMapper.class);
        SommelierProductMapper.CatalogRow row = new SommelierProductMapper.CatalogRow();
        row.setId(9L);
        row.setName("Barossa Shiraz 2022");
        row.setCategoryName("Wine");
        row.setProductRegion("McLaren Vale");
        row.setProductVintage("2021");
        row.setStoredWineType("red");
        row.setStoredProfileSource("curated");
        row.setStoredRegion("Clare Valley");
        row.setStoredVintage("2019");
        when(mapper.listCatalog(1L)).thenReturn(List.of(row));
        SommelierCatalogService service = new SommelierCatalogService(mapper, new ObjectMapper());

        WineProfile profile = service.listWines(1L).getFirst().profile();

        assertEquals("Clare Valley", profile.region());
        assertEquals("2019", profile.vintage());
        assertFalse(profile.inferred());
    }

    @Test
    void excludesLimoncelloEvenWhenItHasAnIncorrectStoredWineProfile() {
        SommelierProductMapper mapper = mock(SommelierProductMapper.class);
        SommelierProductMapper.CatalogRow limoncello = new SommelierProductMapper.CatalogRow();
        limoncello.setId(21826L);
        limoncello.setName("CALABRIA RICHLAND LIMONCELLO 750ML");
        limoncello.setStoredWineType("red");
        limoncello.setPrice(new BigDecimal("9.99"));
        limoncello.setStockQuantity(new BigDecimal("10"));
        when(mapper.listCatalog(1L)).thenReturn(List.of(limoncello));
        SommelierCatalogService service = new SommelierCatalogService(mapper, new ObjectMapper());
        TenantContext tenant = new TenantContext(42L, 7L, 1L, List.of(1L), Set.of());

        assertTrue(service.listWines(tenant).isEmpty());
    }

    @Test
    void explicitRoseStyleOverridesStaleStoredRedType() {
        SommelierProductMapper mapper = mock(SommelierProductMapper.class);
        SommelierProductMapper.CatalogRow wine = new SommelierProductMapper.CatalogRow();
        wine.setId(14347L);
        wine.setName("Babich Marlborough Pinot Noir Rose 750ml");
        wine.setCategoryName("Wine");
        wine.setStoredWineType("red");
        when(mapper.listCatalog(1L)).thenReturn(List.of(wine));
        SommelierCatalogService service = new SommelierCatalogService(mapper, new ObjectMapper());
        TenantContext tenant = new TenantContext(42L, 7L, 1L, List.of(1L), Set.of());

        assertEquals("rose", service.listWines(tenant).get(0).profile().wineType());
    }

    @Test
    void storedInferredProfileRemainsMarkedAsEstimated() {
        SommelierProductMapper mapper = mock(SommelierProductMapper.class);
        SommelierProductMapper.CatalogRow wine = new SommelierProductMapper.CatalogRow();
        wine.setId(14347L);
        wine.setName("Babich Marlborough Pinot Noir Rose 750ml");
        wine.setCategoryName("Wine");
        wine.setStoredWineType("rose");
        wine.setStoredProfileSource("inferred");
        when(mapper.listCatalog(1L)).thenReturn(List.of(wine));
        SommelierCatalogService service = new SommelierCatalogService(mapper, new ObjectMapper());
        TenantContext tenant = new TenantContext(42L, 7L, 1L, List.of(1L), Set.of());

        assertTrue(service.listWines(tenant).get(0).profile().inferred());
    }

    @Test
    void curatedProfileIsMarkedAsReviewed() {
        SommelierProductMapper mapper = mock(SommelierProductMapper.class);
        SommelierProductMapper.CatalogRow wine = new SommelierProductMapper.CatalogRow();
        wine.setId(14347L);
        wine.setName("Babich Marlborough Pinot Noir Rose 750ml");
        wine.setCategoryName("Wine");
        wine.setStoredWineType("rose");
        wine.setStoredProfileSource("curated");
        when(mapper.listCatalog(1L)).thenReturn(List.of(wine));
        SommelierCatalogService service = new SommelierCatalogService(mapper, new ObjectMapper());
        TenantContext tenant = new TenantContext(42L, 7L, 1L, List.of(1L), Set.of());

        assertTrue(!service.listWines(tenant).get(0).profile().inferred());
    }

    @Test
    void listWinesReusesTheShortLivedCatalogueSnapshot() {
        SommelierProductMapper mapper = mock(SommelierProductMapper.class);
        SommelierProductMapper.CatalogRow row = new SommelierProductMapper.CatalogRow();
        row.setId(8L);
        row.setName("Barossa Shiraz 2022");
        row.setCategoryName("Wine");
        when(mapper.listCatalog(1L)).thenReturn(List.of(row));
        SommelierCatalogService service = new SommelierCatalogService(mapper, new ObjectMapper());

        service.listWines(1L);
        service.listWines(1L);
        TenantContext tenant = new TenantContext(42L, 7L, 1L, List.of(1L), Set.of());
        service.listWines(tenant);
        service.listWines(tenant);

        verify(mapper, org.mockito.Mockito.times(1)).listCatalog(1L);
    }

    @Test
    void listSearchAndLookupUseCurrentOrithosOutlet() {
        SommelierProductMapper mapper = mock(SommelierProductMapper.class);
        when(mapper.listCatalog(1L)).thenReturn(List.of());
        when(mapper.searchCatalog(1L, "Shiraz")).thenReturn(List.of());
        when(mapper.findById(7L, 1L)).thenReturn(null);
        SommelierCatalogService service = new SommelierCatalogService(mapper, new ObjectMapper());
        TenantContext tenant = new TenantContext(42L, 7L, 1L, List.of(1L), Set.of());

        assertEquals(List.of(), service.listWines(tenant));
        assertEquals(List.of(), service.search(tenant, "Shiraz"));
        assertNull(service.findById(7L, tenant));

        verify(mapper).listCatalog(1L);
        verify(mapper).searchCatalog(1L, "Shiraz");
        verify(mapper).findById(7L, 1L);
    }

    @Test
    void listWinesExcludesWeightPackagedProductsEvenWhenTheyLookLikeWine() {
        SommelierProductMapper mapper = mock(SommelierProductMapper.class);
        List<String> names = List.of(
                "Shiraz snack 100g", "Shiraz snack 100 g", "Shiraz snack 100 grams",
                "Shiraz snack 1kg", "Shiraz snack 1 kg", "Shiraz snack 1 kilogram",
                "Shiraz snack 100克", "Shiraz snack 1千克", "Shiraz snack 1公斤",
                "Shiraz snack 0.5 kg", "Shiraz snack 250G", "Shiraz snack 2.5 kilograms",
                "Shiraz Reserve 750ml"
        );
        List<SommelierProductMapper.CatalogRow> rows = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            SommelierProductMapper.CatalogRow row = new SommelierProductMapper.CatalogRow();
            row.setId((long) i + 1);
            row.setName(names.get(i));
            row.setCategoryName("Wine");
            row.setStoredWineType("red");
            row.setPrice(BigDecimal.TEN);
            rows.add(row);
        }
        when(mapper.listCatalog(1L)).thenReturn(rows);
        SommelierCatalogService service = new SommelierCatalogService(mapper, new ObjectMapper());
        TenantContext tenant = new TenantContext(42L, 7L, 1L, List.of(1L), Set.of());

        List<WineCandidate> wines = service.listWines(tenant);

        assertEquals(List.of("Shiraz Reserve 750ml"), wines.stream().map(WineCandidate::name).toList());
    }

    @Test
    void listWinesExcludesGroceryItemWithStaleWineProfileAndShopfrontGmUnit() {
        SommelierProductMapper mapper = mock(SommelierProductMapper.class);
        SommelierProductMapper.CatalogRow grissini = new SommelierProductMapper.CatalogRow();
        grissini.setId(21513L);
        grissini.setName("ALWAYS FRESH SEA SALT & ROSEMARY GRISSINI 125GM");
        grissini.setCategoryName("GROCERIES");
        grissini.setStoredWineType("red");
        grissini.setPrice(new BigDecimal("4.99"));
        grissini.setStockQuantity(new BigDecimal("7"));
        when(mapper.listCatalog(87L)).thenReturn(List.of(grissini));
        SommelierCatalogService service = new SommelierCatalogService(mapper, new ObjectMapper());
        TenantContext tenant = new TenantContext(55L, 7L, 87L, List.of(87L), Set.of());

        assertTrue(service.listWines(tenant).isEmpty());
    }

    @Test
    void concurrentListWinesCallsShareOneCatalogueLoad() throws Exception {
        SommelierProductMapper mapper = mock(SommelierProductMapper.class);
        SommelierProductMapper.CatalogRow row = new SommelierProductMapper.CatalogRow();
        row.setId(8L);
        row.setName("Barossa Shiraz 2022");
        row.setCategoryName("Wine");
        CountDownLatch loadStarted = new CountDownLatch(1);
        CountDownLatch releaseLoad = new CountDownLatch(1);
        AtomicInteger loads = new AtomicInteger();
        when(mapper.listCatalog(1L)).thenAnswer(invocation -> {
            loads.incrementAndGet();
            loadStarted.countDown();
            releaseLoad.await(5, TimeUnit.SECONDS);
            return List.of(row);
        });
        SommelierCatalogService service = new SommelierCatalogService(mapper, new ObjectMapper());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<List<WineCandidate>> first = pool.submit(() -> service.listWines(1L));
            assertTrue(loadStarted.await(5, TimeUnit.SECONDS));
            Future<List<WineCandidate>> second = pool.submit(() -> service.listWines(1L));
            Thread.sleep(100);
            releaseLoad.countDown();

            assertEquals(1, first.get(5, TimeUnit.SECONDS).size());
            assertEquals(1, second.get(5, TimeUnit.SECONDS).size());
            assertEquals(1, loads.get());
        } finally {
            releaseLoad.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void staleSnapshotIsServedWhileOneBackgroundRefreshRuns() throws Exception {
        SommelierProductMapper mapper = mock(SommelierProductMapper.class);
        SommelierProductMapper.CatalogRow first = new SommelierProductMapper.CatalogRow();
        first.setId(1L);
        first.setName("Barossa Shiraz 2022");
        first.setCategoryName("Wine");
        SommelierProductMapper.CatalogRow second = new SommelierProductMapper.CatalogRow();
        second.setId(2L);
        second.setName("McLaren Vale Grenache 2022");
        second.setCategoryName("Wine");
        CountDownLatch refreshStarted = new CountDownLatch(1);
        CountDownLatch releaseRefresh = new CountDownLatch(1);
        AtomicInteger loads = new AtomicInteger();
        when(mapper.listCatalog(1L)).thenAnswer(invocation -> {
            if (loads.incrementAndGet() == 1) return List.of(first);
            refreshStarted.countDown();
            releaseRefresh.await(5, TimeUnit.SECONDS);
            return List.of(second);
        });
        AtomicLong clock = new AtomicLong(1_000_000L);
        SommelierCatalogService service = new SommelierCatalogService(mapper, new ObjectMapper(), clock::get);
        try {
            assertEquals("Barossa Shiraz 2022", service.listWines(1L).get(0).name());

            clock.addAndGet(SommelierCatalogService.CATALOG_CACHE_TTL_MS + 1);
            assertEquals("Barossa Shiraz 2022", service.listWines(1L).get(0).name());
            assertTrue(refreshStarted.await(5, TimeUnit.SECONDS));

            // Further callers during the single background refresh still get the snapshot
            // instead of blocking on the slow catalogue read.
            assertEquals("Barossa Shiraz 2022", service.listWines(1L).get(0).name());
            assertEquals(2, loads.get());

            releaseRefresh.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            String name = "";
            while (System.nanoTime() < deadline) {
                name = service.listWines(1L).get(0).name();
                if ("McLaren Vale Grenache 2022".equals(name)) break;
                Thread.sleep(20);
            }
            assertEquals("McLaren Vale Grenache 2022", name);
            assertEquals(2, loads.get());
        } finally {
            releaseRefresh.countDown();
            service.shutdown();
        }
    }

    @Test
    void snapshotOlderThanHardBoundIsReloadedBeforeResponding() {
        SommelierProductMapper mapper = mock(SommelierProductMapper.class);
        SommelierProductMapper.CatalogRow first = new SommelierProductMapper.CatalogRow();
        first.setId(1L);
        first.setName("Barossa Shiraz 2022");
        first.setCategoryName("Wine");
        SommelierProductMapper.CatalogRow second = new SommelierProductMapper.CatalogRow();
        second.setId(2L);
        second.setName("McLaren Vale Grenache 2022");
        second.setCategoryName("Wine");
        AtomicInteger loads = new AtomicInteger();
        when(mapper.listCatalog(1L)).thenAnswer(invocation ->
                loads.incrementAndGet() == 1 ? List.of(first) : List.of(second));
        AtomicLong clock = new AtomicLong(1_000_000L);
        SommelierCatalogService service = new SommelierCatalogService(mapper, new ObjectMapper(), clock::get);
        try {
            assertEquals("Barossa Shiraz 2022", service.listWines(1L).get(0).name());
            clock.addAndGet(SommelierCatalogService.MAX_STALE_SNAPSHOT_MS + 1);

            assertEquals("McLaren Vale Grenache 2022", service.listWines(1L).get(0).name());
            assertEquals(2, loads.get());
        } finally {
            service.shutdown();
        }
    }

    @Test
    void failedBackgroundRefreshKeepsServingTheSnapshot() throws Exception {
        SommelierProductMapper mapper = mock(SommelierProductMapper.class);
        SommelierProductMapper.CatalogRow first = new SommelierProductMapper.CatalogRow();
        first.setId(1L);
        first.setName("Barossa Shiraz 2022");
        first.setCategoryName("Wine");
        AtomicInteger loads = new AtomicInteger();
        when(mapper.listCatalog(1L)).thenAnswer(invocation -> {
            if (loads.incrementAndGet() == 1) return List.of(first);
            throw new IllegalStateException("catalogue unavailable");
        });
        AtomicLong clock = new AtomicLong(1_000_000L);
        SommelierCatalogService service = new SommelierCatalogService(mapper, new ObjectMapper(), clock::get);
        try {
            assertEquals("Barossa Shiraz 2022", service.listWines(1L).get(0).name());
            clock.addAndGet(SommelierCatalogService.CATALOG_CACHE_TTL_MS + 1);

            assertEquals("Barossa Shiraz 2022", service.listWines(1L).get(0).name());
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (loads.get() < 2 && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            assertEquals(2, loads.get());
            assertEquals("Barossa Shiraz 2022", service.listWines(1L).get(0).name());
        } finally {
            service.shutdown();
        }
    }
}
