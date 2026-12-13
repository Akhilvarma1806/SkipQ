import { useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { apiFetch } from '../lib/api.js'
import { setAuth } from '../lib/auth.js'

export default function LoginPage({ onAuthChange }) {
  const navigate = useNavigate()
  const location = useLocation()
  const from = location.state?.from || '/'
  const registeredMessage = location.state?.registeredMessage || ''

  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')

  async function handleSubmit(event) {
    event.preventDefault()
    setLoading(true)
    setError('')

    try {
      const data = await apiFetch('/api/auth/login', {
        method: 'POST',
        body: { email, password },
        skipAuthRedirect: true,
      })
      setAuth(data.token, data.user)
      onAuthChange?.()
      const destination =
        data.user?.role === 'STAFF'
          ? (from !== '/' ? from : '/staff')
          : from
      navigate(destination, { replace: true })
    } catch (err) {
      setError(err.message || 'Sign in failed.')
    } finally {
      setLoading(false)
    }
  }

  return (
    <section className="page">
      <div className="card form-card">
        <h1>Sign In</h1>
        <p className="subtitle">Sign in to join a queue or check your token.</p>

        {registeredMessage && (
          <div className="alert alert-success" role="status">
            {registeredMessage}
          </div>
        )}

        {error && (
          <div className="alert alert-error" role="alert">
            {error}
          </div>
        )}

        <form onSubmit={handleSubmit} className="form">
          <label className="field">
            <span>Email</span>
            <input
              type="email"
              required
              autoComplete="email"
              placeholder="you@example.com"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
            />
          </label>

          <label className="field">
            <span>Password</span>
            <input
              type="password"
              required
              autoComplete="current-password"
              placeholder="Your password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
          </label>

          <button type="submit" className="btn btn-primary btn-full" disabled={loading}>
            {loading ? 'Signing in...' : 'Sign In'}
          </button>
        </form>

        <p className="form-footer">
          New to SkipQ?{' '}
          <Link to="/register" state={{ from }}>
            Create an account
          </Link>
        </p>
      </div>
    </section>
  )
}
