import { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { AppWindow, Plus, Search, X } from 'lucide-react';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import { api } from './api';

type AppItem = { package: string; name: string };

const PACKAGE = /^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$/;

/**
 * Danh sách trắng ứng dụng không tính giờ (P1): trình bảo vệ màn hình hệ thống, app học trực tuyến khi chạy nền trước sẽ không bị trừ thời gian xem và không bật câu hỏi.
 * Danh sách cuối cùng được WatchWhitelist phía thiết bị kiểm tra; phần này chỉ phụ trách chọn và hiển thị.
 */
export default function WatchWhitelistField({
  value,
  onChange,
}: {
  value: string[];
  onChange: (next: string[]) => void;
}) {
  const [text, setText] = useState('');
  const [error, setError] = useState('');
  const [open, setOpen] = useState(false);
  const [search, setSearch] = useState('');
  // Danh sách ứng dụng đã cài chỉ dùng để hiển thị tên / lựa chọn; khi không đọc được vẫn có thể nhập tay tên gói
  const appsQuery = useQuery({
    queryKey: ['apps'],
    queryFn: () => api('/api/apps'),
    staleTime: 5 * 60 * 1000,
    retry: false,
  });
  const apps: AppItem[] = (appsQuery.data?.items || []) as AppItem[];
  const nameOf = (pkg: string) => apps.find(app => app.package === pkg)?.name || pkg;

  const add = (raw: string): boolean => {
    const pkg = raw.trim();
    if (!pkg) return false;
    if (!PACKAGE.test(pkg) || pkg.length > 200) {
      setError('Định dạng tên gói không đúng, ví dụ com.example.app');
      return false;
    }
    if (value.includes(pkg)) {
      setError('Ứng dụng này đã có trong danh sách rồi');
      return false;
    }
    if (value.length >= 100) {
      setError('Tối đa thêm 100 ứng dụng');
      return false;
    }
    setError('');
    onChange([...value, pkg]);
    return true;
  };

  const choices = useMemo(
    () =>
      apps
        .filter(app => !value.includes(app.package))
        .filter(
          app =>
            !search.trim() ||
            app.name.toLowerCase().includes(search.trim().toLowerCase()) ||
            app.package.toLowerCase().includes(search.trim().toLowerCase()),
        )
        .slice(0, 300),
    [apps, value, search],
  );

  return (
    <div className="w-full space-y-3">
      <div className="flex flex-wrap gap-2">
        {value.length === 0 && <p className="text-xs text-muted-foreground">Chưa thêm ứng dụng nào.</p>}
        {value.map(pkg => (
          <span
            key={pkg}
            className="inline-flex max-w-full items-center gap-1.5 rounded-lg border border-border/70 bg-muted/30 px-2.5 py-1.5 text-xs"
          >
            <AppWindow className="size-3.5 shrink-0 text-muted-foreground" />
            <span className="max-w-56 truncate" title={pkg}>
              {nameOf(pkg)}
            </span>
            <button
              type="button"
              className="rounded p-0.5 text-muted-foreground hover:bg-muted hover:text-foreground"
              aria-label={`Xóa ${pkg}`}
              onClick={() => onChange(value.filter(item => item !== pkg))}
            >
              <X className="size-3.5" />
            </button>
          </span>
        ))}
      </div>
      <div className="flex flex-wrap gap-2">
        <Input
          aria-label="Tên gói ứng dụng"
          className="h-8 min-w-52 flex-1"
          placeholder="Nhập tên gói, ví dụ com.example.app"
          value={text}
          onChange={event => {
            setText(event.target.value);
            setError('');
          }}
          onKeyDown={event => {
            if (event.key === 'Enter') {
              event.preventDefault();
              if (add(text)) setText('');
            }
          }}
        />
        <Button
          type="button"
          size="sm"
          variant="outline"
          onClick={() => {
            if (add(text)) setText('');
          }}
        >
          <Plus />
          Thêm
        </Button>
        <Button type="button" size="sm" variant="outline" onClick={() => setOpen(true)}>
          <AppWindow />
          Chọn từ ứng dụng đã cài
        </Button>
      </div>
      {error && <p className="text-xs text-destructive">{error}</p>}
      <Dialog open={open} onOpenChange={setOpen}>
        <DialogContent className="flex max-h-[75vh] flex-col sm:max-w-lg">
          <DialogHeader>
            <DialogTitle>Chọn ứng dụng không tính giờ</DialogTitle>
            <DialogDescription>
              Chỉ liệt kê các ứng dụng có thể mở trên thiết bị này. Nếu không thấy, bạn có thể nhập trực tiếp tên gói.
            </DialogDescription>
          </DialogHeader>
          <div className="relative">
            <Search className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
            <Input
              aria-label="Tìm kiếm ứng dụng"
              className="h-9 pl-8"
              placeholder="Tìm tên ứng dụng hoặc tên gói"
              value={search}
              onChange={event => setSearch(event.target.value)}
            />
          </div>
          <div className="min-h-24 flex-1 divide-y divide-border/60 overflow-y-auto rounded-lg border border-border/70">
            {appsQuery.isLoading && <p className="p-3 text-xs text-muted-foreground">Đang đọc danh sách ứng dụng…</p>}
            {!appsQuery.isLoading && appsQuery.isError && (
              <p className="p-3 text-xs text-muted-foreground">
                Đọc danh sách ứng dụng thất bại, vui lòng xác nhận điện thoại và thiết bị đang ở cùng Wi-Fi; hoặc nhập trực tiếp tên gói.
              </p>
            )}
            {!appsQuery.isLoading && !appsQuery.isError && choices.length === 0 && (
              <p className="p-3 text-xs text-muted-foreground">
                {apps.length === 0 ? 'Thiết bị này không trả về ứng dụng khả dụng nào.' : 'Không có ứng dụng phù hợp.'}
              </p>
            )}
            {choices.map(app => (
              <button
                key={app.package}
                type="button"
                className="flex w-full items-center gap-3 px-3 py-2.5 text-left hover:bg-muted/50"
                onClick={() => {
                  if (add(app.package)) setOpen(false);
                }}
              >
                <AppWindow className="size-4 shrink-0 text-muted-foreground" />
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-sm">{app.name}</span>
                  <span className="block truncate text-xs text-muted-foreground">{app.package}</span>
                </span>
                <Plus className="size-4 shrink-0 text-muted-foreground" />
              </button>
            ))}
          </div>
        </DialogContent>
      </Dialog>
    </div>
  );
}
