-- Identidade canônica de série/temporada/episódio (docs/catalogo-modelo-temporadas.md).
-- Só acrescenta colunas anuláveis e índices de consulta: nenhuma linha muda e
-- nenhuma trava nova é imposta ainda. A unicidade por número absoluto entra
-- depois que One Piece e Black Clover forem migrados e validados.

-- Um lançamento AniList pode identificar uma temporada dentro de uma série
-- (Black Clover 2026 = temporada 2 da obra 97940), sem perder o próprio ID.
ALTER TABLE external_identifier
    ADD COLUMN season_id uuid REFERENCES season(id) ON DELETE SET NULL,
    ADD CONSTRAINT external_identifier_season_scope_ck
        CHECK (season_id IS NULL OR entity_scope = 'SEASON');
CREATE INDEX external_identifier_season_idx ON external_identifier(season_id) WHERE season_id IS NOT NULL;

-- Número contínuo do episódio na série. display_number/sort_position seguem
-- sendo o número dentro da temporada (Black Clover T2 ep 1 = absoluto 171).
-- Especiais e frações (12.5) podem ficar sem número absoluto.
ALTER TABLE episode ADD COLUMN absolute_number numeric(12,3);
CREATE INDEX episode_absolute_number_idx ON episode(absolute_number) WHERE absolute_number IS NOT NULL;

-- SEASON: temporada com episódios próprios. ARC/PART: só um agrupamento de
-- navegação sobre episódios que já existem (faixa absoluta), nunca uma cópia.
ALTER TABLE season
    ADD COLUMN kind varchar(10) NOT NULL DEFAULT 'SEASON'
        CHECK (kind IN ('SEASON', 'ARC', 'PART')),
    ADD COLUMN first_absolute numeric(12,3),
    ADD COLUMN last_absolute numeric(12,3),
    ADD CONSTRAINT season_absolute_range_ck
        CHECK (first_absolute IS NULL OR last_absolute IS NULL OR last_absolute >= first_absolute);

-- Diagnóstico (não é trava): episódios da mesma série com o mesmo número
-- absoluto. Alimenta o painel de saúde do catálogo e o P0-2.
CREATE VIEW episode_canonical_conflict AS
SELECT se.work_id, e.absolute_number, count(*) AS copies,
       array_agg(e.id ORDER BY se.sort_position) AS episode_ids,
       array_agg(se.title ORDER BY se.sort_position) AS season_titles
FROM episode e
JOIN season se ON se.id = e.season_id
WHERE e.absolute_number IS NOT NULL AND se.kind = 'SEASON'
GROUP BY se.work_id, e.absolute_number
HAVING count(*) > 1;

-- Preenche absolute_number só onde não há dúvida. Pode ser executada de novo
-- (não sobrescreve valores já definidos):
--  * a primeira temporada de cada obra conta do 1, então local = absoluto;
--  * uma temporada seguinte que não recomeça em 1 já usa numeração contínua
--    (One Piece "Temporada 4" = episódios 92–130);
--  * temporadas que recomeçam em 1 ficam nulas até um mapeamento editorial;
--  * números fracionados (especiais 12.5) ficam nulos.
CREATE FUNCTION nk_backfill_absolute_numbers() RETURNS integer AS $$
DECLARE updated integer;
BEGIN
    WITH seasons AS (
        SELECT se.id, se.work_id, se.sort_position,
               min(e.sort_position) AS first_episode,
               rank() OVER (PARTITION BY se.work_id ORDER BY se.sort_position) AS season_rank
        FROM season se JOIN episode e ON e.season_id = se.id
        WHERE se.kind = 'SEASON'
        GROUP BY se.id
    ), absolute_seasons AS (
        SELECT id FROM seasons WHERE season_rank = 1 OR first_episode > 1
    )
    UPDATE episode e SET absolute_number = e.sort_position
    FROM absolute_seasons a
    WHERE e.season_id = a.id AND e.absolute_number IS NULL
      AND e.sort_position = trunc(e.sort_position) AND e.sort_position > 0;
    GET DIAGNOSTICS updated = ROW_COUNT;
    RETURN updated;
END;
$$ LANGUAGE plpgsql;

SELECT nk_backfill_absolute_numbers();
