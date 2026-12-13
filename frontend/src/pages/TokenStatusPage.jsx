import { useEffect, useRef, useState } from 'react'
import { Link, useLocation, useParams } from 'react-router-dom'
import { apiFetch } from '../lib/api.js'

const POLL_INTERVAL_MS = 5000
const MAX_DOTS = 10

const STATUS_MESSAGES = {
  WAITING: 'Please wait nearby. Your ticket updates automatically.',
  SERVING: 'It is your turn! Please proceed to the counter.',
  COMPLETED: 'Your visit is completed. Thank you!',
  SKIPPED: 'Your token was skipped. Please check with staff or rejoin.',
}

export default function TokenStatusPage() {
  const { id } = useParams()
  const location = useLocation()
  const [slideInOnMount] = useState(() => Boolean(location.state?.justJoined))

  const [token, setToken] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [lastUpdated, setLastUpdated] = useState('')
  const [aheadFlipKey, setAheadFlipKey] = useState(0)
  const [waitFlipKey, setWaitFlipKey] = useState(0)
  const [pulseServing, setPulseServing] = useState(false)

  const prevSnapshotRef = useRef(null)

  useEffect(() => {
    let active = true
    let controller = new AbortController()
    prevSnapshotRef.current = null

    async function fetchToken() {
      controller.abort()
      controller = new AbortController()

      try {
        const data = await apiFetch(`/api/tokens/${id}`, { signal: controller.signal })
        if (!active) {
          return
        }

        const prev = prevSnapshotRef.current
        const changed =
          !prev ||
          prev.status !== data.status ||
          prev.peopleAhead !== data.peopleAhead ||
          prev.estimatedWaitMinutes !== data.estimatedWaitMinutes ||
          prev.tokenNumber !== data.tokenNumber

        if (prev) {
          if (data.peopleAhead !== prev.peopleAhead) {
            setAheadFlipKey((count) => count + 1)
          }
          if (data.estimatedWaitMinutes !== prev.estimatedWaitMinutes) {
            setWaitFlipKey((count) => count + 1)
          }
        }

        if (data.status === 'SERVING' && prev?.status !== 'SERVING') {
          setPulseServing(true)
        } else if (data.status !== 'SERVING') {
          setPulseServing(false)
        }

        if (changed) {
          prevSnapshotRef.current = {
            status: data.status,
            peopleAhead: data.peopleAhead,
            estimatedWaitMinutes: data.estimatedWaitMinutes,
            tokenNumber: data.tokenNumber,
          }
          setToken(data)
        }

        setError('')
        setLastUpdated(
          new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit' })
        )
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

  const visibleDots = token ? Math.min(token.peopleAhead, MAX_DOTS) : 0
  const extraAhead = token ? Math.max(0, token.peopleAhead - MAX_DOTS) : 0
  const ticketClasses = [
    'ticket',
    token ? `ticket-${token.status.toLowerCase()}` : '',
    slideInOnMount ? 'ticket-slide-in' : '',
    pulseServing ? 'ticket-serving-pulse' : '',
  ]
    .filter(Boolean)
    .join(' ')

  return (
    <section className="page">
      {loading && <div className="card status-box">Printing your ticket...</div>}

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
        <article className={ticketClasses} onAnimationEnd={() => setPulseServing(false)}>
          <div className="ticket-top">
            <div className="ticket-header">
              <span className="eyebrow">{token.serviceName}</span>
              <span className={`badge badge-${token.status.toLowerCase()}`}>{token.status}</span>
            </div>

            <div className="ticket-number-block">
              <span className="ticket-kicker">Your Ticket</span>
              <div className="ticket-number" aria-label="Token number">
                #{token.tokenNumber}
              </div>
            </div>

            <p className="ticket-message">{STATUS_MESSAGES[token.status] || ''}</p>
          </div>

          <div className="ticket-perforation" aria-hidden="true">
            <span className="ticket-cut ticket-cut-left" />
            <span className="ticket-dashed-line" />
            <span className="ticket-cut ticket-cut-right" />
          </div>

          <div className="ticket-bottom">
            <div className="metrics">
              <div className="metric">
                <span className="metric-label">People Ahead</span>
                <span
                  key={`ahead-${aheadFlipKey}`}
                  className={aheadFlipKey > 0 ? 'metric-value number-flip' : 'metric-value'}
                >
                  {token.peopleAhead}
                </span>
                {token.status === 'WAITING' && (
                  <div className="queue-dots-wrap" aria-hidden="true">
                    {visibleDots > 0 ? (
                      <div className="queue-dots">
                        {Array.from({ length: visibleDots }).map((_, index) => (
                          <span key={index} className="queue-dot" />
                        ))}
                        {extraAhead > 0 && <span className="queue-dots-extra">+{extraAhead}</span>}
                      </div>
                    ) : (
                      <span className="queue-dots-clear">Next up</span>
                    )}
                  </div>
                )}
              </div>

              <div className="metric">
                <span className="metric-label">Estimated Wait</span>
                <span
                  key={`wait-${waitFlipKey}`}
                  className={waitFlipKey > 0 ? 'metric-value number-flip' : 'metric-value'}
                >
                  {token.estimatedWaitMinutes} min
                </span>
                <span className="metric-sub">
                  {token.status === 'SERVING' ? 'Counter ready' : 'Approx. time'}
                </span>
              </div>
            </div>

            {error && (
              <div className="alert alert-error" role="alert">
                {error}
              </div>
            )}

            <p className="poll-note">
              Live updates every 5s{lastUpdated ? ` · Checked ${lastUpdated}` : ''}
            </p>

            <Link className="btn btn-secondary btn-full" to="/">
              All Services
            </Link>
          </div>
        </article>
      )}
    </section>
  )
}
