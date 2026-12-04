import { useEffect, useState } from 'react'
import { getSessionToken } from './api/client'
import { AdminConsole } from './components/admin/AdminConsole'
import { AdminLogin } from './components/admin/AdminLogin'

/** Point d’entrée de l’application : la console d’administration. */
export default function App() {
  const [authenticated, setAuthenticated] = useState(() => Boolean(getSessionToken()))
  useEffect(() => {
    const update = () => setAuthenticated(Boolean(getSessionToken()))
    window.addEventListener('admin-auth-change', update)
    return () => window.removeEventListener('admin-auth-change', update)
  }, [])
  return authenticated ? <AdminConsole onLogout={() => setAuthenticated(false)} /> : <AdminLogin />
}
