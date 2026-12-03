import { useEffect, useState, type ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { SectionHeading } from '@/components/ui/section-heading';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';

export const FIELD_GROUP_CLASS =
  'gap-0 [&>[data-slot=field]+[data-slot=field]]:border-t [&>[data-slot=field]+[data-slot=field]]:border-border/60';

export const fieldLabels: Record<string, string> = {
  supervisionEnabled: 'Bật quản lý thời gian màn hình',
  memorizeFirst: 'Học thuộc trước khi làm',
  spacedScope: 'Những câu nào cần tự động ôn tập',
  videoMinutes: 'Số phút xem video mỗi lần',
  dailyFreeMinutes: 'Thời gian xem miễn phí mỗi ngày',
  bootFreeMinutes: 'Thời gian xem miễn phí mỗi lần bật máy',
  bootFreeIntervalMinutes: 'Thời gian chờ nhận miễn phí khi bật máy',
  dailyMinutes: 'Thời gian xem tối đa mỗi ngày',
  questionsPerRound: 'Số câu hỏi',
  roundsPerDay: 'Số lượt hoàn thành tối đa mỗi ngày',
  wrongReviewSeconds: 'Số giây dừng xem giải thích khi sai',
  wrongAnswerNext: 'Tự động đổi câu mới khi trả lời sai',
  fontScale: 'Cỡ chữ trang học tập',
  restWatchMinutes: 'Thời gian xem liên tục',
  restMinutes: 'Thời gian nghỉ bắt buộc',
  sessionMinutes: 'Thời lượng thưởng khi hoàn thành',
  wrongThreshold: 'Số câu sai cộng dồn',
  extraQuestions: 'Số câu luyện thêm tự động',
  dailyLimitEnabled: 'Bật giới hạn xem hằng ngày',
  shuffleOptions: 'Xáo trộn thứ tự lựa chọn',
  showCountdown: 'Hiện đồng hồ đếm ngược ở góc màn hình',
  countdownPosition: 'Vị trí đồng hồ đếm ngược',
  roundsLimitEnabled: 'Bật giới hạn số lượt hoàn thành mỗi ngày',
  restEnabled: 'Nghỉ bắt buộc khi xem liên tục quá lâu',
  trafficAssistEnabled: 'Kết hợp tốc độ mạng để nhận diện đang xem video',
  backgroundAnchorEnabled: 'Giữ chạy nền chống ngủ đông',
  blockSettingsDuringControl: 'Chặn trẻ vào Cài đặt hệ thống để gỡ hoặc đổi giờ',
  allDay: 'Quản lý cả ngày',
  bedtimeEnabled: 'Không cho xem TV sau giờ cố định (Giờ đi ngủ)',
  bedtimeStart: 'Cấm xem TV từ',
  bedtimeEnd: 'Mở lại vào buổi sáng lúc',
  childSelectLevel: 'Cho phép trẻ tự chọn lớp',
  difficultyRewardEnabled: 'Thưởng khác nhau theo độ khó câu hỏi',
  extraEnabled: 'Tự động thêm câu luyện khi làm sai',
  spacedRepetitionEnabled: 'Tự động ôn tập câu cũ đúng hạn',
  newFirst: 'Làm câu mới chưa gặp trước',
  wrongFirst: 'Làm lại câu sai trước',
  coverageFirst: 'Ưu tiên làm hết câu chưa trả lời đúng',
  allowQuizUnlock: 'Cho phép nhập mật khẩu mở khóa tạm trên màn hình khóa',
};

const errorNames: Record<string, string> = {
  timePoints: 'Khung giờ học trực tuyến',
  exemptWindows: 'Khung giờ miễn cho người lớn',
  watchWhitelist: 'Ứng dụng không tính giờ',
};

const localizeMessage = (message: string) =>
  message
    .replace(/^Number must be greater than or equal to (.+)$/, 'Không được nhỏ hơn $1')
    .replace(/^Number must be less than or equal to (.+)$/, 'Không được lớn hơn $1')
    .replace(/^Number must be greater than (.+)$/, 'Phải lớn hơn $1')
    .replace(/^Expected number, received nan$/, 'Vui lòng nhập số hợp lệ');

/** Làm phẳng lỗi lồng nhau của zod thành «Vị trí: Thông báo tiếng Việt» để hiển thị ở cuối trang và thông báo lưu thất bại. */
export function collectErrorMessages(errors: any) {
  const out: { key: string; text: string }[] = [];
  const walk = (path: (string | number)[], error: any) => {
    if (!error) return;
    if (typeof error.message === 'string' && error.message) {
      const label = path
        .map((part, index) => {
          if (path[0] === 'difficultyRewards' && index === 1) return `Thưởng ${Number(part)} sao`;
          return typeof part === 'number' ? `Mục ${part + 1}` : errorNames[part] || '';
        })
        .filter(Boolean)
        .join(' ');
      const message = localizeMessage(error.message);
      out.push({ key: path.join('.'), text: label ? label + ': ' + message : message });
      return;
    }
    if (Array.isArray(error)) {
      error.forEach((item, index) => walk([...path, index], item));
      return;
    }
    if (typeof error === 'object') {
      const entries = Object.entries(error);
      if (!entries.length) {
        out.push({ key: path.join('.'), text: 'Vui lòng kiểm tra ' + (path.join('.') || 'cài đặt') });
        return;
      }
      entries.forEach(([key, value]) => walk([...path, key], value));
      return;
    }
    out.push({ key: path.join('.'), text: 'Vui lòng kiểm tra ' + path.join('.') });
  };
  Object.entries(errors || {}).forEach(([key, error]) => walk([key], error));
  return out;
}

/** Bộ đếm số: giữ nguyên văn bản khi đang nhập, khi rời ô mới kẹp về khoảng min–max. */
export function NumberStepper({
  value,
  onChange,
  min,
  max,
  label,
}: {
  value: number;
  onChange: (value: number) => void;
  min: number;
  max: number;
  label: string;
}) {
  const clamp = (n: number) => (Number.isNaN(n) ? min : Math.min(max, Math.max(min, n)));
  const [text, setText] = useState(String(value));
  const [focused, setFocused] = useState(false);
  useEffect(() => {
    if (!focused) setText(String(value));
  }, [value, focused]);
  const commit = (raw: string) => {
    const next = clamp(raw.trim() === '' ? min : Number(raw));
    setText(String(next));
    if (next !== value) onChange(next);
  };
  const bump = (delta: number) => {
    const base = focused ? (text.trim() === '' ? min : Number(text)) : value;
    const next = clamp(base + delta);
    setText(String(next));
    onChange(next);
  };
  return (
    <div className="flex items-center gap-1">
      <Button
        type="button"
        variant="outline"
        size="icon"
        className="size-8"
        aria-label={'Giảm ' + label}
        onClick={() => bump(-1)}
      >
        −
      </Button>
      <Input
        aria-label={label}
        className="h-8 w-14 text-center"
        type="number"
        inputMode="numeric"
        min={min}
        max={max}
        value={text}
        onFocus={() => setFocused(true)}
        onChange={e => {
          const raw = e.target.value;
          setText(raw);
          const n = Number(raw);
          if (raw.trim() !== '' && !Number.isNaN(n) && n >= min && n <= max) onChange(n);
        }}
        onBlur={e => {
          setFocused(false);
          commit(e.target.value);
        }}
        onKeyDown={e => {
          if (e.key === 'Enter') {
            e.preventDefault();
            e.currentTarget.blur();
          }
        }}
      />
      <Button
        type="button"
        variant="outline"
        size="icon"
        className="size-8"
        aria-label={'Tăng ' + label}
        onClick={() => bump(1)}
      >
        +
      </Button>
    </div>
  );
}

export function Choice({
  value,
  onChange,
  options,
  label,
}: {
  value: string;
  onChange: (value: string) => void;
  options: [string, string][];
  label?: string;
}) {
  return (
    <Select value={value} onValueChange={onChange}>
      <SelectTrigger aria-label={label} className="min-w-32">
        <SelectValue>{options.find(([v]) => v === value)?.[1] || 'Vui lòng chọn'}</SelectValue>
      </SelectTrigger>
      <SelectContent>
        {options.map(([v, t]) => (
          <SelectItem key={v} value={v}>
            {t}
          </SelectItem>
        ))}
      </SelectContent>
    </Select>
  );
}

/** Bố cục hàng dùng cho các bảng cũ như giữ chạy nền; giữ nguyên giao diện title/note/children. */
export function Row({
  title,
  note,
  children,
}: {
  title: string;
  note?: string;
  children?: ReactNode;
}) {
  return (
    <div className="flex items-start justify-between gap-4 border-b border-border/60 py-3.5 last:border-0">
      <div className="min-w-0">
        <div className="text-sm font-medium">{title}</div>
        {note && <div className="mt-1 text-xs leading-5 text-muted-foreground">{note}</div>}
      </div>
      {children != null && <div className="shrink-0 min-w-0">{children}</div>}
    </div>
  );
}

export function Panel({
  title,
  description,
  hint,
  children,
  footer,
  icon: Icon,
  status,
}: {
  title: string;
  description?: string;
  hint?: ReactNode;
  children: ReactNode;
  footer?: ReactNode;
  icon?: any;
  status?: ReactNode;
}) {
  return (
    <section className="space-y-2">
      <SectionHeading
        icon={Icon}
        title={title}
        description={description}
        action={
          <>
            {hint && <span className="text-xs text-muted-foreground">{hint}</span>}
            {status}
          </>
        }
      />
      <Card className="gap-0 overflow-hidden border-border/60 py-0 shadow-sm">
        <CardContent className="px-4 sm:px-5">{children}</CardContent>
        {footer && <div className="flex justify-end gap-2 border-t border-border/60 py-3">{footer}</div>}
      </Card>
    </section>
  );
}
