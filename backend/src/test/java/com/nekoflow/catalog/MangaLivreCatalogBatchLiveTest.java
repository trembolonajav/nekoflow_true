package com.nekoflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Operação opt-in, exclusivamente para a reconstrução autorizada em banco isolado. */
@EnabledIfSystemProperty(named = "mangalivre.batch.live", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class MangaLivreCatalogBatchLiveTest {
    @Autowired MangaLivreCatalogBatchSyncService batch;
    @Autowired JdbcClient jdbc;

    @Test
    @Timeout(7200)
    void rebuildsTwiceWithoutDuplicatingCatalogEntries() throws Exception {
        long actorId = jdbc.sql("SELECT id FROM app_user WHERE role='ADMIN' ORDER BY id LIMIT 1")
                .query(Long.class).optional().orElseThrow();
        Map<String, Object> first = execute(actorId);
        assertThat(first.get("status")).isEqualTo("COMPLETED");
        assertThat(((Number) first.get("failed")).intValue()).isZero();

        Map<String, Object> second = execute(actorId);
        assertThat(second.get("status")).isEqualTo("COMPLETED");
        assertThat(((Number) second.get("failed")).intValue()).isZero();
        UUID secondRun = (UUID) second.get("runId");
        assertThat(jdbc.sql("""
                SELECT count(*) - count(DISTINCT source_key)
                FROM catalog_import_item WHERE run_id=?
                """).param(secondRun).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("""
                SELECT count(*) FROM (
                  SELECT edition_id,sort_position FROM chapter
                  GROUP BY edition_id,sort_position HAVING count(*)>1
                ) duplicates
                """).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("""
                SELECT count(*) FROM (
                  SELECT chapter_id,source_type,source_url FROM chapter_source
                  GROUP BY chapter_id,source_type,source_url HAVING count(*)>1
                ) duplicates
                """).query(Long.class).single()).isZero();
    }

    private Map<String, Object> execute(long actorId) throws Exception {
        batch.start(actorId);
        Instant deadline = Instant.now().plus(Duration.ofMinutes(110));
        Map<String, Object> status;
        do {
            Thread.sleep(500);
            status = batch.status();
            if (!Boolean.TRUE.equals(status.get("running"))) return status;
        } while (Instant.now().isBefore(deadline));
        throw new AssertionError("A reconstrução MangaLivre excedeu o limite operacional.");
    }
}
