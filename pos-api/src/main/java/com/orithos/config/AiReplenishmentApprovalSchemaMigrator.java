package com.orithos.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;

/** Creates the server-side approval audit table for native replenishment draft RFQs. */
@Component
@Order(41)
public class AiReplenishmentApprovalSchemaMigrator implements CommandLineRunner {

    private final DataSource dataSource;

    public AiReplenishmentApprovalSchemaMigrator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(String... args) {
        var populator = new ResourceDatabasePopulator(
                new ClassPathResource("db/migration_ai_replenishment_approval.sql"),
                new ClassPathResource("db/migration_ai_replenishment_handoff.sql"));
        populator.setContinueOnError(false);
        DatabasePopulatorUtils.execute(populator, dataSource);
    }
}
