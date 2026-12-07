import { useRef } from 'react';
import { ChevronDown, ChevronLeft, ChevronRight, ChevronUp, Hand } from 'lucide-react';
import { useViewPref } from '@/lib/view-prefs';

type Props = {
  disabled?: boolean;
  onKey: (keyCode: number) => void;
};

/** Cụm phím điều hướng hình tròn & bàn rê cảm ứng cử chỉ điều khiển TV. */
export default function TvRemoteDpad({ disabled, onKey }: Props) {
  const [touchMode, setTouchMode] = useViewPref<boolean>(
    'tvRemote.touchMode',
    false,
    (v): v is boolean => typeof v === 'boolean',
  );
  const startRef = useRef<{ x: number; y: number } | null>(null);

  const handleTouchStart = (x: number, y: number) => {
    startRef.current = { x, y };
  };

  const handleTouchEnd = (x: number, y: number) => {
    const origin = startRef.current;
    startRef.current = null;
    if (!origin || disabled) return;
    const dx = x - origin.x;
    const dy = y - origin.y;
    const absX = Math.abs(dx);
    const absY = Math.abs(dy);
    if (absX < 24 && absY < 24) {
      onKey(23); // OK
      return;
    }
    if (absX > absY) onKey(dx > 0 ? 22 : 21);
    else onKey(dy > 0 ? 20 : 19);
  };

  return (
    <div className="flex flex-col items-center gap-2.5">
      <div className="inline-flex rounded-full bg-secondary p-0.5 text-xs">
        <button
          type="button"
          onClick={() => setTouchMode(false)}
          className={`rounded-full px-3 py-1 font-medium transition-colors ${
            !touchMode ? 'bg-card text-foreground shadow-xs' : 'text-muted-foreground'
          }`}
        >
          Phím điều hướng
        </button>
        <button
          type="button"
          onClick={() => setTouchMode(true)}
          className={`rounded-full px-3 py-1 font-medium transition-colors ${
            touchMode ? 'bg-card text-foreground shadow-xs' : 'text-muted-foreground'
          }`}
        >
          Bàn rê cảm ứng
        </button>
      </div>

      {touchMode ? (
        <div
          role="application"
          aria-label="Vùng cử chỉ cảm ứng"
          onPointerDown={e => {
            if (e.button !== 0 && e.pointerType === 'mouse') return;
            e.currentTarget.setPointerCapture?.(e.pointerId);
            handleTouchStart(e.clientX, e.clientY);
          }}
          onPointerUp={e => {
            handleTouchEnd(e.clientX, e.clientY);
          }}
          onPointerCancel={() => {
            startRef.current = null;
          }}
          className="flex h-48 w-full max-w-[260px] touch-none select-none flex-col items-center justify-center gap-2 rounded-3xl border border-border bg-secondary/70 text-muted-foreground active:bg-secondary"
        >
          <Hand className="size-6 opacity-60" />
          <span className="text-xs">Vuốt để chuyển hướng · Chạm nhẹ là OK</span>
        </div>
      ) : (
        <div className="relative flex size-48 touch-manipulation select-none items-center justify-center rounded-full border border-border bg-secondary/75 shadow-inner">
          <button
            type="button"
            disabled={disabled}
            aria-label="Lên"
            onClick={() => onKey(19)}
            className="absolute top-2 left-1/2 flex size-12 -translate-x-1/2 touch-manipulation select-none items-center justify-center rounded-full text-foreground transition-colors hover:bg-card/80 active:scale-95 active:bg-card disabled:opacity-40"
          >
            <ChevronUp className="size-6" />
          </button>
          <button
            type="button"
            disabled={disabled}
            aria-label="Xuống"
            onClick={() => onKey(20)}
            className="absolute bottom-2 left-1/2 flex size-12 -translate-x-1/2 touch-manipulation select-none items-center justify-center rounded-full text-foreground transition-colors hover:bg-card/80 active:scale-95 active:bg-card disabled:opacity-40"
          >
            <ChevronDown className="size-6" />
          </button>
          <button
            type="button"
            disabled={disabled}
            aria-label="Trái"
            onClick={() => onKey(21)}
            className="absolute top-1/2 left-2 flex size-12 -translate-y-1/2 touch-manipulation select-none items-center justify-center rounded-full text-foreground transition-colors hover:bg-card/80 active:scale-95 active:bg-card disabled:opacity-40"
          >
            <ChevronLeft className="size-6" />
          </button>
          <button
            type="button"
            disabled={disabled}
            aria-label="Phải"
            onClick={() => onKey(22)}
            className="absolute top-1/2 right-2 flex size-12 -translate-y-1/2 touch-manipulation select-none items-center justify-center rounded-full text-foreground transition-colors hover:bg-card/80 active:scale-95 active:bg-card disabled:opacity-40"
          >
            <ChevronRight className="size-6" />
          </button>
          <button
            type="button"
            disabled={disabled}
            aria-label="Xác nhận OK"
            onClick={() => onKey(23)}
            className="flex size-[68px] touch-manipulation select-none items-center justify-center rounded-full border border-border bg-card text-sm font-semibold text-foreground shadow-sm transition-transform hover:bg-accent active:scale-95 disabled:opacity-40"
          >
            OK
          </button>
        </div>
      )}
    </div>
  );
}
