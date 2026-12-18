package com.orithos.modules.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShopfrontInventoryStockoutLabelTest {

    @Test
    @SuppressWarnings("unchecked")
    void labelsOnlyConfirmedZeroStockAsStockout() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        when(jdbc.getDataSource()).thenReturn(dataSource);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getDatabaseProductName()).thenReturn("PostgreSQL");
        when(jdbc.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("outlet_id", 205L)));

        doAnswer(invocation -> {
            RowCallbackHandler callback = invocation.getArgument(1);
            ResultSet row = mock(ResultSet.class);
            when(row.getString(1)).thenReturn("shopfront-1");
            when(row.getLong(2)).thenReturn(77L);
            callback.processRow(row);
            return null;
        }).when(jdbc).query(contains("FROM shopfront_product_mapping"),
                any(RowCallbackHandler.class), any(Object[].class));
        doAnswer(invocation -> {
            RowCallbackHandler callback = invocation.getArgument(1);
            ResultSet row = mock(ResultSet.class);
            when(row.getLong(1)).thenReturn(77L);
            callback.processRow(row);
            return null;
        }).when(jdbc).query(contains("HAVING COUNT(DISTINCT"),
                any(RowCallbackHandler.class), any(Object[].class));

        var controller = new ShopfrontIntegrationController(jdbc, new ObjectMapper(), "token", true);
        var body = new ObjectMapper().readTree("""
                {
                  "store_key": "sca",
                  "source": "SHOPFRONT_INVENTORY_AT_DATE",
                  "business_date": "2026-12-18",
                  "complete": true,
                  "items": [
                    {"source_product_id": "shopfront-1", "quantity": 0},
                    {"source_product_id": "shopfront-1", "quantity": -5},
                    {"source_product_id": "shopfront-1", "quantity": 10}
                  ]
                }
                """);

        controller.inventoryHistory("token", body);

        ArgumentCaptor<List<Object[]>> labels = ArgumentCaptor.forClass(List.class);
        verify(jdbc).batchUpdate(contains("INSERT INTO ai_forecast_stockout_day"), labels.capture());
        assertEquals(1, labels.getValue().size());
        assertEquals(205L, labels.getValue().getFirst()[0]);
        assertEquals(77L, labels.getValue().getFirst()[2]);
    }
}
