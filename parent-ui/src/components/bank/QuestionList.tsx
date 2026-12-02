import type { ComponentType, ReactNode } from 'react';
import {
  BookOpen,
  ChevronLeft,
  ChevronRight,
  Globe,
  Plus,
  Search,
  Sparkles,
  Trash2,
  Upload,
} from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { FieldDescription } from '@/components/ui/field';
import { Toolbar, ToolbarGroup, ToolbarSeparator } from '@/components/ui/toolbar';
import QuestionListRows from './QuestionListRows';
import { Count } from './shared';

type Props = {
  items: any[];
  total: number;
  page: number;
  pages: number;
  loading: boolean;
  hasFilters: boolean;
  selected: string[];
  pausedCount: number;
  showAll: boolean;
  bankFilter: string;
  banks: string[];
  bulkPending: boolean;
  deleteBankPending: boolean;
  onPage: (page: number) => void;
  onToggle: (id: string) => void;
  onToggleShowAll: () => void;
  onBank: (bank: string) => void;
  onToggleEnabled: (id: string, enabled: boolean) => void;
  onSelectPage: () => void;
  onSelectAll: (checked: boolean) => void;
  onClearSelection: () => void;
  onOpen: (id: string) => void;
  onEdit: (q?: any, copy?: boolean) => void;
  onRemove: (q: any) => void;
  onDeleteBank: (bank: string) => void;
  onBulkPause: (enabled: boolean) => void;
  onBulkDelete: () => void;
  onReset: () => void;
  onCreate: () => void;
  onOpenAi: () => void;
  onOpenMarket: () => void;
  onOpenImport: () => void;
};

/** Trạng thái trống: gợi ý bước tiếp theo khi chưa có câu hỏi hoặc lọc không có kết quả */
function EmptyState({
  icon: Icon,
  title,
  description,
  action,
}: {
  icon: ComponentType<any>;
  title: string;
  description: string;
  action?: ReactNode;
}) {
  return (
    <div className="flex flex-col items-center justify-center gap-3 py-16 text-center">
      <div className="rounded-full bg-muted p-3">
        <Icon className="size-6 text-muted-foreground" />
      </div>
      <div>
        <p className="text-sm font-medium">{title}</p>
        <p className="mt-1 text-xs text-muted-foreground">{description}</p>
      </div>
      {action}
    </div>
  );
}

/** Danh sách câu hỏi: bảng trên máy tính / thẻ trên điện thoại dùng chung dữ liệu trang hiện tại. */
export default function QuestionList(props: Props) {
  const {
    items,
    total,
    page,
    pages,
    loading,
    hasFilters,
    selected,
    pausedCount,
    showAll,
    bankFilter,
    bulkPending,
    deleteBankPending,
  } = props;
  const allSelected = items.length > 0 && items.every((q: any) => selected.includes(q.id));
  return (
    <Card className="mt-4 gap-0 overflow-hidden py-0 shadow-none">
      <Toolbar aria-label="Thanh công cụ thao tác hàng loạt câu hỏi" className="flex-wrap gap-2 border-b px-3 py-2.5 sm:px-4">
        {selected.length > 0 ? (
          <>
            <ToolbarGroup>
              <Count value={selected.length} suffix="câu đã chọn" />
              <Button size="sm" variant="ghost" onClick={props.onSelectPage}>
                Chọn trang này
              </Button>
              <Button size="sm" variant="ghost" onClick={props.onClearSelection}>
                Bỏ chọn
              </Button>
            </ToolbarGroup>
            <ToolbarSeparator orientation="vertical" className="max-sm:hidden" />
            <ToolbarGroup className="ms-auto">
              <Button size="sm" variant="ghost" disabled={bulkPending} onClick={() => props.onBulkPause(false)}>
                Tạm dừng
              </Button>
              <Button size="sm" variant="ghost" disabled={bulkPending} onClick={() => props.onBulkPause(true)}>
                Khôi phục
              </Button>
              <Button
                size="sm"
                variant="destructive"
                disabled={bulkPending}
                onClick={() => {
                  if (window.confirm(`Xác nhận xóa ${selected.length} câu hỏi đã chọn? Thao tác này không thể hoàn tác`)) {
                    props.onBulkDelete();
                  }
                }}
              >
                <Trash2 />
                Xóa
              </Button>
            </ToolbarGroup>
          </>
        ) : (
          <>
            <ToolbarGroup>
              <Count value={total} suffix="câu hỏi" />
              {pausedCount > 0 && (
                <Button
                  size="sm"
                  variant={showAll ? 'secondary' : 'outline'}
                  onClick={props.onToggleShowAll}
                >
                  {showAll ? `Ẩn câu tạm dừng (${pausedCount})` : `Xem câu tạm dừng (${pausedCount})`}
                </Button>
              )}
            </ToolbarGroup>
            {/* Thẻ bộ đề: nhấn để chỉ xem bộ đề đó, dùng chung trạng thái với bộ lọc */}
            {props.banks.length > 0 && (
              <ToolbarGroup className="min-w-0 flex-1 overflow-x-auto">
                <div className="flex items-center gap-1 py-0.5" role="group" aria-label="Lọc theo bộ đề">
                  {['all', ...props.banks].map(bank => {
                    const active = bankFilter === bank;
                    return (
                      <Button
                        key={bank}
                        size="sm"
                        variant={active ? 'secondary' : 'ghost'}
                        aria-pressed={active}
                        className="shrink-0"
                        title={bank === 'all' ? 'Tất cả bộ đề' : bank}
                        onClick={() => props.onBank(bank)}
                      >
                        {bank === 'all' ? 'Tất cả' : bank}
                      </Button>
                    );
                  })}
                </div>
              </ToolbarGroup>
            )}
            <ToolbarGroup className="ms-auto">
              {bankFilter !== 'all' && (
                <Button
                  size="sm"
                  variant="ghost"
                  disabled={deleteBankPending}
                  onClick={() => {
                    if (confirm(`Xóa toàn bộ bộ đề «${bankFilter}» (bao gồm cả câu đang tạm dừng)? Hãy xuất sao lưu trước.`)) {
                      props.onDeleteBank(bankFilter);
                    }
                  }}
                >
                  Xóa bộ đề này
                </Button>
              )}
              <Button size="sm" variant="outline" disabled={!items.length} onClick={props.onSelectPage}>
                Chọn trang này
              </Button>
            </ToolbarGroup>
          </>
        )}
      </Toolbar>

      <QuestionListRows
        items={items}
        selected={selected}
        allSelected={allSelected}
        togglePending={bulkPending}
        onToggle={props.onToggle}
        onToggleEnabled={props.onToggleEnabled}
        onSelectAll={props.onSelectAll}
        onOpen={props.onOpen}
        onEdit={props.onEdit}
        onRemove={props.onRemove}
      />

      {!items.length &&
        (loading ? (
          <div className="px-6 py-16 text-center">
            <FieldDescription>Đang tải bộ đề…</FieldDescription>
          </div>
        ) : total === 0 && !hasFilters && pausedCount > 0 && !showAll ? (
          <EmptyState
            icon={BookOpen}
            title={`Hiện có ${pausedCount} câu hỏi đang tạm dừng`}
            description="Các câu hỏi đang tạm dừng mặc định được ẩn, nhấn nút bên dưới để xem và khôi phục nhanh"
            action={
              <Button size="sm" onClick={props.onToggleShowAll}>
                Xem câu hỏi đang tạm dừng
              </Button>
            }
          />
        ) : total === 0 && !hasFilters ? (
          <EmptyState
            icon={BookOpen}
            title="Bộ đề chưa có câu hỏi nào"
            description="Có thể tải từ kho bộ đề trực tuyến, nhập Word/PDF/JSON, tạo bằng AI hoặc thêm thủ công"
            action={
              <div className="flex flex-wrap justify-center gap-2">
                <Button size="sm" onClick={props.onOpenMarket}>
                  <Globe className="size-3.5" />
                  Kho bộ đề trực tuyến
                </Button>
                <Button variant="outline" size="sm" onClick={props.onOpenImport}>
                  <Upload className="size-3.5" />
                  Nhập tài liệu/JSON
                </Button>
                <Button variant="outline" size="sm" onClick={props.onOpenAi}>
                  <Sparkles className="size-3.5" />
                  Tạo câu hỏi AI
                </Button>
                <Button variant="outline" size="sm" onClick={props.onCreate}>
                  <Plus className="size-3.5" />
                  Thêm thủ công
                </Button>
              </div>
            }
          />
        ) : (
          <EmptyState
            icon={Search}
            title="Không có câu hỏi nào khớp điều kiện"
            description="Thử điều chỉnh điều kiện lọc hoặc từ khóa tìm kiếm"
            action={
              hasFilters ? (
                <Button variant="outline" size="sm" onClick={props.onReset}>
                  Xóa tất cả bộ lọc
                </Button>
              ) : undefined
            }
          />
        ))}

      <Toolbar aria-label="Thanh phân trang" className="flex-wrap gap-2 border-t px-3 py-2.5 sm:px-4">
        <ToolbarGroup>
          <span className="text-xs text-muted-foreground">
            Tổng <b className="text-foreground">{total}</b> câu
          </span>
        </ToolbarGroup>
        <ToolbarGroup className="ms-auto">
          <Button size="sm" variant="outline" disabled={page === 0} onClick={() => props.onPage(page - 1)}>
            <ChevronLeft />
            Trang trước
          </Button>
          <span className="px-1 text-xs tabular-nums text-muted-foreground">
            <b className="font-medium">{page + 1}</b> / {pages}
          </span>
          <Button size="sm" variant="outline" disabled={page + 1 >= pages} onClick={() => props.onPage(page + 1)}>
            Trang sau
            <ChevronRight />
          </Button>
        </ToolbarGroup>
      </Toolbar>
    </Card>
  );
}
