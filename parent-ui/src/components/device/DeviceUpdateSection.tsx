import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Check, CloudDownload, Copy, Download, LoaderCircle, RefreshCw } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { copyText } from '@/lib/clipboard';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Switch } from '@/components/ui/switch';
import { SettingItem, SettingsCard } from './DeviceSettingsFrame';

const formatTime = (value: number) =>
  value ? new Date(value).toLocaleString('vi-VN', { hour12: false }) : 'Chưa kiểm tra';

type UpdateInfo = {
  hasUpdate?: boolean;
  latest?: string;
  notes?: string;
  url?: string;
  checking?: boolean;
  checkedAt?: number;
  logAt?: number;
  log?: any[];
  installError?: string;
  installState?: 'idle' | 'downloading' | 'installing' | 'error';
  installProgress?: number;
  installMessage?: string;
  autoDownload?: boolean;
  apkReady?: boolean;
  downloadedVersion?: string;
  silentCapability?: 'device_owner' | 'self_update' | 'confirm';
};

export default function DeviceUpdateSection({
  sessionId,
  deviceData,
}: {
  sessionId: number;
  deviceData: any;
}) {
  const client = useQueryClient();
  const [polling, setPolling] = useState(false);
  const pollTimer = useRef<number | null>(null);
  useEffect(
    () => () => {
      if (pollTimer.current !== null) window.clearTimeout(pollTimer.current);
    },
    [],
  );

  const localOnly = !!deviceData?.localOnly;
  const update = useQuery({
    queryKey: ['update', sessionId],
    queryFn: () => api('/api/update'),
    enabled: !!deviceData && !deviceData.localOnly,
    refetchInterval: query => {
      const data = query.state.data as any;
      if (data?.installState === 'downloading' || data?.installState === 'installing') {
        return 1500;
      }
      return polling ? 2000 : false;
    },
  });

  useEffect(() => {
    if (polling && update.data && !update.data.checking) {
      setPolling(false);
      if (update.data.hasUpdate && update.data.latest) {
        toast.message(
          update.data.apkReady
            ? `Phiên bản mới v${update.data.latest} đã tải xong, có thể cài đặt ngay`
            : update.data.autoDownload && update.data.installState === 'downloading'
              ? `Phát hiện phiên bản mới v${update.data.latest}, đang tải nền`
              : `Phát hiện phiên bản mới v${update.data.latest}`,
        );
      } else if (
        update.data.log &&
        update.data.log.length &&
        update.data.log.every((item: any) => !item.ok)
      ) {
        toast.error(`Kiểm tra cập nhật thất bại: ${update.data.log[0]?.message || 'Mạng không thông, vui lòng thử lại sau'}`);
      } else {
        toast.success('Hiện đã là phiên bản mới nhất');
      }
    }
  }, [polling, update.data?.checking, update.data?.hasUpdate]);

  const check = useMutation({
    mutationFn: () => api('/api/update/check', 'POST', {}),
    onSuccess: result => {
      client.setQueryData(['update', sessionId], result);
      setPolling(true);
      toast.message('Đang kiểm tra cập nhật…');
      if (pollTimer.current !== null) window.clearTimeout(pollTimer.current);
      pollTimer.current = window.setTimeout(() => {
        pollTimer.current = null;
        setPolling(false);
      }, 70000);
    },
    onError: (error: any) => toast.error(error.message),
  });

  const installUpdate = useMutation({
    mutationFn: () => api('/api/update/install', 'POST', {}),
    onSuccess: (result: any) => {
      client.setQueryData(['update', sessionId], result);
      client.invalidateQueries({ queryKey: ['update', sessionId] });
      const cap = result?.silentCapability ?? update.data?.silentCapability;
      const silent = cap === 'device_owner' || cap === 'self_update';
      if (result?.installState === 'installing' || update.data?.apkReady) {
        toast.message(
          silent ? 'Gói cài đặt đã sẵn sàng, đang cài đặt âm thầm dưới nền…' : 'Gói cài đặt đã sẵn sàng, đang mở trình cài đặt trên thiết bị…',
        );
      } else {
        toast.message('Đã bắt đầu tải gói cập nhật trên thiết bị…');
      }
    },
    onError: (error: any) => toast.error(error?.message || 'Kích hoạt cập nhật trực tuyến thất bại'),
  });

  const updateSettings = useMutation({
    mutationFn: (body: { autoDownload: boolean }) => api('/api/update', 'PUT', body),
    onSuccess: (result: any, variables) => {
      client.setQueryData(['update', sessionId], (old: any) =>
        result && typeof result === 'object'
          ? { ...old, ...result }
          : old
            ? { ...old, ...variables }
            : result,
      );
      client.invalidateQueries({ queryKey: ['update', sessionId] });
      const enabled =
        typeof result?.autoDownload === 'boolean' ? result.autoDownload : variables.autoDownload;
      toast.success(enabled ? 'Đã bật tự động tải gói cài đặt dưới nền' : 'Đã tắt tự động tải gói cài đặt dưới nền');
    },
    onError: (error: any) => toast.error(error?.message || 'Lưu cài đặt cập nhật thất bại'),
  });

  const copy = async (value: string) => {
    const result = await copyText(value);
    if (result === 'ok') toast.success('Đã sao chép');
    else toast.error('Sao chép thất bại, vui lòng bôi đen văn bản để sao chép thủ công');
  };

  const updateInfo = update.data as UpdateInfo | undefined;
  const startedAt = updateInfo?.logAt || updateInfo?.checkedAt || 0;
  const installState = updateInfo?.installState;
  const installProgress = Math.min(100, Math.max(0, Math.round(Number(updateInfo?.installProgress) || 0)));
  const installMessage = String(updateInfo?.installMessage || '');
  const installingNow = installState === 'downloading' || installState === 'installing';
  const silentCapability = updateInfo?.silentCapability;
  const supportsSilentUpdate = silentCapability === 'device_owner' || silentCapability === 'self_update';
  const apkReady = Boolean(updateInfo?.hasUpdate && updateInfo?.apkReady);
  const readyVersion = String(updateInfo?.downloadedVersion || updateInfo?.latest || '');
  const failedSources = ((updateInfo?.log || []) as any[]).filter(
    item =>
      item &&
      !item.ok &&
      !String(item.message || '').includes('phiên bản mới nhất'),
  );
  const latestVer = updateInfo?.latest || 'new';
  const isMobileOrMiui =
    deviceData?.flavor === 'mobile' ||
    /xiaomi|redmi|poco/i.test(`${deviceData?.manufacturer || ''} ${deviceData?.model || ''}`);
  const apkName =
    deviceData?.flavor === 'tv'
      ? `StudyOnTV-Android-TV-v${latestVer}.apk`
      : `StudyOnTV-Mobile-v${latestVer}.apk`;
  const adbScript = `adb connect ${deviceData?.ip || 'IP-TV'}:5555\nadb install -r ${apkName}`;

  return (
    <SettingsCard title="Cập nhật phiên bản" icon={CloudDownload}>
      {localOnly ? (
        <SettingItem
          title="Phiên bản thuần nội bộ"
          description="Hiện là phiên bản thuần nội bộ, không bao gồm kiểm tra cập nhật trực tuyến hoặc gửi dữ liệu."
        >
          <Badge variant="secondary">Chỉ chạy nội bộ</Badge>
        </SettingItem>
      ) : (
        <>
          <SettingItem
            title={updateInfo?.hasUpdate ? `Có phiên bản mới v${updateInfo.latest}` : 'Hiện đã là phiên bản mới nhất'}
            description={
              <span className="inline-flex flex-wrap items-center gap-2">
                <span>Kiểm tra lần trước: {formatTime(startedAt)}</span>
                {apkReady && readyVersion && (
                  <Badge
                    variant="outline"
                    className="bg-emerald-50 text-emerald-700 dark:bg-emerald-400/10 dark:text-emerald-300"
                  >
                    <Check />
                    Đã tải sẵn v{readyVersion}
                  </Badge>
                )}
              </span>
            }
            wideControl
          >
            <div className="flex flex-wrap items-center justify-end gap-2">
              {updateInfo?.hasUpdate && (
                <Button
                  disabled={installUpdate.isPending || installingNow}
                  onClick={() => installUpdate.mutate()}
                >
                  {installUpdate.isPending || installingNow ? (
                    <LoaderCircle className="animate-spin" />
                  ) : (
                    <Download />
                  )}
                  {installState === 'downloading'
                    ? `Đang tải ${installProgress}%`
                    : installState === 'installing'
                      ? supportsSilentUpdate
                        ? 'Đang cài đặt âm thầm…'
                        : 'Đang mở trình cài đặt…'
                      : installState === 'error'
                        ? 'Thử lại cập nhật'
                        : apkReady
                          ? 'Cài đặt ngay'
                          : 'Cập nhật ngay'}
                </Button>
              )}
              <Button
                variant="outline"
                disabled={check.isPending || polling || installingNow}
                onClick={() => check.mutate()}
              >
                <RefreshCw className={polling ? 'animate-spin' : ''} />
                {polling ? 'Đang kiểm tra…' : 'Kiểm tra cập nhật'}
              </Button>
            </div>
          </SettingItem>
          <SettingItem
            title="Tự động tải dưới nền"
            description="Tự động tải trước khi có phiên bản mới, tải xong sẽ nhắc cài đặt."
          >
            <Switch
              aria-label="Tự động tải dưới nền"
              checked={!!updateInfo?.autoDownload}
              disabled={updateSettings.isPending || !updateInfo}
              onCheckedChange={autoDownload => updateSettings.mutate({ autoDownload })}
            />
          </SettingItem>
          {silentCapability && (
            <SettingItem
              title="Phương thức cài đặt"
              description={
                supportsSilentUpdate
                  ? 'Tự động cài đặt âm thầm sau khi tải xong và khôi phục dịch vụ.'
                  : isMobileOrMiui
                    ? 'Xác nhận cài đặt trên thiết bị sau khi tải xong; nếu không tự bật lên hãy nhấn thông báo cập nhật trên thanh trạng thái.'
                    : 'Xác nhận cài đặt trên màn hình thiết bị sau khi tải xong.'
              }
            >
              {supportsSilentUpdate ? (
                <Badge
                  variant="outline"
                  className="bg-emerald-50 text-emerald-700 dark:bg-emerald-400/10 dark:text-emerald-300"
                >
                  <Check />
                  Hỗ trợ cập nhật âm thầm chính thức
                </Badge>
              ) : (
                <Badge variant="secondary" className="text-muted-foreground">
                  Cần xác nhận trên màn hình
                </Badge>
              )}
            </SettingItem>
          )}
          {installState && installState !== 'idle' && (
            <div className="space-y-2 py-4">
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                <span
                  className={
                    installState === 'error'
                      ? 'font-medium text-destructive'
                      : installState === 'installing'
                        ? 'font-medium text-emerald-600 dark:text-emerald-400'
                        : 'font-medium text-foreground'
                  }
                >
                  {installMessage ||
                    (installState === 'downloading'
                      ? 'Đang tải gói cài đặt phiên bản mới trên thiết bị…'
                      : installState === 'installing'
                        ? supportsSilentUpdate
                          ? 'Gói cài đặt đã sẵn sàng, đang cài đặt âm thầm dưới nền và sẽ tự khôi phục dịch vụ sau khi hoàn tất'
                          : 'Đã tải xong gói cài đặt, vui lòng xác nhận cài đặt trên màn hình thiết bị'
                        : 'Cập nhật trực tuyến thất bại, vui lòng kiểm tra mạng của thiết bị rồi thử lại')}
                </span>
                {installState === 'downloading' && (
                  <span className="tabular-nums text-muted-foreground">{installProgress}%</span>
                )}
                {installState === 'error' && updateInfo?.hasUpdate && (
                  <Button
                    size="sm"
                    variant="outline"
                    className="h-7 px-2 text-xs"
                    disabled={installUpdate.isPending}
                    onClick={() => installUpdate.mutate()}
                  >
                    Thử lại
                  </Button>
                )}
              </div>
              {(installState === 'downloading' || installState === 'installing') && (
                <div className="h-2 w-full overflow-hidden rounded-full bg-muted">
                  <div
                    className="h-full rounded-full bg-primary transition-all duration-300"
                    style={{ width: `${installState === 'installing' ? 100 : installProgress}%` }}
                  />
                </div>
              )}
            </div>
          )}
          {updateInfo?.hasUpdate && (
            <SettingItem
              title="Nội dung cập nhật"
              description={updateInfo.notes?.replace(/\[force\]/gi, '').trim()}
            >
              <span className="text-xs text-muted-foreground">
                Có thể nhấn «{apkReady ? 'Cài đặt ngay (gói đã sẵn sàng)' : 'Cập nhật ngay'}» ở trên để đẩy xuống thiết bị, hoặc chọn «Cập nhật» ở góc trên bên phải trang học tập trên thiết bị.
              </span>
            </SettingItem>
          )}
          {updateInfo?.installError && (
            <SettingItem
              title="Lần cài đặt trước thất bại"
              description={`${updateInfo.installError}. Nhấn «Cập nhật ngay» trên TV để thử lại; nếu hệ thống không cho cài, hãy vào Cài đặt → Ứng dụng → Cài đặt ứng dụng không xác định để cấp phép cho «Học Trước Xem Sau».`}
            >
              {null}
            </SettingItem>
          )}
          {failedSources.length > 0 && (
            <SettingItem
              title="Lần kiểm tra trước không thành công"
              description={
                <>
                  {failedSources.map(item => `${item.source}: ${item.message}`).join('; ')}.
                  Nguyên nhân thường gặp là TV chưa kết nối mạng, router chặn DNS hoặc máy chủ phát hành tạm thời không khả dụng, hãy thử nhấn «Kiểm tra cập nhật» lại sau ít phút.
                </>
              }
            >
              {null}
            </SettingItem>
          )}
          {(updateInfo?.hasUpdate || updateInfo?.installError) && (
            <>
              <SettingItem
                wideControl
                title="Nếu không cài được trên TV, hãy cài từ máy tính"
                description="Trên TV mở Cài đặt → Hệ thống → Tùy chọn nhà phát triển, bật «Gỡ lỗi USB» và «Gỡ lỗi qua mạng», sau đó chạy lần lượt trong Terminal máy tính:"
              >
                <div className="flex w-full flex-wrap justify-end gap-2 sm:w-auto">
                  {updateInfo?.url && (
                    <Button variant="outline" asChild>
                      <a href={updateInfo.url} target="_blank" rel="noreferrer">
                        Tải gói cài đặt
                      </a>
                    </Button>
                  )}
                  <Button variant="outline" onClick={() => copy(adbScript)}>
                    <Copy />
                    Sao chép lệnh
                  </Button>
                </div>
              </SettingItem>
              <div className="pb-4">
                <pre className="overflow-x-auto rounded-lg border border-border/70 bg-muted/40 p-3 text-xs leading-5">
                  {adbScript}
                </pre>
              </div>
            </>
          )}
        </>
      )}
    </SettingsCard>
  );
}
