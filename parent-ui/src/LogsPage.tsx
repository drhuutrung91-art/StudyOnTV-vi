import { useEffect, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Download, RefreshCw, Trash2 } from 'lucide-react';
import { toast } from 'sonner';
import { Button } from '@/components/ui/button';
import {
  Card,
  CardContent,
} from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import {
  Item,
  ItemActions,
  ItemContent,
  ItemDescription,
  ItemGroup,
  ItemTitle,
} from '@/components/ui/item';
import { SectionHeading } from '@/components/ui/section-heading';
import { Switch } from '@/components/ui/switch';
import { Toolbar, ToolbarGroup } from '@/components/ui/toolbar';
import { api, downloadLogs } from './api';
import { useViewPref } from '@/lib/view-prefs';

export default function LogsPage({ sessionId }: { sessionId: number }) {
  const client = useQueryClient();
  const [auto, setAuto] = useViewPref<boolean>('logs.auto', true, (v): v is boolean => typeof v === 'boolean');
  const [query, setQuery] = useViewPref<string>('logs.query', '', (v): v is string => typeof v === 'string');
  const [busy, setBusy] = useState(false);
  const logs = useQuery({
    queryKey: ['logs', sessionId],
    queryFn: () => api('/api/logs?limit=1200'),
    refetchInterval: auto ? 3000 : false,
  });

  useEffect(() => {
    if (auto) void logs.refetch();
  }, [auto]);

  const lines: string[] = logs.data?.lines || [];
  const shown = query.trim()
    ? lines.filter(line => line.toLowerCase().includes(query.trim().toLowerCase()))
    : lines;

  async function clear() {
    if (!window.confirm('Xóa nhật ký chẩn đoán trên máy? Tệp đã xuất trước đó sẽ không bị ảnh hưởng.')) return;
    try {
      await api('/api/logs', 'DELETE');
      client.invalidateQueries({ queryKey: ['logs', sessionId] });
      toast.success('Đã xóa nhật ký');
    } catch (error: any) {
      toast.error(error.message);
    }
  }

  async function exportLogs() {
    setBusy(true);
    try {
      await downloadLogs();
      toast.success('Đã bắt đầu tải gói nhật ký');
    } catch (error: any) {
      toast.error(error.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="space-y-2">
      <SectionHeading
        icon={RefreshCw}
        title="Nhật ký chẩn đoán"
        description="Chỉ lưu cục bộ trên máy, không tự động tải lên"
        action={
          <Button size="sm" variant="outline" onClick={() => logs.refetch()} disabled={logs.isFetching}>
            <RefreshCw className={logs.isFetching ? 'animate-spin' : ''} />
            Làm mới
          </Button>
        }
      />
      <Card className="gap-0 overflow-hidden py-0 shadow-xs">
      <CardContent className="px-4 sm:px-5">
        <ItemGroup className="divide-y divide-border/60">
          <Item size="sm" className="rounded-none px-0 py-4">
            <ItemContent>
              <ItemTitle>Tự động làm mới</ItemTitle>
              <ItemDescription className="text-xs">Làm mới mỗi 3 giây.</ItemDescription>
            </ItemContent>
            <ItemActions>
              <Switch aria-label="Tự động làm mới nhật ký" checked={auto} onCheckedChange={setAuto} />
            </ItemActions>
          </Item>
          <div className="py-3">
            <Toolbar aria-label="Thanh công cụ nhật ký" className="flex-col gap-3 sm:flex-row">
              <ToolbarGroup className="flex-wrap">
                <Button variant="outline" onClick={exportLogs} disabled={busy}>
                  <Download />
                  Xuất gói nhật ký
                </Button>
                <Button variant="ghost" className="text-destructive" onClick={clear}>
                  <Trash2 />
                  Xóa sạch
                </Button>
              </ToolbarGroup>
              <Input
                className="w-full sm:ms-auto sm:w-64"
                aria-label="Lọc nhật ký"
                placeholder="Lọc từ khóa"
                value={query}
                onChange={event => setQuery(event.target.value)}
              />
            </Toolbar>
          </div>
        </ItemGroup>
        <pre className="my-4 max-h-[55svh] overflow-auto rounded-lg bg-muted/45 p-3 font-mono text-xs leading-5 whitespace-pre-wrap break-all">
          {logs.isLoading ? 'Đang tải nhật ký…' : shown.length ? shown.join('\n') : 'Chưa có nhật ký nào.'}
        </pre>
        <p className="pb-4 text-xs text-muted-foreground">
          Tổng {lines.length} dòng{query ? `, đã lọc ${shown.length} dòng` : ''}
        </p>
      </CardContent>
      </Card>
    </section>
  );
}
