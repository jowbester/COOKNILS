// Zugriff auf die Server-API. Die Anmeldung läuft über ein HttpOnly-Cookie.

export class ApiError extends Error {
  constructor(message: string, readonly status: number) {
    super(message)
  }
}

/** Wird aufgerufen, wenn der Server "nicht angemeldet" meldet. */
let onUnauthorized: () => void = () => {}
export function setUnauthorizedHandler(handler: () => void) {
  onUnauthorized = handler
}

async function handle<T>(res: Response): Promise<T> {
  if (res.status === 401 && !res.url.endsWith('/api/login') && !res.url.endsWith('/api/me')) onUnauthorized()
  if (!res.ok) {
    let message = `Fehler ${res.status}`
    try {
      const body = await res.json()
      if (body?.error) message = body.error
    } catch {
      // keine JSON-Antwort
    }
    if (res.status === 502 || res.status === 504) message = 'Server nicht erreichbar'
    throw new ApiError(message, res.status)
  }
  if (res.status === 204) return undefined as T
  const type = res.headers.get('content-type') ?? ''
  return (type.includes('json') ? await res.json() : await res.text()) as T
}

async function request<T>(method: string, path: string, body?: unknown): Promise<T> {
  let res: Response
  try {
    res = await fetch(path, {
      method,
      credentials: 'same-origin',
      headers: body === undefined ? {} : { 'Content-Type': 'application/json' },
      body: body === undefined ? undefined : JSON.stringify(body),
    })
  } catch {
    throw new ApiError('Server nicht erreichbar – bist du im Heimnetz?', 0)
  }
  return handle<T>(res)
}

export const api = {
  get: <T>(path: string) => request<T>('GET', path),
  post: <T>(path: string, body?: unknown) => request<T>('POST', path, body ?? {}),
  put: <T>(path: string, body?: unknown) => request<T>('PUT', path, body ?? {}),
  del: <T>(path: string) => request<T>('DELETE', path),

  /** Formular mit Dateien hochladen. */
  async upload<T>(path: string, files: { name: string; blob: Blob }[], fields: Record<string, string> = {}): Promise<T> {
    const form = new FormData()
    for (const [k, v] of Object.entries(fields)) form.append(k, v)
    for (const f of files) form.append('file', f.blob, f.name)
    let res: Response
    try {
      res = await fetch(path, { method: 'POST', credentials: 'same-origin', body: form })
    } catch {
      throw new ApiError('Server nicht erreichbar – bist du im Heimnetz?', 0)
    }
    return handle<T>(res)
  },
}

export function imageUrl(file: string | null | undefined): string | null {
  return file ? `/images/${encodeURIComponent(file)}` : null
}

export function errorText(e: unknown): string {
  return e instanceof Error ? e.message : String(e)
}
