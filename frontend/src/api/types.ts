export interface RegisterPayload {
  email: string
  password: string
  name: string
}

export interface LoginPayload {
  email: string
  password: string
}

export interface TokenResponse {
  accessToken: string
  refreshToken: string
  tokenType: string
  expiresIn: number
}

export interface UserResponse {
  id: string
  email: string
  name: string
  roles: string[]
  emailVerified: boolean
  provider: string
  createdAt: string
}

// Formato do GlobalExceptionHandler do backend.
export interface ApiError {
  timestamp: string
  status: number
  error: string
  message: string
  path: string
}
