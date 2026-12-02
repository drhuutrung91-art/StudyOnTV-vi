import { useEffect, useRef, useState } from 'react';
import { CalendarDays, Columns3, Paintbrush, RefreshCw, Rows3 } from 'lucide-react';
import { toast } from 'sonner';
import { Button } from '@/components/ui/button';
import {
  Field,
  FieldContent,
  FieldDescription,
  FieldLabel,
  FieldLegend,
  FieldSet,
  FieldTitle,
} from '@/components/ui/field';
import { Switch } from '@/components/ui/switch';
import { Toolbar, ToolbarGroup } from '@/components/ui/toolbar';
import { api } from './api';
import { useIsMobile } from './hooks/use-mobile';

const DAYS = ['Thứ 2', 'Thứ 3', 'Thứ 4', 'Thứ 5', 'Thứ 6', 'Thứ 7', 'CN'];
const SHORT_DAYS = ['T2', 'T3', 'T4', 'T5', 'T6', 'T7', 'CN'];
const EMPTY = '0'.repeat(48);

function range(start: string, end: string) {
  const chars = Array(48).fill('0');
  const min = (v: string) => {
    const [h, m] = v.split(':').map(Number);
    return h * 60 + m;
  };
  const a = min(start);
  const b = min(end);
  for (let i = 0; i < 48; i++) {
    const t = i * 30;
    if ((a < b && t >= a && t < b) || (a > b && (t >= a || t < b))) chars[i] = '1';
  }
  return chars.join('');
}

function build(weekday: string | null, weekend: string | null) {
  return DAYS.map((_, i) => (i < 5 ? weekday : weekend) || EMPTY);
}

const TEMPLATES: [string, () => string[]][] = [
  ['Ngày đi học', () => build(range('18:30', '20:30'), range('09:00', '20:00'))],
  ['Mỗi ngày', () => build(range('18:30', '20:30'), range('18:30', '20:30'))],
  ['Chỉ cuối tuần', () => build(null, range('09:00', '20:00'))],
  ['Cả ngày', () => DAYS.map(() => '1'.repeat(48))],
  ['Xóa trống', () => DAYS.map(() => EMPTY)],
];

function slotTime(slot: number) {
  return `${String(Math.floor(slot / 2)).padStart(2, '0')}:${slot % 2 ? '30' : '00'}`;
}

export default function WeekSchedule({
  value,
  onChange,
  holidayMode,
  onHolidayMode,
  scheduleMode = 'allow',
}: {
  value: string[];
  onChange: (v: string[]) => void;
  holidayMode: string;
  onHolidayMode: (v: string) => void;
  scheduleMode?: string;
}) {
  const isControlMode = scheduleMode === 'control';
  const isMobile = useIsMobile();
  const isCoarsePointer =
    typeof window !== 'undefined' &&
    typeof window.matchMedia === 'function' &&
    window.matchMedia('(pointer: coarse)').matches;
  const [layoutOverride, setLayoutOverride] = useState<'vertical' | 'horizontal' | null>(null);
  const isVertical = layoutOverride ? layoutOverride === 'vertical' : isMobile || isCoarsePointer;
  const [dragPaint, setDragPaint] = useState(false);

  const paint = useRef<string | null>(null);
  const verticalScrollRef = useRef<HTMLDivElement>(null);
  const [info, setInfo] = useState<any>(null);
  const [busy, setBusy] = useState(false);

  const slots = value && value.length === 7 ? value : DAYS.map(() => EMPTY);
  const hours = slots.reduce((sum, day) => sum + day.split('').filter(c => c === '1').length, 0) * 0.5;

  useEffect(() => {
    api('/api/holidays').then(setInfo).catch(() => {});
  }, []);

  useEffect(() => {
    const up = () => {
      paint.current = null;
    };
    window.addEventListener('pointerup', up);
    window.addEventListener('pointercancel', up);
    return () => {
      window.removeEventListener('pointerup', up);
      window.removeEventListener('pointercancel', up);
    };
  }, []);

  // Khi vào chế độ xem dọc, mặc định cuộn tới khoảng 07:00 (ô 14), tránh vừa mở đã toàn khung giờ nửa đêm
  useEffect(() => {
    if (!isVertical) return;
    const container = verticalScrollRef.current;
    if (!container) return;
    const target = container.querySelector('[data-slot-row="14"]') as HTMLElement | null;
    if (target) {
      container.scrollTop = Math.max(0, target.offsetTop - 36);
    }
  }, [isVertical]);

  function set(day: number, slot: number, on: boolean) {
    const next = slots.slice();
    const chars = next[day].split('');
    chars[slot] = on ? '1' : '0';
    next[day] = chars.join('');
    onChange(next);
  }

  function down(day: number, slot: number) {
    const on = slots[day][slot] !== '1';
    paint.current = on ? '1' : '0';
    set(day, slot, on);
  }

  function move(e: React.PointerEvent) {
    if (!paint.current) return;
    const el = document.elementFromPoint(e.clientX, e.clientY)?.closest('[data-day]') as HTMLElement | null;
    if (!el) return;
    const day = Number(el.dataset.day);
    const slot = Number(el.dataset.slot);
    if (slots[day]?.[slot] !== paint.current) {
      set(day, slot, paint.current === '1');
    }
  }

  function wholeDay(day: number) {
    const has = slots[day].includes('1');
    const next = slots.slice();
    next[day] = has ? EMPTY : range('18:30', '20:00');
    onChange(next);
  }

  async function sync() {
    setBusy(true);
    try {
      const result = await api('/api/holidays/sync?year=' + new Date().getFullYear(), 'POST', {}, 20000);
      setInfo(result);
      toast.success(`Đã đồng bộ ${result.count} ngày nghỉ lễ`);
    } catch (e: any) {
      toast.error(e.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <FieldSet className="mt-0 min-w-0 gap-3 border-t border-border/60 pt-5">
      <FieldLegend variant="label" className="mb-0">
        {isControlMode ? 'Khung giờ quản lý' : 'Khung giờ được dùng'}
      </FieldLegend>

      <Toolbar aria-label="Mẫu khung giờ nhanh" className="min-w-0 flex-wrap justify-between gap-2">
        <ToolbarGroup className="min-w-0 flex-wrap">
          {TEMPLATES.map(([label, make]) => (
            <Button key={label} type="button" size="sm" variant="outline" onClick={() => onChange(make())}>
              {label}
            </Button>
          ))}
        </ToolbarGroup>
        <ToolbarGroup aria-label="Hướng hiển thị" className="ms-auto shrink-0">
          <Button
            type="button"
            size="sm"
            variant={isVertical ? 'secondary' : 'outline'}
            aria-pressed={isVertical}
            onClick={() => setLayoutOverride('vertical')}
          >
            <Columns3 className="size-3.5" />
            Dọc
          </Button>
          <Button
            type="button"
            size="sm"
            variant={!isVertical ? 'secondary' : 'outline'}
            aria-pressed={!isVertical}
            onClick={() => setLayoutOverride('horizontal')}
          >
            <Rows3 className="size-3.5" />
            Ngang
          </Button>
        </ToolbarGroup>
      </Toolbar>

      <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 text-xs text-muted-foreground">
        <div className="flex flex-wrap items-center gap-x-4 gap-y-1">
          <span className="flex items-center gap-1.5">
            <span className="size-2.5 rounded-sm" style={{ background: 'var(--primary)' }} />
            {isControlMode ? 'Màu xanh: Khung giờ quản lý (cần làm bài để mở khóa)' : 'Màu xanh: Có thể xem (đến giờ làm bài để mở khóa)'}
          </span>
          <span className="flex items-center gap-1.5">
            <span className="size-2.5 rounded-sm" style={{ background: 'var(--secondary)' }} />
            {isControlMode ? 'Màu xám: Xem tự do (không giới hạn)' : 'Màu xám: Không mở'}
          </span>
        </div>
        {isVertical && (
          <label className="flex cursor-pointer items-center gap-2 text-xs text-foreground">
            <Paintbrush className="size-3.5 text-muted-foreground" />
            <span>Vuốt để tô</span>
            <Switch
              aria-label="Chế độ vuốt để tô"
              className="w-8! shrink-0"
              checked={dragPaint}
              onCheckedChange={checked => {
                paint.current = null;
                setDragPaint(checked);
              }}
            />
          </label>
        )}
      </div>

      {isVertical ? (
        <div ref={verticalScrollRef} className="week-v-wrap">
          <div className="week-v-header">
            <span className="week-v-corner">Giờ</span>
            {DAYS.map((name, day) => (
              <button
                key={name}
                type="button"
                className="week-v-day-btn"
                onClick={() => wholeDay(day)}
                title={`Chuyển toàn bộ khung giờ ${name}`}
                aria-label={`Chuyển toàn bộ khung giờ ${name}`}
              >
                {SHORT_DAYS[day]}
              </button>
            ))}
          </div>
          <div
            className={'week-v-body' + (dragPaint ? ' drag-paint' : '')}
            onPointerMove={dragPaint ? move : undefined}
            onPointerLeave={dragPaint ? () => { paint.current = null; } : undefined}
          >
            {Array.from({ length: 48 }, (_, slot) => {
              const time = slotTime(slot);
              const isHour = slot % 2 === 0;
              return (
                <div
                  key={slot}
                  data-slot-row={slot}
                  className={'week-v-row' + (isHour ? ' is-hour' : '')}
                >
                  <span className={'week-v-time' + (isHour ? ' is-hour' : '')}>{time}</span>
                  {DAYS.map((name, day) => {
                    const on = slots[day][slot] === '1';
                    return (
                      <button
                        key={day}
                        type="button"
                        aria-label={`${name} ${time}`}
                        aria-pressed={on}
                        data-day={day}
                        data-slot={slot}
                        title={`${name} ${time}`}
                        className={'week-v-cell' + (on ? ' on' : '')}
                        onPointerDown={dragPaint ? () => down(day, slot) : undefined}
                        onClick={!dragPaint ? () => set(day, slot, !on) : undefined}
                      />
                    );
                  })}
                </div>
              );
            })}
          </div>
        </div>
      ) : (
        <div className="week-wrap min-w-0">
          <div className="week-scale">
            {[0, 6, 12, 18, 24].map(h => (
              <span key={h}>{String(h).padStart(2, '0')}:00</span>
            ))}
          </div>
          <div
            onPointerMove={move}
            onPointerLeave={() => {
              paint.current = null;
            }}
          >
            {DAYS.map((name, day) => (
              <div className="week-row" key={name}>
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  className="h-6 w-10 shrink-0 justify-start px-0 text-xs font-normal text-muted-foreground hover:bg-transparent hover:text-foreground"
                  onClick={() => wholeDay(day)}
                  title={`Chuyển toàn bộ khung giờ ${name}`}
                >
                  {name}
                </Button>
                <div className="week-cells">
                  {Array.from({ length: 48 }, (_, slot) => {
                    const time = slotTime(slot);
                    const on = slots[day][slot] === '1';
                    return (
                      <Button
                        key={slot}
                        type="button"
                        variant="ghost"
                        size="sm"
                        tabIndex={-1}
                        aria-label={`${name} ${time}`}
                        aria-pressed={on}
                        data-day={day}
                        data-slot={slot}
                        onPointerDown={() => down(day, slot)}
                        className={'week-cell p-0' + (on ? ' on' : '')}
                        title={`${name} ${time}`}
                      />
                    );
                  })}
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      <FieldDescription className="text-xs">
        {isVertical
          ? dragPaint
            ? `Đã bật vuốt để tô, kéo ngón tay để chọn liên tiếp, mỗi ô 30 phút; chạm tiêu đề thứ để chọn cả cột; tổng ${hours} giờ mỗi tuần.`
            : `Chạm vào ô để bật/tắt, mỗi ô 30 phút; chạm tiêu đề thứ để chọn cả cột; bật "Vuốt để tô" để kéo chọn liên tiếp; tổng ${hours} giờ mỗi tuần.`
          : `Kéo để thiết lập, mỗi ô 30 phút; chạm thứ để bật/tắt cả hàng; tổng ${hours} giờ mỗi tuần.`}
      </FieldDescription>

      <Field orientation="responsive" className="border-t border-border/60 pt-4">
        <FieldContent>
          <FieldTitle className="items-center">
            <CalendarDays className="size-4 text-muted-foreground" />
            Ngày lễ
          </FieldTitle>
          <FieldDescription className="text-xs">
            {info?.count
              ? `Đã đồng bộ ${info.count} ngày nghỉ năm ${info.year}${info.source ? ' · ' + info.source : ''}`
              : 'Chưa đồng bộ, ngày lễ tạm tính theo giờ Chủ nhật'}
          </FieldDescription>
        </FieldContent>
        <div className="flex flex-wrap items-center gap-3">
          <Field orientation="horizontal" className="w-auto gap-2">
            <FieldLabel htmlFor="holiday-sunday" className="font-normal">
              Ngày lễ theo giờ Chủ nhật
            </FieldLabel>
            <Switch
              id="holiday-sunday"
              checked={holidayMode !== 'normal'}
              onCheckedChange={v => onHolidayMode(v ? 'sunday' : 'normal')}
            />
          </Field>
          <Button
            type="button"
            size="sm"
            variant="outline"
            onClick={sync}
            disabled={busy}
            title="Lấy lịch nghỉ lễ năm nay từ dữ liệu công khai, sau đó ngày lễ sẽ tính theo giờ Chủ nhật"
          >
            <RefreshCw className={busy ? 'animate-spin' : ''} />
            {busy ? 'Đang đồng bộ…' : 'Đồng bộ ngày lễ năm nay'}
          </Button>
        </div>
      </Field>
    </FieldSet>
  );
}
