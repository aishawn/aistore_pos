package com.orithos.modules.product;

import com.orithos.common.AustraliaTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductActivityServiceWeeklyRevenueTest {

    @Mock
    private ProductActivityMapper mapper;

    @Test
    void weeklyRevenue6mFillsMissingIsoWeeksAndScopesByOutlet() {
        LocalDate today = AustraliaTime.today();
        LocalDate start = today.minusMonths(6);
        LocalDate firstWeekStart = start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate lastWeekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        int bucketCount = (int) (ChronoUnit.DAYS.between(firstWeekStart, lastWeekStart) / 7) + 1;

        ProductActivityMapper.WeeklyRevenue first = new ProductActivityMapper.WeeklyRevenue();
        first.setProductId(11L);
        first.setWeekStart(firstWeekStart);
        first.setRevenue(new BigDecimal("12.34"));
        ProductActivityMapper.WeeklyRevenue last = new ProductActivityMapper.WeeklyRevenue();
        last.setProductId(11L);
        last.setWeekStart(lastWeekStart);
        last.setRevenue(new BigDecimal("3.5"));
        when(mapper.weeklyRevenueByWeek(
                ArgumentMatchers.eq(List.of(11L)),
                ArgumentMatchers.eq(87L),
                ArgumentMatchers.eq(start.toString()),
                ArgumentMatchers.eq(today.plusDays(1).toString())
        )).thenReturn(List.of(first, last));

        ProductActivityService service = new ProductActivityService(mapper);
        Map<Long, List<BigDecimal>> series = service.weeklyRevenue6m(List.of(11L), 87L);

        verify(mapper).weeklyRevenueByWeek(List.of(11L), 87L, start.toString(), today.plusDays(1).toString());
        List<BigDecimal> points = series.get(11L);
        assertEquals(bucketCount, points.size());
        assertEquals(0, points.get(0).compareTo(new BigDecimal("12.34")));
        assertEquals(0, points.get(bucketCount - 1).compareTo(new BigDecimal("3.50")));
        if (bucketCount > 2) {
            assertEquals(0, points.get(1).compareTo(BigDecimal.ZERO.setScale(2)));
        }
    }

    @Test
    void weeklyRevenue6mReturnsEmptyWithoutOutlet() {
        ProductActivityService service = new ProductActivityService(mapper);
        assertFalse(service.weeklyRevenue6m(List.of(11L), null).containsKey(11L));
    }
}
