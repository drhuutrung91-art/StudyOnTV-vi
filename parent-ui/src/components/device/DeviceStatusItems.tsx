import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Check } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Switch } from '@/components/ui/switch';
import { keepAliveSummary } from '@/keepalive';
import { SettingItem } from './DeviceSettingsFrame';

const VIA: Record<string, string> = {
  boot: 'Tín hiệu khởi động',
  accessibility: 'Dịch vụ Trợ năng',
  job: 'Tác vụ định kỳ hệ thống',
  update: 'Cập nhật ứng dụng',
  app: 'Mở ứng dụng',
};

function autostartNote(status: any) {
  if (status.pending) return 'Vừa cài đặt hoặc cập nhật, hãy khởi động lại thiết bị một lần để kiểm tra hiệu lực.';
  if (!status.known) return 'Thiết bị này không cung cấp số lần khởi động, nên bật Dịch vụ Trợ năng.';
  const via = status.via
    ? `Lần khởi động này${status.startedAfterSeconds >= 0 ? ` sau ${Math.round(status.startedAfterSeconds / 60)} phút` : ''} được kích hoạt bởi ${VIA[status.via] || status.via}`
    : 'Chưa ghi nhận sau lần khởi động này';
  return status.ok
    ? `${via}${status.accessibility ? ' · Đã bật Dịch vụ Trợ năng' : ''}`
    : `${via}. Vui lòng cho phép ứng dụng tự khởi chạy trong cài đặt hệ thống và bật Dịch vụ Trợ năng.`;
}

function monitorNote(monitor: any) {
  if (!monitor?.service) return 'Dịch vụ quản lý chưa chạy, vui lòng kiểm tra quyền tự khởi chạy và chạy nền.';
  if (monitor.accessibilityLost) return 'Dịch vụ Trợ năng đã tắt, việc tính giờ hoặc chặn ứng dụng có thể bị ảnh hưởng.';
  if (monitor.accessibilityEnabled && !monitor.accessibility) {
    return 'Trợ năng đã cấp quyền nhưng chưa kết nối, vui lòng bật lại dịch vụ.';
  }
  const missing: string[] = [];
  if (!monitor.overlay) missing.push('Cửa sổ nổi');
  if (!monitor.usage && !monitor.accessibility) missing.push('Quyền truy cập sử dụng hoặc Trợ năng');
  return missing.length ? `Thiếu ${missing.join(', ')}.` : 'Tính giờ và chặn ứng dụng hoạt động bình thường.';
}

type Props = {
  sessionId: number;
  deviceData: any;
  onOpenKeepAlive?: () => void;
};

export default function DeviceStatusItems({ sessionId, deviceData, onOpenKeepAlive }: Props) {
  const client = useQueryClient();
  const keepalive = deviceData?.keepalive ? keepAliveSummary(deviceData) : null;

  const enableGuard = useMutation({
    mutationFn: () => api('/api/device/uninstall-guard', 'PUT', {}),
    onSuccess: () => {
      client.invalidateQueries({ queryKey: ['device', sessionId] });
      toast.success('Đã khôi phục bảo vệ chống gỡ cài đặt');
    },
    onError: (error: any) => toast.error(error.message),
  });
  const disableGuard = useMutation({
    mutationFn: () => api('/api/device/uninstall-guard', 'DELETE'),
    onSuccess: () => {
      client.invalidateQueries({ queryKey: ['device', sessionId] });
      toast.success('Đã tắt bảo vệ chống gỡ cài đặt');
    },
    onError: (error: any) => toast.error(error.message),
  });
  const launcher = useMutation({
    mutationFn: (hidden: boolean) => api('/api/device/launcher', 'PUT', { hidden }),
    onSuccess: (result: any) => {
      client.invalidateQueries({ queryKey: ['device', sessionId] });
      toast.success(result.launcherHidden ? 'Đã ẩn biểu tượng màn hình chính, ứng dụng vẫn chạy nền' : 'Đã khôi phục biểu tượng màn hình chính');
    },
    onError: (error: any) => toast.error(error.message),
  });
  const desktop = useMutation({
    mutationFn: (enabled: boolean) => api('/api/device/desktop', 'PUT', { enabled }),
    onSuccess: (result: any) => {
      client.invalidateQueries({ queryKey: ['device', sessionId] });
      toast.success(
        result.enabled
          ? result.isDefault
            ? 'Đã đặt làm màn hình chính TV'
            : 'Đã bật, vui lòng chọn «Học Trước Xem Sau» làm màn hình chính trên TV'
          : 'Đã tắt, TV trở về màn hình chính ban đầu',
      );
    },
    onError: (error: any) => toast.error(error.message),
  });
  const chooseDesktop = useMutation({
    mutationFn: () => api('/api/device/desktop/choose', 'POST', {}),
    onSuccess: () => {
      client.invalidateQueries({ queryKey: ['device', sessionId] });
      toast.success('TV đã hiện hộp chọn màn hình chính, hãy dùng điều khiển chọn «Học Trước Xem Sau»');
    },
    onError: (error: any) => toast.error(error.message),
  });

  return (
    <>
      {deviceData?.autostart && (
        <SettingItem title="Tự khởi chạy khi bật máy" description={autostartNote(deviceData.autostart)}>
          <span
            className={
              deviceData.autostart.ok
                ? 'text-sm text-emerald-600 dark:text-emerald-400'
                : deviceData.autostart.pending
                  ? 'text-sm text-muted-foreground'
                  : 'text-sm text-amber-600 dark:text-amber-400'
            }
          >
            {!deviceData.autostart.known
              ? 'Không xác định được'
              : deviceData.autostart.ok
                ? 'Bình thường'
                : deviceData.autostart.pending
                  ? 'Chờ khởi động lại để xác nhận'
                  : 'Có thể bị chặn'}
          </span>
        </SettingItem>
      )}
      <SettingItem title="Giữ chạy nền" description="Kiểm tra từng mục dịch vụ và quyền hạn" wideControl>
        <div className="flex items-center gap-2">
          {keepalive && (
            <span
              className={
                keepalive.level === 'ok'
                  ? 'text-sm text-emerald-600 dark:text-emerald-400'
                  : keepalive.level === 'warn'
                    ? 'text-sm text-amber-600 dark:text-amber-400'
                    : 'text-sm text-muted-foreground'
              }
            >
              {keepalive.text}
            </span>
          )}
          {onOpenKeepAlive && (
            <Button size="sm" variant="outline" onClick={onOpenKeepAlive}>
              Xem tự kiểm tra
            </Button>
          )}
        </div>
      </SettingItem>
      {deviceData?.monitor && (
        <SettingItem title="Trạng thái quyền" description={monitorNote(deviceData.monitor)} wideControl>
          <div className="flex flex-wrap gap-1.5 sm:justify-end">
            {[
              ['Dịch vụ', deviceData.monitor.service],
              ['Cửa sổ nổi', deviceData.monitor.overlay],
              ['Truy cập sử dụng', deviceData.monitor.usage],
              ['Trợ năng', deviceData.monitor.accessibility],
            ].map(([label, available]: any) => (
              <Badge
                key={label}
                variant="outline"
                className={
                  available
                    ? 'bg-emerald-50 text-emerald-700 dark:bg-emerald-400/10 dark:text-emerald-300'
                    : 'bg-amber-50 text-amber-700 dark:bg-amber-400/10 dark:text-amber-300'
                }
              >
                {available ? <Check /> : null}
                {label}
              </Badge>
            ))}
          </div>
        </SettingItem>
      )}
      {!!deviceData?.monitor?.lastError && (
        <SettingItem title="Lỗi bật cửa sổ gần nhất" description={deviceData.monitor.lastError}>
          <span className="text-xs text-muted-foreground">Có thể gửi cho nhà phát triển</span>
        </SettingItem>
      )}
      <SettingItem
        title="Chống gỡ cài đặt"
        description={
          deviceData?.deviceOwner
            ? 'Đã bật bảo vệ chống gỡ cài đặt cấp hệ thống.'
            : 'Chống gỡ trực tiếp từ màn hình chính; kết hợp với Trợ năng và «Chống trẻ vào Cài đặt hệ thống» để chặn gỡ từ Cài đặt.'
        }
      >
        {deviceData?.uninstallProtected ? (
          <Button
            size="sm"
            variant="outline"
            className="border-destructive/40 text-destructive hover:bg-destructive/10"
            onClick={() => {
              if (confirm('Sau khi tắt, trẻ có thể tự gỡ cài đặt ứng dụng. Xác nhận tắt?')) disableGuard.mutate();
            }}
          >
            Tắt chống gỡ
          </Button>
        ) : deviceData?.deviceOwner ? (
          <Button size="sm" variant="outline" disabled={enableGuard.isPending} onClick={() => enableGuard.mutate()}>
            Khôi phục chống gỡ
          </Button>
        ) : (
          <span className="text-sm text-muted-foreground">Chưa bật</span>
        )}
      </SettingItem>
      <SettingItem
        title="Ẩn biểu tượng màn hình chính"
        description="Màn hình chính và danh sách ứng dụng TV sẽ không hiện biểu tượng, trẻ không thấy và không bấm được; quản lý và dịch vụ nền vẫn chạy bình thường. Để khôi phục: nhấn thông báo «Quản lý thời gian sử dụng» trên thanh thông báo hoặc tắt ở đây."
        wideControl
      >
        <Switch
          checked={!!deviceData?.launcherHidden}
          disabled={launcher.isPending || !deviceData}
          onCheckedChange={hidden => {
            if (
              hidden &&
              !confirm(
                'Sau khi ẩn, biểu tượng sẽ không hiện trên màn hình chính. Cách khôi phục: nhấn thông báo «Quản lý thời gian sử dụng» trên thanh thông báo hoặc tắt trong bảng điều khiển phụ huynh. Xác nhận ẩn?',
              )
            )
              return;
            launcher.mutate(hidden);
          }}
          aria-label="Ẩn biểu tượng màn hình chính"
        />
      </SettingItem>
      {/* Bản mặc định không kèm màn hình chính TV, thiết bị báo supported: false nên ẩn mục này */}
      {deviceData?.desktop?.supported !== false && (
        <SettingItem
          title="Đặt Học Trước Xem Sau làm màn hình chính TV"
          description={
            deviceData?.desktop?.isDefault
              ? 'Hiện đang là màn hình chính TV: bật máy và nhấn Home đều quay về «Học Trước Xem Sau». Muốn đổi lại chỉ cần tắt công tắc.'
              : deviceData?.desktop?.enabled
                ? `Đã bật, nhưng màn hình chính mặc định của hệ thống vẫn là «${deviceData.desktop.homeLabel || 'Màn hình cũ'}». Nếu TV chưa hiện hộp chọn, hãy vào Cài đặt hệ thống → Ứng dụng → Ứng dụng mặc định để đổi màn hình chính sang «Học Trước Xem Sau».`
                : 'Khi bật, bật TV và nhấn Home đều quay về «Học Trước Xem Sau», trẻ không thể mở tùy ý ứng dụng từ màn hình hệ thống; hết giờ sẽ hiện thẳng màn hình khóa và câu hỏi. Một số TV cần chỉnh thủ công màn hình chính mặc định, có thể tắt bất kỳ lúc nào.'
          }
          wideControl
        >
          <div className="flex flex-wrap items-center justify-end gap-2">
            {deviceData?.desktop?.enabled && !deviceData?.desktop?.isDefault && (
              <Button size="sm" variant="outline" disabled={chooseDesktop.isPending} onClick={() => chooseDesktop.mutate()}>
                Chọn màn hình chính
              </Button>
            )}
            <Switch
              checked={!!deviceData?.desktop?.enabled}
              disabled={desktop.isPending || !deviceData}
              onCheckedChange={enabled => {
                if (
                  enabled &&
                  !confirm('Khi bật, trẻ nhấn Home cũng không quay lại được màn hình hệ thống, chỉ có thể vào ứng dụng từ danh sách trong «Học Trước Xem Sau». Xác nhận bật?')
                )
                  return;
                if (!enabled && !confirm('Sau khi tắt, TV sẽ trở về màn hình chính cũ và trẻ có thể nhấn Home để quay lại màn hình hệ thống. Xác nhận tắt?'))
                  return;
                desktop.mutate(enabled);
              }}
              aria-label="Đặt làm màn hình chính TV"
            />
          </div>
        </SettingItem>
      )}
      <SettingItem title="Luyện tập trên trình duyệt" description="Dùng cho iPad hoặc thiết bị cũ, bộ đề độc lập.">
        <Button variant="link" className="h-auto p-0" asChild>
          <a
            target="_blank"
            rel="noreferrer"
            href={`http://${deviceData?.ip || location.hostname}:${deviceData?.port || 8099}/practice`}
          >
            Mở trang luyện tập
          </a>
        </Button>
      </SettingItem>
    </>
  );
}
