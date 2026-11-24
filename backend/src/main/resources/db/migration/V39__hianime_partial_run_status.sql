-- Uma execução que publicou parte do catálogo mas encontrou erros não pode ser
-- exibida como concluída com sucesso.
ALTER TABLE hianime_sync_run DROP CONSTRAINT hianime_sync_run_status_check;
ALTER TABLE hianime_sync_run ADD CONSTRAINT hianime_sync_run_status_check
    CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'PARTIAL', 'FAILED', 'SKIPPED'));
