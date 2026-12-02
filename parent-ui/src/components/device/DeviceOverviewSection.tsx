import { useEffect, useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Check, ChevronDown, LoaderCircle, MonitorSmartphone } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { Input } from '@/components/ui/input';
import { Switch } from '@/components/ui/switch';
import { SettingItem, SettingsCard } from './DeviceSettingsFrame';
import DeviceStatusItems from './DeviceStatusItems';

type Props = {
  sessionId: number;
  deviceData: any;
  onOpenKeepAlive?: () => void;
};

export default function DeviceOverviewSection({ sessionId, deviceData, onOpenKeepAlive }: Props) {
  const client = useQueryClient();
  const localOnly = !!deviceData?.localOnly;
  const [name, setName] = useState('');
  const nameSession = useRef<number | null>(null);
  const submittedName = useRef('');
  const [endpoint, setEndpoint] = useState('');
  const [token, setToken] = useState('');
  const crashSession = useRef<number | null>(null);

  useEffect(() => {
    if (deviceData && nameSession.current !== sessionId) {
      setName(deviceData.name || '');
      nameSession.current = sessionId;
      submittedName.current = '';
    }
  }, [deviceData?.name, sessionId]);

  useEffect(() => {
    if (deviceData?.crashUpload && crashSession.current !== sessionId) {
      setEndpoint(deviceData.crashUpload.endpoint || '');
      crashSession.current = sessionId;
    }
  }, [deviceData?.crashUpload?.endpoint, sessionId]);

  const crash = useMutation({
    mutationFn: (patch: { consent?: boolean; endpoint?: string; token?: string }) =>
      api('/api/device/crash', 'PUT', patch),
    onSuccess: (result: any) => {
      client.setQueryData(['device', sessionId], (old: any) =>
        old ? { ...old, crashUpload: result.crashUpload } : old,
      );
      client.invalidateQueries({ queryKey: ['device', sessionId] });
    },
    onError: (error: any) => toast.error(error.message),
  });

  const rename = useMutation({
    mutationFn: (nextName: string) => api('/api/device', 'PUT', { name: nextName.trim() }),
    onSuccess: (_result, nextName) => {
      const savedName = nextName.trim();
      setName(current => (current === nextName ? savedName : current));
      client.setQueryData(['device', sessionId], (old: any) =>
        old ? { ...old, name: savedName } : old,
      );
      client.invalidateQueries({ queryKey: ['device', sessionId] });
    },
    onError: (error: any) => {
      submittedName.current = '';
      toast.error(error.message);
    },
  });

  const saveName = () => {
    const nextName = name.trim();
    if (!nextName || !deviceData || nextName === (deviceData.name || '').trim() || rename.isPending) {
      return;
    }
    submittedName.current = name;
    rename.mutate(nextName);
  };
  const saveEndpoint = () => {
    const next = endpoint.trim();
    if (!deviceData || crash.isPending) return;
    if (next === (deviceData.crashUpload?.endpoint || '').trim()) return;
    crash.mutate({ endpoint: next });
  };
  const saveToken = () => {
    const next = token.trim();
    // Mã chỉ ghi không đọc: để trống nghĩa là giữ nguyên giá trị đã lưu
    if (!next || crash.isPending) return;
    crash.mutate({ token: next }, { onSuccess: () => setToken('') });
  };

  useEffect(() => {
    const nextName = name.trim();
    if (
      !nextName ||
      !deviceData ||
      nextName === (deviceData.name || '').trim() ||
      rename.isPending ||
      submittedName.current === name
    ) {
      return;
    }
    const timer = window.setTimeout(() => {
      if (submittedName.current === name) return;
      submittedName.current = name;
      rename.mutate(nextName);
    }, 700);
    return () => window.clearTimeout(timer);
  }, [name, deviceData?.name, rename.isPending, sessionId]);

  return (
    <SettingsCard
      title="Thiết bị"
      icon={MonitorSmartphone}
      description={
        deviceData
          ? `${deviceData.flavor === 'tv' ? 'Bản TV' : 'Bản Điện thoại / Máy tính bảng'}${deviceData.desktop?.supported ? ' · Bản thử nghiệm' : ''} v${deviceData.version} · ${deviceData.ip || 'Chưa kết nối Wi-Fi'}:${deviceData.port}`
          : undefined
      }
    >
      <DeviceStatusItems sessionId={sessionId} deviceData={deviceData} onOpenKeepAlive={onOpenKeepAlive} />

      {!localOnly && (
        <>
          <SettingItem
            title="Tham gia chương trình cải thiện trải nghiệm"
            description="Giúp chúng tôi liên tục tối ưu độ tương thích thiết bị và trải nghiệm sử dụng, có thể tắt bất kỳ lúc nào."
          >
            <Switch
              aria-label="Tham gia chương trình cải thiện trải nghiệm"
              checked={!!deviceData?.crashUpload?.consent}
              disabled={crash.isPending || !deviceData}
              onCheckedChange={value => crash.mutate({ consent: value })}
            />
          </SettingItem>
          <details className="group py-2">
            <summary className="flex cursor-pointer list-none items-center gap-1.5 py-2 text-xs text-muted-foreground transition-colors hover:text-foreground [&::-webkit-details-marker]:hidden">
              <ChevronDown className="size-3 transition-transform group-open:rotate-180" />
              Máy chủ nhật ký tùy chỉnh (dành cho nhà phát triển)
            </summary>
            <div className="divide-y divide-border/60">
              <SettingItem
                title="Địa chỉ gửi nhật ký"
                description={
                  deviceData?.crashUpload?.pending
                    ? 'Có nhật ký đang chờ tải lên, lần khởi động sau sẽ tự động gửi bù.'
                    : deviceData?.crashUpload?.builtInEndpoint
                      ? 'Để trống sẽ dùng địa chỉ tích hợp sẵn; nếu nhập sẽ ghi đè. Hỗ trợ máy chủ nhận tùy chỉnh.'
                      : 'Địa chỉ máy chủ nhận tùy chỉnh, để trống nghĩa là chỉ lưu cục bộ.'
                }
                wideControl
              >
                <Input
                  aria-label="Địa chỉ gửi nhật ký"
                  className="h-9 w-full sm:w-80"
                  placeholder={deviceData?.crashUpload?.builtInEndpoint || 'https://example.com/crash'}
                  autoComplete="off"
                  spellCheck={false}
                  value={endpoint}
                  onChange={event => setEndpoint(event.target.value)}
                  onBlur={saveEndpoint}
                  onKeyDown={event => {
                    if (event.key === 'Enter') event.currentTarget.blur();
                  }}
                />
              </SettingItem>
              <SettingItem
                title="Mã truy cập"
                description={
                  deviceData?.crashUpload?.builtInToken
                    ? 'Đã tích hợp sẵn mã, để trống nếu không đổi; nhập mới sẽ ghi đè.'
                    : deviceData?.crashUpload?.hasToken
                      ? 'Đã lưu mã. Để trống nếu không thay đổi.'
                      : 'Dùng để xác thực quyền API gửi nhật ký tùy chỉnh, có thể để trống.'
                }
                wideControl
              >
                <Input
                  aria-label="Mã gửi nhật ký lỗi"
                  type="password"
                  className="h-9 w-full sm:w-80"
                  placeholder={deviceData?.crashUpload?.hasToken ? 'Đã lưu, để trống nếu không đổi' : 'Nhập mã truy cập (tùy chọn)'}
                  autoComplete="off"
                  spellCheck={false}
                  value={token}
                  onChange={event => setToken(event.target.value)}
                  onBlur={saveToken}
                  onKeyDown={event => {
                    if (event.key === 'Enter') event.currentTarget.blur();
                  }}
                />
              </SettingItem>
            </div>
          </details>
        </>
      )}

      <SettingItem title="Tên thiết bị" wideControl>
        <div className="flex w-full items-center gap-2 sm:w-auto">
          <Input
            aria-label="Tên thiết bị"
            aria-invalid={!name.trim()}
            className="h-9 w-full sm:w-56"
            maxLength={32}
            autoComplete="off"
            value={name}
            onChange={event => setName(event.target.value)}
            onBlur={saveName}
            onKeyDown={event => {
              if (event.key === 'Enter') event.currentTarget.blur();
            }}
          />
          <span
            className="flex min-w-16 items-center justify-end gap-1 text-xs text-muted-foreground"
            aria-live="polite"
          >
            {rename.isPending ? (
              <>
                <LoaderCircle className="animate-spin" />
                Đang lưu
              </>
            ) : !name.trim() ? (
              'Không được trống'
            ) : name.trim() === (deviceData?.name || '').trim() ? (
              <>
                <Check />
                Đã lưu
              </>
            ) : (
              'Tự động lưu'
            )}
          </span>
        </div>
      </SettingItem>
    </SettingsCard>
  );
}
