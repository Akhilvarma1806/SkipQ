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

  const [newServiceName, setNewServiceName] = useState('')
  const [newAvgMinutes, setNewAvgMinutes] = useState('')
  const [createError, setCreateError] = useState('')
  const [createFieldErrors, setCreateFieldErrors] = useState(null)

  const [editingService, setEditingService] = useState(false)
  const [editName, setEditName] = useState('')
  const [editAvgMinutes, setEditAvgMinutes] = useState('')
  const [editError, setEditError] = useState('')
  const [editFieldErrors, setEditFieldErrors] = useState(null)
  const [confirmingDelete, setConfirmingDelete] = useState(false)

  const queueRequestIdRef = useRef(0)
  const prevQueueKeyRef = useRef('')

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
      const nextKey = JSON.stringify({
        serviceId: data.serviceId,
        waitingCount: data.waitingCount,
        serving: (data.servingTokens || []).map((t) => `${t.id}:${t.status}`),
      })
      if (nextKey !== prevQueueKeyRef.current) {
        prevQueueKeyRef.current = nextKey
        setQueue(data)
      }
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
    prevQueueKeyRef.current = ''
    setSelectedServiceId(event.target.value)
    setQueue(null)
    setError('')
    setNotice('')
    setEditingService(false)
    setEditError('')
    setEditFieldErrors(null)
    setConfirmingDelete(false)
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

  async function handleCreateService(event) {
    event.preventDefault()
    setBusyAction('create-service')
    setCreateError('')
    setCreateFieldErrors(null)
    setError('')
    setNotice('')

    try {
      const created = await apiFetch('/api/services', {
        method: 'POST',
        body: {
          name: newServiceName,
          avgMinutes: Number(newAvgMinutes),
        },
      })
      const refreshedServices = await apiFetch('/api/services')
      setServices(refreshedServices)
      prevQueueKeyRef.current = ''
      setSelectedServiceId(String(created.id))
      setQueue(null)
      setEditingService(false)
      setConfirmingDelete(false)
      setLoadingQueue(true)
      setNewServiceName('')
      setNewAvgMinutes('')
      setNotice(`Service "${created.name}" added.`)
    } catch (err) {
      if (err.status === 401) {
        return
      }
      setCreateError(err.message || 'Failed to add service.')
      setCreateFieldErrors(err.fields || null)
    } finally {
      setBusyAction('')
    }
  }

  function startEditService() {
    if (!selectedService) {
      return
    }
    setEditingService(true)
    setConfirmingDelete(false)
    setEditName(selectedService.name)
    setEditAvgMinutes(String(selectedService.avgMinutes))
    setEditError('')
    setEditFieldErrors(null)
  }

  async function handleUpdateService(event) {
    event.preventDefault()
    if (!selectedServiceId) {
      return
    }
    setBusyAction('update-service')
    setEditError('')
    setEditFieldErrors(null)
    setError('')
    setNotice('')

    try {
      const updated = await apiFetch(`/api/services/${selectedServiceId}`, {
        method: 'PUT',
        body: {
          name: editName,
          avgMinutes: Number(editAvgMinutes),
        },
      })
      const refreshedServices = await apiFetch('/api/services')
      setServices(refreshedServices)
      setEditingService(false)
      setNotice(`Service "${updated.name}" updated.`)
      await loadQueue(selectedServiceId)
    } catch (err) {
      if (err.status === 401) {
        return
      }
      setEditError(err.message || 'Failed to update service.')
      setEditFieldErrors(err.fields || null)
    } finally {
      setBusyAction('')
    }
  }

  async function handleDeleteService() {
    if (!selectedServiceId) {
      return
    }
    setBusyAction('delete-service')
    setError('')
    setNotice('')

    try {
      const deletedName = selectedService?.name || 'Service'
      await apiFetch(`/api/services/${selectedServiceId}`, {
        method: 'DELETE',
      })
      const refreshedServices = await apiFetch('/api/services')
      setServices(refreshedServices)
      prevQueueKeyRef.current = ''
      setConfirmingDelete(false)
      setEditingService(false)
      setQueue(null)
      if (refreshedServices.length > 0) {
        setSelectedServiceId(String(refreshedServices[0].id))
        setLoadingQueue(true)
      } else {
        setSelectedServiceId('')
        setLoadingQueue(false)
      }
      setNotice(`Service "${deletedName}" deleted.`)
    } catch (err) {
      if (err.status !== 401) {
        setError(err.message || 'Failed to delete service.')
        setConfirmingDelete(false)
      }
    } finally {
      setBusyAction('')
    }
  }

  const joinUrl = selectedServiceId ? `${window.location.origin}/join/${selectedServiceId}` : ''
  const isBusy = busyAction !== ''
  const selectedService = services.find((item) => String(item.id) === String(selectedServiceId)) ?? null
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
        <div className="status-box">No active service counters configured.</div>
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

            {selectedService && !editingService && !confirmingDelete && (
              <div className="action-row">
                <button
                  type="button"
                  className="btn btn-secondary btn-small"
                  disabled={isBusy}
                  onClick={startEditService}
                >
                  Edit
                </button>
                <button
                  type="button"
                  className="btn btn-danger btn-small"
                  disabled={isBusy}
                  onClick={() => {
                    setConfirmingDelete(true)
                    setError('')
                  }}
                >
                  Delete
                </button>
              </div>
            )}

            {editingService && (
              <form onSubmit={handleUpdateService} className="manage-box">
                <h3>Edit Service</h3>
                {editError && (
                  <div className="alert alert-error" role="alert">
                    <p>{editError}</p>
                    {editFieldErrors && (
                      <ul className="field-errors">
                        {Object.entries(editFieldErrors).map(([field, msg]) => (
                          <li key={field}>{msg}</li>
                        ))}
                      </ul>
                    )}
                  </div>
                )}

                <label className="field">
                  <span>Service Name</span>
                  <input
                    type="text"
                    required
                    maxLength={255}
                    value={editName}
                    disabled={isBusy}
                    onChange={(e) => setEditName(e.target.value)}
                  />
                </label>

                <label className="field">
                  <span>Average Minutes (1–240)</span>
                  <input
                    type="number"
                    required
                    min={1}
                    max={240}
                    value={editAvgMinutes}
                    disabled={isBusy}
                    onChange={(e) => setEditAvgMinutes(e.target.value)}
                  />
                </label>

                <div className="action-row">
                  <button type="submit" className="btn btn-primary btn-small" disabled={isBusy}>
                    {busyAction === 'update-service' ? 'Saving...' : 'Save'}
                  </button>
                  <button
                    type="button"
                    className="btn btn-secondary btn-small"
                    disabled={isBusy}
                    onClick={() => setEditingService(false)}
                  >
                    Cancel
                  </button>
                </div>
              </form>
            )}

            {confirmingDelete && selectedService && (
              <div className="manage-box">
                <p className="subtitle">
                  Delete <strong>{selectedService.name}</strong>? Inactive services cannot accept new tokens.
                </p>
                <div className="action-row">
                  <button
                    type="button"
                    className="btn btn-danger btn-small"
                    disabled={isBusy}
                    onClick={handleDeleteService}
                  >
                    {busyAction === 'delete-service' ? 'Deleting...' : 'Confirm Delete'}
                  </button>
                  <button
                    type="button"
                    className="btn btn-secondary btn-small"
                    disabled={isBusy}
                    onClick={() => setConfirmingDelete(false)}
                  >
                    Cancel
                  </button>
                </div>
              </div>
            )}

            <div className="staff-hero">
              <div className="staff-now-serving">
                <span className="metric-label">Now Serving</span>
                <div className={currentServing ? 'staff-serving-number is-active' : 'staff-serving-number'}>
                  {currentServing ? `#${currentServing.tokenNumber}` : 'None'}
                </div>
              </div>
              <div className="staff-waiting-box">
                <span className="metric-label">Waiting</span>
                <div className="staff-waiting-count">{waitingCount}</div>
              </div>
            </div>

            <button
              type="button"
              className="btn btn-primary btn-full btn-call-next"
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
                  fgColor="#172554"
                  title={`QR code for joining ${queue?.serviceName || 'service'}`}
                />
              </div>
              <p className="qr-url">{joinUrl}</p>
            </div>
          )}
        </>
      )}

      <div className="card">
        <h2>Add Service</h2>
        <p className="subtitle">Create a new queue counter and generate its QR code.</p>

        {createError && (
          <div className="alert alert-error" role="alert">
            <p>{createError}</p>
            {createFieldErrors && (
              <ul className="field-errors">
                {Object.entries(createFieldErrors).map(([field, msg]) => (
                  <li key={field}>{msg}</li>
                ))}
              </ul>
            )}
          </div>
        )}

        <form onSubmit={handleCreateService} className="form">
          <label className="field">
            <span>Service Name</span>
            <input
              type="text"
              required
              maxLength={255}
              placeholder="e.g. Pharmacy"
              value={newServiceName}
              disabled={isBusy}
              onChange={(e) => setNewServiceName(e.target.value)}
            />
          </label>

          <label className="field">
            <span>Average Minutes (1–240)</span>
            <input
              type="number"
              required
              min={1}
              max={240}
              placeholder="10"
              value={newAvgMinutes}
              disabled={isBusy}
              onChange={(e) => setNewAvgMinutes(e.target.value)}
            />
          </label>

          <button type="submit" className="btn btn-primary btn-full" disabled={isBusy}>
            {busyAction === 'create-service' ? 'Adding service...' : 'Add Service'}
          </button>
        </form>
      </div>
    </section>
  )
}
