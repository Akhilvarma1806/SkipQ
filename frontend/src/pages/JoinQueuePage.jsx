import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { apiFetch } from '../lib/api.js'

export default function JoinQueuePage() {
  const { serviceId } = useParams()
  const navigate = useNavigate()

  const [service, setService] = useState(null)
  const [loadingService, setLoadingService] = useState(true)
  const [joining, setJoining] = useState(false)
  const [error, setError] = useState('')
  const [alreadyInQueue, setAlreadyInQueue] = useState(false)

  useEffect(() => {
    const controller = new AbortController()

    async function loadService() {
      setLoadingService(true)
      setError('')
      try {
        const services = await apiFetch('/api/services', { signal: controller.signal })
        const matched = services.find((item) => String(item.id) === String(serviceId))
        if (!matched) {
          setError('Service not found.')
        } else {
          setService(matched)
        }
      } catch (err) {
        if (err.name === 'AbortError' || err.status === 401) {
          return
        }
        setError(err.message || 'Unable to load service details.')
      } finally {
        if (!controller.signal.aborted) {
          setLoadingService(false)
        }
      }
    }

    loadService()
    return () => controller.abort()
  }, [serviceId])

  async function handleJoin() {
    setJoining(true)
    setError('')
    setAlreadyInQueue(false)

    try {
      const token = await apiFetch('/api/tokens', {
        method: 'POST',
        body: { serviceId: Number(serviceId) },
      })
      navigate(`/token/${token.id}`, {
        replace: true,
        state: { justJoined: true },
      })
    } catch (err) {
      if (err.status === 401) {
        return
      }
      if (err.status === 409) {
        setAlreadyInQueue(true)
        setError('You are already in the queue for this service.')
      } else {
        setError(err.message || 'Could not join the queue.')
      }
    } finally {
      setJoining(false)
    }
  }

  return (
    <section className="page">
      <div className="card">
        {loadingService && <div className="status-box">Loading service details...</div>}

        {!loadingService && service && (
          <>
            <p className="eyebrow">Join Queue</p>
            <h1>{service.name}</h1>
            <p className="subtitle">
              Estimated average time: ~{service.avgMinutes} min per person ahead of you.
            </p>
          </>
        )}

        {error && (
          <div className="alert alert-error" role="alert">
            <p>{error}</p>
            {alreadyInQueue && (
              <p className="alert-hint">
                Finish or wait for your active token before joining this queue again.
              </p>
            )}
          </div>
        )}

        <div className="actions">
          {!loadingService && service && (
            <button
              type="button"
              className="btn btn-primary btn-full"
              disabled={joining || alreadyInQueue}
              onClick={handleJoin}
            >
              {joining ? 'Joining queue...' : 'Confirm & Get Token'}
            </button>
          )}
          <Link className="btn btn-secondary btn-full" to="/">
            Back to Services
          </Link>
        </div>
      </div>
    </section>
  )
}
