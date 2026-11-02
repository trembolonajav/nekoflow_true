-- Classifica conflitos legados para triagem sem transformar heurística em merge automático.
-- Também corrige a única inconsistência aritmética segura: disponível nunca pode superar o total.
ALTER TABLE external_identifier
    ADD COLUMN conflict_kind varchar(32),
    ADD COLUMN review_priority varchar(12);

ALTER TABLE external_identifier
    ADD CONSTRAINT external_identifier_conflict_kind_check CHECK (conflict_kind IS NULL OR conflict_kind IN (
        'DUPLICATE_CANDIDATE', 'RELATED_RELEASES', 'PROVIDER_COLLISION',
        'CROSS_FAMILY', 'REVIEW_REQUIRED'
    )),
    ADD CONSTRAINT external_identifier_review_priority_check CHECK (
        review_priority IS NULL OR review_priority IN ('HIGH', 'MEDIUM', 'LOW')
    );

WITH link AS (
    SELECT e.provider, e.external_id, e.entity_scope, e.work_id, w.media_family,
           lower(trim(regexp_replace(w.title, '[^[:alnum:]]+', ' ', 'g'))) AS normalized_title
    FROM external_identifier e
    JOIN work w ON w.id = e.work_id
    WHERE e.match_status = 'AMBIGUOUS'
), grouped AS (
    SELECT provider, external_id, entity_scope,
           count(DISTINCT work_id) AS work_count,
           count(DISTINCT media_family) AS family_count,
           count(DISTINCT normalized_title) AS title_count
    FROM link
    GROUP BY provider, external_id, entity_scope
), classified AS (
    SELECT g.*,
           EXISTS (
               SELECT 1
               FROM link a
               JOIN link b ON b.provider = a.provider AND b.external_id = a.external_id
                          AND b.entity_scope = a.entity_scope AND b.work_id > a.work_id
               WHERE a.provider = g.provider AND a.external_id = g.external_id
                 AND a.entity_scope = g.entity_scope
                 AND (
                   EXISTS (SELECT 1 FROM work_relation r
                           WHERE (r.source_work_id = a.work_id AND r.target_work_id = b.work_id)
                              OR (r.source_work_id = b.work_id AND r.target_work_id = a.work_id))
                   OR EXISTS (SELECT 1 FROM franchise_work fa JOIN franchise_work fb
                              ON fb.franchise_id = fa.franchise_id AND fb.work_id = b.work_id
                              WHERE fa.work_id = a.work_id)
                 )
           ) AS explicitly_related
    FROM grouped g
), decision AS (
    SELECT provider, external_id, entity_scope,
           CASE
             WHEN family_count > 1 THEN 'CROSS_FAMILY'
             WHEN explicitly_related THEN 'RELATED_RELEASES'
             WHEN title_count = 1 THEN 'DUPLICATE_CANDIDATE'
             WHEN work_count >= 4 THEN 'PROVIDER_COLLISION'
             ELSE 'REVIEW_REQUIRED'
           END AS kind
    FROM classified
)
UPDATE external_identifier e
SET conflict_kind = d.kind,
    review_priority = CASE
      WHEN d.kind IN ('CROSS_FAMILY', 'PROVIDER_COLLISION') THEN 'HIGH'
      WHEN d.kind IN ('RELATED_RELEASES', 'REVIEW_REQUIRED') THEN 'MEDIUM'
      ELSE 'LOW'
    END,
    review_reason = CASE d.kind
      WHEN 'CROSS_FAMILY' THEN 'Mesmo identificador associado a famílias de mídia diferentes.'
      WHEN 'RELATED_RELEASES' THEN 'Obras distintas já relacionadas por franquia ou relação editorial.'
      WHEN 'DUPLICATE_CANDIDATE' THEN 'Títulos normalizados coincidem; revisar como possível duplicata.'
      WHEN 'PROVIDER_COLLISION' THEN 'Identificador do provedor associado a quatro ou mais obras com títulos distintos.'
      ELSE 'Títulos distintos compartilham o identificador; decisão editorial obrigatória.'
    END
FROM decision d
WHERE e.match_status = 'AMBIGUOUS'
  AND e.provider = d.provider AND e.external_id = d.external_id
  AND e.entity_scope = d.entity_scope;

CREATE INDEX external_identifier_conflict_queue_idx
    ON external_identifier(review_priority, conflict_kind, provider)
    WHERE match_status = 'AMBIGUOUS';

-- Novas colisões também entram classificadas, mas nunca recebem decisão automática.
CREATE OR REPLACE FUNCTION govern_external_identifier_match()
RETURNS trigger AS $$
BEGIN
    IF NEW.match_status <> 'CONFIRMED' THEN
        RETURN NEW;
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        NEW.provider || E'\x1f' || NEW.external_id || E'\x1f' || NEW.entity_scope, 0));

    IF EXISTS (
        SELECT 1 FROM external_identifier existing
        WHERE existing.provider = NEW.provider
          AND existing.external_id = NEW.external_id
          AND existing.entity_scope = NEW.entity_scope
          AND existing.work_id <> NEW.work_id
          AND existing.match_status = 'CONFIRMED'
    ) THEN
        UPDATE external_identifier existing
        SET match_status = 'AMBIGUOUS', verified_at = NULL,
            conflict_kind = 'REVIEW_REQUIRED', review_priority = 'MEDIUM',
            review_reason = 'Identificador externo associado automaticamente a outra obra.'
        WHERE existing.provider = NEW.provider
          AND existing.external_id = NEW.external_id
          AND existing.entity_scope = NEW.entity_scope
          AND existing.work_id <> NEW.work_id
          AND existing.match_status = 'CONFIRMED';

        NEW.match_status := 'AMBIGUOUS';
        NEW.verified_at := NULL;
        NEW.conflict_kind := 'REVIEW_REQUIRED';
        NEW.review_priority := 'MEDIUM';
        NEW.review_reason := 'Identificador externo já associado a outra obra.';
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- Registra a correção antes de alterar valores, com IDs e números preservados no log.
INSERT INTO admin_audit(actor_id, action, target, detail)
SELECT NULL, 'NORMALIZE_UNIT_COUNTS', 'migration:V36',
       jsonb_build_object(
           'count', count(*),
           'works', jsonb_agg(jsonb_build_object(
               'id', id, 'publicId', public_id, 'beforeTotal', total_units,
               'available', available_units, 'afterTotal', available_units
           ) ORDER BY id)
       )::text
FROM work
WHERE available_units > total_units
HAVING count(*) > 0;

UPDATE work
SET total_units = available_units, updated_at = now()
WHERE available_units > total_units;
