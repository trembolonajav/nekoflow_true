-- Registro operacional único dos provedores. Ele reúne o que antes ficava
-- dividido entre media_provider, listas Java e o histórico de saúde.
CREATE TABLE provider_registry (
    code                  varchar(80) PRIMARY KEY,
    name                  varchar(120) NOT NULL,
    role_description      varchar(240) NOT NULL,
    category              varchar(16) NOT NULL
                              CHECK (category IN ('METADATA', 'ANIME', 'READING')),
    integration_type      varchar(40) NOT NULL,
    authorization_status  varchar(40) NOT NULL,
    capabilities          text[] NOT NULL DEFAULT '{}',
    languages             text[] NOT NULL DEFAULT '{}',
    editorial_priority    integer NOT NULL DEFAULT 100
                              CHECK (editorial_priority BETWEEN 1 AND 1000),
    enabled               boolean NOT NULL DEFAULT true,
    health_check_enabled  boolean NOT NULL DEFAULT false,
    endpoint              text,
    notes                 text,
    created_at            timestamptz NOT NULL DEFAULT now(),
    updated_at            timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE media_provider
    ADD COLUMN registry_code varchar(80) REFERENCES provider_registry(code);
CREATE INDEX media_provider_registry_idx ON media_provider(registry_code);

INSERT INTO provider_registry
    (code,name,role_description,category,integration_type,authorization_status,capabilities,languages,
     editorial_priority,health_check_enabled,endpoint,notes)
VALUES
    ('anilist','AniList','Fichas, imagens, temporadas e relações','METADATA','OFFICIAL_PUBLIC_API',
     'PUBLIC_API',ARRAY['CATALOG','METADATA','IMAGES','RELATIONS'],ARRAY['multi'],10,true,
     'https://graphql.anilist.co','API pública usada como referência de metadados.'),
    ('fib-anime','FIB Anime','Catálogo migrado e mídia própria','ANIME','FIRST_PARTY_TRANSFER',
     'OWNER_AUTHORIZED',ARRAY['CATALOG','EPISODES','VIDEO','INTERNAL_PLAYER'],ARRAY['pt-BR','ja'],10,false,
     NULL,'Acervo e fontes transferidos ao NekoFlow com autorização do proprietário.'),
    ('animes-digital','Animes Digital','Streaming autorizado','ANIME','AUTHORIZED_PARTNERSHIP',
     'PARTNER_AUTHORIZED',ARRAY['EPISODES','VIDEO','INTERNAL_PLAYER'],ARRAY['pt-BR','ja'],20,false,
     NULL,'Stream registrado como autorizado pelo proprietário.'),
    ('sushi-animes','Sushi Animes','Catálogo e streaming autorizado','ANIME','AUTHORIZED_PARTNERSHIP',
     'PARTNER_AUTHORIZED',ARRAY['CATALOG','EPISODES','VIDEO','INTERNAL_PLAYER'],ARRAY['pt-BR','ja'],20,true,
     '/api/admin/catalog/sushi-animes/archive/status','Parceria e uso de CDN registrados pelo responsável.'),
    ('hianime','HiAnime','Episódios e players externos','ANIME','UNOFFICIAL_API',
     'REVIEW_REQUIRED',ARRAY['CATALOG','EPISODES','EXTERNAL_PLAYER'],ARRAY['multi'],30,true,
     '/api/admin/sync/dashboard','Integração não oficial; fontes permanecem externas.'),
    ('mangalivre','MangaLivre','Mangás, manhwas e webtoons','READING','UNOFFICIAL_API',
     'OWNER_AUTHORIZED',ARRAY['CATALOG','CHAPTERS','IMAGES','INTERNAL_READER'],ARRAY['pt-BR'],10,true,
     '/api/v1/providers/mangalivre/health','CDN registrado como autorizado; API de catálogo não oficial.'),
    ('weebcentral-en','WeebCentral','Catálogo de leitura em inglês','READING','UNOFFICIAL_API',
     'REVIEW_REQUIRED',ARRAY['CATALOG','CHAPTERS'],ARRAY['en'],30,true,
     '/api/v1/providers/weebcentral-en/health',NULL),
    ('tiamanhwa-ptbr','TiaManhwa','Manhwas e pornhwas em português','READING','AUTHORIZED_UNOFFICIAL_API',
     'OWNER_AUTHORIZED',ARRAY['CATALOG','CHAPTERS'],ARRAY['pt-BR'],20,true,
     '/api/v1/providers/tiamanhwa-ptbr/health',NULL),
    ('comix-en','Comix','Mangás, manhwas e manhuas em inglês','READING','UNOFFICIAL_API',
     'REVIEW_REQUIRED',ARRAY['CATALOG','CHAPTERS'],ARRAY['en'],40,true,
     '/api/v1/providers/comix-en/health',NULL),
    ('manhwabuddy-en','ManhwaBuddy','Manhwas e webtoons em inglês','READING','AUTHORIZED_UNOFFICIAL_API',
     'OWNER_AUTHORIZED',ARRAY['CATALOG','CHAPTERS'],ARRAY['en'],20,true,
     '/api/v1/providers/manhwabuddy-en/health',NULL);

UPDATE media_provider SET registry_code='fib-anime' WHERE code='FIB_ANIME_MEDIA';
UPDATE media_provider SET registry_code='hianime' WHERE code='HIANIME_API_EMBED';
UPDATE media_provider SET registry_code='sushi-animes' WHERE code='SUSHI_ANIMES_CDN';
UPDATE media_provider SET registry_code='animes-digital' WHERE code='ANIMES_DIGITAL_CDN';
UPDATE media_provider SET registry_code='mangalivre' WHERE code='MANGA_LIVRE_CDN';

CREATE OR REPLACE FUNCTION touch_provider_registry_updated_at() RETURNS trigger AS $$
BEGIN
    NEW.updated_at = now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER provider_registry_touch
BEFORE UPDATE ON provider_registry
FOR EACH ROW EXECUTE FUNCTION touch_provider_registry_updated_at();
