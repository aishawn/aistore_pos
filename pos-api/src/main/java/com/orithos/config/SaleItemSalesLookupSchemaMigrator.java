package com.orithos.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@Order(33)
public class SaleItemSalesLookupSchemaMigrator implements CommandLineRunner {
    private final JdbcTemplate jdbc;

    public SaleItemSalesLookupSchemaMigrator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) {
        jdbc.execute("CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_sale_item_sale_outlet "
                + "ON sale_item (sale_id, outlet_id)");
        jdbc.execute("CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_sale_payment_sale_outlet "
                + "ON sale_payment (sale_id, outlet_id)");
        jdbc.execute("CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_sale_outlet_source_external_id "
                + "ON sale (outlet_id, source_system, external_id, id)");
        // The forecast history reads a trailing year for one outlet using this
        // exact business-day expression. Without this index the request scans
        // the whole native sale table and can exhaust the request timeout and
        // the JDBC pool on a busy catalogue.
        jdbc.execute("""
                CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_sale_forecast_business_day
                ON sale (outlet_id, (COALESCE(business_date, local_sold_at::date)))
                WHERE status = 'COMPLETED'
                """);
    }
}
