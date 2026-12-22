package com.orithos.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;

/** Adds the per-outlet workspace mode used by the AI-first product path. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 32)
public class WorkspaceSchemaMigrator implements CommandLineRunner {
    private final DataSource dataSource;

    public WorkspaceSchemaMigrator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(String... args) {
        for (DataSource target : ConnectorSchemaMigrator.migrationTargets(dataSource)) {
            ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
            populator.setContinueOnError(false);
            populator.addScript(new ClassPathResource("db/migration_workspace_mode.sql"));
            DatabasePopulatorUtils.execute(populator, target);
        }
    }
}
