package com.nekoflow.catalog.authority;

import static com.nekoflow.catalog.authority.CatalogAuthorityPolicy.Actor.ANILIST;
import static com.nekoflow.catalog.authority.CatalogAuthorityPolicy.Entity.WORK;

import com.nekoflow.catalog.CanonicalEpisodeResolver;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Porta transacional inicial da autoridade do catálogo. */
@Service
public class CatalogAuthorityService {
    private final JdbcClient jdbc;
    private final CatalogAuthorityAuditService audit;
    private final CanonicalEpisodeResolver episodes;

    public CatalogAuthorityService(JdbcClient jdbc, CatalogAuthorityAuditService audit,
                                   CanonicalEpisodeResolver episodes) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.episodes = episodes;
    }

    public record MutationContext(CatalogAuthorityPolicy.Actor actor, Long actorId,
                                  UUID sourceProviderId) {
        public static MutationContext anilist(Long actorId) {
            return new MutationContext(ANILIST, actorId, null);
        }
    }

    public record AniListWorkPatch(String title, String synopsisFull, String synopsisSource,
                                   String synopsisLanguage, String banner, Integer popularity) {}

    public record PatchResult(List<String> appliedFields, Map<String, String> blockedFields) {}

    public record ProviderEpisodeRequest(CatalogAuthorityPolicy.Actor actor, long workId,
                                         int providerSeason, BigDecimal position,
                                         BigDecimal absoluteNumber, String title,
                                         Integer durationSeconds, String thumbnailUrl,
                                         String sourcePageUrl) {}

    public record ProviderSourceRequest(CatalogAuthorityPolicy.Actor actor, UUID providerId,
                                        UUID episodeId, String sourceType, String sourceUrl,
                                        String providerName, String language, String provenance,
                                        String label, int priority, String audioLanguage,
                                        Integer maxHeight, boolean reportsProgress) {}

    private record ExistingSource(UUID providerId, String providerName) {}

    public static final class ReviewRequiredException extends RuntimeException {
        public ReviewRequiredException(String message) { super(message); }
    }

    /** Resolve somente identidade já confirmada; o provedor nunca escolhe uma obra por similaridade. */
    public long resolveConfirmedProviderWork(CatalogAuthorityPolicy.Actor actor,
                                             String provider, String externalId) {
        String expected = providerCode(actor);
        if (!expected.equals(provider)) {
            audit.blocked(null, null, actor, WORK, externalId, "identity",
                    CatalogAuthorityPolicy.Decision.DENY_OWNERSHIP);
            throw new ReviewRequiredException("Provedor não possui o namespace de identidade informado.");
        }
        return jdbc.sql("""
                SELECT work_id FROM external_identifier
                WHERE provider=? AND external_id=? AND entity_scope='WORK' AND match_status='CONFIRMED'
                ORDER BY work_id LIMIT 1
                """).params(provider, externalId).query(Long.class).optional().orElseThrow(() -> {
            audit.blocked(null, null, actor, WORK, externalId, "identity",
                    CatalogAuthorityPolicy.Decision.DENY_SCOPE);
            return new ReviewRequiredException(
                    "Obra sem vínculo confirmado com " + provider + "; encaminhada para revisão.");
        });
    }

    /**
     * Resolve ou cria um episódio dentro de uma temporada que já pertence à organização editorial.
     * Nunca cria obra ou temporada e serializa concorrência pela identidade canônica do episódio.
     */
    @Transactional
    public UUID resolveOrCreateProviderEpisode(ProviderEpisodeRequest request) {
        if (request.actor() != CatalogAuthorityPolicy.Actor.SUSHI) {
            throw new ReviewRequiredException("Ator ainda não migrado para criação canônica de episódios.");
        }
        boolean absolute = request.absoluteNumber() != null
                && CanonicalEpisodeResolver.wholeNumber(request.absoluteNumber());
        String identity = absolute ? request.absoluteNumber().stripTrailingZeros().toPlainString()
                : request.providerSeason() + ":" + request.position().stripTrailingZeros().toPlainString();
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?,0))")
                .param("episode:" + request.workId() + ":" + identity)
                .query((rs, row) -> Boolean.TRUE).single();

        UUID episodeId = absolute
                ? episodes.byAbsolute(request.workId(), request.absoluteNumber()).orElse(null)
                : null;
        if (episodeId != null) {
            if (request.actor() == CatalogAuthorityPolicy.Actor.SUSHI) complementEpisode(episodeId, request);
            return episodeId;
        }

        UUID seasonId = absolute
                ? episodes.editorialSeason(request.workId(), request.absoluteNumber()).orElse(null)
                : null;
        if (seasonId == null) {
            seasonId = jdbc.sql("""
                    SELECT id FROM season WHERE work_id=? AND kind='SEASON' AND sort_position=?
                    ORDER BY id LIMIT 1
                    """).params(request.workId(), BigDecimal.valueOf(request.providerSeason()))
                    .query(UUID.class).optional().orElse(null);
        }
        if (seasonId == null) {
            audit.blocked(null, request.workId(), request.actor(), CatalogAuthorityPolicy.Entity.SEASON,
                    Long.toString(request.workId()), "episode_membership",
                    CatalogAuthorityPolicy.Decision.DENY_SCOPE);
            throw new ReviewRequiredException("Não há temporada editorial segura para o episódio "
                    + request.position() + ".");
        }
        UUID selectedSeason = seasonId;
        episodeId = jdbc.sql("""
                SELECT id FROM episode WHERE season_id=? AND sort_position=? ORDER BY id LIMIT 1
                """).params(selectedSeason, request.position()).query(UUID.class).optional().orElse(null);
        if (episodeId != null) {
            if (request.actor() == CatalogAuthorityPolicy.Actor.SUSHI) complementEpisode(episodeId, request);
            return episodeId;
        }

        UUID created = UUID.randomUUID();
        String title = limited(request.title(), 200);
        int changed = jdbc.sql("""
                INSERT INTO episode(id,season_id,title,display_number,sort_position,duration_seconds,
                                    availability,thumbnail_url,source_page_url,absolute_number)
                VALUES (?,?,?,?,?,?,'UNAVAILABLE',?,?,?)
                ON CONFLICT(season_id,sort_position) DO NOTHING
                """).params(created, selectedSeason, title,
                        display(request.position()), request.position(), request.durationSeconds(),
                        request.thumbnailUrl(), request.sourcePageUrl(),
                        request.absoluteNumber()).update();
        if (changed > 0) return created;
        return jdbc.sql("SELECT id FROM episode WHERE season_id=? AND sort_position=? ORDER BY id LIMIT 1")
                .params(selectedSeason, request.position()).query(UUID.class).optional()
                .orElseThrow(() -> new IllegalStateException("Concorrência não resolveu o episódio canônico."));
    }

    /** Upsert restrito ao media_provider persistido que pertence ao ator. */
    @Transactional
    public int upsertOwnedEpisodeSource(ProviderSourceRequest request) {
        requireProviderOwnership(request.actor(), request.providerId());
        ExistingSource existing = jdbc.sql("""
                SELECT provider_id,provider FROM episode_source
                WHERE episode_id=? AND source_type=? AND source_url=?
                """).params(request.episodeId(), request.sourceType(), request.sourceUrl())
                .query((rs, row) -> new ExistingSource(
                        rs.getObject("provider_id", UUID.class), rs.getString("provider")))
                .optional().orElse(null);
        boolean ownsExisting = existing == null
                || request.providerId().equals(existing.providerId())
                || (existing.providerId() == null && request.providerName().equals(existing.providerName()));
        if (!ownsExisting) {
            audit.blocked(null, workIdForEpisode(request.episodeId()), request.actor(),
                    CatalogAuthorityPolicy.Entity.EPISODE_SOURCE, request.episodeId().toString(),
                    "source_url", CatalogAuthorityPolicy.Decision.DENY_OWNERSHIP);
            throw new IllegalStateException("A fonte pertence a outro provedor.");
        }
        for (String field : List.of("source_url", "source_type", "enabled", "priority", "language",
                "audio_language", "label", "max_height", "provenance", "reports_progress")) {
            var decision = CatalogAuthorityPolicy.decide(request.actor(),
                    CatalogAuthorityPolicy.Entity.EPISODE_SOURCE, field, false, true);
            if (decision != CatalogAuthorityPolicy.Decision.ALLOW) {
                audit.blocked(null, workIdForEpisode(request.episodeId()), request.actor(),
                        CatalogAuthorityPolicy.Entity.EPISODE_SOURCE, request.episodeId().toString(),
                        field, decision);
                throw new IllegalStateException("Fonte recusada pela política de autoridade.");
            }
        }
        return jdbc.sql("""
                INSERT INTO episode_source(episode_id,source_type,source_url,provider,language,embed_allowed,
                                           enabled,provenance,reports_progress,provider_id,label,priority,
                                           audio_language,max_height)
                VALUES (?,?,?,?,?,?,TRUE,?,?,?,?,?,?,?)
                ON CONFLICT(episode_id,source_type,source_url) DO UPDATE SET
                  enabled=TRUE,provider_id=EXCLUDED.provider_id,label=EXCLUDED.label,
                  priority=EXCLUDED.priority,audio_language=EXCLUDED.audio_language,
                  language=EXCLUDED.language,reports_progress=EXCLUDED.reports_progress,
                  provenance=EXCLUDED.provenance,max_height=EXCLUDED.max_height,updated_at=now()
                WHERE (episode_source.enabled,episode_source.provider_id,episode_source.label,
                       episode_source.priority,episode_source.audio_language,episode_source.language,
                       episode_source.reports_progress,episode_source.provenance,episode_source.max_height,
                       episode_source.embed_allowed,episode_source.provider)
                  IS DISTINCT FROM
                      (TRUE,EXCLUDED.provider_id,EXCLUDED.label,EXCLUDED.priority,
                       EXCLUDED.audio_language,EXCLUDED.language,EXCLUDED.reports_progress,
                       EXCLUDED.provenance,EXCLUDED.max_height,EXCLUDED.embed_allowed,EXCLUDED.provider)
                """).params(request.episodeId(), request.sourceType(), request.sourceUrl(),
                        request.providerName(), request.language(), "EMBED".equals(request.sourceType()),
                        request.provenance(),
                        request.reportsProgress(), request.providerId(), request.label(), request.priority(),
                        request.audioLanguage(), request.maxHeight()).update();
    }

    @Transactional
    public void disableOwnedLegacySource(CatalogAuthorityPolicy.Actor actor, UUID providerId,
                                         UUID episodeId, String sourceType, String sourceUrl,
                                         String legacyProviderName) {
        requireProviderOwnership(actor, providerId);
        jdbc.sql("""
                UPDATE episode_source SET enabled=false,updated_at=now()
                WHERE episode_id=? AND source_type=? AND source_url=?
                  AND (provider_id=? OR (provider_id IS NULL AND provider=?))
                """).params(episodeId, sourceType, sourceUrl, providerId, legacyProviderName).update();
    }

    /** Desativa somente fontes do próprio provedor que deixaram de existir no inventário atual. */
    @Transactional
    public int disableOwnedEpisodeSourcesExcept(CatalogAuthorityPolicy.Actor actor, UUID providerId,
                                                UUID episodeId, List<String> retainedUrls) {
        requireProviderOwnership(actor, providerId);
        List<String> retained = retainedUrls == null ? List.of() : retainedUrls.stream()
                .filter(value -> value != null && !value.isBlank()).distinct().toList();
        if (retained.isEmpty()) {
            return jdbc.sql("""
                    UPDATE episode_source SET enabled=false,updated_at=now()
                    WHERE episode_id=? AND provider_id=? AND enabled
                    """).params(episodeId, providerId).update();
        }
        return jdbc.sql("""
                UPDATE episode_source SET enabled=false,updated_at=now()
                WHERE episode_id=:episode AND provider_id=:provider AND enabled
                  AND NOT (source_url = ANY(:retained))
                """).param("episode", episodeId).param("provider", providerId)
                .param("retained", retained.toArray(String[]::new)).update();
    }

    @Transactional
    public void recalculateEpisodeAvailability(UUID episodeId) {
        jdbc.sql("""
                WITH desired AS (
                  SELECT e.id,CASE WHEN EXISTS(
                    SELECT 1 FROM episode_source s WHERE s.episode_id=e.id AND s.enabled
                      AND (s.available_from IS NULL OR s.available_from<=now())
                      AND (s.available_until IS NULL OR s.available_until>now())
                  ) THEN 'STREAM' ELSE 'UNAVAILABLE' END AS availability
                  FROM episode e WHERE e.id=?
                )
                UPDATE episode e SET availability=d.availability
                FROM desired d WHERE e.id=d.id AND e.availability IS DISTINCT FROM d.availability
                """).param(episodeId).update();
    }

    @Transactional
    public void refreshWorkAvailability(long workId) {
        jdbc.sql("""
                WITH desired AS (
                  SELECT w.id,(
                    SELECT count(DISTINCT e.id) FROM season se JOIN episode e ON e.season_id=se.id
                    WHERE se.work_id=w.id AND EXISTS(
                        SELECT 1 FROM episode_source s WHERE s.episode_id=e.id AND s.enabled
                          AND (s.available_from IS NULL OR s.available_from<=now())
                          AND (s.available_until IS NULL OR s.available_until>now())
                    )
                  ) AS available_units FROM work w WHERE w.id=?
                )
                UPDATE work w SET available_units=d.available_units,updated_at=now()
                FROM desired d WHERE w.id=d.id AND w.available_units IS DISTINCT FROM d.available_units
                """).param(workId).update();
    }

    @Transactional
    public void addProviderAlias(CatalogAuthorityPolicy.Actor actor, long workId,
                                 String title, String language) {
        if (actor != CatalogAuthorityPolicy.Actor.SUSHI || title == null || title.isBlank()) return;
        jdbc.sql("""
                INSERT INTO work_title(work_id,title,title_norm,title_type,language)
                VALUES (?,?,lower(?),'ALIAS',?) ON CONFLICT DO NOTHING
                """).params(workId, limited(title, 300), limited(title, 300), language).update();
    }

    @Transactional
    public boolean applyMaintenanceTitle(long workId, String title) {
        MutationContext context = new MutationContext(
                CatalogAuthorityPolicy.Actor.CATALOG_MAINTENANCE, null, null);
        CatalogAuthorityPolicy.Decision decision = decide(
                context, WORK, Long.toString(workId), "title", null);
        if (decision == CatalogAuthorityPolicy.Decision.ALLOW) {
            updateWorkField(workId, "title", title);
            return true;
        }
        audit.blocked(null, workId, context.actor(), WORK, Long.toString(workId), "title", decision);
        return false;
    }

    public CatalogAuthorityPolicy.Decision decide(MutationContext context,
                                                   CatalogAuthorityPolicy.Entity entity,
                                                   String entityId, String field,
                                                   UUID persistedProviderId) {
        boolean locked = entity != CatalogAuthorityPolicy.Entity.EPISODE_SOURCE
                && isLocked(entity, entityId, field);
        boolean owner = context.sourceProviderId() != null
                && context.sourceProviderId().equals(persistedProviderId);
        return CatalogAuthorityPolicy.decide(context.actor(), entity, field, locked, owner);
    }

    @Transactional
    public PatchResult applyAniListWorkPatch(long workId, Long actorId, AniListWorkPatch patch) {
        Map<String, Object> current = jdbc.sql("""
                SELECT title,synopsis_full,synopsis_source,synopsis_language,banner,popularity
                FROM work WHERE id=?
                """).param(workId).query().singleRow();
        Map<String, Object> candidates = new LinkedHashMap<>();
        put(candidates, "title", patch.title());
        if (current.get("synopsis_full") == null) {
            put(candidates, "synopsis_full", patch.synopsisFull());
            put(candidates, "synopsis_source", patch.synopsisSource());
            put(candidates, "synopsis_language", patch.synopsisLanguage());
        }
        if (current.get("banner") == null) put(candidates, "banner", patch.banner());
        if (current.get("popularity") == null) put(candidates, "popularity", patch.popularity());

        List<String> applied = new ArrayList<>();
        Map<String, String> blocked = new LinkedHashMap<>();
        MutationContext context = MutationContext.anilist(actorId);
        for (Map.Entry<String, Object> candidate : candidates.entrySet()) {
            String field = candidate.getKey();
            CatalogAuthorityPolicy.Decision decision = decide(context, WORK, Long.toString(workId), field, null);
            if (decision == CatalogAuthorityPolicy.Decision.ALLOW) {
                updateWorkField(workId, field, candidate.getValue());
                applied.add(field);
            } else {
                blocked.put(field, decision.name());
                audit.blocked(actorId, workId, context.actor(), WORK, Long.toString(workId), field, decision);
            }
        }
        jdbc.sql("UPDATE work SET anilist_synced_at=now(),updated_at=now() WHERE id=?")
                .param(workId).update();
        return new PatchResult(List.copyOf(applied), Map.copyOf(blocked));
    }

    @Transactional
    public void lock(CatalogAuthorityPolicy.Entity entity, String entityId, String field,
                     long actorId, String reason) {
        requireLockable(entity, field);
        if (reason == null || reason.isBlank()) throw new IllegalArgumentException("O motivo do lock é obrigatório");
        requireEntity(entity, entityId);
        jdbc.sql("""
                INSERT INTO catalog_field_lock(entity_type,entity_id,field_name,locked_by,reason)
                VALUES (?,?,?,?,?)
                ON CONFLICT(entity_type,entity_id,field_name) DO UPDATE SET
                    locked_by=EXCLUDED.locked_by,reason=EXCLUDED.reason,updated_at=now()
                """).params(entity.name(), entityId, field, actorId, reason.strip()).update();
        auditEvent(actorId, workId(entity, entityId), "CATALOG_FIELD_LOCKED", entity, entityId, field);
    }

    @Transactional
    public boolean unlock(CatalogAuthorityPolicy.Entity entity, String entityId, String field, long actorId) {
        requireLockable(entity, field);
        requireEntity(entity, entityId);
        int changed = jdbc.sql("DELETE FROM catalog_field_lock WHERE entity_type=? AND entity_id=? AND field_name=?")
                .params(entity.name(), entityId, field).update();
        if (changed > 0) auditEvent(actorId, workId(entity, entityId), "CATALOG_FIELD_UNLOCKED", entity, entityId, field);
        return changed > 0;
    }

    public List<Map<String, Object>> locks(String entityType, String entityId) {
        String type = entityType == null ? "" : entityType.strip().toUpperCase();
        String id = entityId == null ? "" : entityId.strip();
        return jdbc.sql("""
                SELECT entity_type,entity_id,field_name,locked_by,reason,created_at,updated_at
                FROM catalog_field_lock
                WHERE (:type='' OR entity_type=:type) AND (:id='' OR entity_id=:id)
                ORDER BY entity_type,entity_id,field_name
                """).param("type", type).param("id", id).query().listOfRows();
    }

    private boolean isLocked(CatalogAuthorityPolicy.Entity entity, String entityId, String field) {
        return jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM catalog_field_lock
                  WHERE entity_type=? AND entity_id=? AND field_name=?)
                """).params(entity.name(), entityId, field).query(Boolean.class).single();
    }

    private void requireLockable(CatalogAuthorityPolicy.Entity entity, String field) {
        if (entity == CatalogAuthorityPolicy.Entity.EPISODE_SOURCE
                || CatalogAuthorityPolicy.decide(CatalogAuthorityPolicy.Actor.NEKOFLOW_EDITOR,
                entity, field, false, true) != CatalogAuthorityPolicy.Decision.ALLOW) {
            throw new IllegalArgumentException("Campo não pode receber lock editorial: " + entity + "." + field);
        }
    }

    private void requireEntity(CatalogAuthorityPolicy.Entity entity, String entityId) {
        String sql = switch (entity) {
            case WORK -> "SELECT EXISTS(SELECT 1 FROM work WHERE id=CAST(? AS bigint))";
            case SEASON -> "SELECT EXISTS(SELECT 1 FROM season WHERE id=CAST(? AS uuid))";
            case EPISODE -> "SELECT EXISTS(SELECT 1 FROM episode WHERE id=CAST(? AS uuid))";
            case EPISODE_SOURCE -> throw new IllegalArgumentException("Fonte não aceita lock editorial");
        };
        boolean exists;
        try {
            exists = jdbc.sql(sql).param(entityId).query(Boolean.class).single();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Identificador de entidade inválido", e);
        }
        if (!exists) throw new IllegalArgumentException("Entidade não encontrada");
    }

    private Long workId(CatalogAuthorityPolicy.Entity entity, String entityId) {
        return switch (entity) {
            case WORK -> Long.valueOf(entityId);
            case SEASON -> jdbc.sql("SELECT work_id FROM season WHERE id=CAST(? AS uuid)")
                    .param(entityId).query(Long.class).single();
            case EPISODE -> jdbc.sql("""
                    SELECT se.work_id FROM episode e JOIN season se ON se.id=e.season_id
                    WHERE e.id=CAST(? AS uuid)
                    """).param(entityId).query(Long.class).single();
            case EPISODE_SOURCE -> null;
        };
    }

    private Long workIdForEpisode(UUID episodeId) {
        return jdbc.sql("""
                SELECT se.work_id FROM episode e JOIN season se ON se.id=e.season_id WHERE e.id=?
                """).param(episodeId).query(Long.class).optional().orElse(null);
    }

    private void complementEpisode(UUID episodeId, ProviderEpisodeRequest request) {
        Map<String, Object> current = jdbc.sql("""
                SELECT title,duration_seconds,thumbnail_url,source_page_url FROM episode WHERE id=?
                """).param(episodeId).query().singleRow();
        String currentTitle = (String) current.get("title");
        if (genericTitle(currentTitle) && !genericTitle(request.title())
                && !isLocked(CatalogAuthorityPolicy.Entity.EPISODE, episodeId.toString(), "title")) {
            jdbc.sql("UPDATE episode SET title=? WHERE id=?")
                    .params(limited(request.title(), 200), episodeId).update();
        }
        jdbc.sql("""
                UPDATE episode SET duration_seconds=COALESCE(duration_seconds,?),
                    thumbnail_url=COALESCE(thumbnail_url,?),source_page_url=COALESCE(source_page_url,?)
                WHERE id=?
                """).params(request.durationSeconds(), request.thumbnailUrl(),
                        request.sourcePageUrl(), episodeId).update();
    }

    private void requireProviderOwnership(CatalogAuthorityPolicy.Actor actor, UUID providerId) {
        String registry = switch (actor) {
            case SUSHI -> "sushi-animes";
            case HIANIME -> "hianime";
            default -> null;
        };
        boolean owns = registry != null && jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM media_provider WHERE id=? AND registry_code=?)
                """).params(providerId, registry).query(Boolean.class).single();
        if (!owns) throw new IllegalArgumentException("Ator não possui o media_provider informado.");
    }

    private static String providerCode(CatalogAuthorityPolicy.Actor actor) {
        return switch (actor) {
            case SUSHI -> "SUSHI_ANIMES";
            case HIANIME -> "HIANIME";
            default -> throw new IllegalArgumentException("Ator não é um provedor de catálogo.");
        };
    }

    private static boolean genericTitle(String title) {
        return title == null || title.isBlank()
                || title.matches("(?i)^(episode|epis[oó]dio|ep\\.?|t\\d+ ep)\\s*[ -]?\\d+(?:\\.\\d+)?$");
    }

    private static String display(BigDecimal position) {
        return position == null ? "" : position.stripTrailingZeros().toPlainString();
    }

    private static String limited(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    private void auditEvent(long actorId, Long workId, String action,
                            CatalogAuthorityPolicy.Entity entity, String entityId, String field) {
        jdbc.sql("""
                INSERT INTO catalog_audit_event(actor_id,work_id,action,after_data)
                VALUES (?,?,?,jsonb_build_object('entityType',?,'entityId',?,'field',?))
                """).params(actorId, workId, action, entity.name(), entityId, field).update();
    }

    private void updateWorkField(long workId, String field, Object value) {
        if (!SetHolder.ANILIST_COLUMNS.contains(field)) throw new IllegalArgumentException("Campo AniList inválido");
        jdbc.sql("UPDATE work SET " + field + "=?,updated_at=now() WHERE id=?")
                .params(value, workId).update();
    }

    private static void put(Map<String, Object> out, String field, Object value) {
        if (value != null) out.put(field, value);
    }

    private static final class SetHolder {
        private static final java.util.Set<String> ANILIST_COLUMNS = java.util.Set.of(
                "title", "synopsis_full", "synopsis_source", "synopsis_language", "banner", "popularity");
    }
}
