import { useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { BackIcon, CheckIcon, CopyIcon } from '../components/Icons'
import { getBalanceDetails } from '../services/api'
import type { BalanceRecord } from '../types/balance'

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i

const dateFormatter = new Intl.DateTimeFormat('pt-BR', {
  dateStyle: 'long',
  timeStyle: 'medium',
  timeZone: 'America/Sao_Paulo',
})

function formatDate(value: string | null) {
  if (!value) return 'Não informado'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : dateFormatter.format(date)
}

function formatMoney(record: BalanceRecord) {
  return new Intl.NumberFormat('pt-BR', {
    style: 'currency',
    currency: record.balance.currency,
  }).format(record.balance.amount)
}

export function BalanceDetailPage() {
  const { accountId = '' } = useParams()
  const [record, setRecord] = useState<BalanceRecord | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [copied, setCopied] = useState(false)

  useEffect(() => {
    if (!UUID_PATTERN.test(accountId)) {
      setError('O identificador informado não é um UUID de conta válido.')
      setLoading(false)
      return
    }

    const controller = new AbortController()
    setLoading(true)
    setError('')
    getBalanceDetails(accountId, controller.signal)
      .then((data) => {
        setRecord(data)
        if (!data) setError('Nenhum saldo processado foi encontrado para esta conta.')
      })
      .catch((requestError: unknown) => {
        if (requestError instanceof DOMException && requestError.name === 'AbortError') return
        setError(requestError instanceof Error ? requestError.message : 'A consulta não pôde ser concluída.')
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false)
      })

    return () => controller.abort()
  }, [accountId])

  async function copyJson() {
    if (!record) return
    await navigator.clipboard.writeText(JSON.stringify(record, null, 2))
    setCopied(true)
    window.setTimeout(() => setCopied(false), 1800)
  }

  return (
    <div className="detail-page page-frame">
      <Link className="back-link" to="/"><BackIcon /> Voltar para os saldos</Link>

      {loading && (
        <div className="detail-loading" role="status">
          <span className="detail-loading__mark" />
          <div><strong>Localizando conta</strong><p>Consultando o registro processado no backend…</p></div>
        </div>
      )}

      {!loading && error && (
        <div className="feedback feedback--error detail-feedback" role="alert">
          <span className="feedback__code">!</span>
          <div><h1>Consulta não concluída</h1><p>{error}</p></div>
        </div>
      )}

      {!loading && record && (
        <article className="balance-detail">
          <header className="detail-hero">
            <div>
              <span className="eyebrow">Snapshot consolidado</span>
              <h1>Conta <span>{record.id.slice(0, 8)}</span></h1>
              <p className="detail-hero__id">{record.id}</p>
            </div>
            <div className="balance-figure">
              <small>Saldo disponível</small>
              <strong>{formatMoney(record)}</strong>
              <span>{record.balance.currency}</span>
            </div>
          </header>

          <section className="detail-grid" aria-label="Dados da conta">
            <div className="detail-card detail-card--owner">
              <span className="detail-card__number">01</span>
              <h2>Identificação</h2>
              <dl>
                <div><dt>ID da conta</dt><dd className="mono">{record.id}</dd></div>
                <div><dt>ID do titular</dt><dd className="mono">{record.owner}</dd></div>
                <div><dt>Conta criada em</dt><dd>{formatDate(record.account_created_at)}</dd></div>
              </dl>
            </div>

            <div className="detail-card detail-card--transaction">
              <span className="detail-card__number">02</span>
              <h2>Última transação aceita</h2>
              <div className="transaction-rail" aria-hidden="true"><i /><i /><i /></div>
              <dl>
                <div><dt>ID da transação</dt><dd className="mono">{record.last_transaction.id}</dd></div>
                <div><dt>Ocorrida em</dt><dd>{formatDate(record.last_transaction.occurred_at)}</dd></div>
                <div><dt>Timestamp</dt><dd className="mono">{record.last_transaction.timestamp_micros} μs</dd></div>
              </dl>
            </div>

            <div className="detail-card detail-card--processing">
              <span className="detail-card__number">03</span>
              <h2>Processamento</h2>
              <dl>
                <div><dt>Ingerido em</dt><dd>{formatDate(record.ingested_at)}</dd></div>
                <div><dt>Atualizado em</dt><dd>{formatDate(record.updated_at)}</dd></div>
                <div><dt>Estado</dt><dd><span className="status-pill"><i /> Processado</span></dd></div>
              </dl>
            </div>
          </section>

          <section className="json-section" aria-labelledby="json-title">
            <header>
              <div><span className="eyebrow">Resposta da API</span><h2 id="json-title">JSON consultado</h2></div>
              <button className="button button--copy" type="button" onClick={copyJson}>
                {copied ? <CheckIcon /> : <CopyIcon />}{copied ? 'Copiado' : 'Copiar JSON'}
              </button>
            </header>
            <pre><code>{JSON.stringify(record, null, 2)}</code></pre>
          </section>
        </article>
      )}
    </div>
  )
}
