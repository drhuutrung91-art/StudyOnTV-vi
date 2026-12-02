import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { ToolbarGroup } from '@/components/ui/toolbar';

export type CustomRemoteAction = {
  mode: 'unlock' | 'lock' | 'indefinite' | 'credit';
  minutes: string;
  untilShutdown?: boolean;
};

const minutesToMidnight = () => {
  const now = new Date();
  const end = new Date(now);
  end.setHours(24, 0, 0, 0);
  return Math.max(1, Math.round((Number(end) - Number(now)) / 60000));
};

type Props = {
  custom: CustomRemoteAction | null;
  isTv?: boolean;
  adjustSign: number;
  balanceMinutes: number;
  pending: boolean;
  onChangeCustom: (next: CustomRemoteAction | null) => void;
  onChangeAdjustSign: (sign: number) => void;
  onSubmit: () => void;
};

export default function RemoteActionDialog({
  custom,
  isTv = true,
  adjustSign,
  balanceMinutes,
  pending,
  onChangeCustom,
  onChangeAdjustSign,
  onSubmit,
}: Props) {
  return (
    <Dialog
      open={!!custom}
      onOpenChange={open => {
        if (!open) onChangeCustom(null);
      }}
    >
      <DialogContent className="max-w-md">
        <DialogHeader>
          <DialogTitle>
            {custom?.mode === 'credit'
              ? 'Điều chỉnh thời gian còn lại'
              : custom?.mode === 'lock'
                ? 'Tạm dừng sử dụng'
                : 'Mở khóa tạm thời'}
          </DialogTitle>
          <DialogDescription>
            {custom?.mode === 'credit'
              ? `Số dư hiện tại ${balanceMinutes} phút; chỉ điều chỉnh hôm nay, không đổi quy tắc hằng ngày.`
              : custom?.mode === 'lock'
                ? 'Trong thời gian khóa, trẻ không thể làm bài, hết giờ tự động khôi phục; phụ huynh có thể gỡ bất kỳ lúc nào.'
                : custom?.untilShutdown
                  ? isTv
                    ? 'Tự động khôi phục quy tắc sau khi TV tắt nguồn, tắt màn hình chờ hoặc khởi động lại; nếu ứng dụng khởi động lại khi đang xem vẫn giữ mở khóa, phụ huynh có thể hủy bất cứ lúc nào.'
                    : 'Khôi phục quy tắc sau khi thiết bị tắt nguồn hẳn hoặc khởi động lại; tắt màn hình chờ và khởi động lại ứng dụng vẫn giữ mở khóa, phụ huynh có thể hủy bất cứ lúc nào.'
                  : 'Có thể chọn thời lượng mở khóa hoặc đến khi tắt máy; trong thời gian này không cần làm bài và không tính vào thời gian sử dụng.'}
          </DialogDescription>
        </DialogHeader>
        {custom?.mode === 'credit' && (
          <ToolbarGroup className="grid grid-cols-2" aria-label="Hướng điều chỉnh">
            <Button
              type="button"
              variant={adjustSign === 1 ? 'secondary' : 'outline'}
              onClick={() => onChangeAdjustSign(1)}
            >
              Cộng thêm giờ
            </Button>
            <Button
              type="button"
              variant={adjustSign === -1 ? 'secondary' : 'outline'}
              onClick={() => onChangeAdjustSign(-1)}
            >
              Thu hồi sớm
            </Button>
          </ToolbarGroup>
        )}
        <ToolbarGroup className="grid grid-cols-2 gap-2" aria-label="Thời lượng thường dùng">
          {(custom?.mode === 'credit'
            ? ([
                [5, '5 phút'],
                [10, '10 phút'],
                [15, '15 phút'],
                [30, '30 phút'],
              ] as const)
            : ([
                [30, '30 phút'],
                [60, '1 giờ'],
                [120, '2 giờ'],
                [minutesToMidnight(), 'Đến 24h tối nay'],
              ] as const)
          ).map(([minutes, label]) => (
            <Button
              key={String(label)}
              type="button"
              variant={!custom?.untilShutdown && custom?.minutes === String(minutes) ? 'secondary' : 'outline'}
              onClick={() =>
                onChangeCustom(custom ? { ...custom, minutes: String(minutes), untilShutdown: false } : custom)
              }
            >
              {label}
            </Button>
          ))}
          {custom?.mode === 'unlock' && (
            <Button
              type="button"
              className="col-span-2"
              variant={custom.untilShutdown ? 'secondary' : 'outline'}
              onClick={() => onChangeCustom(custom ? { ...custom, untilShutdown: true } : custom)}
            >
              Đến khi tắt máy
            </Button>
          )}
        </ToolbarGroup>
        <div className="space-y-2">
          <Label htmlFor="custom-minutes">Phút</Label>
          <Input
            id="custom-minutes"
            type="number"
            inputMode="numeric"
            min={1}
            max={custom?.mode === 'credit' ? 480 : custom?.mode === 'lock' ? 10080 : 1440}
            disabled={custom?.untilShutdown}
            value={custom?.untilShutdown ? '' : custom?.minutes || ''}
            onChange={event =>
              onChangeCustom(custom ? { ...custom, minutes: event.target.value } : custom)
            }
            placeholder={custom?.mode === 'lock' ? 'Ví dụ: 60' : 'Ví dụ: 45'}
          />
        </div>
        <DialogFooter>
          <Button variant="outline" onClick={() => onChangeCustom(null)}>
            Hủy
          </Button>
          <Button onClick={onSubmit} disabled={pending}>
            Xác nhận
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
