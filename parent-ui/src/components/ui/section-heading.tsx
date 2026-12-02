import type { ReactNode } from 'react'
import { cn } from '@/lib/utils'

/** Tiêu đề phân khu bên ngoài thẻ: chữ 12px màu phụ, có thể kèm biểu tượng, bên phải đặt thao tác hoặc trạng thái nhẹ. */
export function SectionHeading({
  icon: Icon,
  title,
  description,
  action,
  className,
}: {
  icon?: any
  title: string
  description?: ReactNode
  action?: ReactNode
  className?: string
}) {
  return (
    <div className={cn('flex flex-wrap items-center gap-x-2 gap-y-1', className)}>
      <div className="flex min-w-0 items-center gap-1.5 text-xs text-muted-foreground">
        {Icon && <Icon className="size-4 shrink-0" />}
        <span className="font-medium">{title}</span>
        {description && <span className="min-w-0">{description}</span>}
      </div>
      {action && <div className="ms-auto flex items-center gap-2">{action}</div>}
    </div>
  )
}
