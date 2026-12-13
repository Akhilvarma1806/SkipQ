import { useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { apiFetch } from '../lib/api.js'

const POLL_INTERVAL_MS = 5000

const STATUS_MESSAGES = {
  WAITING: 'Please wait nearby. This page refreshes automatically.',
  SERVING: 'It is your turn! Please proceed to the counter.',
  COMPLETED: 'Your visit is completed. Thank you!',
  SKIPPED: 'Your token was skipped. Please check with staff or rejoin.',
}

export default function TokenStatusPage() {
  const { id } = useParams()

  const [token, setToken] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [lastUpdated, setLastUpdated] = useState('')

  useEffect(() => {
    let active = true
    let controller = new AbortController()

    async function fetchToken() {
      controller.abort()
      controller = new AbortController()

      try {
        const data = await apiFetch(`/api/tokens/${id}`, { signal: controller.signal })
        if (!active) {
          return
        }
        setToken(data)
        setError('')
        setLastUpdated(new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit' }))
      } catch (err) {
        if (!active || err.name === 'AbortError' || err.status === 401) {
          return
        }
        setError(err.message || 'Unable to load token status.')
      } finally {
        if (active) {
          setLoading(false)
        }
      }
    }

    fetchToken()
    const timerId = window.setInterval(fetchToken, POLL_INTERVAL_MS)

    return () => {
      active = false
      window.clearInterval(timerId)
      controller.abort()
    }
  }, [id])

  return (
    <section className="page">
      {loading && <div className="card status-box">Loading your token...</div>}

      {!loading && error && !token && (
        <div className="card">
          <div className="alert alert-error" role="alert">
            {error}
          </div>
          <Link className="btn btn-secondary btn-full" to="/">
            Back to Services
          </Link>
        </div>
      )}

      {token && (
        <div className="card token-card">
          <div className="token-header">
            <span className="eyebrow">{token.serviceName}</span>
            <span className={`badge badge-${token.status.toLowerCase()}`}>{token.status}</span>
          </div>

          <div className="token-number" aria-label="Token number">
            #{token.tokenNumber}
          </div>

          <p className="token-message">{STATUS_MESSAGES[token.status] || ''}</p>

          <div className="metrics">
            <div className="metric">
              <span className="metric-label">People Ahead</span>
              <span className="metric-value">{token.peopleAhead}</span>
            </div>
            <div className="metric">
              <span className="metric-label">Estimated Wait</span>
              <span className="metric-value">{token.estimatedWaitMinutes} min</span>
            </div>
          </div>

          {error && (
            <div className="alert alert-error" role="alert">
              {error}
            </div>
          )}

          <p className="poll-note">
            Live updates every 5s{lastUpdated ? ` · Updated ${lastUpdated}` : ''}
          </p>

          <Link className="btn btn-secondary btn-full" to="/">
            All Services
          </Link>
        </div>
      )}
    </section>
  )
}
