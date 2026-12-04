import { useState } from 'react'
import type { FormEvent } from 'react'
import { KeyRound, LockKeyhole, ShieldCheck } from 'lucide-react'
import { setToken } from '../../api/client'

const API_BASE = (import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080').replace(/\/$/, '')

export function AdminLogin() {
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [pending, setPending] = useState(false)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError('')
    setPending(true)
    try {
      const response = await fetch(`${API_BASE}/api/auth/login`, {
        method: 'POST',
        headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
        body: JSON.stringify({ username, password }),
      })
      const result = await response.json() as { token?: string; message?: string; user?: { role?: string } }
      if (!response.ok || !result.token || result.user?.role !== 'ROLE_ADMIN') {
        setError(response.status === 401 ? 'Identifiant ou mot de passe incorrect.' : result.message ?? 'Connexion impossible. Vérifiez le serveur puis réessayez.')
        return
      }
      setToken(result.token)
    } catch {
      setError('Le serveur est injoignable. Vérifiez que le moteur est démarré.')
    } finally {
      setPending(false)
    }
  }

  return (
    <main className="admin-login-page">
      <header className="admin-login-masthead">
        <div className="admin-login-brand"><span className="admin-login-mark">MF</span><span><strong>Ministère de la Fonction Publique</strong><small>et de la Transformation du Secteur Public</small></span></div>
        <span className="admin-login-republic">RÉPUBLIQUE DU SÉNÉGAL<br /><b>Un Peuple · Un But · Une Foi</b></span>
      </header>
      <section className="admin-login-card" aria-labelledby="login-title">
        <div className="admin-login-emblem"><LockKeyhole size={23} /></div>
        <div className="admin-login-kicker">ESPACE SÉCURISÉ</div>
        <h1 id="login-title">Connexion administrateur</h1>
        <p className="admin-login-intro">Identifiez-vous pour accéder à la console de pilotage du moteur de workflow.</p>
        <form onSubmit={submit}>
          <label htmlFor="admin-username">Identifiant</label>
          <div className="admin-login-input"><KeyRound size={17} /><input id="admin-username" autoComplete="username" value={username} onChange={(event) => setUsername(event.target.value)} required /></div>
          <label htmlFor="admin-password">Mot de passe</label>
          <div className="admin-login-input"><LockKeyhole size={17} /><input id="admin-password" type="password" autoComplete="current-password" value={password} onChange={(event) => setPassword(event.target.value)} required /></div>
          {error && <div className="admin-login-error" role="alert">{error}</div>}
          <button className="admin-login-submit" type="submit" disabled={pending}>{pending ? 'Vérification…' : 'Se connecter'}</button>
        </form>
        <div className="admin-login-secure"><ShieldCheck size={16} /><span>Connexion protégée · Accès réservé aux administrateurs</span></div>
      </section>
      <footer className="admin-login-footer">Moteur de workflow · Console d’administration</footer>
    </main>
  )
}
