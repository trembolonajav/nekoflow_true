package com.nekoflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Sonda opt-in de uma única passagem para confirmar estabilidade depois que uma
 * atualização legítima da origem foi absorvida pelo banco isolado.
 */
@EnabledIfSystemProperty(named = "mangalivre.batch.stability.live", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class MangaLivreCatalogBatchStabilityLiveTest {
    @Autowired MangaLivreCatalogBatchSyncService batch;
    @Autowired JdbcClient jdbc;

    @Test
    @Timeout(3600)
    void remainsUnchangedAfterLatestRemoteContentWasImported() throws Exception {
        long actorId = jdbc.sql("SELECT id FROM app_user WHERE role='ADMIN' ORDER BY id LIMIT 1")
                .query(Long.class).optional().orElseThrow();
        batch.start(actorId);
        Instant deadline = Instant.now().plus(Duration.ofMinutes(55));
        Map<String, Object> status;
        do {
            Thread.sleep(500);
            status = batch.status();
            if (!Boolean.TRUE.equals(status.get("running"))) {
                assertThat(status.get("status")).isEqualTo("COMPLETED");
                assertThat(((Number) status.get("failed")).intValue()).isZero();
                assertThat(((Number) status.get("updated")).intValue()).isZero();
                return;
            }
        } while (Instant.now().isBefore(deadline));
        throw new AssertionError("A sonda de estabilidade MangaLivre excedeu o limite operacional.");
    }
}
