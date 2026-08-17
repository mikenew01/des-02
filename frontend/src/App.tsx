import { useEffect, useRef, useState } from 'react'
import { Route, Routes, useLocation } from 'react-router-dom'
import { AppShell } from './components/AppShell'
import { BalanceDetailPage } from './pages/BalanceDetailPage'
import { CatalogPage } from './pages/CatalogPage'
import { NotFoundPage } from './pages/NotFoundPage'

export default function App() {
  const location = useLocation()
  const [displayLocation, setDisplayLocation] = useState(location)
  const [transitionPhase, setTransitionPhase] = useState<'idle' | 'out' | 'in'>('idle')
  const transitionTimer = useRef<number | null>(null)

  useEffect(() => {
    if (location.pathname === displayLocation.pathname) {
      setDisplayLocation(location)
      return
    }

    if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      setDisplayLocation(location)
      setTransitionPhase('idle')
      return
    }

    setTransitionPhase('out')
    transitionTimer.current = window.setTimeout(() => {
      setDisplayLocation(location)
      setTransitionPhase('in')
    }, 150)

    return () => {
      if (transitionTimer.current !== null) window.clearTimeout(transitionTimer.current)
    }
  }, [location, displayLocation.pathname])

  useEffect(() => {
    if (transitionPhase !== 'in') return
    transitionTimer.current = window.setTimeout(() => setTransitionPhase('idle'), 340)
    return () => {
      if (transitionTimer.current !== null) window.clearTimeout(transitionTimer.current)
    }
  }, [transitionPhase])

  return (
    <AppShell>
      <div className={`route-transition route-transition--${transitionPhase}`}>
        <Routes location={displayLocation}>
          <Route path="/" element={<CatalogPage />} />
          <Route path="/contas/:accountId" element={<BalanceDetailPage />} />
          <Route path="*" element={<NotFoundPage />} />
        </Routes>
      </div>
    </AppShell>
  )
}
