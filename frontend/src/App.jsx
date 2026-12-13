import { useEffect, useState } from 'react'
import { Link, Navigate, Route, Routes, useLocation, useNavigate } from 'react-router-dom'
import './App.css'
import { setUnauthorizedHandler } from './lib/api.js'
import { clearAuth, getUser } from './lib/auth.js'
import HomePage from './pages/HomePage.jsx'
import JoinQueuePage from './pages/JoinQueuePage.jsx'
import LoginPage from './pages/LoginPage.jsx'
import RegisterPage from './pages/RegisterPage.jsx'
import StaffDashboardPage from './pages/StaffDashboardPage.jsx'
import TokenStatusPage from './pages/TokenStatusPage.jsx'

export default function App() {
  const location = useLocation()
  const navigate = useNavigate()
  const [user, setUser] = useState(() => getUser())

  useEffect(() => {
    setUnauthorizedHandler(() => {
      setUser(null)
      const currentPath = `${location.pathname}${location.search}`
      if (location.pathname !== '/login') {
        navigate('/login', { replace: true, state: { from: currentPath } })
      }
    })
    return () => setUnauthorizedHandler(null)
  }, [location.pathname, location.search, navigate])

  function handleLogout() {
    clearAuth()
    setUser(null)
    navigate('/login', { replace: true })
  }

  return (
    <div className="app-shell">
      <header className="topbar">
        <Link className="brand" to="/">
          <span className="brand-ticket" aria-hidden="true">Q</span>
          <span>SkipQ</span>
        </Link>
        <nav className="nav-actions">
          {user ? (
            <>
              {user.role === 'STAFF' && (
                <Link className="nav-link" to="/staff">
                  Staff
                </Link>
              )}
              <span className="user-pill">{user.name}</span>
              <button type="button" className="btn btn-secondary btn-small" onClick={handleLogout}>
                Sign Out
              </button>
            </>
          ) : (
            <>
              <Link className="nav-link" to="/login">
                Sign In
              </Link>
              <Link className="nav-link nav-link-primary" to="/register">
                Register
              </Link>
            </>
          )}
        </nav>
      </header>

      <main className="main-content">
        <Routes>
          <Route path="/" element={<HomePage />} />
          <Route path="/register" element={<RegisterPage />} />
          <Route path="/login" element={<LoginPage onAuthChange={() => setUser(getUser())} />} />
          <Route path="/join/:serviceId" element={<JoinQueuePage />} />
          <Route path="/token/:id" element={<TokenStatusPage />} />
          <Route
            path="/staff"
            element={
              !user ? (
                <Navigate to="/login" replace state={{ from: '/staff' }} />
              ) : user.role === 'STAFF' ? (
                <StaffDashboardPage />
              ) : (
                <Navigate to="/" replace />
              )
            }
          />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </main>
    </div>
  )
}
