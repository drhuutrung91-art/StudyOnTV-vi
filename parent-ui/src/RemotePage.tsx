import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ChevronDown, ChevronRight, LockKeyhole, LockKeyholeOpen } from 'lucide-react';
import { toast } from 'sonner';
import { api } from './api';
import DeviceControlCard from './components/remote/DeviceControlCard';
import OperationModeCard from './components/remote/OperationModeCard';
import RemoteActionDialog, { type CustomRemoteAction } from './components/remote/RemoteActionDialog';
import RemoteStatusCards from './components/remote/RemoteStatusCards';
import { SevenDayWatchChart } from './components/remote/RemoteWatchCharts';
import { defaults } from './schema';
import { Button } from '@/components/ui/button';
import { Card, CardAction, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from '@/components/ui/dialog';
import { FieldDescription } from '@/components/ui/field';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table';
import { Toolbar } from '@/components/ui/toolbar';

const fmt = (seconds: number) => {
  const minutes = Math.ceil(seconds / 60);
  if (minutes >= 60) {
    return `${Math.floor(minutes / 60)} giờ${minutes % 60 ? ` ${minutes % 60} phút` : ''}`;
  }
  return `${minutes} phút`;
};

const reasonText: Record<string, string> = {
  quota: 'Đã dùng hết thời gian hôm nay',
  rounds: 'Đã hoàn thành toàn bộ nhiệm vụ hôm nay',
  schedule: 'Ngoài khung giờ được phép dùng',
  timeup: 'Cần hoàn thành nhiệm vụ học tập trước',
  rest: 'Đang trong thời gian nghỉ bắt buộc',
  feedback: 'Vui lòng xem giải thích đáp án trước',
  '': 'Có thể sử dụng',
};

export default function RemotePage({ state, sessionId }: { state: any; sessionId: number }) {
  const client = useQueryClient();
  const reviews = useQuery({
    queryKey: ['reviews', sessionId],
    queryFn: () => api('/api/reviews'),
    refetchInterval: 15000,
  });
  const pendingCount = reviews.data?.items?.length || 0;
  const history = useQuery({
    queryKey: ['history', sessionId],
    queryFn: () => api('/api/history?days=7'),
  });
  const days = history.data?.items || [];
  const learning = state?.learning;
  const study = state?.study || {};
  const supervisionEnabled = state?.config?.supervisionEnabled !== false;
  const override = learning?.override;

  const [now, setNow] = useState(Date.now());
  const [base, setBase] = useState({ at: Date.now(), left: 0 });
  useEffect(() => {
    setBase({ at: Date.now(), left: override?.remainingSeconds || 0 });
  }, [override?.remainingSeconds, override?.at]);
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);
  const left = Math.max(0, base.left - Math.max(0, Math.floor((now - base.at) / 1000)));

  const switchMode = useMutation({
    mutationFn: (patch: Record<string, any>) =>
      api('/api/config', 'PUT', { ...defaults, ...(state?.config || {}), ...patch }),
    onSuccess: (result, patch) => {
      client.setQueryData(['state', sessionId], (old: any) =>
        old ? { ...old, config: result.config } : old,
      );
      client.invalidateQueries({ queryKey: ['state', sessionId] });
      if ('supervisionEnabled' in patch) {
        toast.success(
          patch.supervisionEnabled
            ? 'Đã chuyển sang "Làm bài trước, xem TV sau"'
            : 'Đã chuyển sang "Chỉ học, không khóa màn hình"',
        );
      } else {
        toast.success('Đã cập nhật cấu hình học tập');
      }
    },
    onError: (error: any) => toast.error(error.message),
  });

  const run = useMutation({
    mutationFn: (body: { action: string; minutes?: number; label: string; untilShutdown?: boolean }) =>
      api('/api/remote', 'POST', {
        action: body.action,
        minutes: body.minutes || 0,
        untilShutdown: body.untilShutdown || false,
      }),
    onSuccess: (result, body) => {
      client.setQueryData(['state', sessionId], (old: any) =>
        old ? { ...old, learning: result.learning } : old,
      );
      client.invalidateQueries({ queryKey: ['state', sessionId] });
      toast.success(body.label);
    },
    onError: (error: any) => toast.error(error.message),
  });
  const go = (action: string, minutes: number, label: string) =>
    run.mutate({ action, minutes, label });
  const mode = override?.mode as 'unlock' | 'lock' | 'indefinite' | undefined;
  const untilShutdown = mode === 'unlock' && override?.untilShutdown === true;
  const title = !supervisionEnabled
    ? 'Chỉ học, không khóa màn hình'
    : mode === 'indefinite'
      ? 'Đã tắt quản lý (không giới hạn giờ)'
      : mode === 'unlock'
        ? 'Đã mở khóa tạm thời'
        : mode === 'lock'
          ? 'Đã khóa'
          : learning?.free
            ? 'Khung giờ tự do'
            : learning?.reason
              ? `Đang quản lý · ${reasonText[learning.reason] || 'Tạm thời chưa thể dùng'}`
              : 'Đang quản lý · Có thể sử dụng';

  const [adjustSign, setAdjustSign] = useState(1);
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [showChart, setShowChart] = useState(false);
  const [custom, setCustom] = useState<CustomRemoteAction | null>(null);

  function submitCustom() {
    const minutes = Number(custom?.minutes);
    if (!custom) return;
    if (custom.mode === 'unlock' && custom.untilShutdown) {
      run.mutate({ action: 'unlock', minutes: 0, untilShutdown: true, label: 'Đã mở khóa tạm thời đến khi tắt máy lần này' });
      setCustom(null);
      return;
    }
    if (custom.mode === 'credit') {
      if (!Number.isInteger(minutes) || minutes < 1 || minutes > 480) {
        return toast.error('Vui lòng nhập 1–480 phút');
      }
      go(
        'credit',
        minutes * adjustSign,
        adjustSign > 0 ? `Đã thêm ${minutes} phút` : `Đã trừ ${minutes} phút`,
      );
      setCustom(null);
      return;
    }
    if (
      custom.mode !== 'indefinite' &&
      (!Number.isInteger(minutes) ||
        minutes < 1 ||
        minutes > (custom.mode === 'unlock' ? 1440 : 10080))
    ) {
      return toast.error(
        custom.mode === 'unlock' ? 'Vui lòng nhập 1–1440 phút' : 'Vui lòng nhập 1–10080 phút',
      );
    }
    go(
      custom.mode,
      minutes,
      custom.mode === 'unlock' ? `Đã mở khóa ${fmt(minutes * 60)}` : `Đã khóa ${fmt(minutes * 60)}`,
    );
    setCustom(null);
  }

  if (!learning) return <FieldDescription className="py-16 text-center">Đang kết nối thiết bị…</FieldDescription>;
  const used = Number(learning.usedMinutes || 0);
  const limit =
    learning.todayLimitMinutes === null
      ? null
      : Number(learning.todayLimitMinutes ?? state.config?.dailyMinutes ?? 40);
  const blocked =
    supervisionEnabled && (mode === 'lock' || (!mode && !learning.free && !!learning.reason));
  const unlimited = !supervisionEnabled || mode === 'indefinite';
  const remaining = mode ? left : (learning.remainingSeconds || 0) + (learning.freeQuotaSeconds || 0);
  const open = (action: 'unlock' | 'lock') => setCustom({ mode: action, minutes: '30' });
  const quickStudy = !!(state.config?.memorizeFirst || state.config?.spacedRepetitionEnabled);

  return (
    <div className="space-y-4 pb-6">
      <Toolbar aria-label="Thanh công cụ trang chủ" className="flex-wrap items-center justify-between gap-3 px-0 py-1">
        <div className="min-w-0">
          <p className="text-xs font-medium tracking-wide text-muted-foreground">Quản lý thiết bị</p>
          <h1 className="mt-1 text-2xl font-semibold tracking-tight">Tổng quan hôm nay</h1>
        </div>
        {supervisionEnabled && (
          <div className="flex flex-wrap items-center gap-2">
            <Button
              variant="outline"
              size="sm"
              disabled={run.isPending}
              onClick={() => {
                setAdjustSign(1);
                setCustom({ mode: 'credit', minutes: '15' });
              }}
            >
              Điều chỉnh thời gian còn lại
            </Button>
            {!mode && (
              <Dialog open={confirmOpen} onOpenChange={setConfirmOpen}>
                <DialogTrigger asChild>
                  <Button variant="destructive" size="sm" disabled={run.isPending}>
                    <LockKeyholeOpen />
                    Tắt quản lý
                  </Button>
                </DialogTrigger>
                <DialogContent className="max-w-md">
                  <DialogHeader>
                    <DialogTitle>Xác nhận tắt quản lý?</DialogTitle>
                    <DialogDescription>
                      Sau khi tắt, bé có thể sử dụng không giới hạn cho đến khi bạn bật lại thủ công. Nếu chỉ muốn dùng như phần mềm luyện đề và ghi nhớ, hãy chuyển ngay sang chế độ "Chỉ học, không khóa màn hình" ở phía trên.
                    </DialogDescription>
                  </DialogHeader>
                  <DialogFooter>
                    <Button variant="outline" onClick={() => setConfirmOpen(false)}>
                      Hủy
                    </Button>
                    <Button
                      variant="destructive"
                      disabled={run.isPending}
                      onClick={() => {
                        go('indefinite', 0, 'Đã tắt quản lý');
                        setConfirmOpen(false);
                      }}
                    >
                      Xác nhận tắt
                    </Button>
                  </DialogFooter>
                </DialogContent>
              </Dialog>
            )}
            {mode === 'indefinite' && (
              <Button size="sm" disabled={run.isPending} onClick={() => go('cancel', 0, 'Đã khôi phục quản lý')}>
                <LockKeyhole />
                Khôi phục quản lý
              </Button>
            )}
          </div>
        )}
      </Toolbar>

      <OperationModeCard
        supervisionEnabled={supervisionEnabled}
        quickStudy={quickStudy}
        study={study}
        questionCount={state?.questions}
        pending={switchMode.isPending}
        onPatchConfig={patch => switchMode.mutate(patch)}
      />

      <RemoteStatusCards
        state={state}
        learning={learning}
        study={study}
        days={days}
        pendingCount={pendingCount}
        supervisionEnabled={supervisionEnabled}
        mode={mode}
        untilShutdown={untilShutdown}
        title={title}
        used={used}
        limit={limit}
        blocked={blocked}
        unlimited={unlimited}
        remaining={remaining}
        pending={run.isPending}
        onCancelOverride={() => go('cancel', 0, 'Đã khôi phục quy tắc học')}
        onOpenLock={() => open('lock')}
      />

      <div className="grid gap-4 lg:grid-cols-3">
        <Card className="shadow-sm lg:col-span-2">
          <CardHeader>
            <CardTitle className="text-sm">Thời gian sử dụng</CardTitle>
            <CardAction>
              <Button variant="ghost" size="sm" aria-expanded={showChart} onClick={() => setShowChart(v => !v)}>
                <ChevronDown className={`transition-transform ${showChart ? 'rotate-180' : ''}`} />
                {showChart ? 'Thu gọn' : 'Xem lịch sử 7 ngày'}
              </Button>
            </CardAction>
          </CardHeader>
          {showChart && (
            <CardContent>
              <div className="min-w-0">
                {days.length ? (
                  <SevenDayWatchChart days={days} />
                ) : (
                  <FieldDescription className="py-16 text-center">Chưa có lịch sử sử dụng</FieldDescription>
                )}
              </div>
            </CardContent>
          )}
        </Card>

        <DeviceControlCard
          sessionId={sessionId}
          supervisionEnabled={supervisionEnabled}
          config={state.config}
          learning={learning}
          study={study}
          pending={run.isPending}
          onOpenUnlock={() => open('unlock')}
          onOpenLock={() => open('lock')}
          onOpenCredit={() => {
            setAdjustSign(1);
            setCustom({ mode: 'credit', minutes: '15' });
          }}
        />
      </div>

      <Card className="gap-0 overflow-hidden shadow-sm">
        <CardHeader>
          <CardTitle className="text-sm">Lịch sử học tập</CardTitle>
          <CardAction>
            <Button variant="ghost" size="sm" onClick={() => (location.hash = '/records')}>
              Xem tất cả
              <ChevronRight />
            </Button>
          </CardAction>
        </CardHeader>
        <CardContent className="px-0">
          {days.length ? (
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead className="ps-6">Ngày</TableHead>
                  <TableHead>Số câu đã làm</TableHead>
                  <TableHead>Tỷ lệ đúng</TableHead>
                  <TableHead>Nhiệm vụ hoàn thành</TableHead>
                  <TableHead className="pe-6 text-end">Thời gian sử dụng</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {days.slice(0, 5).map((day: any) => (
                  <TableRow key={day.label}>
                    <TableCell className="ps-6">{day.label}</TableCell>
                    <TableCell className="text-muted-foreground">{day.answered} câu</TableCell>
                    <TableCell>
                      <div className="flex items-center gap-2">
                        <span className="text-xs tabular-nums text-muted-foreground">
                          <b className="font-medium">{day.accuracy}</b>%
                        </span>
                        <div className="h-1.5 w-14 overflow-hidden rounded-full bg-muted">
                          <div className="h-full rounded-full bg-emerald-500" style={{ width: `${day.accuracy}%` }} />
                        </div>
                      </div>
                    </TableCell>
                    <TableCell className="text-muted-foreground">{day.rounds} lượt</TableCell>
                    <TableCell className="pe-6 text-end text-muted-foreground">
                      {Number(day.watch).toFixed(1)} phút
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          ) : (
            <FieldDescription className="py-10 text-center">Chưa có lịch sử học tập</FieldDescription>
          )}
        </CardContent>
      </Card>

      <RemoteActionDialog
        custom={custom}
        isTv={state?.device?.flavor === 'tv'}
        adjustSign={adjustSign}
        balanceMinutes={Math.ceil(((learning.remainingSeconds || 0) + (learning.freeQuotaSeconds || 0)) / 60)}
        pending={run.isPending}
        onChangeCustom={setCustom}
        onChangeAdjustSign={setAdjustSign}
        onSubmit={submitCustom}
      />
    </div>
  );
}
