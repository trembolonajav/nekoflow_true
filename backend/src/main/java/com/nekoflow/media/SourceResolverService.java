package com.nekoflow.media;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Seleção única e determinística de fontes de vídeo e leitura. */
@Service
public class SourceResolverService {
    private final JdbcClient jdbc;
    private final PlaybackService playback;
    private final ReaderService reader;

    public SourceResolverService(JdbcClient jdbc, PlaybackService playback, ReaderService reader) {
        this.jdbc = jdbc;
        this.playback = playback;
        this.reader = reader;
    }

    public Map<String, Object> episode(UUID episodeId, String audioLanguage, String subtitleLanguage,
                                       UUID preferredSourceId, String preferredProvider) {
        Map<String, Object> payload = playback.playback(episodeId);
        List<Map<String, Object>> all = maps(payload.get("sources"));
        String audio = language(audioLanguage);
        String subtitle = language(subtitleLanguage);
        List<Map<String, Object>> matching = all.stream()
                .filter(source -> audio == null || strings(source.get("audioLanguages")).contains(audio))
                .filter(source -> subtitle == null || strings(source.get("subtitleLanguages")).contains(subtitle))
                .sorted(Comparator
                        .comparingInt((Map<String, Object> source) -> healthRank(source))
                        .thenComparingInt(source -> preferredSourceId != null
                                && preferredSourceId.toString().equals(String.valueOf(source.get("id"))) ? 0 : 1)
                        .thenComparingInt(source -> preferredProvider != null
                                && preferredProvider.equals(source.get("providerCode")) ? 0 : 1)
                        .thenComparingInt(SourceResolverService::priority))
                .toList();
        Map<String, Object> version = PlaybackService.map("audioLanguage", audio, "subtitleLanguage", subtitle);
        if (matching.isEmpty()) {
            return PlaybackService.map("kind", "EPISODE", "status", "UNAVAILABLE", "episodeId", episodeId,
                    "version", version, "preservedVersion", true, "reason", "NO_SOURCE_FOR_VERSION",
                    "alternatives", 0);
        }
        Map<String, Object> selected = matching.get(0);
        String mode = Boolean.TRUE.equals(selected.get("playsInPlayer")) ? "INTERNAL_PLAYER"
                : selected.get("embedUrl") != null ? "EMBED" : "EXTERNAL_LINK";
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kind", "EPISODE");
        out.put("status", "RESOLVED");
        out.put("episodeId", episodeId);
        out.put("version", version);
        out.put("preservedVersion", true);
        out.put("mode", mode);
        out.put("source", selected);
        out.put("alternatives", matching.size() - 1);
        if ("INTERNAL_PLAYER".equals(mode)) {
            out.put("accessHref", "/api/v1/episodes/" + episodeId + "/playback/sources/"
                    + selected.get("id") + "/access");
        }
        return out;
    }

    public Map<String, Object> chapter(UUID chapterId, UUID editionId, String language,
                                       String preferredProvider) {
        ReaderService.ChapterRow chapter = reader.chapter(chapterId, editionId);
        String requestedLanguage = language(language);
        String editionLanguage = language(chapter.language());
        if (requestedLanguage != null && !requestedLanguage.equals(editionLanguage)) {
            return PlaybackService.map("kind", "CHAPTER", "status", "UNAVAILABLE", "chapterId", chapterId,
                    "editionId", editionId, "editionLanguage", editionLanguage, "preservedEdition", true,
                    "reason", "EDITION_LANGUAGE_MISMATCH");
        }
        boolean publishedImport = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM chapter_import i JOIN chapter_page page ON page.import_id=i.id
                    LEFT JOIN media_provider mp ON mp.id=page.provider_id
                    LEFT JOIN provider_registry provider ON provider.code=mp.registry_code
                    WHERE i.chapter_id=? AND i.edition_id=? AND i.status='PUBLISHED'
                      AND page.status='AVAILABLE'
                      AND (page.storage='LOCAL' OR (mp.enabled AND COALESCE(provider.enabled,true))))
                """).params(chapterId, editionId).query(Boolean.class).single();
        if (publishedImport) {
            return internalChapter(chapterId, editionId, editionLanguage, "PUBLISHED_IMPORT", null, 0);
        }

        List<ChapterSource> sources = jdbc.sql("""
                SELECT s.id,s.source_type,s.source_url,s.provider,s.language,s.registry_code,s.priority,
                       COALESCE(p.editorial_priority,100),COALESCE(h.status,'UNKNOWN'),
                       COALESCE('INTERNAL_READER'=ANY(p.capabilities),false)
                FROM chapter_source s
                LEFT JOIN provider_registry p ON p.code=s.registry_code
                LEFT JOIN LATERAL (
                    SELECT status FROM provider_health_check WHERE provider_code=s.registry_code
                    ORDER BY checked_at DESC LIMIT 1
                ) h ON true
                WHERE s.chapter_id=? AND s.enabled
                  AND (s.available_from IS NULL OR s.available_from<=now())
                  AND (s.available_until IS NULL OR s.available_until>now())
                  AND (p.code IS NULL OR p.enabled)
                ORDER BY COALESCE(p.editorial_priority,100),s.priority,s.created_at DESC
                """).param(chapterId).query((rs, n) -> new ChapterSource(rs.getObject(1, UUID.class),
                        rs.getString(2), rs.getString(3), rs.getString(4), language(rs.getString(5)),
                        rs.getString(6), rs.getInt(7), rs.getInt(8), rs.getString(9), rs.getBoolean(10))).list();
        List<ChapterSource> matching = sources.stream()
                .filter(source -> requestedLanguage == null || requestedLanguage.equals(source.language()))
                .filter(source -> !"UNAVAILABLE".equals(source.health()))
                .filter(source -> isHttps(source.url()))
                .sorted(Comparator.comparingInt((ChapterSource source) -> healthRank(source))
                        .thenComparingInt(source -> preferredProvider != null
                                && preferredProvider.equals(source.registryCode()) ? 0 : 1)
                        .thenComparingInt(ChapterSource::providerPriority)
                        .thenComparingInt(ChapterSource::priority))
                .toList();
        if (matching.isEmpty()) {
            return PlaybackService.map("kind", "CHAPTER", "status", "UNAVAILABLE", "chapterId", chapterId,
                    "editionId", editionId, "editionLanguage", editionLanguage, "preservedEdition", true,
                    "reason", "NO_SOURCE_FOR_EDITION");
        }
        ChapterSource selected = matching.get(0);
        if (selected.internalReader()) {
            return internalChapter(chapterId, editionId, editionLanguage, "PROVIDER_READER", selected,
                    matching.size() - 1);
        }
        return PlaybackService.map("kind", "CHAPTER", "status", "RESOLVED", "chapterId", chapterId,
                "editionId", editionId, "editionLanguage", editionLanguage, "preservedEdition", true,
                "mode", "EXTERNAL_LINK", "source", selected.view(), "externalUrl", selected.url(),
                "alternatives", matching.size() - 1);
    }

    private static Map<String, Object> internalChapter(UUID chapterId, UUID editionId, String language,
            String origin, ChapterSource source, int alternatives) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kind", "CHAPTER");
        out.put("status", "RESOLVED");
        out.put("chapterId", chapterId);
        out.put("editionId", editionId);
        out.put("editionLanguage", language);
        out.put("preservedEdition", true);
        out.put("mode", "INTERNAL_READER");
        out.put("origin", origin);
        if (source != null) out.put("source", source.view());
        out.put("manifestHref", "/api/v1/chapters/" + chapterId + "/editions/" + editionId + "/manifest");
        out.put("alternatives", alternatives);
        return out;
    }

    private record ChapterSource(UUID id, String type, String url, String provider, String language,
                                 String registryCode, int priority, int providerPriority, String health,
                                 boolean internalReader) {
        Map<String, Object> view() {
            return PlaybackService.map("id", id, "type", type, "provider", provider,
                    "providerCode", registryCode, "language", language, "priority", priority,
                    "providerPriority", providerPriority, "health", health);
        }
    }

    private static int healthRank(ChapterSource source) {
        return switch (source.health()) {
            case "UNAVAILABLE" -> 3;
            case "DEGRADED" -> 1;
            default -> 0;
        };
    }

    private static int healthRank(Map<String, Object> source) {
        Object value = source.get("healthRank");
        return value instanceof Number number ? number.intValue() : 0;
    }

    private static int priority(Map<String, Object> source) {
        Object value = source.get("priority");
        return value instanceof Number number ? number.intValue() : Integer.MAX_VALUE;
    }

    private static String language(String value) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim().replace('_', '-');
        String[] parts = normalized.split("-", 2);
        return parts.length == 1 ? parts[0].toLowerCase(Locale.ROOT)
                : parts[0].toLowerCase(Locale.ROOT) + "-" + parts[1].toUpperCase(Locale.ROOT);
    }

    private static boolean isHttps(String value) {
        try {
            URI uri = URI.create(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getRawUserInfo() == null;
        } catch (RuntimeException error) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Object value) {
        return value instanceof List<?> list ? (List<Map<String, Object>>) list : new ArrayList<>();
    }

    private static List<String> strings(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        return list.stream().filter(Objects::nonNull).map(String::valueOf).map(SourceResolverService::language).toList();
    }
}
