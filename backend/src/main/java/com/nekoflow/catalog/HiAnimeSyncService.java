package com.nekoflow.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PreDestroy;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Descobre deltas do HiAnime a cada quinze minutos e publica vínculos confirmados. */
@Service
@ConditionalOnProperty(name = "nekoflow.hianime.quarantine-released", havingValue = "true")
public class HiAnimeSyncService {
    private static final Logger log = LoggerFactory.getLogger(HiAnimeSyncService.class);
    private final JdbcClient jdbc;
    private final ObjectMapper mapper;
    private final HiAnimeApiClient api;
    private final HiAnimeSyncImporter importer;
    private final CanonicalEpisodeResolver episodes;
    private final boolean enabled;
    private final int recentPages;
    private final int fullScanBatch;
    private final long intervalMs;
    private final String owner = UUID.randomUUID().toString();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "hianime-sync");
        thread.setDaemon(true);
        return thread;
    });

    public HiAnimeSyncService(JdbcClient jdbc, ObjectMapper mapper, HiAnimeApiClient api,
                              HiAnimeSyncImporter importer, CanonicalEpisodeResolver episodes,
                              @Value("${nekoflow.hianime.enabled:false}") boolean enabled,
                              @Value("${nekoflow.hianime.recent-pages:2}") int recentPages,
                              @Value("${nekoflow.hianime.full-scan-batch:50}") int fullScanBatch,
                              @Value("${nekoflow.hianime.sync-interval-ms:900000}") long intervalMs) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.api = api;
        this.importer = importer;
        this.episodes = episodes;
        this.enabled = enabled;
        this.recentPages = Math.max(1, Math.min(recentPages, 5));
        this.fullScanBatch = Math.max(1, Math.min(fullScanBatch, 200));
        this.intervalMs = Math.max(60_000, intervalMs);
    }

    @Scheduled(initialDelayString = "${nekoflow.hianime.initial-delay-ms:90000}",
            fixedDelayString = "${nekoflow.hianime.sync-interval-ms:900000}")
    public void scheduled() {
        if (!enabled) return;
        recoverOrphanRuns();
        trigger("SCHEDULED", null);
    }

    /** Execuções interrompidas por reinício do backend ficariam eternamente em RUNNING. */
    private void recoverOrphanRuns() {
        int closed = jdbc.sql("""
                UPDATE hianime_sync_run SET status='FAILED',finished_at=now(),
                  error_message='Execução órfã: interrompida antes de terminar (provável reinício do backend).'
                WHERE status IN ('QUEUED','RUNNING')
                  AND COALESCE(started_at,created_at) < now() - interval '2 hours'""").update();
        if (closed > 0) log.warn("{} execução(ões) HiAnime órfã(s) encerrada(s) como FAILED", closed);
    }

    /**
     * Uma lista de episódios muito maior que o total oficial indica vínculo com a obra
     * errada. Total desconhecido (obra em exibição sem previsão) não bloqueia.
     */
    static boolean exceedsOfficialCount(Integer officialTotal, long providerEpisodes) {
        if (officialTotal == null || officialTotal <= 0) return false;
        long limit = Math.max((long) Math.ceil(officialTotal * 1.5), officialTotal + 2L);
        return providerEpisodes > limit;
    }

    public UUID triggerManual(long actorId) {
        if (!enabled) throw new IllegalStateException("A sincronização HiAnime está desabilitada.");
        return trigger("MANUAL", actorId);
    }

    private UUID trigger(String type, Long actorId) {
        UUID runId = UUID.randomUUID();
        jdbc.sql("INSERT INTO hianime_sync_run(id,trigger_type,status,actor_id) VALUES (?,?, 'QUEUED',?)")
                .params(runId, type, actorId).update();
        executor.execute(() -> execute(runId));
        return runId;
    }

    private void execute(UUID runId) {
        Counters counters = new Counters();
        if (!acquireLock()) {
            finish(runId, "SKIPPED", counters, "Outra sincronização já está em andamento.");
            return;
        }
        try {
            jdbc.sql("UPDATE hianime_sync_run SET status='RUNNING',started_at=now() WHERE id=?")
                    .param(runId).update();
            checkHealth();
            Set<String> seen = new LinkedHashSet<>();
            for (int page = 1; page <= recentPages; page++) {
                for (HiAnimeApiClient.RecentAnime anime : api.recentlyUpdated(page)) {
                    if (seen.add(anime.id())) syncAnime(runId, anime, counters);
                }
            }
            int fullScanned = 0;
            List<HiAnimeApiClient.RecentAnime> due = jdbc.sql("""
                    SELECT x.external_id,w.title
                    FROM external_identifier x
                    JOIN hianime_sync_work s ON s.work_id=x.work_id
                    JOIN work w ON w.id=x.work_id
                    WHERE x.provider='HIANIME' AND x.match_status='CONFIRMED'
                      AND s.enabled AND s.season_id IS NOT NULL
                      AND (s.last_checked_at IS NULL
                           OR s.last_checked_at < now() - make_interval(mins => s.interval_minutes))
                    ORDER BY s.last_checked_at NULLS FIRST,x.work_id
                    LIMIT :limit""")
                    .param("limit", fullScanBatch + seen.size())
                    .query((rs, n) -> new HiAnimeApiClient.RecentAnime(rs.getString(1), rs.getString(2))).list();
            for (HiAnimeApiClient.RecentAnime anime : due) {
                if (fullScanned >= fullScanBatch) break;
                if (seen.add(anime.id())) {
                    syncAnime(runId, anime, counters);
                    fullScanned++;
                }
            }
            if (counters.errors > 0) {
                String message = counters.errors + " obra(s) falharam; a execução foi parcialmente concluída.";
                providerHealth("DEGRADED", null, message);
                finish(runId, "PARTIAL", counters, message);
            } else {
                finish(runId, "COMPLETED", counters, null);
            }
        } catch (Exception e) {
            counters.errors++;
            providerHealth("DOWN", null, limited(e.getMessage(), 600));
            finish(runId, "FAILED", counters, limited(e.getMessage(), 1500));
            log.warn("Sincronização HiAnime {} falhou", runId, e);
        } finally {
            releaseLock();
        }
    }

    private void syncAnime(UUID runId, HiAnimeApiClient.RecentAnime anime, Counters counters) {
        List<Watch> watches = jdbc.sql("""
                SELECT x.work_id,s.season_id,s.auto_publish
                FROM external_identifier x JOIN hianime_sync_work s ON s.work_id=x.work_id
                WHERE x.provider='HIANIME' AND x.external_id=? AND s.enabled AND s.season_id IS NOT NULL""")
                .param(anime.id()).query((rs, n) -> new Watch(rs.getLong(1), rs.getObject(2, UUID.class),
                        rs.getBoolean(3))).list();
        for (Watch watch : watches) {
            counters.checked++;
            try {
                List<HiAnimeApiClient.Episode> episodes = api.episodes(anime.id());
                Integer officialTotal = jdbc.sql("""
                        SELECT w.total_units FROM work w JOIN hianime_sync_work s ON s.work_id=w.id
                        WHERE w.id=? AND NOT s.allow_episode_overflow""")
                        .param(watch.workId()).query(Integer.class).optional().orElse(null);
                if (exceedsOfficialCount(officialTotal, episodes.size())) {
                    quarantine(watch.workId(), anime.id(), officialTotal, episodes.size());
                    counters.review++;
                    continue;
                }
                for (HiAnimeApiClient.Episode episode : episodes) discover(runId, watch, anime, episode, counters);
                jdbc.sql("""
                        UPDATE hianime_sync_work SET last_checked_at=now(),last_success_at=now(),
                          last_error=NULL,updated_at=now() WHERE work_id=?""").param(watch.workId()).update();
            } catch (Exception e) {
                counters.errors++;
                jdbc.sql("UPDATE hianime_sync_work SET last_checked_at=now(),last_error=?,updated_at=now() WHERE work_id=?")
                        .params(limited(e.getMessage(), 1000), watch.workId()).update();
            }
        }
    }

    private void discover(UUID runId, Watch watch, HiAnimeApiClient.RecentAnime anime,
                          HiAnimeApiClient.Episode episode, Counters counters) throws Exception {
        boolean bound = jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM hianime_episode_binding
                  WHERE external_anime_id=? AND external_episode_id=?)""")
                .params(anime.id(), episode.id()).query(Boolean.class).single();
        if (bound) return;

        String previousStatus = jdbc.sql("""
                SELECT status FROM hianime_sync_candidate
                WHERE work_id=? AND external_anime_id=? AND external_episode_id=?""")
                .params(watch.workId(), anime.id(), episode.id()).query(String.class).optional().orElse(null);
        if ("PUBLISHED".equals(previousStatus) || "IGNORED".equals(previousStatus)) return;

        BigDecimal number = BigDecimal.valueOf(episode.number());
        UUID existing = jdbc.sql("SELECT id FROM episode WHERE season_id=? AND sort_position=?")
                .params(watch.seasonId(), number).query(UUID.class).optional().orElse(null);
        if (existing == null && episodes.absoluteSeason(watch.seasonId()))
            existing = episodes.byAbsolute(watch.workId(), number).orElse(null);
        if (existing != null) {
            boolean hasSource = jdbc.sql("SELECT EXISTS(SELECT 1 FROM episode_source WHERE episode_id=? AND enabled)")
                    .param(existing).query(Boolean.class).single();
            if (hasSource) {
                jdbc.sql("""
                        INSERT INTO hianime_episode_binding(episode_id,work_id,external_anime_id,external_episode_id)
                        VALUES (?,?,?,?) ON CONFLICT DO NOTHING""")
                        .params(existing, watch.workId(), anime.id(), episode.id()).update();
                return;
            }
        }

        List<HiAnimeApiClient.Player> players = api.players(episode.id());
        List<String> allowed = jdbc.sql("""
                SELECT unnest(allowed_hosts) FROM media_provider
                WHERE code='HIANIME_API_EMBED' AND enabled""").query(String.class).list();
        ObjectNode payload = mapper.createObjectNode();
        payload.put("animeTitle", anime.title());
        payload.put("sub", episode.sub());
        payload.put("dub", episode.dub());
        ArrayNode sources = payload.putArray("sources");
        int usable = 0;
        for (HiAnimeApiClient.Player player : players) {
            String host;
            try { host = URI.create(player.iframe()).getHost(); } catch (RuntimeException e) { continue; }
            if (host == null || !player.iframe().startsWith("https://")) continue;
            ObjectNode source = sources.addObject();
            source.put("type", player.type());
            source.put("server", player.server());
            source.put("url", player.iframe());
            source.put("host", host.toLowerCase());
            boolean accepted = allowed.contains(host.toLowerCase());
            source.put("allowed", accepted);
            if (accepted) usable++;
        }
        boolean standardNumber = episode.number() > 0 && episode.number() == Math.rint(episode.number());
        String status = usable > 0 && standardNumber ? "READY" : "REVIEW";
        String reason = !standardNumber ? "NON_STANDARD_EPISODE"
                : players.isEmpty() ? "NO_SOURCE" : usable == 0 ? "UNKNOWN_HOST" : null;
        UUID candidate = jdbc.sql("""
                INSERT INTO hianime_sync_candidate(work_id,season_id,external_anime_id,external_episode_id,
                    episode_number,title,payload,status,confidence,reason)
                VALUES (:work,:season,:anime,:episode,:number,:title,CAST(:payload AS jsonb),:status,
                    CASE WHEN :status='READY' THEN 100 ELSE 70 END,:reason)
                ON CONFLICT(work_id,external_anime_id,external_episode_id) DO UPDATE SET
                    payload=EXCLUDED.payload,title=EXCLUDED.title,updated_at=now(),
                    status=CASE WHEN hianime_sync_candidate.status IN ('PUBLISHED','IGNORED')
                                THEN hianime_sync_candidate.status ELSE EXCLUDED.status END,
                    reason=CASE WHEN hianime_sync_candidate.status IN ('PUBLISHED','IGNORED')
                                THEN hianime_sync_candidate.reason ELSE EXCLUDED.reason END
                RETURNING id""")
                .param("work", watch.workId()).param("season", watch.seasonId())
                .param("anime", anime.id()).param("episode", episode.id())
                .param("number", BigDecimal.valueOf(episode.number())).param("title", limited(episode.title(), 300))
                .param("payload", payload.toString()).param("status", status).param("reason", reason)
                .query(UUID.class).single();
        boolean isNew = previousStatus == null;
        if (isNew) counters.discovered++;
        logItem(runId, candidate, watch.workId(), anime.id(), episode, status, isNew, reason);
        if (watch.autoPublish() && "READY".equals(status)) {
            try {
                importer.approve(candidate, null);
                counters.published++;
                updateLogItem(runId, candidate, "PUBLISHED", null);
            } catch (Exception e) {
                counters.errors++;
                jdbc.sql("UPDATE hianime_sync_candidate SET status='FAILED',reason='IMPORT_FAILED',updated_at=now() WHERE id=?")
                        .param(candidate).update();
                updateLogItem(runId, candidate, "FAILED", limited(e.getMessage(), 600));
            }
        } else {
            if (isNew) counters.review++;
        }
    }

    /** Para o vínculo e o manda para revisão; nada já importado é apagado. */
    private void quarantine(long workId, String animeId, int officialTotal, int providerEpisodes) {
        String reason = "HiAnime lista " + providerEpisodes + " episódios para uma obra com total oficial de "
                + officialTotal + "; vínculo em quarentena até revisão editorial.";
        jdbc.sql("""
                UPDATE hianime_sync_work SET enabled=false,auto_publish=false,last_checked_at=now(),
                  last_error=?,updated_at=now() WHERE work_id=?""").params(reason, workId).update();
        jdbc.sql("""
                UPDATE external_identifier SET match_status='AMBIGUOUS',conflict_kind='EPISODE_COUNT_MISMATCH',
                  review_priority='HIGH',review_reason=?
                WHERE work_id=? AND provider='HIANIME' AND external_id=?""")
                .params(limited(reason, 300), workId, animeId).update();
        log.warn("Vínculo HiAnime {} da obra {} em quarentena: {}", animeId, workId, reason);
    }

    private void logItem(UUID runId, UUID candidateId, long workId, String animeId,
                         HiAnimeApiClient.Episode episode, String outcome, boolean isNew, String reason) {
        jdbc.sql("""
                INSERT INTO hianime_sync_run_item(run_id,candidate_id,work_id,external_anime_id,
                  external_episode_id,episode_number,title,outcome,is_new,reason)
                VALUES (?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(run_id,candidate_id) DO UPDATE SET outcome=EXCLUDED.outcome,
                  is_new=EXCLUDED.is_new,reason=EXCLUDED.reason""")
                .params(runId, candidateId, workId, animeId, episode.id(),
                        BigDecimal.valueOf(episode.number()), limited(episode.title(), 300),
                        outcome, isNew, reason).update();
    }

    private void updateLogItem(UUID runId, UUID candidateId, String outcome, String reason) {
        jdbc.sql("UPDATE hianime_sync_run_item SET outcome=?,reason=? WHERE run_id=? AND candidate_id=?")
                .params(outcome, reason, runId, candidateId).update();
    }

    private boolean acquireLock() {
        return jdbc.sql("""
                UPDATE hianime_sync_lock SET owner=?,locked_until=now()+interval '30 minutes'
                WHERE name='HIANIME_RECENT' AND (locked_until IS NULL OR locked_until<now() OR owner=?)""")
                .params(owner, owner).update() == 1;
    }

    private void releaseLock() {
        jdbc.sql("UPDATE hianime_sync_lock SET owner=NULL,locked_until=NULL WHERE name='HIANIME_RECENT' AND owner=?")
                .param(owner).update();
    }

    private void checkHealth() throws Exception {
        long latency = api.health();
        providerHealth(latency > 5000 ? "DEGRADED" : "HEALTHY", (int) latency, "API respondeu normalmente");
    }

    private void providerHealth(String status, Integer latency, String message) {
        jdbc.sql("""
                INSERT INTO hianime_provider_health(provider,status,latency_ms,message,checked_at)
                VALUES ('HIANIME',?,?,?,now()) ON CONFLICT(provider) DO UPDATE SET
                  status=EXCLUDED.status,latency_ms=EXCLUDED.latency_ms,message=EXCLUDED.message,checked_at=now()""")
                .params(status, latency, message).update();
    }

    private void finish(UUID id, String status, Counters c, String error) {
        jdbc.sql("""
                UPDATE hianime_sync_run SET status=?,checked_works=?,discovered_count=?,published_count=?,
                  review_count=?,error_count=?,error_message=?,finished_at=now(),
                  started_at=COALESCE(started_at,now()) WHERE id=?""")
                .params(status, c.checked, c.discovered, c.published, c.review, c.errors, error, id).update();
    }

    public Map<String, Object> dashboard() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", enabled);
        out.put("intervalMinutes", intervalMs / 60_000);
        OffsetDateTime lastScheduled = jdbc.sql("""
                SELECT created_at FROM hianime_sync_run WHERE trigger_type='SCHEDULED'
                ORDER BY created_at DESC LIMIT 1""")
                .query(OffsetDateTime.class).optional().orElse(null);
        out.put("nextScheduledAt", lastScheduled == null ? null : lastScheduled.plus(Duration.ofMillis(intervalMs)));
        out.put("monitoredWorks", jdbc.sql("SELECT count(*) FROM hianime_sync_work WHERE enabled").query(Long.class).single());
        out.put("autoPublishWorks", jdbc.sql("SELECT count(*) FROM hianime_sync_work WHERE enabled AND auto_publish").query(Long.class).single());
        out.put("pendingReview", jdbc.sql("SELECT count(*) FROM hianime_sync_candidate WHERE status IN ('READY','REVIEW','FAILED')").query(Long.class).single());
        out.put("publishedToday", jdbc.sql("SELECT count(*) FROM hianime_sync_candidate WHERE status='PUBLISHED' AND decided_at>=current_date").query(Long.class).single());
        out.put("health", row("SELECT provider,status,latency_ms,message,checked_at FROM hianime_provider_health WHERE provider='HIANIME'"));
        Map<String, Object> lastRun = row("SELECT id,status,trigger_type,checked_works,discovered_count,published_count,review_count,error_count,error_message,started_at,finished_at,created_at FROM hianime_sync_run ORDER BY created_at DESC LIMIT 1");
        out.put("lastRun", lastRun);
        out.put("lastRunItems", lastRun.get("id") instanceof UUID id ? runItems(id) : List.of());
        return out;
    }

    public List<Map<String, Object>> runs() {
        return rows("SELECT id,status,trigger_type,checked_works,discovered_count,published_count,review_count,error_count,error_message,started_at,finished_at,created_at FROM hianime_sync_run ORDER BY created_at DESC LIMIT 40");
    }

    public List<Map<String, Object>> runItems(UUID runId) {
        return jdbc.sql("""
                SELECT i.id,i.candidate_id,w.public_id AS work_id,w.title AS work_title,w.cover,
                  i.external_anime_id,i.external_episode_id,i.episode_number,i.title,
                  i.outcome,i.is_new,i.reason,i.created_at
                FROM hianime_sync_run_item i JOIN work w ON w.id=i.work_id
                WHERE i.run_id=? ORDER BY i.created_at,i.id""")
                .param(runId).query((rs, n) -> map(rs)).list();
    }

    public List<Map<String, Object>> candidates(String status) {
        String filter = status == null || status.isBlank() ? "" : status.toUpperCase();
        return jdbc.sql("""
                SELECT c.id,w.public_id AS work_id,w.title AS work_title,w.cover,c.external_anime_id,
                  c.external_episode_id,c.episode_number,c.title,c.status,c.confidence,c.reason,
                  jsonb_array_length(COALESCE(c.payload->'sources','[]'::jsonb)) AS source_count,
                  c.discovered_at,c.updated_at
                FROM hianime_sync_candidate c JOIN work w ON w.id=c.work_id
                WHERE :status='' OR c.status=:status ORDER BY c.discovered_at DESC LIMIT 100""")
                .param("status", filter).query((rs, n) -> map(rs)).list();
    }

    public List<Map<String, Object>> watches() {
        return rows("""
                SELECT w.public_id AS work_id,w.title,w.cover,x.external_id AS hianime_id,s.enabled,
                  s.auto_publish,s.interval_minutes,s.last_checked_at,s.last_success_at,s.last_error,
                  (SELECT max(e.sort_position) FROM season se JOIN episode e ON e.season_id=se.id
                   WHERE se.work_id=w.id) AS latest_episode
                FROM hianime_sync_work s JOIN work w ON w.id=s.work_id
                JOIN external_identifier x ON x.work_id=w.id AND x.provider='HIANIME'
                ORDER BY COALESCE(s.last_error,'' ) DESC,w.title LIMIT 300""");
    }

    public void settings(UUID publicId, boolean enabled, boolean autoPublish) {
        int changed = jdbc.sql("""
                UPDATE hianime_sync_work s SET enabled=?,auto_publish=?,updated_at=now()
                FROM work w WHERE s.work_id=w.id AND w.public_id=?""")
                .params(enabled, autoPublish, publicId).update();
        if (changed == 0) throw new IllegalArgumentException("Obra não monitorada pelo HiAnime.");
    }

    private Map<String, Object> row(String sql) {
        return jdbc.sql(sql).query((rs, n) -> map(rs)).optional().orElse(Map.of());
    }

    private List<Map<String, Object>> rows(String sql) {
        return jdbc.sql(sql).query((rs, n) -> map(rs)).list();
    }

    private static Map<String, Object> map(java.sql.ResultSet rs) throws java.sql.SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 1; i <= rs.getMetaData().getColumnCount(); i++)
            row.put(rs.getMetaData().getColumnLabel(i), rs.getObject(i));
        return row;
    }

    private static String limited(String value, int size) {
        if (value == null || value.length() <= size) return value;
        return value.substring(0, size);
    }

    @PreDestroy
    void close() { executor.shutdownNow(); }

    private record Watch(long workId, UUID seasonId, boolean autoPublish) {}
    private static final class Counters { int checked, discovered, published, review, errors; }
}
