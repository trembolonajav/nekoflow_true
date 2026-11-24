-- Busca de títulos no banco, paginada (substitui baixar o catálogo inteiro no navegador).
CREATE EXTENSION IF NOT EXISTS unaccent;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- Mesma normalização da busca do Header: minúsculas, sem acento, só letras/números
-- (mantém kana, kanji e hangul) e espaços simples. unaccent() não é IMMUTABLE por
-- depender do dicionário padrão; fixar o dicionário torna o resultado estável.
CREATE FUNCTION nk_search_norm(value text) RETURNS text AS $$
    SELECT btrim(regexp_replace(
        regexp_replace(lower(public.unaccent('public.unaccent'::regdictionary, coalesce(value, ''))),
                       '[^a-z0-9぀-ヿ一-鿿가-힯 ]', ' ', 'g'),
        '\s+', ' ', 'g'))
$$ LANGUAGE sql IMMUTABLE PARALLEL SAFE;

ALTER TABLE work_title
    ADD COLUMN search_norm text GENERATED ALWAYS AS (nk_search_norm(title)) STORED;

-- LIKE '%termo%' usa este índice a partir de 3 caracteres.
CREATE INDEX work_title_search_trgm_idx ON work_title USING gin (search_norm gin_trgm_ops);
