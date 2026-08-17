import { Link } from 'react-router-dom'
import { BackIcon } from '../components/Icons'

export function NotFoundPage() {
  return (
    <div className="not-found page-frame">
      <span>404</span>
      <h1>Página não encontrada</h1>
      <p>O endereço informado não faz parte da consulta de saldos.</p>
      <Link className="button button--primary" to="/"><BackIcon /> Voltar ao catálogo</Link>
    </div>
  )
}
