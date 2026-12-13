import { useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { apiFetch } from '../lib/api.js'

export default function RegisterPage() {
  const navigate = useNavigate()
  const location = useLocation()
  const from = location.state?.from || '/'

  const [name, setName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [fieldErrors, setFieldErrors] = useState(null)

  async function handleSubmit(event) {
    event.preventDefault()
    setLoading(true)
    setError('')
    setFieldErrors(null)

    try {
      await apiFetch('/api/auth/register', {
        method: 'POST',
        body: { name, email, password },
        skipAuthRedirect: true,
      })
      navigate('/login', {
        replace: true,
        state: {
          from,
          registeredMessage: 'Account created! Please sign in.',
        },
      })
    } catch (err) {
      setError(err.message || 'Registration failed.')
      setFieldErrors(err.fields || null)
    } finally {
      setLoading(false)
    }
  }

  return (
    <section className="page">
      <div className="card form-card">
        <h1>Create Account</h1>
        <p className="subtitle">Register once to join queues and track your token.</p>

        {error && (
          <div className="alert alert-error" role="alert">
            <p>{error}</p>
            {fieldErrors && (
              <ul className="field-errors">
                {Object.entries(fieldErrors).map(([field, msg]) => (
                  <li key={field}>{msg}</li>
                ))}
              </ul>
            )}
          </div>
        )}

        <form onSubmit={handleSubmit} className="form">
          <label className="field">
            <span>Full Name</span>
            <input
              type="text"
              required
              autoComplete="name"
              placeholder="Alice"
              value={name}
              onChange={(e) => setName(e.target.value)}
            />
          </label>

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
              minLength={6}
              autoComplete="new-password"
              placeholder="At least 6 characters"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
          </label>

          <button type="submit" className="btn btn-primary btn-full" disabled={loading}>
            {loading ? 'Creating account...' : 'Register'}
          </button>
        </form>

        <p className="form-footer">
          Already have an account?{' '}
          <Link to="/login" state={{ from }}>
            Sign in
          </Link>
        </p>
      </div>
    </section>
  )
}
