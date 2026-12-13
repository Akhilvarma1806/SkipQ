import { useCallback, useEffect, useRef, useState } from 'react'
import { QRCodeSVG } from 'qrcode.react'
import { apiFetch } from '../lib/api.js'

const POLL_INTERVAL_MS = 5000

export default function StaffDashboardPage() {
  const [services, setServices] = useState([])
  const [selectedServiceId, setSelectedServiceId] = useState('')
  const [queue, setQueue] = useState(null)
  const [loadingServices, setLoadingServices] = useState(true)
  const [loadingQueue, setLoadingQueue] = useState(false)
  const [busyAction, setBusyAction] = useState('')
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [lastUpdated, setLastUpdated] = useState('')
  const queueRequestIdRef = useRef(0)

  useEffect(() => {
    const controller = new AbortController()

    async function fetchServices() {
      try {
        const data = await apiFetch('/api/services', { signal: controller.signal })
        setServices(data)
        if (data.length > 0) {
          setSelectedServiceId(String(data[0].id))
          setLoadingQueue(true)
        }
      } catch (err) {
        if (err.name === 'AbortError' || err.status === 401) {
          return
        }
        setError(err.message || 'Unable to load services.')
      } finally {
        if (!controller.signal.aborted) {
          setLoadingServices(false)
        }
      }
    }

    fetchServices()
    return () => controller.abort()
  }, [])

  const loadQueue = useCallback(async (serviceId, signal) => {
    if (!serviceId) {
      return
    }
    const requestId = ++queueRequestIdRef.current
    try {
      const data = await apiFetch(`/api/services/${serviceId}/queue`, { signal })
      if (requestId !== queueRequestIdRef.current) {
        return
      }
      setQueue(data)
      setError('')
      setLastUpdated(new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit' }))
    } catch (err) {
      if (err.name === 'AbortError' || err.status === 401 || requestId !== queueRequestIdRef.current) {
        return
      }
      setError(err.message || 'Unable to load queue status.')
    } finally {
      if (!signal?.aborted && requestId === queueRequestIdRef.current) {
        setLoadingQueue(false)
      }
    }
  }, [])

  useEffect(() => {
    if (!selectedServiceId) {
      return undefined
    }

    let active = true
    let controller = new AbortController()

    async function poll() {
      controller.abort()
      controller = new AbortController()
      if (!active) {
        return
      }
      await loadQueue(selectedServiceId, controller.signal)
    }

    poll()
    const timerId = window.setInterval(poll, POLL_INTERVAL_MS)

    return () => {
      active = false
      window.clearInterval(timerId)
      controller.abort()
    }
  }, [selectedServiceId, loadQueue])

  function handleServiceChange(event) {
    setSelectedServiceId(event.target.value)
    setQueue(null)
    setError('')
    setNotice('')
    setLoadingQueue(true)
  }

  async function handleCallNext() {
    if (!selectedServiceId) {
      return
    }
    setBusyAction('call-next')
    setError('')
    setNotice('')

    try {
      const result = await apiFetch(`/api/services/${selectedServiceId}/call-next`, {
        method: 'POST',
      })
      if (!result.called) {
        setNotice(result.message || 'No waiting tokens in queue.')
      } else {
        setNotice(`Called token #${result.token.tokenNumber}.`)
      }
      await loadQueue(selectedServiceId)
    } catch (err) {
      if (err.status !== 401) {
        setError(err.message || 'Failed to call next token.')
      }
    } finally {
      setBusyAction('')
    }
  }

  async function handleTokenStatus(tokenId, status) {
    setBusyAction(`${status}:${tokenId}`)
    setError('')
    setNotice('')

    try {
      const updated = await apiFetch(`/api/tokens/${tokenId}`, {
        method: 'PATCH',
        body: { status },
      })
      setNotice(`Token #${updated.tokenNumber} marked ${updated.status}.`)
      await loadQueue(selectedServiceId)
    } catch (err) {
      if (err.status !== 401) {
        setError(err.message || `Failed to mark token ${status.toLowerCase()}.`)
      }
    } finally {
      setBusyAction('')
    }
  }

  const joinUrl = selectedServiceId ? `${window.location.origin}/join/${selectedServiceId}` : ''
  const isBusy = busyAction !== ''
  const servingTokens = queue?.servingTokens ?? []
  const currentServing = servingTokens[0] ?? null
  const waitingCount = queue?.waitingCount ?? 0
  const hasServingToken = Boolean(currentServing)

  return (
    <section className="page">
      <div className="page-head">
        <h1>Staff Dashboard</h1>
        <p className="subtitle">Manage active queues, call the next customer, and share the join QR code.</p>
      </div>

      {loadingServices && <div className="status-box">Loading services...</div>}

      {!loadingServices && services.length === 0 && !error && (
        <div className="status-box">No service counters configured.</div>
      )}

      {error && (
        <div className="alert alert-error" role="alert">
          {error}
        </div>
      )}

      {notice && (
        <div className="alert alert-info" role="status">
          {notice}
        </div>
      )}

      {services.length > 0 && (
        <>
          <div className="card">
            <label className="field">
              <span>Service Counter</span>
              <select
                className="select-input"
                value={selectedServiceId}
                disabled={isBusy}
                onChange={handleServiceChange}
              >
                {services.map((service) => (
                  <option key={service.id} value={String(service.id)}>
                    {service.name} (~{service.avgMinutes} min)
                  </option>
                ))}
              </select>
            </label>

            <div className="staff-summary">
              <div className="metric">
                <span className="metric-label">Waiting</span>
                <span className="metric-value">{waitingCount}</span>
              </div>
              <div className="metric">
                <span className="metric-label">Now Serving</span>
                <span className="metric-value">
                  {currentServing ? `#${currentServing.tokenNumber}` : 'None'}
                </span>
              </div>
            </div>

            <button
              type="button"
              className="btn btn-primary btn-full"
              disabled={isBusy || loadingQueue || !selectedServiceId || hasServingToken}
              onClick={handleCallNext}
            >
              {busyAction === 'call-next' ? 'Calling next...' : 'Call Next'}
            </button>

            {hasServingToken && (
              <p className="subtitle">
                Complete or skip token #{currentServing.tokenNumber} before calling the next token.
              </p>
            )}

            <p className="poll-note">
              Live queue · refreshes every 5s{lastUpdated ? ` · Updated ${lastUpdated}` : ''}
            </p>
          </div>

          <div className="card">
            <h2>Current Serving Token</h2>

            {loadingQueue && <p className="subtitle">Loading queue...</p>}

            {!loadingQueue && servingTokens.length === 0 && (
              <p className="subtitle">No token currently being served.</p>
            )}

            {!loadingQueue && servingTokens.length > 0 && (
              <ul className="serving-list">
                {servingTokens.map((token) => (
                  <li key={token.id} className="serving-item">
                    <div className="serving-top">
                      <span className="serving-number">#{token.tokenNumber}</span>
                      <span className="badge badge-serving">{token.status}</span>
                    </div>
                    <div className="action-row">
                      <button
                        type="button"
                        className="btn btn-primary"
                        disabled={isBusy}
                        onClick={() => handleTokenStatus(token.id, 'COMPLETED')}
                      >
                        {busyAction === `COMPLETED:${token.id}` ? 'Completing...' : 'Complete'}
                      </button>
                      <button
                        type="button"
                        className="btn btn-secondary"
                        disabled={isBusy}
                        onClick={() => handleTokenStatus(token.id, 'SKIPPED')}
                      >
                        {busyAction === `SKIPPED:${token.id}` ? 'Skipping...' : 'Skip'}
                      </button>
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </div>

          {joinUrl && (
            <div className="card qr-card">
              <h2>Customer Join QR Code</h2>
              <p className="subtitle">Customers can scan this code to join the selected queue.</p>
              <div className="qr-wrapper">
                <QRCodeSVG
                  value={joinUrl}
                  size={180}
                  marginSize={4}
                  bgColor="#ffffff"
                  fgColor="#111827"
                  title={`QR code for joining ${queue?.serviceName || 'service'}`}
                />
              </div>
              <p className="qr-url">{joinUrl}</p>
            </div>
          )}
        </>
      )}
    </section>
  )
}
