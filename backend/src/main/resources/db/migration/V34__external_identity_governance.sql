-- Governança de identidade externa. Identificadores conflitantes deixam de ser tratados
-- como confirmações silenciosas e passam a exigir revisão editorial.
ALTER TABLE external_identifier
    ADD COLUMN entity_scope varchar(16) NOT NULL DEFAULT 'WORK',
    ADD COLUMN match_status varchar(16) NOT NULL DEFAULT 'CONFIRMED',
    ADD COLUMN verified_at timestamptz,
    ADD COLUMN review_reason varchar(300);

ALTER TABLE external_identifier
    ADD CONSTRAINT external_identifier_scope_check
        CHECK (entity_scope IN ('WORK', 'SEASON', 'EDITION', 'FRANCHISE')),
    ADD CONSTRAINT external_identifier_match_status_check
        CHECK (match_status IN ('CONFIRMED', 'AMBIGUOUS', 'REJECTED'));

-- O legado contém IDs repetidos entre obras. Eles são preservados, mas deixam de ser
-- considerados vínculos confirmados até uma decisão humana.
WITH conflicting AS (
    SELECT provider, external_id, entity_scope
    FROM external_identifier
    GROUP BY provider, external_id, entity_scope
    HAVING count(DISTINCT work_id) > 1
)
UPDATE external_identifier identifier
SET match_status = 'AMBIGUOUS',
    review_reason = 'Identificador externo associado a mais de uma obra no catálogo legado.'
FROM conflicting
WHERE identifier.provider = conflicting.provider
  AND identifier.external_id = conflicting.external_id
  AND identifier.entity_scope = conflicting.entity_scope;

CREATE UNIQUE INDEX external_identifier_confirmed_unique_idx
    ON external_identifier(provider, external_id, entity_scope)
    WHERE match_status = 'CONFIRMED';

CREATE INDEX external_identifier_review_idx
    ON external_identifier(match_status, provider)
    WHERE match_status <> 'CONFIRMED';

-- Serializa a decisão por provedor/ID. Se um importador tentar confirmar o mesmo ID
-- em outra obra, ambos os vínculos ficam ambíguos em vez de escolher um vencedor.
CREATE OR REPLACE FUNCTION govern_external_identifier_match()
RETURNS trigger AS $$
BEGIN
    IF NEW.match_status <> 'CONFIRMED' THEN
        RETURN NEW;
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(
        NEW.provider || E'\x1f' || NEW.external_id || E'\x1f' || NEW.entity_scope, 0));

    IF EXISTS (
        SELECT 1
        FROM external_identifier existing
        WHERE existing.provider = NEW.provider
          AND existing.external_id = NEW.external_id
          AND existing.entity_scope = NEW.entity_scope
          AND existing.work_id <> NEW.work_id
          AND existing.match_status = 'CONFIRMED'
    ) THEN
        UPDATE external_identifier existing
        SET match_status = 'AMBIGUOUS',
            verified_at = NULL,
            review_reason = 'Identificador externo associado automaticamente a outra obra.'
        WHERE existing.provider = NEW.provider
          AND existing.external_id = NEW.external_id
          AND existing.entity_scope = NEW.entity_scope
          AND existing.work_id <> NEW.work_id
          AND existing.match_status = 'CONFIRMED';

        NEW.match_status := 'AMBIGUOUS';
        NEW.verified_at := NULL;
        NEW.review_reason := 'Identificador externo já associado a outra obra.';
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER external_identifier_governance_trigger
BEFORE INSERT OR UPDATE OF provider, external_id, entity_scope, match_status, work_id
ON external_identifier
FOR EACH ROW EXECUTE FUNCTION govern_external_identifier_match();
