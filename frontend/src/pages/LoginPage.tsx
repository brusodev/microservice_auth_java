import { useState } from 'react'
import { authAPI, ApiRequestError } from '../api/authAPI'
import { useAuth } from '../auth/AuthContext'

const EMPTY_FORM = { email: '', password: '' }

export default function LoginPage({ onGoToRegister }: { onGoToRegister: () => void }) {
  const { login } = useAuth()
  const [form, setForm] = useState(EMPTY_FORM)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    setError('')
    setLoading(true)
    try {
      const tokens = await authAPI.login(form)
      // login() já busca /users/me e monta a sessão.
      await login(tokens)
    } catch (err) {
      if (err instanceof ApiRequestError && err.status === 429) {
        setError('Muitas tentativas. Aguarde um minuto e tente de novo.')
      } else {
        setError(err instanceof ApiRequestError ? err.message : 'Falha ao entrar')
      }
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="card">
      <h1>Entrar</h1>
      <form onSubmit={handleSubmit}>
        <label>
          E-mail
          <input
            type="email"
            value={form.email}
            onChange={(e) => setForm({ ...form, email: e.target.value })}
            required
          />
        </label>
        <label>
          Senha
          <input
            type="password"
            value={form.password}
            onChange={(e) => setForm({ ...form, password: e.target.value })}
            required
          />
        </label>
        <button type="submit" disabled={loading}>
          {loading ? 'Entrando…' : 'Entrar'}
        </button>
      </form>

      {error && <p className="error">{error}</p>}

      <p className="switch">
        Não tem conta?{' '}
        <button type="button" className="link" onClick={onGoToRegister}>
          Criar conta
        </button>
      </p>
    </div>
  )
}
