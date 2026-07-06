# Frontend — Auth Service (teste)

SPA mínima em React + TypeScript (Vite) para exercitar o fluxo básico do backend: criar usuário, login, ver o token gerado, acessar um dashboard e fazer logout.

## Rodar

Pré-requisito: o backend no ar (ver README da raiz) e a infra (`docker compose up -d`).

```bash
cd frontend
cp .env.example .env      # ajuste VITE_API_URL se o backend não estiver em :8080
npm install
npm run dev               # http://localhost:5173
```

> A porta 5173 já está liberada no CORS do backend (`CORS_ALLOWED_ORIGINS`). Se subir o backend em outra porta (ex.: 8081), aponte `VITE_API_URL=http://localhost:8081` no `.env`.

## O que dá pra testar

1. **Criar conta** — `POST /api/auth/register`. O e-mail de verificação aparece no Mailpit (`http://localhost:8025`).
2. **Login** — `POST /api/auth/login`; o app guarda o par de tokens em memória e busca o perfil.
3. **Dashboard** — mostra o perfil (`GET /api/users/me`), o access token com os **claims decodificados**, e o refresh token.
4. **Logout** — `POST /api/auth/logout` (blacklista o access token no Redis) e limpa a sessão.

## Decisões

- **Token só em memória** (no estado do React): some ao recarregar a página. Mais simples e imune a XSS via storage — adequado para um app de teste.
- **fetch + Context**, sem libs de estado/HTTP extras.
- `authAPI` centraliza as chamadas; erros do backend (formato `{status, message, ...}`) viram `ApiRequestError`.

## Estrutura

```
src/
├── api/          authAPI.ts (fetch), types.ts
├── auth/         AuthContext.tsx (sessão em memória)
├── pages/        RegisterPage, LoginPage, DashboardPage
├── App.tsx       roteamento por estado (sem sessão → login/register; com → dashboard)
└── main.tsx
```
