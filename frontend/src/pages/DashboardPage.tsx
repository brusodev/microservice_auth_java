import { useState } from 'react'
import { useAuth } from '../auth/AuthContext'

// Decodifica o payload do JWT (base64url) só para exibição — sem validar assinatura.
function decodeJwtPayload(token: string): Record<string, unknown> | null {
  try {
    const payload = token.split('.')[1]
    const json = atob(payload.replace(/-/g, '+').replace(/_/g, '/'))
    return JSON.parse(json)
  } catch {
    return null
  }
}

export default function DashboardPage() {
  const { session, logout } = useAuth()
  const [loggingOut, setLoggingOut] = useState(false)

  if (!session) return null

  const { user, tokens } = session
  const claims = decodeJwtPayload(tokens.accessToken)

  const handleLogout = async () => {
    setLoggingOut(true)
    await logout()
    // não precisa resetar loggingOut: o componente desmonta ao sair da sessão
  }

  return (
    <div className="card wide">
      <div className="dash-header">
        <h1>Dashboard</h1>
        <button onClick={handleLogout} disabled={loggingOut} className="danger">
          {loggingOut ? 'Saindo…' : 'Sair'}
        </button>
      </div>

      <section>
        <h2>Perfil (via /api/users/me)</h2>
        <dl className="profile">
          <dt>Nome</dt><dd>{user.name}</dd>
          <dt>E-mail</dt><dd>{user.email}</dd>
          <dt>Roles</dt><dd>{user.roles.join(', ')}</dd>
          <dt>E-mail verificado</dt><dd>{user.emailVerified ? 'sim' : 'não'}</dd>
          <dt>Provider</dt><dd>{user.provider}</dd>
          <dt>ID</dt><dd className="mono">{user.id}</dd>
        </dl>
      </section>

      <section>
        <h2>Access token (expira em {tokens.expiresIn}s)</h2>
        <pre className="token">{tokens.accessToken}</pre>
        {claims && (
          <>
            <h3>Claims decodificados</h3>
            <pre className="token">{JSON.stringify(claims, null, 2)}</pre>
          </>
        )}
      </section>

      <section>
        <h2>Refresh token</h2>
        <pre className="token">{tokens.refreshToken}</pre>
      </section>
    </div>
  )
}
