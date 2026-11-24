-- Explorar/busca paginados (CatalogExploreService): só obras públicas entram nas listas.
-- A página por popularidade lê o índice em ordem e para no LIMIT.
CREATE INDEX IF NOT EXISTS work_public_popularity_idx ON work (popularity DESC NULLS LAST, id)
    WHERE visibility = 'PUBLISHED' AND merged_into_id IS NULL;

-- A contagem por tipo usa só estas colunas; com o índice cobrindo todas, ela não
-- precisa varrer a tabela work (linhas largas, com sinopses).
CREATE INDEX IF NOT EXISTS work_public_facets_idx ON work (id)
    INCLUDE (kind, webtoon, media_family, year, total_units, airing_status, origin_country, popularity)
    WHERE visibility = 'PUBLISHED' AND merged_into_id IS NULL;
