import type { ReactNode } from 'react'
import { Link } from 'react-router-dom'

export function AppShell({ children }: { children: ReactNode }) {
  return (
    <div className="app-shell">
      <header className="site-header">
        <div className="site-header__inner">
          <Link className="brand" to="/" aria-label="Livro de saldos — início">
            <span className="brand__mark" aria-hidden="true"><i /><i /><i /></span>
            <span><strong>Livro</strong><small>de saldos</small></span>
          </Link>

          <span className="header-context">Plataforma de consulta</span>
        </div>
      </header>
      <main>{children}</main>
      <footer className="site-footer">
        <span>Consulta somente leitura</span>
        <span className="site-footer__status"><i /> API conectada ao fluxo processado</span>
      </footer>
    </div>
  )
}
