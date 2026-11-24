package com.nekoflow.admin;

import com.nekoflow.catalog.AniListClient;
import com.nekoflow.catalog.HiAnimeApiClient;
import com.nekoflow.catalog.MangaLivreApiClient;
import com.nekoflow.catalog.SushiAnimesCatalogClient;
import com.nekoflow.catalog.UnofficialReadingApiClient;
import com.nekoflow.catalog.WeebCentralApiClient;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Inventário e monitor ativo das integrações externas do NekoFlow. */
@Service
public class IntegrationHealthService {
    public record Result(String code, String status, Long latencyMs, int levelsPassed, String message,
                         Instant checkedAt) {}
    private record Check(String status, int levelsPassed, String message) {}

    private final AniListClient anilist;
    private final HiAnimeApiClient hianime;
    private final MangaLivreApiClient mangalivre;
    private final WeebCentralApiClient weebcentral;
    private final SushiAnimesCatalogClient sushi;
    private final UnofficialReadingApiClient reading;
    private final JdbcClient jdbc;
    private final ProviderRegistryService registry;
    private final Map<String, Result> results = new ConcurrentHashMap<>();

    public IntegrationHealthService(AniListClient anilist, HiAnimeApiClient hianime,
            MangaLivreApiClient mangalivre, WeebCentralApiClient weebcentral,
            SushiAnimesCatalogClient sushi, UnofficialReadingApiClient reading, JdbcClient jdbc,
            ProviderRegistryService registry) {
        this.anilist = anilist;
        this.hianime = hianime;
        this.mangalivre = mangalivre;
        this.weebcentral = weebcentral;
        this.sushi = sushi;
        this.reading = reading;
        this.jdbc = jdbc;
        this.registry = registry;
    }

    public List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        boolean loadPersistedHistory = results.isEmpty();
        for (ProviderRegistryService.Definition definition : registry.healthDefinitions()) {
            Result result = results.get(definition.code());
            if (result == null && loadPersistedHistory) result = latest(definition.code());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", definition.code());
            item.put("name", definition.name());
            item.put("role", definition.role());
            item.put("category", definition.category());
            item.put("integration", definition.integration());
            item.put("languages", definition.languages());
            item.put("language", String.join(",", definition.languages()));
            item.put("endpoint", definition.endpoint());
            item.put("authorizationStatus", definition.authorizationStatus());
            item.put("capabilities", definition.capabilities());
            item.put("editorialPriority", definition.editorialPriority());
            item.put("status", result == null ? "UNKNOWN" : result.status());
            item.put("ok", result != null && "HEALTHY".equals(result.status()));
            item.put("latencyMs", result == null ? null : result.latencyMs());
            item.put("levelsPassed", result == null ? 0 : result.levelsPassed());
            item.put("message", result == null ? "Ainda não testada" : result.message());
            item.put("checkedAt", result == null ? null : result.checkedAt());
            item.put("meta", meta(definition, result));
            out.add(item);
        }
        return out;
    }

    public Map<String, Object> test(String code) {
        ProviderRegistryService.Definition definition = registry.healthDefinitions().stream()
                .filter(value -> value.code().equals(code)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Integração inexistente."));
        long started = System.nanoTime();
        Result result;
        try {
            Check check = operational(code, check(code));
            result = new Result(code, check.status(), Duration.ofNanos(System.nanoTime() - started).toMillis(),
                    check.levelsPassed(), check.message(), Instant.now());
        } catch (Exception error) {
            result = new Result(code, "UNAVAILABLE", Duration.ofNanos(System.nanoTime() - started).toMillis(),
                    0, safeMessage(error), Instant.now());
        }
        results.put(code, result);
        persist(result);
        return list().stream().filter(item -> code.equals(item.get("code"))).findFirst().orElseThrow();
    }

    public List<Map<String, Object>> testAll() {
        List<CompletableFuture<Void>> tasks = registry.healthDefinitions().stream()
                .map(definition -> CompletableFuture.runAsync(() -> test(definition.code())))
                .toList();
        tasks.forEach(CompletableFuture::join);
        return list();
    }

    @Scheduled(initialDelay = 20_000, fixedDelay = 1_800_000)
    public void scheduledHealthCheck() { testAll(); }

    private Check check(String code) throws Exception {
        return switch (code) {
            case "anilist" -> { anilist.health(); yield healthy(); }
            case "hianime" -> { hianime.health(); yield healthy(); }
            case "sushi-animes" -> { sushi.health(); yield healthy(); }
            case "mangalivre" -> { mangalivre.health(); yield healthy(); }
            case "weebcentral-en" -> { weebcentral.health(); yield healthy(); }
            case UnofficialReadingApiClient.TIA, UnofficialReadingApiClient.COMIX,
                 UnofficialReadingApiClient.BUDDY -> {
                UnofficialReadingApiClient.Health health = reading.health(code);
                yield new Check(health.status(), health.levelsPassed(), health.message());
            }
            default -> throw new IllegalArgumentException("Integração inexistente.");
        };
    }

    private static Check healthy() { return new Check("HEALTHY", 1, "Resposta válida"); }

    /** Combina conectividade com a saúde real da última ingestão. */
    private Check operational(String code, Check upstream) {
        if (!"HEALTHY".equals(upstream.status())) return upstream;
        try {
            if ("anilist".equals(code)) {
                Map<String, Object> row = jdbc.sql("""
                        SELECT count(*) total,
                               count(*) FILTER (WHERE s.fetched_at>=now()-interval '7 days') fresh
                        FROM work w JOIN work_anilist_snapshot s ON s.work_id=w.id
                        WHERE w.media_family='ANIMATION' AND w.merged_into_id IS NULL""")
                        .query((rs, n) -> Map.<String, Object>of("total", rs.getLong(1), "fresh", rs.getLong(2)))
                        .single();
                long total = ((Number) row.get("total")).longValue();
                long fresh = ((Number) row.get("fresh")).longValue();
                if (total > 0 && fresh * 100 < total * 80) {
                    return new Check("DEGRADED", 2,
                            "API respondeu, mas só " + fresh + " de " + total + " fichas de anime estão atualizadas.");
                }
                return new Check("HEALTHY", 3, "API e metadados de anime atualizados (" + fresh + "/" + total + ").");
            }
            if ("hianime".equals(code)) {
                Map<String, Object> row = jdbc.sql("""
                        SELECT count(*) total,
                               count(*) FILTER (WHERE last_success_at IS NULL) pending,
                               count(*) FILTER (WHERE last_error IS NOT NULL) errors
                        FROM hianime_sync_work WHERE enabled""")
                        .query((rs, n) -> Map.<String, Object>of("total", rs.getLong(1),
                                "pending", rs.getLong(2), "errors", rs.getLong(3))).single();
                long total = ((Number) row.get("total")).longValue();
                long pending = ((Number) row.get("pending")).longValue();
                long errors = ((Number) row.get("errors")).longValue();
                String last = jdbc.sql("SELECT status FROM hianime_sync_run ORDER BY created_at DESC LIMIT 1")
                        .query(String.class).optional().orElse("UNKNOWN");
                if (Set.of("PARTIAL", "FAILED").contains(last) || errors > 0 || (total > 0 && pending * 5 > total)) {
                    return new Check("DEGRADED", 2, "API respondeu; monitoradas " + total
                            + ", ainda sem sucesso " + pending + ", com erro " + errors + ". Último ciclo: " + last + ".");
                }
                return new Check("HEALTHY", 4, "API, catálogo, episódios e sincronização responderam corretamente.");
            }
            String source = switch (code) {
                case "sushi-animes" -> "SUSHI_ANIMES_ARCHIVE";
                case "mangalivre" -> "MANGA_LIVRE_ARCHIVE";
                case "weebcentral-en" -> "WEEBCENTRAL_EN_ARCHIVE";
                case UnofficialReadingApiClient.TIA -> "TIAMANHWA_PTBR_ARCHIVE";
                case UnofficialReadingApiClient.COMIX -> "COMIX_EN_ARCHIVE";
                case UnofficialReadingApiClient.BUDDY -> "MANHWABUDDY_EN_ARCHIVE";
                default -> null;
            };
            if (source == null) return upstream;
            Map<String, Object> last = jdbc.sql("""
                    SELECT status,finished_at,created_count,updated_count,rejected_count
                    FROM catalog_import_run WHERE source=? ORDER BY started_at DESC LIMIT 1""")
                    .param(source).query((rs, n) -> {
                        Map<String, Object> value = new LinkedHashMap<>();
                        value.put("status", rs.getString(1));
                        value.put("finished", rs.getObject(2, OffsetDateTime.class));
                        value.put("created", rs.getInt(3));
                        value.put("updated", rs.getInt(4));
                        value.put("rejected", rs.getInt(5));
                        return value;
                    }).optional().orElse(null);
            if (last == null) return new Check("DEGRADED", upstream.levelsPassed(),
                    "API respondeu, mas nunca houve importação integral registrada.");
            OffsetDateTime finished = (OffsetDateTime) last.get("finished");
            long maxAgeHours = "sushi-animes".equals(code) ? 48 : 24 * 7;
            boolean stale = finished == null || finished.isBefore(OffsetDateTime.now().minusHours(maxAgeHours));
            if (!"COMPLETED".equals(last.get("status")) || stale) {
                return new Check("DEGRADED", Math.max(2, upstream.levelsPassed()),
                        "API respondeu, mas a última importação está " + last.get("status")
                                + (stale ? " e desatualizada" : "") + ".");
            }
            return new Check("HEALTHY", Math.max(4, upstream.levelsPassed()),
                    "API e importação integral responderam corretamente.");
        } catch (RuntimeException unavailableMetrics) {
            return upstream;
        }
    }

    public List<Map<String,Object>> history(String code) {
        registry.healthDefinitions().stream().filter(value -> value.code().equals(code)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Integração inexistente."));
        return jdbc.sql("""
                SELECT status,latency_ms,levels_passed,message,checked_at
                FROM provider_health_check WHERE provider_code=?
                ORDER BY checked_at DESC LIMIT 100
                """).param(code).query((rs,n)->{
                    Map<String,Object> item=new LinkedHashMap<>();
                    for(int i=1;i<=rs.getMetaData().getColumnCount();i++)
                        item.put(rs.getMetaData().getColumnLabel(i),rs.getObject(i));
                    return item;
                }).list();
    }

    private void persist(Result result) {
        jdbc.sql("""
                INSERT INTO provider_health_check(provider_code,status,latency_ms,levels_passed,message,checked_at)
                VALUES (?,?,?,?,?,?)
                """).params(result.code(),result.status(),result.latencyMs(),result.levelsPassed(),
                        result.message(),Timestamp.from(result.checkedAt())).update();
    }

    private Result latest(String code) {
        return jdbc.sql("""
                SELECT provider_code,status,latency_ms,levels_passed,message,checked_at
                FROM provider_health_check WHERE provider_code=?
                ORDER BY checked_at DESC LIMIT 1
                """).param(code).query((rs, n) -> new Result(rs.getString(1), rs.getString(2),
                        (Long) rs.getObject(3), rs.getInt(4), rs.getString(5),
                        rs.getTimestamp(6).toInstant())).optional().orElse(null);
    }

    private static String meta(ProviderRegistryService.Definition definition, Result result) {
        String kind = switch (definition.integration()) {
            case "OFFICIAL_PUBLIC_API" -> "API oficial pública";
            case "AUTHORIZED_PARTNERSHIP" -> "Parceria autorizada";
            case "AUTHORIZED_UNOFFICIAL_API" -> "API não oficial autorizada";
            default -> "API não oficial";
        };
        String languages = String.join(", ", definition.languages());
        if (result == null) return kind + " · " + languages + " · ainda não testada";
        return kind + " · " + languages + " · " + result.status()
                + (result.latencyMs() == null ? "" : " · " + result.latencyMs() + " ms");
    }

    private static String safeMessage(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
        String message = cause.getMessage();
        if (message == null || message.isBlank()) message = error.getClass().getSimpleName();
        return message.length() > 240 ? message.substring(0, 240) : message;
    }
}
