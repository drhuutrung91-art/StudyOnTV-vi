import { useId, type ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { Field, FieldLabel } from '@/components/ui/field';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Sheet, SheetContent, SheetDescription, SheetFooter, SheetHeader, SheetTitle } from '@/components/ui/sheet';
import { Switch } from '@/components/ui/switch';
import { cn } from '@/lib/utils';
import type { Filter } from './filters';

type BankFilterState = Omit<Filter, 'search'>;

interface FilterSheetProps {
  open: boolean;
  onClose: () => void;
  banks: string[];
  subjects: string[];
  levels: string[];
  filters: BankFilterState;
  onChange: (key: keyof BankFilterState, value: string | boolean) => void;
  onReset: () => void;
}

function FilterSelect({
  label,
  value,
  onChange,
  children,
  className,
}: {
  label: string;
  value: string;
  onChange: (value: string) => void;
  children: ReactNode;
  className?: string;
}) {
  const id = useId();

  return (
    <Field className={cn('min-w-0 gap-1.5', className)}>
      <FieldLabel htmlFor={id}>{label}</FieldLabel>
      <Select value={value} onValueChange={onChange}>
        <SelectTrigger
          id={id}
          className="w-full min-w-0 [&>[data-slot=select-value]]:block [&>[data-slot=select-value]]:truncate"
        >
          <SelectValue />
        </SelectTrigger>
        <SelectContent className="w-(--radix-select-trigger-width) min-w-0 wrap-anywhere">
          {children}
        </SelectContent>
      </Select>
    </Field>
  );
}

export function FilterSheet({
  open,
  onClose,
  banks,
  subjects,
  levels,
  filters,
  onChange,
  onReset,
}: FilterSheetProps) {
  const showAllId = useId();

  return (
    <Sheet open={open} onOpenChange={onClose}>
      <SheetContent side="right" data-question-filter-sheet className="w-full gap-0">
        <SheetHeader className="shrink-0 border-b px-5 py-4 pe-12">
          <SheetTitle>Lọc câu hỏi</SheetTitle>
          <SheetDescription>Danh sách câu hỏi sẽ cập nhật ngay khi chọn</SheetDescription>
        </SheetHeader>

        <div className="min-h-0 flex-1 overflow-y-auto overscroll-contain px-5 py-4">
          <div className="grid grid-cols-1 gap-x-3 gap-y-4 min-[360px]:grid-cols-2">
            <FilterSelect label="Bộ đề" value={filters.bank} onChange={v => onChange('bank', v)} className="col-span-full">
              <SelectItem value="all">Tất cả bộ đề</SelectItem>
              {banks.map(bank => <SelectItem key={bank} value={bank}>{bank}</SelectItem>)}
            </FilterSelect>

            <FilterSelect label="Loại câu hỏi" value={filters.type} onChange={v => onChange('type', v)}>
              <SelectItem value="all">Tất cả loại</SelectItem>
              <SelectItem value="single">Chọn 1</SelectItem>
              <SelectItem value="multiple">Chọn nhiều</SelectItem>
              <SelectItem value="boolean">Đúng/Sai</SelectItem>
              <SelectItem value="text">Điền đáp án</SelectItem>
              <SelectItem value="subjective">Tự luận</SelectItem>
            </FilterSelect>

            <FilterSelect label="Độ khó" value={filters.star} onChange={v => onChange('star', v)}>
              <SelectItem value="all">Tất cả độ khó</SelectItem>
              {[1, 2, 3, 4, 5].map(n => <SelectItem key={n} value={String(n)}>{'★'.repeat(n)}</SelectItem>)}
            </FilterSelect>

            {subjects.length > 0 && (
              <FilterSelect label="Môn học" value={filters.subject} onChange={v => onChange('subject', v)}>
                <SelectItem value="all">Tất cả môn học</SelectItem>
                {subjects.map(subject => <SelectItem key={subject} value={subject}>{subject}</SelectItem>)}
              </FilterSelect>
            )}

            {levels.length > 0 && (
              <FilterSelect label="Lớp" value={filters.level} onChange={v => onChange('level', v)}>
                <SelectItem value="all">Tất cả lớp</SelectItem>
                {levels.map(level => <SelectItem key={level} value={level}>{level}</SelectItem>)}
              </FilterSelect>
            )}

            <FilterSelect label="Trạng thái làm bài" value={filters.answerStatus} onChange={v => onChange('answerStatus', v)}>
              <SelectItem value="all">Tất cả câu hỏi</SelectItem>
              <SelectItem value="wrong">Chỉ xem câu sai</SelectItem>
              <SelectItem value="mastered">Đã thành thạo</SelectItem>
            </FilterSelect>

            <FilterSelect label="Sắp xếp" value={filters.sort} onChange={v => onChange('sort', v)}>
              <SelectItem value="default">Mặc định</SelectItem>
              <SelectItem value="diff">Theo độ khó</SelectItem>
              <SelectItem value="type">Theo loại câu</SelectItem>
            </FilterSelect>

            <Field orientation="horizontal" className="col-span-full border-t pt-4">
              <FieldLabel htmlFor={showAllId}>Hiện câu hỏi đang tạm dừng</FieldLabel>
              <Switch id={showAllId} checked={filters.showAll} onCheckedChange={v => onChange('showAll', v)} />
            </Field>
          </div>
        </div>

        <SheetFooter className="shrink-0 flex-row border-t px-5 py-3">
          <Button variant="outline" className="flex-1" onClick={onReset}>
            Xóa bộ lọc
          </Button>
          <Button className="flex-1" onClick={onClose}>
            Xong
          </Button>
        </SheetFooter>
      </SheetContent>
    </Sheet>
  );
}
