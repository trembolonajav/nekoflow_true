package com.nekoflow.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Banco descartável dos testes de integração. Aceita PostgreSQL externo para permitir
 * homologação sem Docker; sem a propriedade explícita, preserva o Testcontainers do CI.
 */
public final class IntegrationPostgres implements AutoCloseable {
    private final PostgreSQLContainer<?> container;

    private IntegrationPostgres(PostgreSQLContainer<?> container) {
        this.container = container;
    }

    public static IntegrationPostgres configure(DynamicPropertyRegistry registry) {
        String externalUrl = System.getProperty("nekoflow.test.jdbc-url", "").strip();
        if (!externalUrl.isEmpty()) {
            registry.add("spring.datasource.url", () -> externalUrl);
            registry.add("spring.datasource.username",
                    () -> System.getProperty("nekoflow.test.jdbc-username", "nekoflow"));
            registry.add("spring.datasource.password",
                    () -> System.getProperty("nekoflow.test.jdbc-password", ""));
            return new IntegrationPostgres(null);
        }
        PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");
        postgres.start();
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        return new IntegrationPostgres(postgres);
    }

    @Override
    public void close() {
        if (container != null) container.stop();
    }
}
