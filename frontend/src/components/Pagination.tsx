import { ArrowIcon } from './Icons'

type PaginationProps = {
  currentPage: number
  totalPages: number
  onPageChange: (page: number) => void
}

type PageItem = number | 'ellipsis-start' | 'ellipsis-end'

function pageItems(currentPage: number, totalPages: number): PageItem[] {
  if (totalPages <= 7) return Array.from({ length: totalPages }, (_, index) => index)

  const selected = new Set([0, totalPages - 1, currentPage - 1, currentPage, currentPage + 1])
  const pages = [...selected].filter((page) => page >= 0 && page < totalPages).sort((a, b) => a - b)
  const items: PageItem[] = []

  pages.forEach((page, index) => {
    const previous = pages[index - 1]
    if (index > 0 && page - previous > 1) {
      items.push(previous === 0 ? 'ellipsis-start' : 'ellipsis-end')
    }
    items.push(page)
  })
  return items
}

export function Pagination({ currentPage, totalPages, onPageChange }: PaginationProps) {
  if (totalPages <= 1) return null

  return (
    <nav className="pagination" aria-label="Paginação dos saldos">
      <button
        className="pagination__direction pagination__direction--previous"
        type="button"
        disabled={currentPage === 0}
        onClick={() => onPageChange(currentPage - 1)}
      >
        <ArrowIcon /> <span>Anterior</span>
      </button>

      <div className="pagination__pages">
        {pageItems(currentPage, totalPages).map((item) => (
          typeof item === 'number' ? (
            <button
              key={item}
              type="button"
              className={item === currentPage ? 'is-current' : ''}
              aria-current={item === currentPage ? 'page' : undefined}
              aria-label={`Página ${item + 1}`}
              onClick={() => onPageChange(item)}
            >
              {item + 1}
            </button>
          ) : <span key={item} aria-hidden="true">…</span>
        ))}
      </div>

      <button
        className="pagination__direction"
        type="button"
        disabled={currentPage >= totalPages - 1}
        onClick={() => onPageChange(currentPage + 1)}
      >
        <span>Próxima</span> <ArrowIcon />
      </button>
    </nav>
  )
}
