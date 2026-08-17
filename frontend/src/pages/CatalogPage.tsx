import { useEffect, useMemo, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { BalanceTable } from '../components/BalanceTable'
import { FilterPanel } from '../components/FilterPanel'
import { Pagination } from '../components/Pagination'
import { getBalances } from '../services/api'
import type { BalanceFilters, BalancePage } from '../types/balance'

const EMPTY_FILTERS: BalanceFilters = {
  accountId: '',
  ownerId: '',
  currency: '',
  minAmount: '',
  maxAmount: '',
}

function filtersFrom(searchParams: URLSearchParams): BalanceFilters {
  return {
    accountId: searchParams.get('accountId') ?? '',
    ownerId: searchParams.get('ownerId') ?? '',
    currency: searchParams.get('currency') ?? '',
    minAmount: searchParams.get('minAmount') ?? '',
    maxAmount: searchParams.get('maxAmount') ?? '',
  }
}

function pageFrom(searchParams: URLSearchParams) {
  const value = Number(searchParams.get('page') ?? 0)
  return Number.isInteger(value) && value >= 0 ? value : 0
}

function sizeFrom(searchParams: URLSearchParams) {
  const value = Number(searchParams.get('size') ?? 15)
  return [15, 30, 60].includes(value) ? value : 15
}

export function CatalogPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const searchKey = searchParams.toString()
  const appliedFilters = useMemo(() => filtersFrom(searchParams), [searchKey])
  const page = pageFrom(searchParams)
  const size = sizeFrom(searchParams)
  const [draftFilters, setDraftFilters] = useState(appliedFilters)
  const [result, setResult] = useState<BalancePage | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [filterError, setFilterError] = useState('')

  useEffect(() => setDraftFilters(appliedFilters), [searchKey])

  useEffect(() => {
    const controller = new AbortController()
    setLoading(true)
    setError('')

    getBalances({ page, size, filters: appliedFilters, signal: controller.signal })
      .then(setResult)
      .catch((requestError: unknown) => {
        if (requestError instanceof DOMException && requestError.name === 'AbortError') return
        setError(requestError instanceof Error ? requestError.message : 'A consulta não pôde ser concluída.')
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false)
      })

    return () => controller.abort()
  }, [searchKey])

  const activeCount = Object.values(appliedFilters).filter((value) => value.trim()).length

  function applyFilters() {
    const minimum = draftFilters.minAmount === '' ? null : Number(draftFilters.minAmount)
    const maximum = draftFilters.maxAmount === '' ? null : Number(draftFilters.maxAmount)
    if (minimum !== null && maximum !== null && minimum > maximum) {
      setFilterError('O saldo mínimo não pode ser maior que o saldo máximo.')
      return
    }

    setFilterError('')
    const next = new URLSearchParams({ page: '0', size: String(size) })
    Object.entries(draftFilters).forEach(([key, value]) => {
      if (value.trim()) next.set(key, value.trim())
    })
    setSearchParams(next)
  }

  function clearFilters() {
    setFilterError('')
    setDraftFilters(EMPTY_FILTERS)
    setSearchParams({ page: '0', size: String(size) })
  }

  function changePage(nextPage: number) {
    const next = new URLSearchParams(searchParams)
    next.set('page', String(nextPage))
    next.set('size', String(size))
    setSearchParams(next)
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }

  function changeSize(nextSize: number) {
    const next = new URLSearchParams(searchParams)
    next.set('page', '0')
    next.set('size', String(nextSize))
    setSearchParams(next)
  }

  const firstItem = result && result.page.total_elements > 0
    ? result.page.number * result.page.size + 1
    : 0
  const lastItem = result
    ? Math.min((result.page.number + 1) * result.page.size, result.page.total_elements)
    : 0

  return (
    <div className="catalog-page page-frame">
      <section className="catalog-intro">
        <div>
          <span className="eyebrow">Visão consolidada</span>
          <h1>Saldos processados</h1>
          <p>Consulte o estado mais recente de cada conta e acompanhe a transação que definiu o saldo.</p>
        </div>
      </section>

      <div className="catalog-layout">
        <FilterPanel
          filters={draftFilters}
          onChange={setDraftFilters}
          onSubmit={applyFilters}
          onClear={clearFilters}
          activeCount={activeCount}
          error={filterError}
        />

        <section
          className={`catalog-content${loading && result ? ' catalog-content--refreshing' : ''}`}
          aria-live="polite"
          aria-busy={loading}
        >
          <div className="results-heading">
            <div>
              <span className="eyebrow">Catálogo</span>
              <h2>{loading ? 'Consultando registros' : `${result?.page.total_elements ?? 0} registros encontrados`}</h2>
              {!loading && result && result.page.total_elements > 0 && (
                <p>Exibindo {firstItem}–{lastItem} do total processado.</p>
              )}
            </div>
            <label className="page-size">
              <span>Por página</span>
              <select value={size} onChange={(event) => changeSize(Number(event.target.value))}>
                <option value={15}>15</option>
                <option value={30}>30</option>
                <option value={60}>60</option>
              </select>
            </label>
          </div>

          {loading && !result && (
            <div className="loading-ledger" role="status">
              <span /><span /><span /><span /><span />
              <p>Buscando a página no backend…</p>
            </div>
          )}

          {!loading && error && (
            <div className="feedback feedback--error" role="alert">
              <span className="feedback__code">!</span>
              <div><h3>Não foi possível consultar</h3><p>{error}</p></div>
              <button type="button" onClick={() => setSearchParams(new URLSearchParams(searchParams))}>Tentar novamente</button>
            </div>
          )}

          {!loading && !error && result?.items.length === 0 && (
            <div className="feedback">
              <span className="feedback__code">0</span>
              <div><h3>Nenhum saldo encontrado</h3><p>Revise os filtros ou limpe a consulta para visualizar todos os registros.</p></div>
              {activeCount > 0 && <button type="button" onClick={clearFilters}>Limpar filtros</button>}
            </div>
          )}

          {!error && result && result.items.length > 0 && (
            <>
              <BalanceTable records={result.items} />
              <div className="pagination-block">
                <span>Página {result.page.number + 1} de {result.page.total_pages}</span>
                <Pagination
                  currentPage={result.page.number}
                  totalPages={result.page.total_pages}
                  onPageChange={changePage}
                />
              </div>
            </>
          )}
        </section>
      </div>
    </div>
  )
}
