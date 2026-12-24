package com.wegotcha.backend.support;

import org.junit.jupiter.api.BeforeAll;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.net.InetSocketAddress;
import java.net.Socket;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Tests that need a real PostgreSQL. Run scripts/test-db.sh start first; without it they are skipped.
 * The address is fixed here on purpose: the tables are dropped and made again, so this must never follow
 * SPRING_DATASOURCE_URL or .env to a real database.
 */
@DataJpaTest(properties = {
    "spring.datasource.url=jdbc:postgresql://127.0.0.1:55432/postgres",
    "spring.datasource.username=postgres",
    "spring.datasource.password=postgres",
    "spring.jpa.hibernate.ddl-auto=create",
    "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
public abstract class LocalDbTest {
    @BeforeAll
    static void needsTheLocalDatabase() {
        boolean up;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", 55432), 500);
            up = true;
        } catch (java.io.IOException e) {
            up = false;
        }
        assumeTrue(up, "Skipped: run scripts/test-db.sh start first");
    }
}
