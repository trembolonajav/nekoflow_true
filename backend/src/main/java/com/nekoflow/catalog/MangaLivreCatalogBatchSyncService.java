package com.nekoflow.catalog;

import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Reconstrução explícita e não agendada do conteúdo MangaLivre já identificado. */
@Service
public class MangaLivreCatalogBatchSyncService {
    static final String SOURCE = "MANGALIVRE_V2_REBUILD";
    private final MangaLivreApiClient api;
    private final MangaLivreCatalogSyncService sync;
    private final MangaLivreUsagePolicy usagePolicy;
    private final JdbcClient jdbc;
    private final AtomicBoolean running = new AtomicBoolean();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "mangalivre-v2-rebuild");
        thread.setDaemon(true);
        return thread;
    });
    private volatile State state = State.idle();

    MangaLivreCatalogBatchSyncService(MangaLivreApiClient api, MangaLivreCatalogSyncService sync,
                                      MangaLivreUsagePolicy usagePolicy, JdbcClient jdbc) {
        this.api = api;
        this.sync = sync;
        this.usagePolicy = usagePolicy;
        this.jdbc = jdbc;
    }

    public synchronized Map<String, Object> start(long actorId) {
        usagePolicy.requireCatalogIngestionApproved();
        if (!running.compareAndSet(false, true)) return status();
        UUID runId = UUID.randomUUID();
        state = new State("RUNNING", runId, 0, 0, 0, 0, 0, 0, null, Instant.now(), null);
        jdbc.sql("UPDATE catalog_import_run SET status='FAILED',finished_at=now() "
                        + "WHERE source=? AND status='RUNNING'").param(SOURCE).update();
        jdbc.sql("INSERT INTO catalog_import_run(id,source,dry_run,status) VALUES (?,?,FALSE,'RUNNING')")
                .params(runId, SOURCE).update();
        CompletableFuture.runAsync(() -> run(runId, actorId), executor);
        return status();
    }

    public synchronized Map<String, Object> status() {
        State s = state;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", s.status());
        out.put("running", running.get());
        out.put("runId", s.runId());
        out.put("catalogWorks", s.catalogWorks());
        out.put("processed", s.processed());
        out.put("unchanged", s.unchanged());
        out.put("updated", s.updated());
        out.put("review", s.review());
        out.put("failed", s.failed());
        out.put("currentSlug", s.currentSlug());
        out.put("startedAt", s.startedAt());
        out.put("finishedAt", s.finishedAt());
        return out;
    }

    private void run(UUID runId, long actorId) {
        int total = 0, processed = 0, unchanged = 0, updated = 0, review = 0, failed = 0;
        String current = null;
        try {
            MangaLivreApiClient.MangaPage first = api.catalog(1, 100, "");
            total = Math.toIntExact(first.totalElements());
            int pages = Math.max(first.totalPages(), 1);
            Set<Long> seenProviderIds = new HashSet<>();
            for (int page = 1; page <= pages; page++) {
                MangaLivreApiClient.MangaPage batch = page == 1 ? first : api.catalog(page, 100, "");
                for (MangaLivreApiClient.MangaSummary item : batch.items()) {
                    if (!seenProviderIds.add(item.id())) continue;
                    current = item.slug();
                    if (!confirmed(item.id())) {
                        review++;
                        record(runId, Long.toString(item.id()), null, "REVIEW",
                                "Identidade MangaLivre não confirmada; nenhuma ficha ou conteúdo foi criado.");
                    } else {
                        try {
                            Map<String, Object> result = sync.syncCatalogEntry(item.slug(), actorId, item.id());
                            int changes = ((Number) result.get("changedChapters")).intValue()
                                    + ((Number) result.get("changedSources")).intValue();
                            if (changes == 0) unchanged++; else updated++;
                            record(runId, Long.toString(item.id()), work(item.id()),
                                    changes == 0 ? "UNCHANGED" : "UPDATED",
                                    result.get("chapterCount") + " capítulos; " + changes + " alterações.");
                        } catch (RuntimeException error) {
                            failed++;
                            record(runId, Long.toString(item.id()), work(item.id()), "REJECTED", safe(error));
                        }
                    }
                    processed++;
                    state = new State("RUNNING", runId, total, processed, unchanged, updated,
                            review, failed, current, state.startedAt(), null);
                }
            }
            jdbc.sql("UPDATE catalog_import_run SET status='COMPLETED',updated_count=?,unchanged_count=?,"
                            + "rejected_count=?,finished_at=now() WHERE id=?")
                    .params(updated, unchanged, review + failed, runId).update();
            state = new State("COMPLETED", runId, total, processed, unchanged, updated,
                    review, failed, null, state.startedAt(), Instant.now());
        } catch (RuntimeException error) {
            failed++;
            jdbc.sql("UPDATE catalog_import_run SET status='FAILED',updated_count=?,unchanged_count=?,"
                            + "rejected_count=?,finished_at=now() WHERE id=?")
                    .params(updated, unchanged, review + failed, runId).update();
            state = new State("FAILED: " + safe(error), runId, total, processed, unchanged, updated,
                    review, failed, current, state.startedAt(), Instant.now());
        } finally {
            running.set(false);
        }
    }

    private boolean confirmed(long providerId) {
        return work(providerId) != null;
    }

    private Long work(long providerId) {
        return jdbc.sql("""
                SELECT w.id FROM external_identifier x JOIN work w ON w.id=x.work_id
                WHERE x.provider='MANGALIVRE' AND x.external_id=? AND x.entity_scope='WORK'
                  AND x.match_status='CONFIRMED' AND w.media_family='READING'""")
                .param(Long.toString(providerId)).query(Long.class).optional().orElse(null);
    }

    private void record(UUID runId, String key, Long workId, String result, String detail) {
        jdbc.sql("INSERT INTO catalog_import_item(run_id,source_key,work_id,result,detail) VALUES (?,?,?,?,?)")
                .params(runId, key, workId, result, detail.length() > 1900 ? detail.substring(0, 1900) : detail)
                .update();
    }

    private static String safe(Throwable error) {
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }

    @PreDestroy
    void close() {
        executor.shutdownNow();
    }

    private record State(String status, UUID runId, int catalogWorks, int processed,
                         int unchanged, int updated, int review, int failed, String currentSlug,
                         Instant startedAt, Instant finishedAt) {
        static State idle() {
            return new State("IDLE", null, 0, 0, 0, 0, 0, 0, null, null, null);
        }
    }
}
