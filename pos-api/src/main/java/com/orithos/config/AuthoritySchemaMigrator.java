package com.orithos.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;

/** Adds authority epochs, cutover records and the native backfill for existing POS outlets. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 34)
public class AuthoritySchemaMigrator implements CommandLineRunner {
    private final DataSource dataSource;

    public AuthoritySchemaMigrator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(String... args) {
        for (DataSource target : ConnectorSchemaMigrator.migrationTargets(dataSource)) {
            ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
            populator.setContinueOnError(false);
            populator.addScript(new ClassPathResource("db/migration_outlet_authority.sql"));
            DatabasePopulatorUtils.execute(populator, target);
        }
    }
}
