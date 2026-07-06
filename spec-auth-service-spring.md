# Microserviço de Autenticação — Spring Boot (Java)

> **Para o agente:** Este documento é a especificação completa. Construa o serviço do zero, suba a infra local via Docker, escreva testes automatizados e valide manualmente cada endpoint. Ao final, reporte o resultado da suíte de testes e um resumo do que foi implementado. Trabalhe em incrementos: gere o esqueleto, faça compilar, depois vá adicionando camada por camada, rodando os testes a cada passo.

---

## 1. Contexto e objetivo

Preciso de um microserviço de autenticação **stateless** baseado em JWT, equivalente a um que já implementei em Python (FastAPI + SQLAlchemy async + bcrypt + OAuth2 + Redis blacklist + rate limit). O objetivo aqui é ter a **versão Spring Boot** desse serviço, seguindo as convenções idiomáticas do ecossistema Spring (não uma tradução literal do Python).

Prioridades, nesta ordem:
1. Código idiomático de Spring Boot (arquitetura em camadas, DI, `SecurityFilterChain`).
2. Segurança correta (hash de senha, rotação de refresh token, validação de JWT).
3. Cobertura de testes que prove que o fluxo funciona.
4. Facilidade de subir e testar localmente com um comando.

---

## 2. Stack obrigatória

- **Java 25 (LTS)**
- **Spring Boot 3.x** (última estável) — gerar via Spring Initializr
- **Maven** como build tool
- **Spring Web** (MVC síncrono, thread-per-request — **não** usar WebFlux)
- **Spring Security 6**
- **Spring Data JPA** + Hibernate
- **PostgreSQL** (driver + banco real, não H2 em produção; H2 pode ser usado só nos testes se facilitar)
- **Flyway** para migrations
- **Nimbus JOSE JWT** (já vem com Spring Security) ou `java-jwt` (Auth0) para emissão/validação de token
- **Spring Data Redis** (Lettuce) para blacklist de tokens revogados
- **Bucket4j** para rate limiting
- **Bean Validation** (Jakarta `@Valid`) nos DTOs
- **JavaMailSender** + **Mailpit** para verificação de e-mail / reset de senha
- **JUnit 5 + Spring Boot Test + Testcontainers** (Postgres e Redis) para testes de integração
- **springdoc-openapi** para documentação Swagger UI

---

## 3. Estrutura de pacotes esperada

```
src/main/java/com/miraluh/authservice/
├── AuthServiceApplication.java
├── config/
│   ├── SecurityConfig.java          # SecurityFilterChain, PasswordEncoder, CORS
│   ├── RedisConfig.java
│   └── OpenApiConfig.java
├── auth/
│   ├── AuthController.java          # /register, /login, /refresh, /logout
│   ├── AuthService.java
│   └── dto/                         # RegisterRequest, LoginRequest, TokenResponse...
├── user/
│   ├── User.java                    # @Entity
│   ├── UserRepository.java          # extends JpaRepository
│   └── UserService.java
├── token/
│   ├── JwtService.java              # emite e valida access/refresh
│   ├── RefreshToken.java            # @Entity (rotação)
│   ├── RefreshTokenRepository.java
│   └── TokenBlacklistService.java   # Redis
├── security/
│   ├── JwtAuthenticationFilter.java # OncePerRequestFilter
│   └── RateLimitFilter.java         # Bucket4j
├── oauth/
│   └── OAuth2SuccessHandler.java    # Google
├── mail/
│   └── MailService.java
└── exception/
    └── GlobalExceptionHandler.java  # @RestControllerAdvice
src/main/resources/
├── application.yml
├── application-dev.yml
└── db/migration/                    # V1__create_users.sql, V2__...
src/test/java/...
```

---

## 4. Requisitos funcionais (endpoints)

| Método | Rota | Auth? | Descrição |
|---|---|---|---|
| `POST` | `/api/auth/register` | Não | Cria usuário. Senha hasheada com BCrypt. Envia e-mail de verificação (Mailpit). |
| `POST` | `/api/auth/login` | Não | Valida credenciais, retorna `accessToken` + `refreshToken`. |
| `POST` | `/api/auth/refresh` | Refresh token | Rotaciona: invalida o refresh usado e emite um novo par. |
| `POST` | `/api/auth/logout` | Access token | Coloca o access token na blacklist (Redis) e revoga o refresh. |
| `GET` | `/api/auth/verify-email?token=...` | Não | Marca `emailVerified = true`. |
| `POST` | `/api/auth/forgot-password` | Não | Envia link de reset (Mailpit). |
| `POST` | `/api/auth/reset-password` | Token de reset | Redefine a senha. |
| `GET` | `/api/users/me` | Access token | Retorna o perfil do usuário autenticado. |
| `GET` | `/oauth2/authorization/google` | Não | Inicia login OAuth2 com Google. |
| `GET` | `/actuator/health` | Não | Health check. |

---

## 5. Regras de negócio e segurança (críticas)

- **Senha:** hash com `BCryptPasswordEncoder` (força padrão). Nunca armazenar em texto puro. Validar política mínima (≥ 8 chars) via Bean Validation.
- **Access token (JWT):** curta duração (**15 min**). Claims: `sub` (userId), `email`, `roles`, `iat`, `exp`. Assinado com HS256 (segredo em `application.yml`, sobreescrito por env var em prod) ou RS256 se preferir chave assimétrica.
- **Refresh token:** longa duração (**7 dias**), persistido no Postgres com **rotação** — a cada `/refresh`, o token antigo é marcado como revogado e um novo é emitido. Detectar reuso de refresh revogado → revogar toda a cadeia do usuário (proteção contra roubo de token).
- **Blacklist (Redis):** no `logout`, o `jti` (ou o token) do access vai pro Redis com TTL igual ao tempo restante do token. O `JwtAuthenticationFilter` checa a blacklist antes de aceitar.
- **Rate limiting (Bucket4j):** aplicar limite mais agressivo em `/login`, `/register`, `/forgot-password` (ex.: 5 req/min por IP). Retornar `429 Too Many Requests` quando estourar. **Importante:** usar Bucket4j com backend no **Redis** (não in-memory), para o limite ser correto em cenário multi-instância. Ver seção 10.
- **Configuração:** segredos e URLs de conexão em `application.yml` com placeholders `${ENV_VAR}`. Nada hardcoded. Perfis `dev` e `prod`.
- **Erros:** `GlobalExceptionHandler` com `@RestControllerAdvice` retornando JSON padronizado (`timestamp`, `status`, `error`, `message`, `path`). Nunca vazar stack trace.
- **CORS:** configurável, liberado para `localhost` em dev.

---

## 6. Infraestrutura local (docker-compose)

Criar um `docker-compose.yml` que suba:
- **postgres** (porta 5432, com volume)
- **redis** (porta 6379)
- **mailpit** (SMTP 1025, UI web 8025)

E um `Dockerfile` multi-stage (build com Maven, runtime com JRE 25 slim) para a própria aplicação. A app deve conseguir subir apontando para esses serviços via `application-dev.yml`.

---

## 7. Testes

**Automatizados (obrigatório):**
- Usar **Testcontainers** para subir Postgres e Redis reais durante os testes de integração.
- **Testes de integração de fluxo completo:**
  - Registro → login → acesso a `/users/me` com o token → sucesso.
  - Login com senha errada → `401`.
  - Refresh rotaciona o token e o antigo deixa de funcionar.
  - Reuso de refresh revogado → cadeia invalidada.
  - Logout → token vai pra blacklist → requisição subsequente com o mesmo token → `401`.
  - Rate limit em `/login` → `429` após estourar o limite.
- **Testes unitários** para `JwtService` (emissão, validação, expiração) e `AuthService`.
- Meta: fluxo principal 100% coberto por teste de integração.

**Manuais (documentar no README):**
Fornecer uma coleção de comandos `curl` (ou arquivo `.http`) cobrindo o happy path completo, para eu rodar na mão e ver funcionando. Exemplo do que espero:

```bash
# 1. Registrar
curl -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"teste@miraluh.dev","password":"senha1234","name":"Bruno"}'

# 2. Login → capturar accessToken e refreshToken
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"teste@miraluh.dev","password":"senha1234"}'

# 3. Acessar rota protegida
curl http://localhost:8080/api/users/me \
  -H "Authorization: Bearer <accessToken>"
```

Verificar o e-mail de verificação chegando na UI do Mailpit (`http://localhost:8025`).

---

## 8. Critérios de aceitação (defina como "pronto")

- [ ] `mvn clean verify` passa com todos os testes verdes.
- [ ] `docker compose up` sobe Postgres + Redis + Mailpit; a app conecta em todos.
- [ ] Todos os endpoints da seção 4 respondem conforme especificado.
- [ ] Todas as regras da seção 5 estão implementadas e cobertas por teste.
- [ ] Swagger UI acessível em `/swagger-ui.html`.
- [ ] `README.md` com: como subir a infra, como rodar a app, como rodar os testes, e a coleção de `curl` do happy path.
- [ ] Nenhum segredo hardcoded no código.

---

## 9. Como o agente deve proceder

1. Gerar o esqueleto (Spring Initializr / estrutura de pacotes) e garantir que **compila e sobe** com um endpoint `/actuator/health`.
2. Adicionar entidade `User` + `UserRepository` + migration Flyway. Testar persistência.
3. Configurar `SecurityConfig` + BCrypt + `/register` e `/login` funcionando (sem JWT ainda). Testar.
4. Adicionar `JwtService` + `JwtAuthenticationFilter` + rota protegida `/users/me`. Testar.
5. Adicionar refresh token com rotação (Postgres). Testar reuso.
6. Adicionar blacklist Redis + `/logout`. Testar.
7. Adicionar Bucket4j (rate limit). Testar `429`.
8. Adicionar OAuth2 Google + verificação de e-mail (Mailpit). Testar.
9. Adicionar Swagger, `GlobalExceptionHandler`, docker-compose, Dockerfile.
10. Escrever o `README.md` e rodar `mvn clean verify` final. Reportar resultado.

> **Regra geral:** a cada passo, rodar os testes e só avançar com a base verde. Se algo não compilar ou um teste quebrar, corrigir antes de seguir. Ao final, me entregue um resumo do que foi feito e a saída da suíte de testes.

---

## 10. Escalabilidade e produção (multi-instância)

O design é **stateless** (JWT), então escala horizontalmente: N instâncias atrás de um load balancer, sem estado compartilhado para validar tokens. A validação de access token não toca o banco — é só verificação de assinatura — então rotas autenticadas escalam para milhares de req/s por instância. O estado compartilhado (refresh tokens no Postgres, blacklist e rate limit no Redis) só é tocado em `login`/`refresh`/`logout`, que são eventos raros no tráfego total.

Implementar os pontos abaixo para o serviço estar correto rodando em múltiplas réplicas:

**Rate limit distribuído.** O Bucket4j **deve** usar backend no Redis (não in-memory). Com in-memory, cada réplica conta separado e o limite efetivo vira `limite × N_réplicas`. Com Redis, o limite é global e correto.

**Pool de conexões do Postgres (footgun ao escalar).** O HikariCP tem ~10 conexões por instância por padrão. A conta que **nunca** pode ser violada: `N_instâncias × maximumPoolSize ≤ max_connections` do Postgres. Deixar o `maximumPoolSize` explícito e conservador em `application.yml` (ex.: 10). Documentar no README que, ao escalar horizontalmente, deve-se colocar um **PgBouncer** (pooling em modo transaction) na frente do Postgres para não estourar `max_connections`.

**BCrypt é CPU-bound (o gargalo real de `login`/`register`).** Cada hash trava um core por ~50–100ms. Isso limita a taxa de logins por instância (dezenas/s por core), não o tráfego autenticado. Mitigação = escalar horizontalmente. **Não** reduzir o cost factor abaixo do padrão só por performance — é segurança. Manter o cost factor configurável via `application.yml` para ajuste consciente.

**Health checks para o load balancer.** Expor `/actuator/health` com os grupos `liveness` e `readiness` do Spring Boot Actuator (`management.endpoint.health.probes.enabled=true`). O `readiness` deve refletir a conectividade com Postgres e Redis, para o LB só rotear tráfego para instâncias realmente prontas. Essencial em Kubernetes/ECS.

**Warmup da JVM.** As primeiras requisições após o start são mais lentas até o JIT compilar. Em carga sustentada isso desaparece. Se o ambiente for serverless/scale-to-zero, considerar isso — para VPS/container sempre-ligado, é irrelevante.

**Observabilidade (recomendado para produção).** Expor métricas via Micrometer + endpoint Prometheus (`/actuator/prometheus`), e logs estruturados em JSON. Facilita enxergar latência de `login` vs. rotas autenticadas e detectar saturação de pool.

### Critérios de aceitação adicionais (produção)
- [ ] Bucket4j configurado com backend Redis (verificável: rodar 2 instâncias e confirmar que o rate limit é global, não por instância).
- [ ] `maximumPoolSize` do Hikari explícito no `application.yml` e documentado no README.
- [ ] `/actuator/health` com probes `liveness`/`readiness` refletindo Postgres + Redis.
- [ ] README com uma seção "Escalando horizontalmente" explicando a conta do pool, PgBouncer e o comportamento do BCrypt sob burst de login.
