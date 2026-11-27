package com.nekoflow.catalog.authority;

import java.util.Objects;
import java.util.Set;

/** Matriz pura de autoridade. SQL estrutural deve ser roteado pelo serviço correspondente. */
public final class CatalogAuthorityPolicy {
    public enum Actor { ANILIST, NEKOFLOW_EDITOR, CATALOG_MAINTENANCE, SUSHI, HIANIME, AVAILABILITY_SERVICE }
    public enum Entity { WORK, SEASON, EPISODE, EPISODE_SOURCE }
    public enum Decision { ALLOW, DENY_SCOPE, DENY_LOCK, DENY_OWNERSHIP, DENY_UNKNOWN_FIELD }

    private static final Set<String> ANILIST_WORK_FIELDS = Set.of(
            "title", "synopsis_full", "synopsis_source", "synopsis_language", "banner",
            "cover", "year", "work_format", "airing_status", "story_status", "popularity");
    private static final Set<String> EDITORIAL_WORK_FIELDS = Set.of(
            "title", "synopsis_short", "synopsis_full", "banner", "cover", "year",
            "work_format", "airing_status", "story_status", "popularity", "visibility",
            "slug", "origin_country");
    private static final Set<String> EDITORIAL_SEASON_FIELDS = Set.of(
            "title", "display_number", "sort_position", "kind", "first_absolute",
            "last_absolute", "visibility", "release_date", "poster_url");
    private static final Set<String> EDITORIAL_EPISODE_FIELDS = Set.of(
            "title", "display_number", "sort_position", "absolute_number", "season_id",
            "synopsis", "original_air_date", "duration_seconds");
    private static final Set<String> PROVIDER_SOURCE_FIELDS = Set.of(
            "source_url", "enabled", "priority", "language", "audio_language",
            "source_type", "label", "max_height", "provenance", "reports_progress", "updated_at");

    private CatalogAuthorityPolicy() {}

    public static Decision decide(Actor actor, Entity entity, String field,
                                  boolean editorialLock, boolean sameProviderOwner) {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(field, "field");
        if (entity == Entity.EPISODE_SOURCE) {
            if (actor == Actor.NEKOFLOW_EDITOR) return Decision.ALLOW;
            if (actor == Actor.SUSHI || actor == Actor.HIANIME) {
                if (!PROVIDER_SOURCE_FIELDS.contains(field)) return Decision.DENY_UNKNOWN_FIELD;
                return sameProviderOwner ? Decision.ALLOW : Decision.DENY_OWNERSHIP;
            }
            return Decision.DENY_SCOPE;
        }
        if (actor == Actor.NEKOFLOW_EDITOR) {
            boolean known = switch (entity) {
                case WORK -> EDITORIAL_WORK_FIELDS.contains(field);
                case SEASON -> EDITORIAL_SEASON_FIELDS.contains(field);
                case EPISODE -> EDITORIAL_EPISODE_FIELDS.contains(field);
                case EPISODE_SOURCE -> false;
            };
            return known ? Decision.ALLOW : Decision.DENY_UNKNOWN_FIELD;
        }
        if (actor == Actor.ANILIST && entity == Entity.WORK) {
            if (!ANILIST_WORK_FIELDS.contains(field)) return Decision.DENY_SCOPE;
            return editorialLock ? Decision.DENY_LOCK : Decision.ALLOW;
        }
        if (actor == Actor.CATALOG_MAINTENANCE && entity == Entity.WORK && field.equals("title")) {
            return editorialLock ? Decision.DENY_LOCK : Decision.ALLOW;
        }
        if (actor == Actor.AVAILABILITY_SERVICE && entity == Entity.EPISODE
                && field.equals("availability")) return Decision.ALLOW;
        return Decision.DENY_SCOPE;
    }
}
