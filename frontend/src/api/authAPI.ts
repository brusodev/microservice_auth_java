import type {
  ApiError,
  LoginPayload,
  RegisterPayload,
  TokenResponse,
  UserResponse,
} from './types'

const API_URL = import.meta.env.VITE_API_URL as string

if (!API_URL) {
  throw new Error('VITE_API_URL não definida. Copie frontend/.env.example para .env')
}

export class ApiRequestError extends Error {
  status: number
  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(`${API_URL}${path}`, {
    ...init,
    headers: { 'Content-Type': 'application/json', ...init?.headers },
  })

  const text = await res.text()
  const body = text ? JSON.parse(text) : null

  if (!res.ok) {
    const message = (body as ApiError)?.message ?? `Erro ${res.status}`
    throw new ApiRequestError(res.status, message)
  }
  return body as T
}

export const authAPI = {
  register: (payload: RegisterPayload) =>
    request<UserResponse>('/api/auth/register', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  login: (payload: LoginPayload) =>
    request<TokenResponse>('/api/auth/login', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  me: (accessToken: string) =>
    request<UserResponse>('/api/users/me', {
      headers: { Authorization: `Bearer ${accessToken}` },
    }),

  logout: (accessToken: string) =>
    request<{ message: string }>('/api/auth/logout', {
      method: 'POST',
      headers: { Authorization: `Bearer ${accessToken}` },
    }),
}
