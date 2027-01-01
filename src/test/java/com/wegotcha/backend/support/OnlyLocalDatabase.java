package com.wegotcha.backend.support;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/** Stops a test that would start the server on a real database, such as the one in .env. Start scripts/test-db.sh instead. */
public class OnlyLocalDatabase implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    @Override
    public void initialize(ConfigurableApplicationContext context) {
        check(context.getEnvironment().getProperty("spring.datasource.url", ""));
    }

    static void check(String url) {
        if (!url.isEmpty() && !url.matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*")) {
            throw new IllegalStateException("Tests may only use a database on this computer. Run scripts/test-db.sh start.");
        }
    }
}
