import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { apiFetch } from '../lib/api.js'

export default function HomePage() {
  const [services, setServices] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [reloadCount, setReloadCount] = useState(0)

  useEffect(() => {
    const controller = new AbortController()

    async function fetchServices() {
      try {
        const data = await apiFetch('/api/services', { signal: controller.signal })
        setServices(data)
      } catch (err) {
        if (err.name === 'AbortError' || err.status === 401) {
          return
        }
        setError(err.message || 'Unable to load services.')
      } finally {
        if (!controller.signal.aborted) {
          setLoading(false)
        }
      }
    }

    fetchServices()
    return () => controller.abort()
  }, [reloadCount])

  function handleRetry() {
    setLoading(true)
    setError('')
    setReloadCount((count) => count + 1)
  }

  return (
    <section className="page">
      <div className="page-head">
        <h1>Choose a Service</h1>
        <p className="subtitle">Join a virtual queue and track your turn from your phone.</p>
      </div>

      {loading && <div className="status-box">Loading services...</div>}

      {!loading && error && (
        <div className="alert alert-error" role="alert">
          <p>{error}</p>
          <button
            type="button"
            className="btn btn-secondary btn-small"
            onClick={handleRetry}
          >
            Try Again
          </button>
        </div>
      )}

      {!loading && !error && services.length === 0 && (
        <div className="status-box">No services available right now.</div>
      )}

      {!loading && !error && services.length > 0 && (
        <ul className="service-list">
          {services.map((service) => (
            <li key={service.id} className="card service-card">
              <div className="service-info">
                <h2>{service.name}</h2>
                <p className="meta">
                  <span className="time-pill">~{service.avgMinutes} min / person</span>
                </p>
              </div>
              <Link className="btn btn-primary" to={`/join/${service.id}`}>
                Join Queue
              </Link>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
