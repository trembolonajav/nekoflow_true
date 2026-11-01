-- Histórico operacional dos provedores. Diferente da saúde de uma fonte de mídia
-- individual, este registro mede as capacidades principais de cada integração.
CREATE TABLE provider_health_check (
    id              bigserial PRIMARY KEY,
    provider_code   varchar(80) NOT NULL,
    status          varchar(16) NOT NULL
                        CHECK (status IN ('HEALTHY', 'DEGRADED', 'UNAVAILABLE', 'UNKNOWN')),
    latency_ms      bigint,
    levels_passed   integer NOT NULL DEFAULT 0 CHECK (levels_passed BETWEEN 0 AND 5),
    message         varchar(500),
    checked_at      timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX provider_health_check_recent_idx
    ON provider_health_check(provider_code, checked_at DESC);
