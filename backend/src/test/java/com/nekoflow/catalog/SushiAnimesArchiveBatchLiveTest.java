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

/** Homologação opt-in do Sushi somente em banco isolado indicado pelo operador. */
@EnabledIfSystemProperty(named = "sushi.batch.live", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class SushiAnimesArchiveBatchLiveTest {
    @Autowired SushiAnimesArchiveSyncService sync;
    @Autowired JdbcClient jdbc;

    @Test
    @Timeout(7200)
    void synchronizesTwiceAndSecondExecutionDoesNotRewriteSources() throws Exception {
        long actorId = jdbc.sql("SELECT id FROM app_user WHERE role='ADMIN' ORDER BY id LIMIT 1")
                .query(Long.class).optional().orElseThrow();
        Map<String, Object> first = execute(actorId);
        assertThat(first.get("status")).isEqualTo("COMPLETED");
        assertThat(((Number) first.get("failures")).intValue()).isZero();

        Map<String, Object> second = execute(actorId);
        assertThat(second.get("status")).isEqualTo("COMPLETED");
        assertThat(((Number) second.get("failures")).intValue()).isZero();
        assertThat(((Number) second.get("createdWorks")).intValue()).isZero();
        assertThat(((Number) second.get("mergedWorks")).intValue()).isZero();
        assertThat(((Number) second.get("sourcesImported")).intValue()).isZero();
    }

    private Map<String, Object> execute(long actorId) throws Exception {
        sync.start(actorId, true);
        Instant deadline = Instant.now().plus(Duration.ofMinutes(110));
        Map<String, Object> status;
        do {
            Thread.sleep(500);
            status = sync.status();
            if (!Boolean.TRUE.equals(status.get("running"))) return status;
        } while (Instant.now().isBefore(deadline));
        throw new AssertionError("A sincronização Sushi excedeu o limite operacional.");
    }
}
