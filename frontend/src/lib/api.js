import { clearAuth, getToken } from './auth.js'

let unauthorizedHandler = null

export function setUnauthorizedHandler(handler) {
  unauthorizedHandler = handler
}

export class ApiError extends Error {
  constructor(status, message, fields = null) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.fields = fields
  }
}

/**
 * Wrapper around fetch that attaches the sessionStorage Bearer JWT,
 * parses JSON error responses, and redirects to /login on 401.
 */
export async function apiFetch(path, options = {}) {
  const { body, headers = {}, skipAuthRedirect = false, signal } = options
  const requestHeaders = { ...headers }

  const token = getToken()
  if (token) {
    requestHeaders.Authorization = `Bearer ${token}`
  }

  let serializedBody = body
  if (body !== undefined && typeof body !== 'string') {
    requestHeaders['Content-Type'] = 'application/json'
    serializedBody = JSON.stringify(body)
  }

  const response = await fetch(path, {
    ...options,
    headers: requestHeaders,
    body: serializedBody,
    signal,
  })

  if (response.status === 401 && !skipAuthRedirect) {
    clearAuth()
    if (unauthorizedHandler) {
      unauthorizedHandler()
    }
    throw new ApiError(401, 'Session expired. Please sign in.')
  }

  const contentType = response.headers.get('content-type') || ''
  const data = contentType.includes('application/json') ? await response.json() : null

  if (!response.ok) {
    const message = data?.error || `Request failed (${response.status})`
    throw new ApiError(response.status, message, data?.fields || null)
  }

  return data
}
