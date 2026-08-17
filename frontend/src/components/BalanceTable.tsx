import { useNavigate } from 'react-router-dom'
import type { KeyboardEvent } from 'react'
import type { BalanceRecord } from '../types/balance'
import { ArrowIcon } from './Icons'

const dateFormatter = new Intl.DateTimeFormat('pt-BR', {
  dateStyle: 'short',
  timeStyle: 'short',
})

function formatMoney(amount: number, currency: string) {
  return new Intl.NumberFormat('pt-BR', { style: 'currency', currency }).format(amount)
}

function formatDate(value: string) {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? 'Data indisponível' : dateFormatter.format(date)
}

function shortId(value: string) {
  return `${value.slice(0, 8)}…${value.slice(-4)}`
}

export function BalanceTable({ records }: { records: BalanceRecord[] }) {
  const navigate = useNavigate()

  function open(record: BalanceRecord) {
    navigate(`/contas/${record.id}`)
  }

  function handleKey(event: KeyboardEvent, record: BalanceRecord) {
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault()
      open(record)
    }
  }

  return (
    <div className="balance-results">
      <div className="balance-table-wrap">
        <table className="balance-table">
          <thead>
            <tr>
              <th>Conta</th>
              <th>Titular</th>
              <th>Saldo</th>
              <th>Última movimentação</th>
              <th><span className="sr-only">Abrir</span></th>
            </tr>
          </thead>
          <tbody>
            {records.map((record) => (
              <tr
                key={record.id}
                tabIndex={0}
                role="link"
                aria-label={`Abrir detalhes da conta ${record.id}`}
                onClick={() => open(record)}
                onKeyDown={(event) => handleKey(event, record)}
              >
                <td><strong>{shortId(record.id)}</strong><small>{record.id}</small></td>
                <td><span className="mono">{shortId(record.owner)}</span></td>
                <td><strong className="money">{formatMoney(record.balance.amount, record.balance.currency)}</strong></td>
                <td>{formatDate(record.last_transaction.occurred_at)}</td>
                <td><span className="row-action"><ArrowIcon /></span></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      <div className="balance-cards">
        {records.map((record) => (
          <button key={record.id} className="balance-card" type="button" onClick={() => open(record)}>
            <span className="balance-card__top"><span className="mono">{shortId(record.id)}</span><ArrowIcon /></span>
            <strong>{formatMoney(record.balance.amount, record.balance.currency)}</strong>
            <span><small>Titular</small><span className="mono">{shortId(record.owner)}</span></span>
            <span><small>Última movimentação</small>{formatDate(record.last_transaction.occurred_at)}</span>
          </button>
        ))}
      </div>
    </div>
  )
}
