package com.orithos.modules.ai.forecast;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ForecastServiceBatchingTest {
    private static ForecastDtos.Series series(long id) {
        return new ForecastDtos.Series(id, List.of(), List.of(), List.of());
    }

    @Test
    void splitsBatchesAtSerializedPayloadByteLimit() {
        List<ForecastDtos.Series> series = List.of(series(1), series(2), series(3), series(4), series(5));

        List<List<ForecastDtos.Series>> batches = ForecastService.batchesByPayloadSize(
                series, 10, 12, 3, ignored -> 4);

        assertEquals(List.of(2, 2, 1), batches.stream().map(List::size).toList());
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L), batches.stream().flatMap(List::stream)
                .map(ForecastDtos.Series::productId).toList());
    }

    @Test
    void respectsProductLimitWhenPayloadIsSmall() {
        List<ForecastDtos.Series> series = List.of(series(1), series(2), series(3), series(4), series(5));

        List<List<ForecastDtos.Series>> batches = ForecastService.batchesByPayloadSize(
                series, 2, 100, 3, ignored -> 1);

        assertEquals(List.of(2, 2, 1), batches.stream().map(List::size).toList());
    }

    @Test
    void rejectsASingleSeriesThatExceedsThePayloadLimit() {
        assertThrows(IllegalArgumentException.class, () -> ForecastService.batchesByPayloadSize(
                List.of(series(1)), 10, 10, 3, ignored -> 8));
    }

    @Test
    void routesForecastSeriesToTheDeployedSegmentModels() {
        List<Double> bestSeller = java.util.stream.IntStream.range(0, 30)
                .mapToObj(index -> 2.0).toList();
        List<Double> ordinary = java.util.stream.IntStream.range(0, 30)
                .mapToObj(index -> index % 2 == 0 ? 1.0 : 0.0).toList();
        List<Double> intermittent = java.util.stream.IntStream.range(0, 30)
                .mapToObj(index -> index == 3 || index == 20 ? 6.0 : 0.0).toList();

        assertEquals("seasonal_naive_ew_v1", ForecastService.segmentModel(bestSeller));
        assertEquals("two_stage_occurrence_v1", ForecastService.segmentModel(ordinary));
        assertEquals("tsb_v1", ForecastService.segmentModel(intermittent));
        assertNull(ForecastService.segmentModel(List.of(4.0, 4.0)));
    }

    @Test
    void censorsOnlyVerifiedZeroStockDaysForRecentlyActiveProducts() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        List<LocalDate> dates = java.util.stream.IntStream.range(0, 10)
                .mapToObj(start::plusDays).toList();
        Map<LocalDate, Double> sales = Map.of(
                start.plusDays(1), 1d, start.plusDays(2), 1d, start.plusDays(3), 1d,
                start.plusDays(4), 1d, start.plusDays(5), 1d);
        Set<LocalDate> knownZeros = Set.of(start.plusDays(2), start.plusDays(7));

        List<Boolean> flags = ForecastService.stockoutFlags(dates, sales, knownZeros);

        assertEquals(false, flags.get(2));
        assertEquals(true, flags.get(7));
        assertEquals(false, flags.get(8));
    }

    @Test
    void zeroesForecastPointsOnKnownTradingClosures() {
        LocalDate closed = LocalDate.of(2026, 12, 25);
        LocalDate open = closed.plusDays(1);
        ForecastDtos.Item item = new ForecastDtos.Item(
                1L,
                List.of(new ForecastDtos.Point(closed, 5, 7, 9),
                        new ForecastDtos.Point(open, 4, 6, 8)),
                "VALID", "HIGH");

        List<ForecastDtos.Item> result = ForecastService.applyTradingClosures(List.of(item), Set.of(closed));

        assertEquals(new ForecastDtos.Point(closed, 0, 0, 0), result.getFirst().forecast().getFirst());
        assertEquals(new ForecastDtos.Point(open, 4, 6, 8), result.getFirst().forecast().get(1));
        assertEquals("VALID", result.getFirst().dataQuality());
    }
}
