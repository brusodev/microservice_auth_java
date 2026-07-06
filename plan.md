# Plano de implementação — Auth Service

Referência de arquitetura e decisões de design. A especificação completa está em [spec-auth-service-spring.md](spec-auth-service-spring.md); o estado de execução em [progress.md](progress.md).

## Objetivo

Microserviço de autenticação **stateless** baseado em JWT, idiomático de Spring Boot, equivalente a um serviço Python (FastAPI). Prioridades, em ordem: código idiomático → segurança correta → cobertura de testes → facilidade de subir localmente.

## Arquitetura em camadas

```
Controller  (AuthController, UserController)      → HTTP, @Valid, mapeia DTO
   ↓
Service     (AuthService, UserService)            → regra de negócio, @Transactional
   ↓
Repository  (UserRepository, RefreshTokenRepository) → Spring Data JPA
   ↓
Postgres (users, refresh_tokens) + Redis (blacklist, rate limit)
```

Filtros na `SecurityFilterChain`, na ordem: `RateLimitFilter` → `JwtAuthenticationFilter` → resto da cadeia do Spring Security.

## Decisões de design

| Tema | Decisão | Motivo |
|---|---|---|
| Assinatura JWT | HS256 (Nimbus, via `spring-security-oauth2-jose`) | Segredo simétrico basta para um único emissor/validador; decoder **pinado** em HS256 evita algorithm confusion. RS256 fica como evolução para produção multi-serviço |
| Access token | 15 min, claims `sub`/`email`/`roles`/`iat`/`exp`/`jti` | Curta duração limita janela de token roubado; `jti` permite blacklist |
| Refresh token | 384 bits `SecureRandom`, guardado como **SHA-256** no Postgres, com rotação | Vazamento do banco não expõe tokens; rotação + detecção de reuso derruba cadeia inteira |
| Blacklist | Redis, chave = `jti`, TTL = tempo restante do token | Logout invalida access antes do `exp`; expira sozinho |
| Rate limit | Bucket4j com **backend Redis** (Lettuce) | Limite global e correto em cenário multi-instância |
| IP do cliente no rate limit | `getRemoteAddr()`; `X-Forwarded-For` só se `trust-forwarded-for=true` | XFF é forjável; confiar nele sem proxy permite bypass de brute-force |
| Path no rate limit | Path decodificado/normalizado (`UrlPathHelper`) | Evita bypass via `%6Cogin` e afins |
| Senha | BCrypt, cost configurável (default 10) | Padrão de indústria; cost não reduzido por performance |
| Erros | `@RestControllerAdvice` com JSON `{timestamp,status,error,message,path}` | Padronizado, nunca vaza stack trace |
| Config | `${ENV_VAR}` com defaults só no perfil `dev` | Nenhum segredo hardcoded |

## Escalabilidade (multi-instância)

Serviço stateless: validação de access token é só verificação de assinatura (não toca banco), escala linear atrás de LB. Estado compartilhado (refresh no Postgres, blacklist + rate limit no Redis) só é tocado em login/refresh/logout.

- **Pool Postgres:** `N_instâncias × maximumPoolSize ≤ max_connections`. Pool explícito (10). PgBouncer transaction-mode ao escalar.
- **BCrypt** é CPU-bound (~50–100ms/hash) — gargalo real de login/register; mitiga escalando horizontalmente.
- **Health probes** liveness/readiness para o LB só rotear a instâncias prontas.

## Stack

Java 21+ · Spring Boot 3.5 · Spring Security 6 · Spring Data JPA + Hibernate · PostgreSQL + Flyway · Redis (Lettuce) · Bucket4j · Nimbus JOSE · springdoc-openapi · JUnit 5 + Testcontainers.
