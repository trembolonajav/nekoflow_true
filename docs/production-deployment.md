# Implantação de produção

O arquivo `compose.production.yml` é separado do ambiente local. Ele não publica PostgreSQL nem
backend na máquina: somente o Nginx recebe tráfego externo e encaminha `/api` pela rede interna.
Mailpit e credenciais de demonstração não fazem parte desta composição.

Variáveis obrigatórias:

- `DB_PASSWORD`: senha exclusiva do PostgreSQL;
- `MEDIA_SIGNING_SECRET`: segredo aleatório longo, compartilhado por backend e Nginx;
- `NEKOFLOW_PUBLIC_URL`: URL HTTPS pública, sem barra final;
- `MAIL_HOST`: SMTP real usado por confirmação e recuperação de conta.

O perfil `prod` força cookie `Secure`, desliga as contas de demonstração e não devolve mensagens
internas de erro nas respostas HTTP. Um proxy/TLS externo pode publicar a porta do frontend.

```bash
docker compose --env-file .env.production -f compose.production.yml config
docker compose --env-file .env.production -f compose.production.yml up -d --build
```

Os fetchers não são dependências de inicialização. Para usá-los, execute-os separadamente e defina
`TIAMANHWA_FETCHER_URL` ou `COMIX_FETCHER_URL` com seus respectivos segredos. Se estiverem ausentes
ou indisponíveis, o catálogo e as demais APIs continuam iniciando normalmente.

O primeiro administrador deve ser provisionado conscientemente: ative temporariamente
`NEKOFLOW_BOOTSTRAP_ADMIN=true` e forneça usuário, e-mail e senha; depois da primeira inicialização,
desative a opção e remova a senha do ambiente.
