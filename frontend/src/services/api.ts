import type { ApiProblem, BalanceFilters, BalancePage, BalanceRecord } from '../types/balance'

const API_BASE_URL = import.meta.env.VITE_API_BASE_URL ?? '/api'

export class ApiError extends Error {
  readonly status: number
  readonly problem?: ApiProblem

  constructor(status: number, problem?: ApiProblem) {
    super(problem?.detail ?? problem?.title ?? 'Não foi possível consultar os saldos')
    this.name = 'ApiError'
    this.status = status
    this.problem = problem
  }
}

type PageRequest = {
  page: number
  size: number
  filters: BalanceFilters
  signal?: AbortSignal
}

export async function getBalances({ page, size, filters, signal }: PageRequest): Promise<BalancePage> {
  const query = new URLSearchParams({ page: String(page), size: String(size) })
  Object.entries(filters).forEach(([key, value]) => {
    if (value.trim()) query.set(key, value.trim())
  })

  return request<BalancePage>(`/balances?${query.toString()}`, signal)
}

export async function getBalanceDetails(accountId: string, signal?: AbortSignal): Promise<BalanceRecord | null> {
  const page = await getBalances({
    page: 0,
    size: 15,
    filters: {
      accountId,
      ownerId: '',
      currency: '',
      minAmount: '',
      maxAmount: '',
    },
    signal,
  })
  return page.items[0] ?? null
}

async function request<T>(path: string, signal?: AbortSignal): Promise<T> {
  const response = await fetch(`${API_BASE_URL}${path}`, {
    signal,
    headers: { Accept: 'application/json', 'Accept-Language': 'pt-BR' },
  })

  if (!response.ok) {
    const problem = await response.json().catch(() => undefined) as ApiProblem | undefined
    throw new ApiError(response.status, problem)
  }

  return response.json() as Promise<T>
}
