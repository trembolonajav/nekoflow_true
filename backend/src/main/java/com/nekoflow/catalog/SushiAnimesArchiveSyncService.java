package com.nekoflow.catalog;

import com.nekoflow.catalog.authority.CatalogAuthorityPolicy;
import com.nekoflow.catalog.authority.CatalogAuthorityService;
import jakarta.annotation.PreDestroy;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Coleta completa, auditável e retomável do catálogo autorizado do Sushi Animes. */
@Service
public class SushiAnimesArchiveSyncService {
    static final String PROVIDER_ID = "SUSHI_ANIMES";
    static final String SOURCE_NAME = "SUSHI_ANIMES_ARCHIVE";
    static final String PROVIDER_NAME = "Sushi Animes";
    static final UUID MEDIA_PROVIDER_ID = UUID.fromString("4ec94fd8-c97a-45eb-bde3-8ffd5457d714");
    private static final String PROVENANCE = "Catálogo e CDN autorizados pelo Sushi Animes ao NekoFlow; "
            + "página oficial do episódio resolvida no momento da reprodução. Coleta em ";

    private final SushiAnimesCatalogClient api;
    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final CatalogAuthorityService authority;
    private final AtomicBoolean running = new AtomicBoolean();
    private final ExecutorService coordinator = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "sushi-animes-archive-sync");
        thread.setDaemon(true);
        return thread;
    });
    private volatile SyncState state = SyncState.idle();

    public SushiAnimesArchiveSyncService(SushiAnimesCatalogClient api, JdbcClient jdbc,
                                         TransactionTemplate transactions,
                                         CatalogAuthorityService authority) {
        this.api = api;
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.authority = authority;
    }

    public synchronized Map<String, Object> start(long actorId, boolean refresh) {
        if (!running.compareAndSet(false, true)) return status();
        UUID runId = UUID.randomUUID();
        state = new SyncState("RUNNING", "INVENTORY", runId, 0, 0, 0, 0, 0, 0, 0,
                0, 0, 0, null, Instant.now(), null, null, refresh);
        jdbc.sql("UPDATE catalog_import_run SET status='FAILED',finished_at=now() "
                        + "WHERE source=? AND status='RUNNING'")
                .param(SOURCE_NAME).update();
        jdbc.sql("INSERT INTO catalog_import_run(id,source,dry_run,status) VALUES (?,?,FALSE,'RUNNING')")
                .params(runId, SOURCE_NAME).update();
        CompletableFuture.runAsync(() -> synchronize(runId, actorId, refresh), coordinator);
        return status();
    }

    /** Mantém o catálogo autorizado atualizado sem depender do botão administrativo. */
    @Scheduled(initialDelayString = "${nekoflow.sushi-animes.sync-initial-delay-ms:180000}",
            fixedDelayString = "${nekoflow.sushi-animes.sync-interval-ms:21600000}")
    void scheduledRefresh() {
        Long actorId = jdbc.sql("SELECT id FROM app_user WHERE role='ADMIN' AND status='ACTIVE' ORDER BY id LIMIT 1")
                .query(Long.class).optional().orElse(null);
        if (actorId != null) start(actorId, true);
    }

    public synchronized Map<String, Object> status() {
        SyncState s = state;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", s.status());
        result.put("phase", s.phase());
        result.put("running", running.get());
        result.put("runId", s.runId());
        result.put("totalWorks", s.totalWorks());
        result.put("totalEpisodes", s.totalEpisodes());
        result.put("processedWorks", s.processedWorks());
        result.put("createdWorks", s.createdWorks());
        result.put("mergedWorks", s.mergedWorks());
        result.put("episodesImported", s.episodesImported());
        result.put("sourcesImported", s.sourcesImported());
        result.put("metadataFailures", s.metadataFailures());
        result.put("reviews", s.reviews());
        result.put("failures", s.failures());
        result.put("currentWorkId", s.currentWorkId());
        result.put("startedAt", s.startedAt());
        result.put("finishedAt", s.finishedAt());
        result.put("lastError", s.lastError());
        result.put("refresh", s.refresh());
        return result;
    }

    private void synchronize(UUID runId, long actorId, boolean refresh) {
        Counters counters = new Counters();
        try {
            SushiAnimesCatalogClient.Catalog catalog = api.catalog();
            Map<String, List<SushiAnimesCatalogClient.EpisodeRef>> byWork = new LinkedHashMap<>();
            for (SushiAnimesCatalogClient.EpisodeRef episode : catalog.episodes()) {
                byWork.computeIfAbsent(episode.workId(), ignored -> new ArrayList<>()).add(episode);
            }
            for (List<SushiAnimesCatalogClient.EpisodeRef> episodes : byWork.values()) {
                episodes.sort(Comparator.comparingInt(SushiAnimesCatalogClient.EpisodeRef::season)
                        .thenComparing(item -> decimal(item.number())));
            }
            Set<String> completed = refresh ? Set.of() : completedWorks();
            counters.processed = completed.size();
            publish("RUNNING", "IMPORTING", runId, catalog.works().size(), catalog.episodes().size(), counters,
                    null, null, null, refresh);

            for (SushiAnimesCatalogClient.WorkRef work : catalog.works()) {
                if (completed.contains(work.id())) continue;
                List<SushiAnimesCatalogClient.EpisodeRef> episodes = byWork.getOrDefault(work.id(), List.of());
                process(runId, work, episodes, counters);
                publish("RUNNING", "IMPORTING", runId, catalog.works().size(), catalog.episodes().size(), counters,
                        work.id(), null, null, refresh);
            }

            jdbc.sql("UPDATE catalog_import_run SET status='COMPLETED',created_count=?,updated_count=?,"
                            + "unchanged_count=?,rejected_count=?,finished_at=now() WHERE id=?")
                    .params(counters.created, counters.merged, counters.unchanged,
                            counters.reviews + counters.failures, runId).update();
            jdbc.sql("INSERT INTO catalog_audit_event(actor_id,action,after_data) "
                            + "VALUES (?,'SUSHI_ANIMES_ARCHIVE_SYNC',jsonb_build_object("
                            + "'runId',?::text,'works',?,'episodes',?,'sources',?,'metadataFailures',?,'reviews',?,'failures',?))")
                    .params(actorId, runId, counters.processed, counters.episodes, counters.sources,
                            counters.metadataFailures, counters.reviews, counters.failures).update();
            publish("COMPLETED", "DONE", runId, catalog.works().size(), catalog.episodes().size(), counters,
                    null, Instant.now(), null, refresh);
        } catch (RuntimeException error) {
            jdbc.sql("UPDATE catalog_import_run SET status='FAILED',created_count=?,updated_count=?,"
                            + "unchanged_count=?,rejected_count=?,finished_at=now() WHERE id=?")
                    .params(counters.created, counters.merged, counters.unchanged,
                            counters.reviews + counters.failures + 1, runId).update();
            publish("FAILED", "FAILED", runId, state.totalWorks(), state.totalEpisodes(), counters,
                    state.currentWorkId(), Instant.now(), safeMessage(error), refresh);
        } finally {
            running.set(false);
        }
    }

    private void process(UUID runId, SushiAnimesCatalogClient.WorkRef ref,
                         List<SushiAnimesCatalogClient.EpisodeRef> sitemapEpisodes, Counters counters) {
        try {
            authority.resolveConfirmedProviderWork(
                    CatalogAuthorityPolicy.Actor.SUSHI, PROVIDER_ID, ref.id());
        } catch (CatalogAuthorityService.ReviewRequiredException review) {
            counters.reviews++;
            counters.processed++;
            recordReview(runId, ref.id(), review);
            return;
        }
        SushiAnimesCatalogClient.WorkDetail detail = null;
        String metadataError = null;
        try {
            detail = api.work(ref);
        } catch (RuntimeException error) {
            counters.metadataFailures++;
            metadataError = safeMessage(error);
        }
        SushiAnimesCatalogClient.WorkDetail loaded = detail;
        String detailError = metadataError;
        try {
            ImportResult result = transactions.execute(status -> importWork(ref, loaded, sitemapEpisodes));
            if (result == null) throw new IllegalStateException("A transação Sushi Animes não retornou resultado.");
            boolean unchanged = !result.created() && result.sources() == 0;
            if (result.created()) counters.created++;
            else if (unchanged) counters.unchanged++;
            else counters.merged++;
            counters.episodes += result.episodes();
            counters.sources += result.sources();
            String note = result.episodes() + " episódios; " + result.sources() + " fontes MP4 resolvíveis";
            if (detailError != null) note += "; metadados básicos pelo sitemap: " + detailError;
            recordItem(runId, ref.id(), result.workId(), result.created() ? "CREATED"
                    : unchanged ? "UNCHANGED" : "UPDATED", note);
        } catch (CatalogAuthorityService.ReviewRequiredException review) {
            counters.reviews++;
            recordReview(runId, ref.id(), review);
        } catch (RuntimeException error) {
            counters.failures++;
            recordFailure(runId, ref.id(), error);
        }
        counters.processed++;
    }

    private ImportResult importWork(SushiAnimesCatalogClient.WorkRef ref,
                                    SushiAnimesCatalogClient.WorkDetail detail,
                                    List<SushiAnimesCatalogClient.EpisodeRef> sitemapEpisodes) {
        String sourceTitle = detail == null ? humanTitle(ref.slug()) : detail.title();
        String canonicalTitle = canonicalTitle(sourceTitle);
        long workId = authority.resolveConfirmedProviderWork(
                CatalogAuthorityPolicy.Actor.SUSHI, PROVIDER_ID, ref.id());
        boolean created = false;
        authority.addProviderAlias(CatalogAuthorityPolicy.Actor.SUSHI, workId, canonicalTitle, "ja-Latn");
        if (detail != null && detail.alternativeTitle() != null) {
            authority.addProviderAlias(CatalogAuthorityPolicy.Actor.SUSHI, workId,
                    detail.alternativeTitle(), "ja");
        }

        Map<String, SushiAnimesCatalogClient.EpisodeMetadata> metadata = new HashMap<>();
        if (detail != null) for (SushiAnimesCatalogClient.EpisodeMetadata episode : detail.episodes())
            metadata.put(episode.url(), episode);
        int episodeCount = 0;
        int sourceCount = 0;
        // Primeiro número de cada temporada do Sushi: diz se ela conta do 1 ou continua a série.
        Map<Integer, BigDecimal> firstOfSeason = new HashMap<>();
        for (SushiAnimesCatalogClient.EpisodeRef source : sitemapEpisodes)
            firstOfSeason.merge(source.season(), decimal(source.number()), BigDecimal::min);
        Integer duration = detail == null || detail.durationMinutes() == null ? null : detail.durationMinutes() * 60;
        for (SushiAnimesCatalogClient.EpisodeRef source : sitemapEpisodes) {
            SushiAnimesCatalogClient.EpisodeMetadata episodeMetadata = metadata.get(source.url());
            BigDecimal position = decimal(source.number());
            String episodeTitle = episodeMetadata == null || episodeMetadata.title() == null
                    ? "Episódio " + source.number() : episodeMetadata.title();
            String thumbnail = episodeMetadata == null ? null : episodeMetadata.thumbnailUrl();
            boolean absolute = CanonicalEpisodeResolver.wholeNumber(position)
                    && CanonicalEpisodeResolver.numbering(source.season(), firstOfSeason.get(source.season()))
                            == CanonicalEpisodeResolver.Numbering.ABSOLUTE;
            // Numeração contínua: o episódio canônico da série pode estar em outra temporada
            // (One Piece "Temporada 4" ep 100 = ep 100 da temporada única). Só acrescenta a fonte.
            UUID episodeId = authority.resolveOrCreateProviderEpisode(
                    new CatalogAuthorityService.ProviderEpisodeRequest(
                            CatalogAuthorityPolicy.Actor.SUSHI, workId, source.season(), position,
                            absolute ? position : null, episodeTitle, duration, thumbnail, source.url()));
            boolean alternate = jdbc.sql("SELECT EXISTS(SELECT 1 FROM episode_source WHERE episode_id=? AND enabled AND provider<>?)")
                    .params(episodeId, PROVIDER_NAME).query(Boolean.class).single();
            Audio audio = audio(detail, ref.slug());
            int changed = authority.upsertOwnedEpisodeSource(
                    new CatalogAuthorityService.ProviderSourceRequest(
                            CatalogAuthorityPolicy.Actor.SUSHI, MEDIA_PROVIDER_ID, episodeId, "MP4",
                            source.url(), PROVIDER_NAME, audio.subtitleLanguage(), PROVENANCE + LocalDate.now(),
                            "Sushi Animes · " + audio.label() + (alternate ? " · alternativo" : ""),
                            alternate ? 50 : 10, audio.audioLanguage(), 1080, true));
            authority.disableOwnedLegacySource(CatalogAuthorityPolicy.Actor.SUSHI, MEDIA_PROVIDER_ID,
                    episodeId, "EXTERNAL_LINK", source.url(), PROVIDER_NAME);
            authority.recalculateEpisodeAvailability(episodeId);
            episodeCount++;
            sourceCount += changed > 0 ? 1 : 0;
        }
        authority.refreshWorkAvailability(workId);
        return new ImportResult(workId, created, episodeCount, sourceCount);
    }

    private Set<String> completedWorks() {
        return new HashSet<>(jdbc.sql("""
                SELECT DISTINCT i.source_key FROM catalog_import_item i
                JOIN catalog_import_run r ON r.id=i.run_id
                WHERE r.source=? AND i.result IN ('CREATED','UPDATED','UNCHANGED')
                """).param(SOURCE_NAME).query(String.class).list());
    }

    private void recordItem(UUID runId, String key, long workId, String result, String detail) {
        jdbc.sql("INSERT INTO catalog_import_item(run_id,source_key,work_id,result,detail) VALUES (?,?,?,?,?)")
                .params(runId, key, workId, result, limit(detail, 2000)).update();
    }
    private void recordFailure(UUID runId, String key, RuntimeException error) {
        try {
            jdbc.sql("INSERT INTO catalog_import_item(run_id,source_key,result,detail) VALUES (?,?,'REJECTED',?)")
                    .params(runId, key, limit(safeMessage(error), 2000)).update();
        } catch (RuntimeException ignored) { }
    }
    private void recordReview(UUID runId, String key, RuntimeException review) {
        try {
            jdbc.sql("INSERT INTO catalog_import_item(run_id,source_key,result,detail) VALUES (?,?,'REVIEW',?)")
                    .params(runId, key, limit(safeMessage(review), 2000)).update();
        } catch (RuntimeException ignored) { }
    }

    private synchronized void publish(String status, String phase, UUID runId, int totalWorks, int totalEpisodes,
                                      Counters counters, String current, Instant finished, String error,
                                      boolean refresh) {
        Instant started = state.runId() != null && state.runId().equals(runId) ? state.startedAt() : Instant.now();
        state = new SyncState(status, phase, runId, totalWorks, totalEpisodes, counters.processed,
                counters.created, counters.merged, counters.episodes, counters.sources, counters.metadataFailures,
                counters.reviews, counters.failures, current, started, finished, error, refresh);
    }

    static String canonicalTitle(String title) {
        return title == null ? "Anime Sushi Animes" : title.replaceFirst("(?i)\\s*\\((Dublado|Legendado)\\)\\s*$", "").strip();
    }
    static String canonicalSlug(String slug) {
        return slug == null ? "sushi-animes" : slug.replaceFirst("(?i)-(dublado|legendado)$", "");
    }
    private static String humanTitle(String slug) {
        String clean = canonicalSlug(slug).replace('-', ' ').strip();
        StringBuilder out = new StringBuilder();
        for (String part : clean.split("\\s+")) {
            if (!out.isEmpty()) out.append(' ');
            out.append(part.isEmpty() ? part : part.substring(0, 1).toUpperCase(Locale.ROOT) + part.substring(1));
        }
        return out.isEmpty() ? "Anime Sushi Animes" : out.toString();
    }
    private static Audio audio(SushiAnimesCatalogClient.WorkDetail detail, String slug) {
        String value = detail == null || detail.audio() == null ? slug : detail.audio();
        boolean dubbed = value != null && value.toLowerCase(Locale.ROOT).contains("dubl");
        return dubbed ? new Audio("Dublado", "pt-BR", null) : new Audio("Legendado", "ja", "pt-BR");
    }
    private static BigDecimal decimal(String value) {
        try { return new BigDecimal(value == null ? "0" : value.replace(',', '.')); }
        catch (NumberFormatException ignored) { return BigDecimal.valueOf(900_000_000L); }
    }
    private static String limit(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
    private static String safeMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }

    @PreDestroy
    void stop() { coordinator.shutdownNow(); }

    private record Audio(String label, String audioLanguage, String subtitleLanguage) { }
    private record ImportResult(long workId, boolean created, int episodes, int sources) { }
    private static final class Counters {
        int processed;
        int created;
        int merged;
        int unchanged;
        int episodes;
        int sources;
        int metadataFailures;
        int reviews;
        int failures;
    }
    private record SyncState(String status, String phase, UUID runId, int totalWorks, int totalEpisodes,
                             int processedWorks, int createdWorks, int mergedWorks, int episodesImported,
                             int sourcesImported, int metadataFailures, int reviews, int failures, String currentWorkId,
                             Instant startedAt, Instant finishedAt, String lastError, boolean refresh) {
        static SyncState idle() {
            return new SyncState("IDLE", "IDLE", null, 0, 0, 0, 0, 0, 0, 0,
                    0, 0, 0, null, null, null, null, false);
        }
    }
}
