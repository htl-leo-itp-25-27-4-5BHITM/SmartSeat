package at.htl.delivery;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.CoreMigrationType;
import org.flywaydb.core.api.MigrationInfo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class SchemaMigration {
    private SchemaMigration() {
    }

    public static void main(String[] args) throws IOException, SQLException {
        if (args.length != 1 || !List.of("migrate", "baseline-legacy").contains(args[0])) {
            throw new IllegalArgumentException("Expected migrate or baseline-legacy");
        }

        String url = required("SMARTSEAT_DB_URL");
        String user = required("SMARTSEAT_MIGRATION_USER");
        String password = required("SMARTSEAT_MIGRATION_PASSWORD");
        Flyway flyway = Flyway.configure()
                .dataSource(url, user, password)
                .defaultSchema("smartseat_migrations")
                .schemas("smartseat_migrations", "public")
                .createSchemas(false)
                .baselineOnMigrate(false)
                .baselineVersion("1")
                .baselineDescription("Verified SmartSeat legacy schema")
                .cleanDisabled(true)
                .group(true)
                .mixed(false)
                .load();

        // The session lock covers the inventory, explicit baseline and Flyway transaction,
        // including concurrent callers that would otherwise race before a history table exists.
        try (Connection connection = DriverManager.getConnection(url, user, password);
             Statement statement = connection.createStatement()) {
            statement.execute("SET lock_timeout = '2min'");
            statement.execute("SELECT pg_advisory_lock(1936549217, 1)");
            statement.execute("SET search_path = public, pg_catalog");
            MigrationInfo current = flyway.info().current();
            if ("baseline-legacy".equals(args[0])) {
                if (current != null) {
                    throw new IllegalStateException("Flyway already tracks this database. Use migrate.");
                }
                verifyLegacyInventory(statement);
                flyway.baseline();
            } else {
                if (current != null && current.getType() == CoreMigrationType.BASELINE) {
                    verifyLegacyInventory(statement);
                }
                flyway.migrate();
            }
        }
    }

    private static void verifyLegacyInventory(Statement statement) throws IOException, SQLException {
        List<String> expected = resource("/db/legacy-inventory.txt").lines().toList();
        List<String> actual = new ArrayList<>();
        try (var rows = statement.executeQuery(resource("/db/legacy-inventory.sql"))) {
            while (rows.next()) {
                actual.add(rows.getString(1));
            }
        }
        if (!expected.equals(actual)) {
            List<String> missing = expected.stream().filter(item -> !actual.contains(item)).toList();
            List<String> unexpected = actual.stream().filter(item -> !expected.contains(item)).toList();
            throw new IllegalStateException("Legacy schema differs from V1. Missing inventory entries: "
                    + missing.size() + ". Unexpected inventory entries: " + unexpected.size() + ".");
        }
    }

    private static String resource(String name) throws IOException {
        try (var stream = Objects.requireNonNull(SchemaMigration.class.getResourceAsStream(name), name)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String required(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing required setting " + key);
        }
        return value;
    }
}
