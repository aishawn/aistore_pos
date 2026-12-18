package com.orithos.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;

/**
 * Normalizes ordered quantities for Shopfront-imported purchase orders that are
 * still open.
 *
 * <p>Shopfront can report received units on a line whose ordered quantity is 0,
 * which leaves the line permanently short. New imports map received units to
 * ordered; this backfills the rows already in the ledger.
 */
@Component
@Order(38)
public class ShopfrontOpenOrderQuantityMigrator implements CommandLineRunner {

    private final DataSource dataSource;

    public ShopfrontOpenOrderQuantityMigrator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(String... args) {
        var populator = new ResourceDatabasePopulator(
                new ClassPathResource("db/migration_shopfront_open_order_quantity.sql"));
        populator.setContinueOnError(false);
        DatabasePopulatorUtils.execute(populator, dataSource);
    }
}
