package com.nekoflow.catalog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Busca e Explorar no banco: filtra, ordena e pagina no SQL e devolve só os cards
 * da página, em vez de entregar o catálogo inteiro para o navegador filtrar.
 */
@Service
public class CatalogExploreService {

    /** Rótulos do Explorar → gêneros/tags do AniList gravados em work_genre/work_tag. */
    static final Map<String, List<String>> GENRES = Map.ofEntries(
            Map.entry("Ação", List.of("Action")), Map.entry("Aventura", List.of("Adventure")),
            Map.entry("Comédia", List.of("Comedy")), Map.entry("Drama", List.of("Drama")),
            Map.entry("Fantasia", List.of("Fantasy")), Map.entry("Romance", List.of("Romance")),
            Map.entry("Mistério", List.of("Mystery")), Map.entry("Terror", List.of("Horror")),
            Map.entry("Ficção científica", List.of("Sci-Fi")), Map.entry("Sobrenatural", List.of("Supernatural")),
            Map.entry("Psicológico", List.of("Psychological")), Map.entry("Cotidiano", List.of("Slice of Life")),
            Map.entry("Esportes", List.of("Sports")), Map.entry("Suspense", List.of("Thriller")),
            Map.entry("Isekai", List.of("Isekai")), Map.entry("Reencarnação", List.of("Reincarnation")),
            Map.entry("Viagem no tempo", List.of("Time Manipulation", "Time Travel")),
            Map.entry("Escola", List.of("School", "School Life")),
            Map.entry("Artes marciais", List.of("Martial Arts")), Map.entry("Dungeons", List.of("Dungeon")),
            Map.entry("Vingança", List.of("Revenge")), Map.entry("Sobrevivência", List.of("Survival")),
            Map.entry("Magia", List.of("Magic")));

    static final Map<String, String> KINDS = Map.of(
            "animes", "w.kind = 'anime'", "filmes", "w.kind = 'filme'", "mangas", "w.kind = 'manga'",
            "manhwas", "w.kind = 'manhwa'", "webtoons", "w.webtoon");

    private static final String SCORE = "(SELECT (s.payload->>'averageScore')::int FROM work_anilist_snapshot s WHERE s.work_id = w.id)";

    public record Query(String q, String kind, List<String> genres, List<String> themes, String status,
                        String origin, Integer yearFrom, Integer yearTo, Integer minScore, boolean vertical,
                        String dub, String lang, Integer epMin, Integer epMax, String sort, int page, int size) {}

    private final JdbcClient jdbc;
    private final LanguageAvailabilityService languages;

    public CatalogExploreService(JdbcClient jdbc, LanguageAvailabilityService languages) {
        this.jdbc = jdbc;
        this.languages = languages;
    }

    public Map<String, Object> explore(Query query) {
        Map<String, Object> params = new LinkedHashMap<>();
        String term = query.q() == null ? "" : query.q().trim();
        boolean searching = !term.isEmpty();
        List<String> where = new ArrayList<>(List.of("w.visibility = 'PUBLISHED'", "w.merged_into_id IS NULL"));
        if (searching) {
            params.put("q", term);
            where.add("m.work_id IS NOT NULL");
        }
        // Vitrine no idioma do site: obra sem informação de idioma continua aparecendo.
        if (query.lang() != null && !searching) {
            params.put("lang", query.lang());
            where.add("""
                    (NOT EXISTS (SELECT 1 FROM work_language_availability a WHERE a.work_id = w.id)
                     OR EXISTS (SELECT 1 FROM work_language_availability a WHERE a.work_id = w.id AND a.lang = :lang))""");
        }
        tagFilter(where, params, "g", query.genres());
        tagFilter(where, params, "t", query.themes());
        if (query.status() != null) { params.put("status", query.status()); where.add("w.airing_status = :status"); }
        if (query.origin() != null) { params.put("origin", query.origin()); where.add("w.origin_country = :origin"); }
        if (query.yearFrom() != null) { params.put("yearFrom", query.yearFrom()); where.add("w.year >= :yearFrom"); }
        if (query.yearTo() != null) { params.put("yearTo", query.yearTo()); where.add("w.year <= :yearTo"); }
        if (query.minScore() != null) { params.put("minScore", query.minScore()); where.add(SCORE + " >= :minScore"); }
        if (query.vertical()) where.add("(w.media_family <> 'READING' OR w.webtoon)");
        if (query.dub() != null) {
            params.put("dub", query.dub());
            where.add("""
                    EXISTS (SELECT 1 FROM work_language_availability a
                      WHERE a.work_id = w.id AND a.lang = :dub AND a.dub_units > 0)""");
        }
        if (query.epMin() != null) { params.put("epMin", query.epMin()); where.add("(w.kind <> 'anime' OR w.total_units >= :epMin)"); }
        if (query.epMax() != null) { params.put("epMax", query.epMax()); where.add("(w.kind <> 'anime' OR w.total_units <= :epMax)"); }

        String from = "FROM work w" + (searching ? " LEFT JOIN matches m ON m.work_id = w.id" : "");
        String with = searching ? matchesCte() : "";
        String base = String.join(" AND ", where);
        String kindFilter = KINDS.get(query.kind());

        Map<String, Object> counts = jdbc.sql(with + "SELECT count(*) AS todos, "
                        + "count(*) FILTER (WHERE " + KINDS.get("animes") + ") AS animes, "
                        + "count(*) FILTER (WHERE " + KINDS.get("filmes") + ") AS filmes, "
                        + "count(*) FILTER (WHERE " + KINDS.get("mangas") + ") AS mangas, "
                        + "count(*) FILTER (WHERE " + KINDS.get("manhwas") + ") AS manhwas, "
                        + "count(*) FILTER (WHERE " + KINDS.get("webtoons") + ") AS webtoons "
                        + from + " WHERE " + base)
                .params(params).query((rs, n) -> {
                    Map<String, Object> c = new LinkedHashMap<>();
                    for (String k : List.of("todos", "animes", "filmes", "mangas", "manhwas", "webtoons"))
                        c.put(k, rs.getLong(k));
                    return c;
                }).single();

        int size = Math.max(1, Math.min(query.size(), 60));
        int page = Math.max(0, query.page());
        params.put("limit", size);
        params.put("offset", (long) page * size);
        String listWhere = base + (kindFilter == null ? "" : " AND " + kindFilter);
        List<Map<String, Object>> items = jdbc.sql(with + "SELECT w.*, " + SCORE + " AS score, "
                        + "(SELECT s.payload #>> '{studios,nodes,0,name}' FROM work_anilist_snapshot s WHERE s.work_id = w.id) AS studio "
                        + from + " WHERE " + listWhere + " ORDER BY " + order(query.sort(), searching)
                        + " LIMIT :limit OFFSET :offset")
                .params(params).query((rs, n) -> card(WorkRepository.map(rs, n), rs)).list();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("total", kindFilter == null ? counts.get("todos") : counts.get(query.kind()));
        out.put("counts", counts);
        out.put("page", page);
        out.put("size", size);
        return out;
    }

    /**
     * Relevância igual à do Header: título principal começando pelo termo vale mais que
     * palavra no meio, que vale mais que título alternativo.
     */
    private static String matchesCte() {
        return """
                WITH term AS (SELECT nk_search_norm(:q) AS q),
                matches AS (
                  SELECT t.work_id, max(CASE
                      WHEN t.title_type = 'PRIMARY' AND t.search_norm LIKE term.q || '%' THEN 100
                      WHEN t.title_type = 'PRIMARY' AND (' ' || t.search_norm) LIKE '% ' || term.q || '%' THEN 70
                      WHEN t.search_norm LIKE term.q || '%' THEN 55
                      WHEN (' ' || t.search_norm) LIKE '% ' || term.q || '%' THEN 40
                      ELSE 25 END) AS relevance
                  FROM work_title t, term
                  WHERE term.q <> '' AND t.search_norm LIKE '%' || term.q || '%'
                  GROUP BY t.work_id)
                """;
    }

    static String order(String sort, boolean searching) {
        String popularity = "w.popularity DESC NULLS LAST, w.id";
        return switch (sort == null ? "pop" : sort) {
            case "score" -> SCORE + " DESC NULLS LAST, " + popularity;
            case "recent" -> "w.year DESC NULLS LAST, " + popularity;
            case "az" -> "w.title, w.id";
            default -> searching ? "m.relevance + log(greatest(coalesce(w.popularity, 1), 1)) DESC, w.id" : popularity;
        };
    }

    private static void tagFilter(List<String> where, Map<String, Object> params, String prefix, List<String> labels) {
        if (labels == null) return;
        int i = 0;
        for (String label : labels) {
            // Nome do AniList (inglês) e o próprio rótulo, para gêneros cadastrados em português.
            List<String> names = new ArrayList<>(GENRES.getOrDefault(label, List.of()));
            names.add(label);
            String key = prefix + i++;
            params.put(key, names);
            where.add("(EXISTS (SELECT 1 FROM work_genre wg JOIN genre g ON g.id = wg.genre_id "
                    + "WHERE wg.work_id = w.id AND g.name IN (:" + key + ")) "
                    + "OR EXISTS (SELECT 1 FROM work_tag wt JOIN tag tg ON tg.id = wt.tag_id "
                    + "WHERE wt.work_id = w.id AND tg.name IN (:" + key + ")))");
        }
    }

    private Map<String, Object> card(Work w, java.sql.ResultSet rs) throws java.sql.SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", w.id());
        m.put("title", w.title());
        m.put("alt", w.altTitles());
        m.put("cover", w.cover());
        m.put("banner", w.banner());
        m.put("kind", w.kind());
        m.put("webtoon", w.webtoon());
        m.put("year", w.year());
        m.put("eps", "anime".equals(w.kind()) ? w.totalUnits() : null);
        m.put("ch", w.isAnimation() ? null : w.totalUnits());
        m.put("pop", w.popularity() == null ? 1 : w.popularity());
        m.put("status", w.airingStatus());
        m.put("href", w.href());
        m.put("score", rs.getObject("score"));
        m.put("studio", rs.getString("studio"));
        m.put("origin", rs.getString("origin_country"));
        m.put("langs", languages.of(w.id()));
        return m;
    }
}
