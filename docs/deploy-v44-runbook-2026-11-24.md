# Runbook de implantação segura da V44

Data: 24/11/2026

> **Executado com sucesso em 24/11/2026.** Consulte `deploy-v44-executado-2026-11-24.md` para resultados, contagens e estado operacional atual.

## Estado de prontidão

A V44 e a migração do Sushi estão aprovadas em homologação. A retomada das APIs de leitura foi separada do boot: inicializar o backend apenas identifica execuções órfãs como `INTERRUPTED`; a continuação exige o endpoint administrativo de retomada ou o opt-in `READING_RESUME_INTERRUPTED_ON_BOOT=true`.

Este runbook não autoriza migração de FIB/HiAnime, correção de Hunter × Hunter, fusão, limpeza ou expansão do catálogo.

A imagem candidata final foi construída com sucesso como `sha256:3b9fb9f4ba11692a0d528254523b6621562e391cc1e215bfaa98b66d65832f52`. O container atualmente ativo continuou executando a imagem anterior e o banco permaneceu em V43. Não reiniciar/recriar o backend fora da janela: a tag local já aponta para a imagem candidata.

## Variáveis da janela de manutenção

Aplicar antes de subir o backend novo:

```dotenv
NEKOFLOW_SCHEDULING_ENABLED=false
CATALOG_STARTUP_WRITES_ENABLED=false
ANILIST_SYNC_ON_BOOT=false
FIBANIME_IMPORT_ENABLED=false
HIANIME_SNAPSHOT_IMPORT_ENABLED=false
READING_RESUME_INTERRUPTED_ON_BOOT=false
HIANIME_SYNC_ENABLED=false
SUSHI_ANIMES_ENABLED=false
```

Essas opções mantêm leitura e reprodução já cadastradas, mas bloqueiam novas admissões durante a migração. Não alteram nem removem fontes existentes.

## Pré-voo somente leitura

```powershell
docker compose ps
docker exec nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow -Atc "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1"
docker exec nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow -c "SELECT source,status,started_at,finished_at FROM catalog_import_run WHERE status='RUNNING' ORDER BY started_at"
docker exec nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow -c "SELECT id,trigger_type,status,created_at,started_at FROM hianime_sync_run WHERE status IN ('QUEUED','RUNNING') ORDER BY created_at"
```

Não prosseguir enquanto houver job ativo. Permitir conclusão ou fazer cancelamento operacional controlado; não apagar `catalog_import_run`, `catalog_import_item`, checkpoints ou auditoria.

## Backup durável e teste de restauração

O backup final da janela deve ser criado com o backend parado, copiado para fora do container, acompanhado de SHA-256 e restaurado em banco isolado.

Pré-voo executado em 24/11/2026, sem parar nem migrar o banco real:

- arquivo: `runtime/backups/nekoflow-pre-v44-preflight-20261124-220629.dump`;
- tamanho: 189.255.374 bytes;
- SHA-256: `56B3F790EDD3B1523B4E65DC142890861AB953CAED723EA3515AE0D48542D9AA`;
- restauração isolada concluída com `pg_restore --exit-on-error`;
- restaurado em V43 com 101.996 obras, 2.246 temporadas, 24.621 episódios, 45.391 fontes e 52.555 vínculos AniList;
- One Piece: 11 temporadas publicadas, 1.202 episódios e 1.202 números absolutos;
- Hunter × Hunter permaneceu intencionalmente pendente: AniList 136 ligado à obra com 148 episódios e AniList 11061 ainda com zero;
- banco temporário e cópia interna removidos; dump externo preservado.
- baseline público da instância V43 ativa: `/actuator/health`, `/api/v1/home`, ficha do episódio e `/playback` responderam HTTP 200.

Esse arquivo comprova o procedimento, mas não substitui o backup final feito com os escritores parados na janela.

```powershell
docker compose stop backend
New-Item -ItemType Directory -Force -Path runtime\backups | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$dump = "nekoflow-pre-v44-$stamp.dump"
docker exec nekoflow_true-postgres-1 pg_dump -U nekoflow -d nekoflow -Fc -f "/tmp/$dump"
docker cp "nekoflow_true-postgres-1:/tmp/$dump" "runtime/backups/$dump"
Get-FileHash -Algorithm SHA256 "runtime/backups/$dump"
docker exec nekoflow_true-postgres-1 createdb -U nekoflow nekoflow_v44_restorecheck
docker cp "runtime/backups/$dump" "nekoflow_true-postgres-1:/tmp/$dump"
docker exec nekoflow_true-postgres-1 pg_restore -U nekoflow -d nekoflow_v44_restorecheck --exit-on-error "/tmp/$dump"
docker exec nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow_v44_restorecheck -Atc "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1; SELECT count(*) FROM work; SELECT count(*) FROM season; SELECT count(*) FROM episode; SELECT count(*) FROM episode_source"
```

O banco de restauração deve permanecer isolado até a comparação dos vínculos críticos. Depois da validação, removê-lo e apagar somente a cópia temporária interna; preservar o dump externo:

```powershell
docker exec nekoflow_true-postgres-1 dropdb -U nekoflow nekoflow_v44_restorecheck
docker exec nekoflow_true-postgres-1 rm -f "/tmp/$dump"
```

## Aplicação

```powershell
docker compose build backend
docker compose up -d backend
docker compose logs --since 10m backend
```

O resultado esperado é Flyway V43 → V44, boot sem seeders estruturais e nenhuma execução nova de Sushi, HiAnime, FIB ou provedores de leitura.

## Validação pós-migração

```powershell
docker exec nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow -Atc "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1"
docker exec nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow -Atc "SELECT count(*) FROM work; SELECT count(*) FROM season; SELECT count(*) FROM episode; SELECT count(*) FROM episode_source; SELECT count(*) FROM episode_canonical_conflict"
docker exec nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow -c "SELECT entity_type,field_name,count(*) FROM catalog_field_lock GROUP BY entity_type,field_name ORDER BY 1,2"
docker exec nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow -c "SELECT source,status,count(*) FROM catalog_import_run GROUP BY source,status ORDER BY source,status"
```

Critérios:

- schema em V44;
- diferenças de contagem explicadas por jobs concluídos antes do corte;
- One Piece canônico com 11 temporadas publicadas, 1.202 episódios e 1.202 números absolutos distintos;
- zero conflito canônico de One Piece;
- Hunter × Hunter permanece como pendência, sem vínculo ou fusão automática;
- nenhuma nova linha estrutural surge após dois reinícios seguros;
- endpoints públicos, health e resolução de reprodução respondem;
- recusas e retomadas aparecem em `catalog_audit_event`.

## Ativação gradual

Depois de dois boots seguros e dos smoke tests, habilitar somente o Sushi já migrado:

```dotenv
NEKOFLOW_SCHEDULING_ENABLED=true
SUSHI_ANIMES_ENABLED=true
HIANIME_SYNC_ENABLED=false
FIBANIME_IMPORT_ENABLED=false
HIANIME_SNAPSHOT_IMPORT_ENABLED=false
READING_RESUME_INTERRUPTED_ON_BOOT=false
```

Recriar apenas o backend e acompanhar o primeiro ciclo Sushi. Provedores de leitura continuam manuais; uma retomada usa `POST /api/admin/catalog/reading-providers/{provider}/archive/resume`, com sessão de editor/admin e CSRF.

## Rollback executável

### Falha antes de escrita legítima pós-V44

1. Parar o backend.
2. Restaurar o dump pré-V44 em um banco novo, sem sobrescrever o original.
3. Validar schema, contagens e One Piece no banco restaurado.
4. Apontar `DB_URL` para o banco restaurado e subir a imagem anterior.
5. Manter todos os escritores desativados até a análise.

```powershell
docker compose stop backend
docker exec nekoflow_true-postgres-1 createdb -U nekoflow nekoflow_rollback
docker cp "runtime/backups/<dump-validado>.dump" "nekoflow_true-postgres-1:/tmp/nekoflow-rollback.dump"
docker exec nekoflow_true-postgres-1 pg_restore -U nekoflow -d nekoflow_rollback --exit-on-error /tmp/nekoflow-rollback.dump
docker exec nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow_rollback -Atc "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1; SELECT count(*) FROM work; SELECT count(*) FROM season; SELECT count(*) FROM episode; SELECT count(*) FROM episode_source"
```

### Falha depois de escrita legítima

Não restaurar cegamente o backup. Desativar admissões, preservar auditoria e checkpoints, isolar as escritas posteriores e preparar migração compensatória. A V44 aplicada nunca deve ser editada.

## Bloqueios conhecidos

- FIB e HiAnime contínuo ainda são escritores estruturais não migrados e devem permanecer desligados na janela.
- O backup feito antes da janela é apenas pré-voo; o backup final precisa ser repetido depois que o backend antigo for parado.
- Esta etapa não declara proteção global do catálogo.
