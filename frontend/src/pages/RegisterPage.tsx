import { useState } from 'react'
import { authAPI, ApiRequestError } from '../api/authAPI'

const EMPTY_FORM = { name: '', email: '', password: '' }

export default function RegisterPage({ onGoToLogin }: { onGoToLogin: () => void }) {
  const [form, setForm] = useState(EMPTY_FORM)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [success, setSuccess] = useState('')

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    setError('')
    setSuccess('')
    setLoading(true)
    try {
      const user = await authAPI.register(form)
      setSuccess(`Usuário ${user.email} criado. Verifique o e-mail no Mailpit e faça login.`)
      setForm(EMPTY_FORM)
    } catch (err) {
      setError(err instanceof ApiRequestError ? err.message : 'Falha ao registrar')
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="card">
      <h1>Criar conta</h1>
      <form onSubmit={handleSubmit}>
        <label>
          Nome
          <input
            value={form.name}
            onChange={(e) => setForm({ ...form, name: e.target.value })}
            required
          />
        </label>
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
          Senha (mín. 8 caracteres)
          <input
            type="password"
            value={form.password}
            onChange={(e) => setForm({ ...form, password: e.target.value })}
            minLength={8}
            required
          />
        </label>
        <button type="submit" disabled={loading}>
          {loading ? 'Criando…' : 'Criar conta'}
        </button>
      </form>

      {error && <p className="error">{error}</p>}
      {success && <p className="success">{success}</p>}

      <p className="switch">
        Já tem conta?{' '}
        <button type="button" className="link" onClick={onGoToLogin}>
          Fazer login
        </button>
      </p>
    </div>
  )
}
