-- Fundação aditiva da autoridade do catálogo. Não altera nem reorganiza dados existentes.
-- Locks representam somente overrides editoriais explícitos; eles nunca concedem autoridade
-- a um provedor sobre estrutura, visibilidade ou fontes pertencentes a outro provedor.
CREATE TABLE catalog_field_lock (
    entity_type varchar(16) NOT NULL
        CHECK (entity_type IN ('WORK', 'SEASON', 'EPISODE')),
    entity_id varchar(64) NOT NULL,
    field_name varchar(64) NOT NULL,
    locked_by bigint REFERENCES app_user(id) ON DELETE SET NULL,
    reason text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (entity_type, entity_id, field_name),
    CHECK (char_length(trim(entity_id)) > 0),
    CHECK (char_length(trim(field_name)) > 0),
    CHECK (char_length(trim(reason)) > 0),
    CHECK (
        (entity_type = 'WORK' AND field_name IN (
            'title', 'synopsis_short', 'synopsis_full', 'banner', 'cover', 'year',
            'work_format', 'airing_status', 'story_status', 'popularity', 'visibility',
            'slug', 'origin_country'
        )) OR
        (entity_type = 'SEASON' AND field_name IN (
            'title', 'display_number', 'sort_position', 'kind', 'first_absolute',
            'last_absolute', 'visibility', 'release_date', 'poster_url'
        )) OR
        (entity_type = 'EPISODE' AND field_name IN (
            'title', 'display_number', 'sort_position', 'absolute_number', 'season_id',
            'synopsis', 'original_air_date', 'duration_seconds'
        ))
    )
);

CREATE INDEX catalog_field_lock_editor_idx
    ON catalog_field_lock (locked_by) WHERE locked_by IS NOT NULL;

CREATE INDEX catalog_field_lock_entity_idx
    ON catalog_field_lock (entity_type, entity_id);

CREATE FUNCTION touch_catalog_field_lock_updated_at() RETURNS trigger AS $$
BEGIN
    NEW.updated_at = now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER catalog_field_lock_touch
BEFORE UPDATE ON catalog_field_lock
FOR EACH ROW EXECUTE FUNCTION touch_catalog_field_lock_updated_at();

-- A configuração operacional do provedor não pode depender da execução do snapshot.
-- Assim o sync contínuo continua disponível mesmo com o seeder estrutural desligado no boot.
INSERT INTO media_provider(id,code,name,media_kind,allowed_hosts,enabled,terms_note,registry_code)
VALUES ('7a1a91ae-64f0-48c8-82dd-e6b832ef44e2','HIANIME_API_EMBED',
        'HiAnime API · player externo','VIDEO',ARRAY['megaplay.buzz','zokoanime.video'],true,
        'Players externos indexados pela API pública não oficial; o NekoFlow não hospeda nem retransmite a mídia.',
        'hianime')
ON CONFLICT (code) DO UPDATE SET
    allowed_hosts=EXCLUDED.allowed_hosts,
    terms_note=EXCLUDED.terms_note,
    registry_code=EXCLUDED.registry_code;
