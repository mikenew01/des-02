import type { SVGProps } from 'react'

type IconProps = SVGProps<SVGSVGElement>

function IconFrame({ children, ...props }: IconProps) {
  return (
    <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor"
      strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" {...props}>
      {children}
    </svg>
  )
}

export function SearchIcon(props: IconProps) {
  return <IconFrame {...props}><circle cx="11" cy="11" r="7" /><path d="m20 20-4-4" /></IconFrame>
}

export function FilterIcon(props: IconProps) {
  return <IconFrame {...props}><path d="M4 6h16M7 12h10M10 18h4" /></IconFrame>
}

export function ArrowIcon(props: IconProps) {
  return <IconFrame {...props}><path d="M5 12h14M13 6l6 6-6 6" /></IconFrame>
}

export function BackIcon(props: IconProps) {
  return <IconFrame {...props}><path d="M19 12H5M11 18l-6-6 6-6" /></IconFrame>
}

export function CopyIcon(props: IconProps) {
  return <IconFrame {...props}><rect x="8" y="8" width="11" height="11" rx="2" /><path d="M16 8V6a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h2" /></IconFrame>
}

export function CheckIcon(props: IconProps) {
  return <IconFrame {...props}><path d="m5 12 4 4L19 6" /></IconFrame>
}

export function CloseIcon(props: IconProps) {
  return <IconFrame {...props}><path d="m6 6 12 12M18 6 6 18" /></IconFrame>
}
