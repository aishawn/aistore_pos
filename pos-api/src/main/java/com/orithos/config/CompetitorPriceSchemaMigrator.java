package com.orithos.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
public class CompetitorPriceSchemaMigrator implements CommandLineRunner {
    private final DataSource dataSource;

    public CompetitorPriceSchemaMigrator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(String... args) {
        Collection<? extends DataSource> targets = migrationTargets(dataSource);
        for (DataSource target : targets) {
            apply(target);
        }
    }

    static Collection<? extends DataSource> migrationTargets(DataSource dataSource) {
        return dataSource instanceof ShardRoutingDataSource routed
                ? routed.businessShardDataSources().values()
                : List.of(dataSource);
    }

    private void apply(DataSource target) {
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
        populator.setContinueOnError(false);
        populator.setSeparator(";");
        populator.addScript(new ClassPathResource("db/migration_competitor_price_observations.sql"));
        populator.addScript(new ClassPathResource("db/migration_competitor_price_automation.sql"));
        populator.addScript(new ClassPathResource("db/migration_competitor_price_coverage.sql"));
        populator.addScript(new ClassPathResource("db/migration_competitor_price_terms_review.sql"));
        populator.addScript(new ClassPathResource("db/migration_price_suggestion_audit.sql"));
        populator.addScript(new ClassPathResource("db/migration_price_suggestion_outcome.sql"));
        DatabasePopulatorUtils.execute(populator, target);

        // The cooldown script defines a dollar-quoted PL/pgSQL function. The
        // default ScriptUtils parser splits on every ';' and cannot see the
        // $$ body, so execute the whole script as one PostgreSQL statement
        // batch instead of adding it to ResourceDatabasePopulator.
        executeRawScript(target, "db/migration_price_change_cooldown.sql");

        ResourceDatabasePopulator lockPopulator = new ResourceDatabasePopulator();
        lockPopulator.setContinueOnError(false);
        lockPopulator.setSeparator(";");
        lockPopulator.addScript(new ClassPathResource("db/migration_price_lock.sql"));
        DatabasePopulatorUtils.execute(lockPopulator, target);
    }

    static void executeRawScript(DataSource target, String location) {
        try (var input = new ClassPathResource(location).getInputStream()) {
            String sql = StreamUtils.copyToString(input, StandardCharsets.UTF_8);
            new JdbcTemplate(target).execute(sql);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read " + location, ex);
        }
    }
}
