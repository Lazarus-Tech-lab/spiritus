package check;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.flywaydb.core.Flyway;

/** Прогон всех миграций spiritus-app в настоящем PostgreSQL 16 (встроенном) — проверка SQL, которую тесты на H2 не делают. */
public class Main {
    public static void main(String[] args) throws Exception {
        String dir = args[0];
        try (EmbeddedPostgres pg = EmbeddedPostgres.builder().start()) {
            var result = Flyway.configure()
                    .dataSource(pg.getPostgresDatabase())
                    .locations("filesystem:" + dir)
                    .load()
                    .migrate();
            System.out.println("MIGRATIONS_OK " + result.migrationsExecuted + " target=" + result.targetSchemaVersion);
        }
    }
}
