import { useEffect, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  ArrowLeft,
  FastForward,
  Home,
  LayoutGrid,
  LoaderCircle,
  Menu,
  Moon,
  Play,
  Power,
  RefreshCw,
  Rewind,
  Send,
  Settings,
  Trash2,
  Tv,
  Volume1,
  Volume2,
  VolumeX,
} from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { useViewPref } from '@/lib/view-prefs';
import { Button } from '@/components/ui/button';
import { Dialog, DialogContent, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import TvRemoteAppsTab from './TvRemoteAppsTab';
import TvRemoteDpad from './TvRemoteDpad';
import TvRemoteScreenTab from './TvRemoteScreenTab';

type TabId = 'pad' | 'screen' | 'apps';

/** Điều khiển TV từ xa qua ADB loopback trên thiết bị (dùng chung cho trình duyệt và App Phụ huynh). */
export default function TvRemoteSheet({
  open,
  onOpenChange,
  deviceName,
}: {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  deviceName?: string;
}) {
  const [tab, setTab] = useViewPref<TabId>(
    'tvRemote.tab',
    'pad',
    (v): v is TabId => v === 'pad' || v === 'screen' || v === 'apps',
  );
  const [portInput, setPortInput] = useState('5555');
  const [textInput, setTextInput] = useState('');
  const [connecting, setConnecting] = useState(false);
  const [sendingText, setSendingText] = useState(false);

  const statusQuery = useQuery({
    queryKey: ['tv-remote-status'],
    queryFn: () => api('/api/tv-remote/status', 'GET', undefined, 10000),
    enabled: open,
    refetchOnWindowFocus: false,
  });

  const st = statusQuery.data;
  const connected = !!st?.connected;
  const stateLabel =
    statusQuery.isFetching || connecting
      ? 'Đang kết nối…'
      : connected
        ? 'Đã kết nối'
        : st?.state === 'waiting_approval'
          ? 'Bấm Cho phép trên TV'
          : 'Chưa nối ADB';

  useEffect(() => {
    if (st?.port) setPortInput(String(st.port));
  }, [st?.port]);

  const reconnect = async (customPort?: number) => {
    setConnecting(true);
    try {
      const res = await api('/api/tv-remote/connect', 'POST', customPort ? { port: customPort } : {}, 12000);
      await statusQuery.refetch();
      if (res?.connected) toast.success('Đã kết nối điều khiển TV qua ADB');
      else if (res?.message) toast.error(res.message);
    } catch (e: any) {
      toast.error(e?.message || 'Kết nối ADB cục bộ thất bại');
    } finally {
      setConnecting(false);
    }
  };

  const sendKey = async (keyCode: number) => {
    try {
      await api('/api/tv-remote/key', 'POST', { keyCode });
    } catch (e: any) {
      toast.error(e?.message || 'Gửi phím thất bại');
      void statusQuery.refetch();
    }
  };

  const runAction = async (action: string, packageName = '', successMsg?: string) => {
    try {
      await api('/api/tv-remote/action', 'POST', { action, packageName });
      if (successMsg) toast.success(successMsg);
      if (action === 'force-stop' || action === 'launch') void statusQuery.refetch();
    } catch (e: any) {
      toast.error(e?.message || 'Thực hiện lệnh thất bại');
    }
  };

  const handleSendText = async (submit: boolean) => {
    const clean = textInput.trim();
    if (!clean) return;
    setSendingText(true);
    try {
      await api('/api/tv-remote/text', 'POST', { text: clean, submit });
      setTextInput('');
      toast.success(submit ? 'Đã gửi và xác nhận' : 'Đã gửi chữ tới TV');
    } catch (e: any) {
      toast.error(e?.message || 'Gửi chữ thất bại');
    } finally {
      setSendingText(false);
    }
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="grid max-h-[90vh] grid-rows-[auto_auto_minmax(0,1fr)] gap-0 overflow-hidden p-0 sm:max-w-md">
        <DialogHeader className="border-b border-border/70 px-4 py-3.5 text-left">
          <div className="flex items-center justify-between gap-2 pe-7">
            <div className="flex min-w-0 items-center gap-2">
              <DialogTitle className="truncate text-[15px]">
                {deviceName ? `${deviceName} · Điều khiển` : 'Điều khiển TV'}
              </DialogTitle>
              <span className="inline-flex shrink-0 items-center gap-1 rounded-full bg-secondary/80 px-2 py-0.5 text-[11px] font-normal text-muted-foreground">
                <span
                  className={`size-1.5 rounded-full ${
                    connected ? 'bg-emerald-500' : st?.state === 'waiting_approval' ? 'bg-amber-500' : 'bg-muted-foreground/50'
                  }`}
                />
                <span>{stateLabel}</span>
              </span>
            </div>
            <Button
              type="button"
              size="icon"
              variant="outline"
              aria-label="Phím nguồn"
              className="size-8 shrink-0 rounded-full border-destructive/30 text-destructive hover:bg-destructive/10 hover:text-destructive"
              onClick={() => void sendKey(26)}
            >
              <Power className="size-4" />
            </Button>
          </div>
        </DialogHeader>

        <div className="border-b border-border/60 px-4 py-2.5">
          <div className="grid grid-cols-3 rounded-xl bg-secondary p-1 text-xs font-medium">
            {(
              [
                ['pad', 'Điều khiển'],
                ['screen', 'Xem màn hình'],
                ['apps', 'Ứng dụng'],
              ] as [TabId, string][]
            ).map(([id, label]) => (
              <button
                key={id}
                type="button"
                onClick={() => setTab(id)}
                className={`rounded-lg py-1.5 transition-colors ${
                  tab === id ? 'bg-card text-foreground shadow-xs' : 'text-muted-foreground hover:text-foreground'
                }`}
              >
                {label}
              </button>
            ))}
          </div>
        </div>

        <div className="min-h-0 overflow-y-auto px-4 py-4">
          {!connected && !statusQuery.isLoading && (
            <div className="mb-4 space-y-2 rounded-xl bg-amber-500/10 p-3 text-xs">
              <p className="font-medium text-amber-700 dark:text-amber-400">
                {st?.message || 'Chưa kết nối ADB không dây trên thiết bị. Hãy bật Gỡ lỗi mạng trong Tùy chọn nhà phát triển trên TV.'}
              </p>
              <div className="flex items-center gap-2">
                <span className="shrink-0 text-muted-foreground">Cổng</span>
                <Input
                  aria-label="Cổng ADB cục bộ"
                  type="number"
                  inputMode="numeric"
                  className="h-8 w-24 bg-card text-center tabular-nums"
                  value={portInput}
                  onChange={e => setPortInput(e.target.value)}
                />
                <Button
                  type="button"
                  size="sm"
                  className="h-8 px-3 text-xs"
                  disabled={connecting}
                  onClick={() => {
                    const p = Number(portInput);
                    void reconnect(p >= 1024 && p <= 65535 ? p : 5555);
                  }}
                >
                  {connecting ? <LoaderCircle className="size-3.5 animate-spin" /> : <RefreshCw className="size-3.5" />}
                  Kết nối
                </Button>
              </div>
            </div>
          )}

          {tab === 'pad' && (
            <div className="space-y-4">
              <TvRemoteDpad disabled={!connected} onKey={code => void sendKey(code)} />

              <div className="grid grid-cols-3 gap-2">
                <Button type="button" variant="secondary" className="h-10 touch-manipulation select-none gap-1.5 rounded-xl" disabled={!connected} onClick={() => void sendKey(4)}>
                  <ArrowLeft className="size-4" />
                  Quay lại
                </Button>
                <Button type="button" variant="secondary" className="h-10 touch-manipulation select-none gap-1.5 rounded-xl" disabled={!connected} onClick={() => void sendKey(3)}>
                  <Home className="size-4" />
                  Màn hình chính
                </Button>
                <Button type="button" variant="secondary" className="h-10 touch-manipulation select-none gap-1.5 rounded-xl" disabled={!connected} onClick={() => void sendKey(82)}>
                  <Menu className="size-4" />
                  Menu
                </Button>
              </div>

              <div className="grid grid-cols-3 gap-2">
                <Button type="button" variant="outline" className="h-10 touch-manipulation select-none gap-1 rounded-xl" onClick={() => void sendKey(25)}>
                  <Volume1 className="size-4" />
                  Giảm âm
                </Button>
                <Button type="button" variant="outline" className="h-10 touch-manipulation select-none gap-1 rounded-xl" onClick={() => void sendKey(164)}>
                  <VolumeX className="size-4" />
                  Tắt tiếng
                </Button>
                <Button type="button" variant="outline" className="h-10 touch-manipulation select-none gap-1 rounded-xl" onClick={() => void sendKey(24)}>
                  <Volume2 className="size-4" />
                  Tăng âm
                </Button>
              </div>

              <div className="grid grid-cols-3 gap-2">
                <Button type="button" variant="ghost" className="h-9 touch-manipulation select-none gap-1 rounded-xl bg-secondary/50 text-xs" disabled={!connected} onClick={() => void sendKey(89)}>
                  <Rewind className="size-3.5" />
                  Tua lùi
                </Button>
                <Button type="button" variant="ghost" className="h-9 touch-manipulation select-none gap-1 rounded-xl bg-secondary/50 text-xs" disabled={!connected} onClick={() => void sendKey(85)}>
                  <Play className="size-3.5" />
                  Phát/Dừng
                </Button>
                <Button type="button" variant="ghost" className="h-9 touch-manipulation select-none gap-1 rounded-xl bg-secondary/50 text-xs" disabled={!connected} onClick={() => void sendKey(90)}>
                  <FastForward className="size-3.5" />
                  Tua tới
                </Button>
              </div>

              <div className="space-y-2 rounded-xl border border-border/70 bg-secondary/35 p-3">
                <div className="flex items-center gap-1.5">
                  <Input
                    aria-label="Nhập chữ gửi tới TV"
                    placeholder="Gửi chữ vào ô nhập trên TV (Enter để xác nhận)"
                    className="h-9 flex-1 bg-card text-sm"
                    disabled={!connected || sendingText}
                    value={textInput}
                    onChange={e => setTextInput(e.target.value)}
                    onKeyDown={e => {
                      if (e.key === 'Enter') {
                        e.preventDefault();
                        void handleSendText(true);
                      }
                    }}
                  />
                  <Button
                    type="button"
                    size="sm"
                    className="h-9 shrink-0 px-3"
                    disabled={!connected || sendingText || !textInput.trim()}
                    onClick={() => void handleSendText(false)}
                  >
                    <Send className="size-3.5" />
                  </Button>
                  <Button
                    type="button"
                    size="icon"
                    variant="outline"
                    aria-label="Xóa chữ trong ô nhập"
                    className="size-9 shrink-0"
                    disabled={!connected}
                    onClick={() => void runAction('clear-text', '', 'Đã gửi lệnh xóa chữ')}
                  >
                    <Trash2 className="size-3.5" />
                  </Button>
                </div>
                <div className="grid grid-cols-4 gap-1.5">
                  <Button type="button" size="sm" variant="ghost" className="h-8 gap-1 px-1.5 text-[11px]" disabled={!connected} onClick={() => void sendKey(187)}>
                    <LayoutGrid className="size-3.5" />
                    Đa nhiệm
                  </Button>
                  <Button type="button" size="sm" variant="ghost" className="h-8 gap-1 px-1.5 text-[11px]" disabled={!connected} onClick={() => void runAction('open-settings')}>
                    <Settings className="size-3.5" />
                    Cài đặt
                  </Button>
                  <Button type="button" size="sm" variant="ghost" className="h-8 gap-1 px-1.5 text-[11px]" disabled={!connected} onClick={() => void runAction('open-self')}>
                    <Tv className="size-3.5" />
                    Học tập
                  </Button>
                  <Button type="button" size="sm" variant="ghost" className="h-8 gap-1 px-1.5 text-[11px]" disabled={!connected} onClick={() => void runAction('sleep', '', 'Đã tắt màn hình')}>
                    <Moon className="size-3.5" />
                    Ngủ
                  </Button>
                </div>
              </div>
            </div>
          )}

          {tab === 'screen' && <TvRemoteScreenTab connected={connected} active={open && tab === 'screen'} />}

          {tab === 'apps' && (
            <TvRemoteAppsTab
              connected={connected}
              active={open && tab === 'apps'}
              foregroundApp={st?.foregroundApp || ''}
              onAction={(action, pkg, msg) => void runAction(action, pkg, msg)}
            />
          )}
        </div>
      </DialogContent>
    </Dialog>
  );
}
