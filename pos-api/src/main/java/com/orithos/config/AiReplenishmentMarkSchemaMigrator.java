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
 * Creates the owner mark table used by the shadow replenishment page and the
 * indexes the replenishment query needs to read open purchase orders.
 *
 * <p>Runs after the outlet/tenant and AI schema migrators so the table is only
 * created once the shared POS schema exists.
 */
@Component
@Order(36)
public class AiReplenishmentMarkSchemaMigrator implements CommandLineRunner {

    private final DataSource dataSource;

    public AiReplenishmentMarkSchemaMigrator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(String... args) {
        var populator = new ResourceDatabasePopulator(
                new ClassPathResource("db/migration_ai_replenishment_mark.sql"),
                new ClassPathResource("db/migration_replenishment_open_orders.sql"));
        populator.setContinueOnError(false);
        DatabasePopulatorUtils.execute(populator, dataSource);
    }
}
