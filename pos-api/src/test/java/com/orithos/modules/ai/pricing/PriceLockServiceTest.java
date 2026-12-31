package com.orithos.modules.ai.pricing;

import com.orithos.common.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PriceLockServiceTest {
    @Test
    @SuppressWarnings("unchecked")
    void getReturnsAnUnlockedDefaultWhenNoLockWasStored() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PriceLockService service = new PriceLockService(jdbc);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(1);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());

        PriceLockService.PriceLock lock = service.get(1L, 87L, 55L);

        assertFalse(lock.locked());
        assertEquals(55L, lock.productId());
        assertEquals(87L, lock.outletId());
    }

    @Test
    @SuppressWarnings("unchecked")
    void expiredLockIsRejectedBeforeAnyWrite() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PriceLockService service = new PriceLockService(jdbc);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(1);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.set(1L, 87L, 55L, 7L, true, "Review", Instant.now().minusSeconds(1)));

        assertEquals(40001, error.getCode());
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }
}
