import { useMemo } from 'react';
import { useQuery } from '@tanstack/react-query';
import { AppWindow, LoaderCircle, Search, Settings, Square, Sun, Tv, Wifi } from 'lucide-react';
import { api } from '@/api';
import { useViewPref } from '@/lib/view-prefs';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';

type AppEntry = { package: string; name: string };

type Props = {
  connected: boolean;
  active: boolean;
  foregroundApp: string;
  onAction: (action: string, packageName?: string, successMsg?: string) => void;
};

/** Công cụ ứng dụng & hệ thống qua ADB: xem/buộc dừng app đang mở, lối tắt hệ thống và khởi chạy ứng dụng đã cài. */
export default function TvRemoteAppsTab({ connected, active, foregroundApp, onAction }: Props) {
  const [appSearch, setAppSearch] = useViewPref<string>(
    'tvRemote.appSearch',
    '',
    (v): v is string => typeof v === 'string',
  );
  const appsQuery = useQuery({
    queryKey: ['apps'],
    queryFn: () => api('/api/apps'),
    enabled: active,
    staleTime: 5 * 60 * 1000,
  });

  const apps = useMemo(() => {
    const list: AppEntry[] = appsQuery.data?.items || [];
    const q = appSearch.trim().toLowerCase();
    if (!q) return list.slice(0, 60);
    return list
      .filter(a => a.name.toLowerCase().includes(q) || a.package.toLowerCase().includes(q))
      .slice(0, 60);
  }, [appsQuery.data?.items, appSearch]);

  const fgName = useMemo(() => {
    if (!foregroundApp) return '';
    const list: AppEntry[] = appsQuery.data?.items || [];
    return list.find(a => a.package === foregroundApp)?.name || foregroundApp;
  }, [foregroundApp, appsQuery.data?.items]);

  return (
    <div className="space-y-3.5">
      {foregroundApp && (
        <div className="flex items-center justify-between gap-2 rounded-xl bg-secondary/60 px-3 py-2.5 text-xs">
          <div className="min-w-0">
            <div className="text-[11px] text-muted-foreground">Ứng dụng đang mở</div>
            <div className="truncate font-medium text-foreground">{fgName}</div>
          </div>
          <Button
            type="button"
            size="sm"
            variant="destructive"
            className="h-7 shrink-0 gap-1 px-2.5 text-xs"
            disabled={!connected}
            onClick={() => onAction('force-stop', foregroundApp, `Đã buộc dừng ${fgName}`)}
          >
            <Square className="size-3" />
            Buộc dừng
          </Button>
        </div>
      )}

      <div className="grid grid-cols-2 gap-2">
        <Button type="button" size="sm" variant="outline" className="h-9 justify-start gap-2 text-xs" disabled={!connected} onClick={() => onAction('open-self')}>
          <Tv className="size-3.5 text-primary" />
          Mở Học Trước Xem Sau
        </Button>
        <Button type="button" size="sm" variant="outline" className="h-9 justify-start gap-2 text-xs" disabled={!connected} onClick={() => onAction('open-settings')}>
          <Settings className="size-3.5" />
          Cài đặt hệ thống
        </Button>
        <Button type="button" size="sm" variant="outline" className="h-9 justify-start gap-2 text-xs" disabled={!connected} onClick={() => onAction('open-wifi')}>
          <Wifi className="size-3.5" />
          Cài đặt Wi-Fi
        </Button>
        <Button type="button" size="sm" variant="outline" className="h-9 justify-start gap-2 text-xs" disabled={!connected} onClick={() => onAction('wakeup', '', 'Đã đánh thức màn hình')}>
          <Sun className="size-3.5" />
          Đánh thức màn hình
        </Button>
      </div>

      <div className="space-y-2">
        <div className="relative">
          <Search className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
          <Input
            aria-label="Tìm ứng dụng đã cài"
            placeholder="Tìm ứng dụng để mở hoặc buộc dừng"
            className="h-9 pl-8 text-sm"
            value={appSearch}
            onChange={e => setAppSearch(e.target.value)}
          />
        </div>
        <div className="max-h-56 divide-y divide-border/60 overflow-y-auto rounded-xl border border-border/70">
          {appsQuery.isLoading ? (
            <div className="flex items-center justify-center gap-2 py-6 text-xs text-muted-foreground">
              <LoaderCircle className="size-4 animate-spin" />
              Đang tải danh sách ứng dụng…
            </div>
          ) : apps.length === 0 ? (
            <p className="py-6 text-center text-xs text-muted-foreground">Không tìm thấy ứng dụng phù hợp</p>
          ) : (
            apps.map(item => (
              <div key={item.package} className="flex items-center justify-between gap-2 px-3 py-2">
                <div className="flex min-w-0 items-center gap-2">
                  <AppWindow className="size-4 shrink-0 text-muted-foreground" />
                  <div className="min-w-0">
                    <div className="truncate text-xs font-medium">{item.name}</div>
                    <div className="truncate text-[10px] text-muted-foreground">{item.package}</div>
                  </div>
                </div>
                <div className="flex shrink-0 items-center gap-1">
                  <Button
                    type="button"
                    size="sm"
                    variant="secondary"
                    className="h-7 px-2.5 text-xs"
                    disabled={!connected}
                    onClick={() => onAction('launch', item.package, `Đã mở ${item.name}`)}
                  >
                    Mở
                  </Button>
                  <Button
                    type="button"
                    size="sm"
                    variant="ghost"
                    className="h-7 px-2 text-xs text-destructive hover:text-destructive"
                    disabled={!connected}
                    onClick={() => onAction('force-stop', item.package, `Đã buộc dừng ${item.name}`)}
                  >
                    Dừng
                  </Button>
                </div>
              </div>
            ))
          )}
        </div>
      </div>
    </div>
  );
}
