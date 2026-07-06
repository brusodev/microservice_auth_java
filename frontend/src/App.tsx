import { useState } from 'react'
import { useAuth } from './auth/AuthContext'
import LoginPage from './pages/LoginPage'
import RegisterPage from './pages/RegisterPage'
import DashboardPage from './pages/DashboardPage'

export default function App() {
  const { session } = useAuth()
  const [screen, setScreen] = useState<'login' | 'register'>('login')

  if (session) {
    return <DashboardPage />
  }

  return screen === 'login' ? (
    <LoginPage onGoToRegister={() => setScreen('register')} />
  ) : (
    <RegisterPage onGoToLogin={() => setScreen('login')} />
  )
}
