import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from 'react'
import { authAPI } from '../api/authAPI'
import type { TokenResponse, UserResponse } from '../api/types'

interface Session {
  tokens: TokenResponse
  user: UserResponse
}

interface AuthContextValue {
  session: Session | null
  login: (tokens: TokenResponse) => Promise<void>
  logout: () => Promise<void>
}

const AuthContext = createContext<AuthContextValue | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  // Token só em memória: some ao recarregar a página (F5 volta ao login).
  const [session, setSession] = useState<Session | null>(null)

  const login = useCallback(async (tokens: TokenResponse) => {
    const user = await authAPI.me(tokens.accessToken)
    setSession({ tokens, user })
  }, [])

  const logout = useCallback(async () => {
    if (session) {
      // Best-effort: blacklista o token no backend; limpa a sessão local de qualquer forma.
      try {
        await authAPI.logout(session.tokens.accessToken)
      } catch {
        // ignore — o objetivo é encerrar a sessão local
      }
    }
    setSession(null)
  }, [session])

  const value = useMemo(() => ({ session, login, logout }), [session, login, logout])

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth() {
  const ctx = useContext(AuthContext)
  if (!ctx) {
    throw new Error('useAuth deve ser usado dentro de AuthProvider')
  }
  return ctx
}
