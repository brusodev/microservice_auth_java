# Progresso — Auth Service

Estado de execução. Arquitetura em [plan.md](plan.md); spec em [spec-auth-service-spring.md](spec-auth-service-spring.md).

**Status geral:** todos os critérios de aceitação (obrigatórios) da spec atendidos. `mvn clean verify` → **32/32 testes verdes**. Endpoints validados manualmente com curl contra a infra real (Postgres + Redis + Mailpit via docker compose).

## Incrementos concluídos

- [x] Esqueleto Spring Initializr compilando com `/actuator/health`.
- [x] Entidade `User` + `UserRepository` + migration Flyway `V1`.
- [x] `SecurityConfig` + BCrypt + `/register` e `/login`.
- [x] `JwtService` + `JwtAuthenticationFilter` + rota protegida `/users/me`.
- [x] Refresh token com rotação (Postgres, migration `V2`) + detecção de reuso (revoga cadeia).
- [x] Blacklist Redis + `/logout`.
- [x] Rate limit Bucket4j com backend Redis (`429`), keyado por IP real e path normalizado.
- [x] OAuth2 Google (`OAuth2SuccessHandler`) + verificação de e-mail e reset de senha (Mailpit).
- [x] Swagger, `GlobalExceptionHandler`, `docker-compose.yml`, `Dockerfile` multi-stage.
- [x] `README.md` + `requests.http` + `mvn clean verify` final verde.
- [x] Auditoria de segurança: corrigidos 2 bypasses de rate limit (X-Forwarded-For spoofing e URL-encoded path), com testes de regressão.

## Testes (32)

| Suíte | Testes | Cobre |
|---|---|---|
| `JwtServiceTest` | 5 | emissão, claims, assinatura errada, expiração, segredo curto |
| `AuthServiceTest` | 8 | hash de senha, e-mail duplicado, credenciais, rotação, reuso |
| `AuthFlowIntegrationTest` | 14 | fluxo completo, 401/409/400, rotação, reuso→cadeia, logout→blacklist, verify-email, forgot/reset |
| `RateLimitIntegrationTest` | 4 | 429 após limite, não afeta outras rotas, bypass XFF, bypass path encoding |
| `AuthServiceApplicationTests` | 1 | context loads |

## Falta implementar (não bloqueante — itens recomendados/opcionais da spec)

Nenhum destes é critério de aceitação obrigatório. São o "nice to have" da seção 10 e evoluções para produção real.

- [ ] **Observabilidade Prometheus** (spec §10, "recomendado"). O endpoint `/actuator/prometheus` está exposto na config, mas falta a dependência `io.micrometer:micrometer-registry-prometheus` no `pom.xml` para ele responder de fato.
- [ ] **Logs estruturados em JSON** (spec §10, "recomendado"). Facilitaria correlação e análise de latência login vs. rotas autenticadas.
- [ ] **Teste de integração do fluxo OAuth2 Google.** O código do callback está implementado, mas não há teste automatizado — exigiria mockar o provider OAuth2. Manualmente só validável com credenciais Google reais (com as dummy, `/oauth2/authorization/google` redireciona ao Google e para aí).
- [ ] **RS256 (chave assimétrica) em vez de HS256** (spec §5, deixado como opção). Recomendado se o token precisar ser validado por outros serviços sem compartilhar o segredo.
- [ ] **Limpeza de refresh tokens expirados/revogados.** Hoje eles só acumulam na tabela `refresh_tokens`. Um job agendado (ou índice + `DELETE` periódico) evitaria crescimento indefinido.

## Notas de ambiente

- **Java 25:** `pom.xml`/`Dockerfile` usam Java 25 (Temurin instalado). O `mvnw` compila e testa nessa versão.
- **Testcontainers ≥ 1.21.4** é necessário para o Docker Engine 29+ (versões anteriores pinam Docker API 1.32, rejeitada). No Docker Desktop Windows, `~/.testcontainers.properties` com `docker.host=npipe:////./pipe/dockerDesktopLinuxEngine` se o daemon não for encontrado.
- **Portas:** compose expõe Postgres em `${POSTGRES_PORT:-5432}` (usei 5433 localmente por conflito) e a app padrão em 8080.
