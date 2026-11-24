package com.nekoflow.catalog;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Antes de um provedor criar um episódio, procura o episódio canônico que já existe
 * na série (docs/catalogo-modelo-temporadas.md). O provedor só acrescenta fontes; a
 * organização em temporadas é do NekoFlow, não da numeração de cada provedor.
 */
@Service
public class CanonicalEpisodeResolver {

    /** Como o provedor numera os episódios de uma temporada dele. */
    public enum Numbering { ABSOLUTE, LOCAL }

    private final JdbcClient jdbc;

    public CanonicalEpisodeResolver(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * A primeira temporada do provedor, ou uma que não recomeça em 1, usa numeração
     * contínua (One Piece "Temporada 4" = 92–130). Recomeçar em 1 é numeração local
     * (Black Clover "Temporada 2" = 1–9).
     */
    public static Numbering numbering(int providerSeason, BigDecimal firstNumberOfSeason) {
        if (providerSeason <= 1 || firstNumberOfSeason == null) return Numbering.ABSOLUTE;
        return firstNumberOfSeason.compareTo(BigDecimal.ONE) > 0 ? Numbering.ABSOLUTE : Numbering.LOCAL;
    }

    public static boolean wholeNumber(BigDecimal number) {
        return number != null && number.signum() > 0 && number.stripTrailingZeros().scale() <= 0;
    }

    /**
     * Episódio da série com esse número absoluto. Se houver cópias (One Piece antes do
     * P0-2), fica sempre a da temporada mais antiga, para nunca espalhar fontes.
     */
    public Optional<UUID> byAbsolute(long workId, BigDecimal number) {
        if (!wholeNumber(number)) return Optional.empty();
        return jdbc.sql("""
                SELECT e.id FROM episode e JOIN season se ON se.id = e.season_id
                WHERE se.work_id = ? AND se.kind = 'SEASON' AND e.absolute_number = ?
                ORDER BY se.sort_position, e.id LIMIT 1""")
                .params(workId, number).query(UUID.class).optional();
    }

    /**
     * Temporada editorial cuja faixa absoluta contém o episódio (One Piece "Temporada 2
     * (Alabasta)" = 62–135; a última faixa pode ficar aberta para os episódios novos).
     * Quando a obra tem faixas, elas valem mais que a temporada que o provedor sugere.
     */
    public Optional<UUID> editorialSeason(long workId, BigDecimal absolute) {
        if (!wholeNumber(absolute)) return Optional.empty();
        return jdbc.sql("""
                SELECT id FROM season
                WHERE work_id = ? AND kind = 'SEASON' AND visibility = 'PUBLISHED'
                  AND first_absolute IS NOT NULL AND first_absolute <= ?
                  AND (last_absolute IS NULL OR last_absolute >= ?)
                ORDER BY sort_position LIMIT 1""")
                .params(workId, absolute, absolute).query(UUID.class).optional();
    }

    /**
     * A temporada do NekoFlow conta em número absoluto? Sim se for a primeira da obra ou
     * se os episódios dela não recomeçam em 1 (mesma regra do backfill da V41).
     */
    public boolean absoluteSeason(UUID seasonId) {
        return jdbc.sql("""
                SELECT se.sort_position = (SELECT min(x.sort_position) FROM season x
                                           WHERE x.work_id = se.work_id AND x.kind = 'SEASON')
                    OR COALESCE((SELECT min(e.sort_position) FROM episode e WHERE e.season_id = se.id), 1) > 1
                FROM season se WHERE se.id = ?""")
                .param(seasonId).query(Boolean.class).optional().orElse(false);
    }
}
