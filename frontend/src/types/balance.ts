export type BalanceRecord = {
  id: string
  owner: string
  balance: {
    amount: number
    currency: string
  }
  account_created_at: string | null
  last_transaction: {
    id: string
    timestamp_micros: number
    occurred_at: string
  }
  ingested_at: string
  updated_at: string
}

export type BalancePage = {
  items: BalanceRecord[]
  page: {
    number: number
    size: number
    total_elements: number
    total_pages: number
    first: boolean
    last: boolean
  }
}

export type BalanceFilters = {
  accountId: string
  ownerId: string
  currency: string
  minAmount: string
  maxAmount: string
}

export type ApiProblem = {
  type?: string
  title?: string
  status?: number
  detail?: string
  traceId?: string
}
