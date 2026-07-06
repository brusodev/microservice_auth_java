# Auth Service — Spring Boot

Microserviço de autenticação **stateless** com JWT, refresh token com rotação (Postgres), blacklist de access tokens (Redis), rate limiting distribuído (Bucket4j + Redis), verificação de e-mail / reset de senha (Mailpit) e login OAuth2 com Google.

**Stack:** Java 21 · Spring Boot 3.5 · Spring Security 6 · Spring Data JPA · PostgreSQL + Flyway · Redis (Lettuce) · Bucket4j · Nimbus JOSE (via `spring-security-oauth2-jose`) · springdoc-openapi · JUnit 5 + Testcontainers.

## Subindo a infraestrutura local

```bash
docker compose up -d          # postgres:5432, redis:6379, mailpit (SMTP 1025 / UI 8025)
```

Se a porta 5432 já estiver em uso na sua máquina: `POSTGRES_PORT=5433 docker compose up -d` e aponte `DATABASE_URL` para `jdbc:postgresql://localhost:5433/authdb`.

## Rodando a aplicação

```bash
./mvnw spring-boot:run        # perfil "dev" é o padrão
```

- API: `http://localhost:8080`
- Swagger UI: `http://localhost:8080/swagger-ui.html`
- Mailpit (e-mails enviados): `http://localhost:8025`
- Health: `http://localhost:8080/actuator/health` (probes em `/actuator/health/liveness` e `/actuator/health/readiness`)

Para rodar a própria app em Docker (build multi-stage):

```bash
docker compose --profile app up --build
```

## Rodando os testes

```bash
./mvnw clean verify           # requer Docker rodando (Testcontainers: postgres + redis)
```

Cobertura de integração: registro → login → `/users/me`, senha errada (401), rotação de refresh, detecção de reuso (cadeia revogada), logout → blacklist (401), rate limit (429), verificação de e-mail, forgot/reset de senha.

> **Docker Engine 29+:** é necessário Testcontainers ≥ 1.21.4 (já configurado no `pom.xml`). No Docker Desktop para Windows, se o Testcontainers não encontrar o daemon, crie `~/.testcontainers.properties` com `docker.host=npipe:////./pipe/dockerDesktopLinuxEngine`.

## Endpoints

| Método | Rota | Auth | Descrição |
|---|---|---|---|
| POST | `/api/auth/register` | — | Cria usuário, envia e-mail de verificação |
| POST | `/api/auth/login` | — | Retorna `accessToken` (15 min) + `refreshToken` (7 dias) |
| POST | `/api/auth/refresh` | refresh token | Rotaciona o refresh; reuso de token revogado derruba a cadeia inteira |
| POST | `/api/auth/logout` | access token | Blacklist do access (Redis) + revoga refresh tokens |
| GET | `/api/auth/verify-email?token=` | — | Marca e-mail como verificado |
| POST | `/api/auth/forgot-password` | — | Envia token de reset por e-mail |
| POST | `/api/auth/reset-password` | token de reset | Redefine a senha e revoga sessões |
| GET | `/api/users/me` | access token | Perfil do usuário autenticado |
| GET | `/oauth2/authorization/google` | — | Inicia login com Google |
| GET | `/actuator/health` | — | Health check (liveness/readiness) |

## Happy path com curl

```bash
# 1. Registrar (veja o e-mail de verificação em http://localhost:8025)
curl -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"teste@miraluh.dev","password":"senha1234","name":"Bruno"}'

# 2. Login → capturar accessToken e refreshToken
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"teste@miraluh.dev","password":"senha1234"}'

# 3. Rota protegida
curl http://localhost:8080/api/users/me \
  -H "Authorization: Bearer <accessToken>"

# 4. Verificar e-mail (token do link recebido no Mailpit)
curl "http://localhost:8080/api/auth/verify-email?token=<token>"

# 5. Rotacionar o refresh token
curl -X POST http://localhost:8080/api/auth/refresh \
  -H "Content-Type: application/json" \
  -d '{"refreshToken":"<refreshToken>"}'

# 6. Reusar o refresh antigo → 401 (e revoga a cadeia)
curl -X POST http://localhost:8080/api/auth/refresh \
  -H "Content-Type: application/json" \
  -d '{"refreshToken":"<refreshToken-antigo>"}'

# 7. Logout (blacklist do access token)
curl -X POST http://localhost:8080/api/auth/logout \
  -H "Authorization: Bearer <accessToken>"

# 8. Mesmo token depois do logout → 401
curl http://localhost:8080/api/users/me \
  -H "Authorization: Bearer <accessToken>"

# 9. Esqueci a senha (token chega no Mailpit)
curl -X POST http://localhost:8080/api/auth/forgot-password \
  -H "Content-Type: application/json" \
  -d '{"email":"teste@miraluh.dev"}'

curl -X POST http://localhost:8080/api/auth/reset-password \
  -H "Content-Type: application/json" \
  -d '{"token":"<resetToken>","newPassword":"novaSenha123"}'

# 10. Rate limit: 6 logins seguidos → o 6º responde 429
for i in $(seq 1 6); do
  curl -s -o /dev/null -w "%{http_code}\n" -X POST http://localhost:8080/api/auth/login \
    -H "Content-Type: application/json" \
    -d '{"email":"teste@miraluh.dev","password":"errada"}'
done
```

A mesma coleção está em [requests.http](requests.http) para uso no IntelliJ/VS Code.

## Configuração

Tudo via variáveis de ambiente (com defaults de dev em `application.yml` / `application-dev.yml`):

| Variável | Default | Descrição |
|---|---|---|
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/authdb` | JDBC URL |
| `DATABASE_USER` / `DATABASE_PASSWORD` | `auth` / `auth` | Credenciais do Postgres |
| `DB_POOL_SIZE` | `10` | `maximumPoolSize` do HikariCP |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` | Redis (blacklist + rate limit) |
| `SMTP_HOST` / `SMTP_PORT` | `localhost` / `1025` | SMTP (Mailpit em dev) |
| `JWT_SECRET` | *(obrigatório em prod; default só no perfil dev)* | Segredo HS256, ≥ 32 bytes |
| `JWT_ACCESS_TTL` / `JWT_REFRESH_TTL` | `15m` / `7d` | Duração dos tokens |
| `BCRYPT_STRENGTH` | `10` | Cost factor do BCrypt (não reduzir por performance) |
| `RATE_LIMIT_CAPACITY` / `RATE_LIMIT_PERIOD` | `5` / `1m` | Limite por IP em login/register/forgot-password |
| `RATE_LIMIT_TRUST_XFF` | `false` | Confiar em `X-Forwarded-For` para o IP do cliente. Só ligar atrás de um reverse proxy que sobrescreve o header — caso contrário o cliente forja o IP e escapa do limite |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:3000,http://localhost:5173` | Origens liberadas |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | dummy | OAuth2 Google |
| `OAUTH2_REDIRECT_URI` | `http://localhost:3000/oauth/callback` | Redirect pós-login Google |
| `APP_BASE_URL` | `http://localhost:8080` | Base dos links de e-mail |

## Escalando horizontalmente

O serviço é stateless: a validação de access token é só verificação de assinatura (não toca banco), então rotas autenticadas escalam linearmente com réplicas atrás de um load balancer. O estado compartilhado só é tocado em `login`/`refresh`/`logout`.

**Rate limit é global.** O Bucket4j usa backend Redis (`LettuceBasedProxyManager`), não in-memory. Com N réplicas o limite continua sendo 5 req/min por IP no total — verificável subindo 2 instâncias apontando para o mesmo Redis.

**Pool de conexões (a conta que não pode ser violada):** `N_instâncias × maximumPoolSize ≤ max_connections` do Postgres. O pool está explícito em `application.yml` (`DB_POOL_SIZE`, default 10). O Postgres padrão aceita ~100 conexões, então a partir de ~8–9 réplicas coloque um **PgBouncer em modo transaction** na frente do banco e aponte `DATABASE_URL` para ele.

**BCrypt é CPU-bound.** Cada hash ocupa um core por ~50–100 ms, limitando logins a dezenas/s por core — esse é o gargalo real de `login`/`register`, não o tráfego autenticado. Mitigação: escalar horizontalmente. Não reduza `BCRYPT_STRENGTH` abaixo de 10 por performance — é segurança.

**Health checks para o LB:** `management.endpoint.health.probes.enabled=true` expõe `/actuator/health/liveness` e `/actuator/health/readiness`; o readiness inclui conectividade com Postgres e Redis, então o LB só roteia para instâncias realmente prontas.

**Observabilidade:** métricas Prometheus em `/actuator/prometheus` (adicione a dependência `micrometer-registry-prometheus` ao levar para produção).

## Deploy em produção (VPS)

Arquivos de produção **separados** do compose de dev: [docker-compose.prod.yml](docker-compose.prod.yml) e [.env.prod.example](.env.prod.example). Sobem app + Postgres + Redis; **Postgres e Redis não expõem porta no host** (só a rede interna do Docker os acessa), e a app escuta apenas em `127.0.0.1:8080`.

```bash
# 1. Configurar os segredos
cp .env.prod.example .env.prod
openssl rand -base64 48        # gere o JWT_SECRET e cole no .env.prod
# preencha também POSTGRES_PASSWORD, SMTP_*, APP_BASE_URL, CORS_ALLOWED_ORIGINS

# 2. Subir
docker compose --env-file .env.prod -f docker-compose.prod.yml up -d --build

# 3. Verificar
docker compose -f docker-compose.prod.yml ps        # todos healthy
curl http://127.0.0.1:8080/actuator/health/readiness # {"status":"UP"}
```

O container roda com o perfil `prod` (`SPRING_PROFILES_ACTIVE=prod`), que **não tem fallback para o `JWT_SECRET`** — se a variável faltar, a app se recusa a subir (evita rodar com segredo de dev). Migrations Flyway rodam automaticamente no start.

**TLS/HTTPS:** a app fica no loopback de propósito. Coloque um reverse proxy na frente (Caddy, Nginx, Cloudflare Tunnel) terminando HTTPS e encaminhando para `127.0.0.1:8080`. Se o proxy sobrescrever `X-Forwarded-For`, ligue `RATE_LIMIT_TRUST_XFF=true` no `.env.prod` para o rate limit usar o IP real do cliente.

**Segredos:** `.env.prod` está no `.gitignore` — nunca versione. Só os `*.example` vão para o git.

## O que falta implementar

Todos os critérios de aceitação **obrigatórios** da spec estão atendidos (`mvn clean verify` → 32/32 verdes, endpoints validados manualmente). Os itens abaixo são recomendados/opcionais (seção 10 da spec) ou evoluções para produção — **nenhum é bloqueante**. Detalhamento e rastreio em [progress.md](progress.md).

- **Observabilidade Prometheus** — endpoint já exposto na config; falta a dependência `micrometer-registry-prometheus` no `pom.xml` para responder de fato.
- **Logs estruturados em JSON** — recomendado na spec §10; ainda não configurado.
- **Teste de integração do fluxo OAuth2 Google** — o callback está implementado, mas sem teste automatizado (exige mockar o provider); manualmente só validável com credenciais Google reais.
- **RS256 (chave assimétrica)** — a spec deixou HS256 ou RS256 como opção; hoje usa HS256. Trocar se o token precisar ser validado por outros serviços.
- **Limpeza de refresh tokens expirados/revogados** — hoje acumulam na tabela; falta um job de expurgo periódico.
