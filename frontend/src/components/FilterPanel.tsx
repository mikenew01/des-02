import type { FormEvent } from 'react'
import type { BalanceFilters } from '../types/balance'
import { CloseIcon, FilterIcon } from './Icons'

type FilterPanelProps = {
  filters: BalanceFilters
  onChange: (filters: BalanceFilters) => void
  onSubmit: () => void
  onClear: () => void
  activeCount: number
  error?: string
}

export function FilterPanel({
  filters,
  onChange,
  onSubmit,
  onClear,
  activeCount,
  error,
}: FilterPanelProps) {
  function update(field: keyof BalanceFilters, value: string) {
    onChange({ ...filters, [field]: value })
  }

  function submit(event: FormEvent) {
    event.preventDefault()
    onSubmit()
  }

  return (
    <aside className="filter-panel" aria-labelledby="filter-title">
      <div className="filter-panel__intro">
        <div>
          <span className="eyebrow"><FilterIcon /> Refinar consulta</span>
          <h2 id="filter-title">Filtros</h2>
          <p>Combine os campos ou informe somente o ID para uma consulta direta.</p>
        </div>
        {activeCount > 0 && <span className="filter-count">{activeCount} ativos</span>}
      </div>

      <form onSubmit={submit} noValidate>
        <div className="field field--account">
          <label htmlFor="filter-account-id">ID da conta · consulta direta</label>
          <input
            id="filter-account-id"
            value={filters.accountId}
            onChange={(event) => update('accountId', event.target.value)}
            placeholder="Cole o UUID da conta"
            autoComplete="off"
          />
        </div>

        <label className="field field--owner">
          <span>ID do titular</span>
          <input
            value={filters.ownerId}
            onChange={(event) => update('ownerId', event.target.value)}
            placeholder="UUID do titular"
            autoComplete="off"
          />
        </label>

        <label className="field">
          <span>Moeda</span>
          <select value={filters.currency} onChange={(event) => update('currency', event.target.value)}>
            <option value="">Todas as moedas</option>
            <option value="BRL">BRL — Real</option>
            <option value="USD">USD — Dólar</option>
            <option value="EUR">EUR — Euro</option>
            <option value="JPY">JPY — Iene</option>
          </select>
        </label>

        <label className="field">
          <span>Saldo mínimo</span>
          <input
            type="number"
            inputMode="decimal"
            step="0.01"
            value={filters.minAmount}
            onChange={(event) => update('minAmount', event.target.value)}
            placeholder="0,00"
          />
        </label>
        <label className="field">
          <span>Saldo máximo</span>
          <input
            type="number"
            inputMode="decimal"
            step="0.01"
            value={filters.maxAmount}
            onChange={(event) => update('maxAmount', event.target.value)}
            placeholder="10.000,00"
          />
        </label>

        {error && <p className="form-error" role="alert">{error}</p>}

        <div className="filter-panel__actions">
          <button className="button button--primary" type="submit">Aplicar filtros</button>
          <button className="button button--quiet" type="button" onClick={onClear} disabled={activeCount === 0}>
            <CloseIcon /> Limpar
          </button>
        </div>
      </form>
    </aside>
  )
}
