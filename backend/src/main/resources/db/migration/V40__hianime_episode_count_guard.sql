-- O sincronizador HiAnime coloca em quarentena um vínculo cuja lista de episódios
-- é muito maior que o total oficial da obra (ex.: a série One Piece inteira
-- ligada a um especial de 1 episódio). Esta coluna registra a exceção revisada
-- por um editor, quando o total oficial está desatualizado e a lista é legítima.
ALTER TABLE hianime_sync_work
    ADD COLUMN allow_episode_overflow boolean NOT NULL DEFAULT false;

ALTER TABLE external_identifier DROP CONSTRAINT external_identifier_conflict_kind_check;
ALTER TABLE external_identifier ADD CONSTRAINT external_identifier_conflict_kind_check
    CHECK (conflict_kind IS NULL OR conflict_kind IN ('DUPLICATE_CANDIDATE', 'RELATED_RELEASES',
        'PROVIDER_COLLISION', 'CROSS_FAMILY', 'REVIEW_REQUIRED', 'EPISODE_COUNT_MISMATCH'));
