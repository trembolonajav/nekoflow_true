-- O resolvedor precisa aplicar às fontes de leitura o mesmo contrato operacional
-- já disponível para vídeo: provedor central, prioridade e janela de validade.
ALTER TABLE chapter_source
    ADD COLUMN registry_code varchar(80) REFERENCES provider_registry(code),
    ADD COLUMN priority integer NOT NULL DEFAULT 100 CHECK (priority BETWEEN 1 AND 1000),
    ADD COLUMN available_from timestamptz,
    ADD COLUMN available_until timestamptz,
    ADD CONSTRAINT chapter_source_window_ck
        CHECK (available_until IS NULL OR available_from IS NULL OR available_until > available_from);

-- Estes adaptadores já entregam páginas ao ReaderService. A capacidade fica no
-- registro central para que o resolvedor não replique uma lista de provedores.
UPDATE provider_registry
SET capabilities = array_append(capabilities, 'INTERNAL_READER')
WHERE code IN ('weebcentral-en','tiamanhwa-ptbr','manhwabuddy-en')
  AND NOT ('INTERNAL_READER' = ANY(capabilities));

CREATE OR REPLACE FUNCTION nk_reading_provider_code(provider_name text) RETURNS varchar AS $$
    SELECT CASE lower(trim(provider_name))
        WHEN 'manga livre' THEN 'mangalivre'
        WHEN 'mangalivre' THEN 'mangalivre'
        WHEN 'weebcentral' THEN 'weebcentral-en'
        WHEN 'weebcentral english' THEN 'weebcentral-en'
        WHEN 'tiamanhwa' THEN 'tiamanhwa-ptbr'
        WHEN 'comix' THEN 'comix-en'
        WHEN 'manhwabuddy' THEN 'manhwabuddy-en'
        ELSE NULL
    END
$$ LANGUAGE sql IMMUTABLE;

UPDATE chapter_source
SET registry_code = nk_reading_provider_code(provider)
WHERE registry_code IS NULL;

CREATE OR REPLACE FUNCTION classify_chapter_source_provider() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'INSERT' OR NEW.registry_code IS NULL OR NEW.provider IS DISTINCT FROM OLD.provider THEN
        NEW.registry_code = nk_reading_provider_code(NEW.provider);
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER chapter_source_provider_registry
BEFORE INSERT OR UPDATE OF provider,registry_code ON chapter_source
FOR EACH ROW EXECUTE FUNCTION classify_chapter_source_provider();

CREATE INDEX chapter_source_resolution_idx
    ON chapter_source(chapter_id,registry_code,priority,created_at DESC)
    WHERE enabled;
