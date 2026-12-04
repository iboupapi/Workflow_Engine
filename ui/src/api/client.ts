const BASE_URL = (import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080').replace(/\/$/, '')

let bearerToken: string | null = null
let simulatedRole: string | null = null
const devTokens = new Map<string, string>()
const pendingDevTokenRequests = new Map<string, Promise<string>>()
const TOKEN_STORAGE_KEY = 'workflow.admin.token'

export function setSimulatedRole(role: string | null): void {
  simulatedRole = role
}

export function getSimulatedRole(): string | null {
  return simulatedRole
}

export function setDevToken(role: string, token: string | null): void {
  if (token) devTokens.set(role, token)
  else devTokens.delete(role)
}

/**
 * Le jeton reçu au login est conservé dans la session du navigateur.
 */
export function setToken(token: string | null): void {
  bearerToken = token
  if (typeof window !== 'undefined') {
    if (token) window.sessionStorage.setItem(TOKEN_STORAGE_KEY, token)
    else window.sessionStorage.removeItem(TOKEN_STORAGE_KEY)
    window.dispatchEvent(new Event('admin-auth-change'))
  }
}

export function getSessionToken(): string | null {
  if (typeof window === 'undefined') return null
  const stored = window.sessionStorage.getItem(TOKEN_STORAGE_KEY)
  if (!stored) return null
  try {
    const payload = JSON.parse(atob(stored.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'))) as { exp?: number }
    if (typeof payload.exp !== 'number' || payload.exp * 1000 <= Date.now()) {
      setToken(null)
      return null
    }
  } catch {
    setToken(null)
    return null
  }
  bearerToken = stored
  return stored
}

export class ApiError extends Error {
  readonly status: number
  readonly code: string
  /** Ecarts de validation du formulaire (FRM-03), vides pour les autres refus. */
  readonly violations: string[]

  constructor(status: number, code: string, message: string, violations: string[] = []) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.violations = violations
  }
}

export function apiGet<T>(path: string): Promise<T> {
  return request<T>('GET', path)
}

export function apiPost<T>(path: string, body: unknown): Promise<T> {
  return request<T>('POST', path, body)
}

export function apiPatch<T>(path: string, body: unknown): Promise<T> {
  return request<T>('PATCH', path, body)
}

export function apiDelete<T>(path: string): Promise<T> {
  return request<T>('DELETE', path)
}

export function apiPostYaml<T>(path: string, body: string): Promise<T> {
  return request<T>('POST', path, body, 'application/x-yaml')
}

/**
 * Envoi multipart (FRM-05) : le navigateur fixe lui-meme le `Content-Type` avec sa
 * frontiere, un en-tete explicite casserait l'analyse cote serveur.
 */
export function apiUpload<T>(path: string, form: FormData): Promise<T> {
  return request<T>('POST', path, form)
}

/**
 * Telechargement authentifie : le jeton vit dans la memoire de l'application et non dans
 * un cookie, un simple lien ne pourrait donc pas s'authentifier ; on recupere le contenu
 * puis on declenche l'enregistrement local depuis un objet temporaire.
 */
export async function apiDownload(path: string, filename: string): Promise<void> {
  if (path.startsWith('/api/admin/')) await ensureSessionToken()
  const headers: Record<string, string> = { Accept: '*/*' }
  if (bearerToken) {
    headers.Authorization = `Bearer ${bearerToken}`
  }
  if (simulatedRole) {
    headers['X-Simulated-Role'] = simulatedRole
  }
  const response = await authenticatedFetch(path, { method: 'GET', headers })
  if (!response.ok) {
    if (response.status === 401 && path.startsWith('/api/admin/')) setToken(null)
    throw await failure(response)
  }
  const url = URL.createObjectURL(await response.blob())
  try {
    const link = document.createElement('a')
    link.href = url
    link.download = filename
    document.body.append(link)
    link.click()
    link.remove()
  } finally {
    URL.revokeObjectURL(url)
  }
}

/** Charge un contenu authentifie pour une previsualisation locale sans lancer d'action metier. */
export async function apiBlobUrl(path: string): Promise<string> {
  if (path.startsWith('/api/admin/')) await ensureSessionToken()
  const headers: Record<string, string> = { Accept: '*/*' }
  if (bearerToken) headers.Authorization = `Bearer ${bearerToken}`
  if (simulatedRole) headers['X-Simulated-Role'] = simulatedRole
  const response = await authenticatedFetch(path, { method: 'GET', headers })
  if (!response.ok) throw await failure(response)
  return URL.createObjectURL(await response.blob())
}

async function request<T>(method: string, path: string, body?: unknown, contentType?: string): Promise<T> {
  if (path.startsWith('/api/admin/')) await ensureSessionToken()
  const multipart = body instanceof FormData
  const headers: Record<string, string> = { Accept: 'application/json' }
  if (body !== undefined && !multipart) {
    headers['Content-Type'] = contentType ?? 'application/json'
  }
  if (bearerToken) {
    headers.Authorization = `Bearer ${bearerToken}`
  }
  if (simulatedRole) {
    headers['X-Simulated-Role'] = simulatedRole
  }
  const response = await authenticatedFetch(path, {
    method,
    headers,
    body:
      body === undefined
        ? undefined
        : multipart
          ? (body as FormData)
          : contentType === 'application/x-yaml' ? (body as string) : JSON.stringify(body),
  })
  if (!response.ok) {
    if (response.status === 401 && path.startsWith('/api/admin/')) setToken(null)
    throw await failure(response)
  }
  if (response.status === 204) {
    return undefined as T
  }
  return (await response.json()) as T
}

async function ensureSessionToken(): Promise<void> {
  if (!bearerToken) getSessionToken()
}

async function authenticatedFetch(path: string, options: RequestInit): Promise<Response> {
  const send = () => {
    const headers = new Headers(options.headers)
    const token = tokenForPath(path)
    if (token) headers.set('Authorization', `Bearer ${token}`)
    else headers.delete('Authorization')
    if (isExecutionPath(path) && simulatedRole) {
      headers.set('X-Simulated-Role', simulatedRole)
    } else {
      headers.delete('X-Simulated-Role')
    }
    return fetch(`${BASE_URL}${path}`, { ...options, headers })
  }

  let response = await send()
  if (response.status === 401 && isExecutionPath(path) && simulatedRole) {
    await refreshDevToken(simulatedRole)
    response = await send()
  }
  if (response.status === 401 && path.startsWith('/api/admin/')) setToken(null)
  return response
}

function tokenForPath(path: string): string | null {
  const adminToken = getSessionToken() ?? bearerToken
  if (isExecutionPath(path) && simulatedRole) {
    return devTokens.get(simulatedRole) ?? adminToken
  }
  return adminToken
}

function isExecutionPath(path: string): boolean {
  const pathname = path.split(/[?#]/, 1)[0]
  return pathname.startsWith('/api/instances/')
    || pathname === '/api/instances'
    || pathname.startsWith('/api/tasks/')
    || pathname === '/api/tasks'
    || pathname === '/api/request-types'
    || pathname.startsWith('/api/request-types/')
}

async function refreshDevToken(role: string): Promise<string> {
  const pending = pendingDevTokenRequests.get(role)
  if (pending) return pending

  const request = (async () => {
    const headers: Record<string, string> = { Accept: 'application/json' }
    const token = getSessionToken() ?? bearerToken
    if (token) headers.Authorization = `Bearer ${token}`
    const response = await fetch(`${BASE_URL}/api/dev/tokens/${encodeURIComponent(role)}`, {
      headers,
    })
    if (!response.ok) throw await failure(response)
    const result = await response.json() as { token?: string }
    if (!result.token) {
      throw new ApiError(502, 'DEV_TOKEN_MISSING', 'Le serveur n’a pas renvoyé de jeton de développement.')
    }
    devTokens.set(role, result.token)
    return result.token
  })()
  pendingDevTokenRequests.set(role, request)
  try {
    return await request
  } finally {
    pendingDevTokenRequests.delete(role)
  }
}

/** Corps d'erreur du moteur (contrat `ErrorBody` / `FormErrorBody`) converti en exception. */
async function failure(response: Response): Promise<ApiError> {
  let code = `HTTP_${response.status}`
  let message = response.statusText
  let violations: string[] = []
  try {
    const parsed = (await response.json()) as {
      code?: string
      message?: string
      violations?: string[]
    }
    code = parsed.code ?? code
    message = parsed.message ?? message
    violations = parsed.violations ?? violations
  } catch {
    // corps non JSON : on garde le message HTTP
  }
  // HTTP/2 ne fournit pas de statusText : le refus doit rester lisible.
  return new ApiError(response.status, code, message || code, violations)
}
