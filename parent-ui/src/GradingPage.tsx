import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Bot, ClipboardCheck, History, LoaderCircle, RefreshCw } from 'lucide-react';
import { toast } from 'sonner';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import {
  Empty,
  EmptyDescription,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty';
import { SectionHeading } from '@/components/ui/section-heading';
import { SaveStatus, type SaveState } from '@/components/ui/save-status';
import { Input } from '@/components/ui/input';
import { Item, ItemContent, ItemDescription, ItemGroup, ItemTitle } from '@/components/ui/item';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Toolbar, ToolbarGroup } from '@/components/ui/toolbar';
import { api } from './api';
import GradedReviewItem from './components/grading/GradedReviewItem';
import PendingReviewCard from './components/grading/PendingReviewCard';

export default function GradingPage({ sessionId }: { sessionId: number }) {
  const settings = useQuery({ queryKey: ['grading', sessionId], queryFn: () => api('/api/grading') });
  const pending = useQuery({
    queryKey: ['reviews', sessionId],
    queryFn: () => api('/api/reviews'),
    refetchInterval: 5000,
  });
  // Bài đã chấm sẽ biến mất khỏi danh sách chờ chấm, phụ huynh cần xem lại điểm và nhận xét; danh sách dùng chế độ summary, ảnh viết tay tải khi cần
  const graded = useQuery({
    queryKey: ['reviews-graded', sessionId],
    queryFn: () => api('/api/reviews?state=all&view=summary'),
    refetchInterval: 15000,
  });
  const gradedItems: any[] = (graded.data?.items || []).filter(
    (review: any) => review.state === 'graded',
  );
  const client = useQueryClient();
  const [config, setConfig] = useState<any>({
    mode: 'manual',
    provider: 'deepseek',
    endpoint: 'https://api.deepseek.com/v1',
    model: 'deepseek-flash',
    vision: false,
    passScore: 60,
    apiKey: '',
    hasKey: false,
  });
  const [dirty, setDirty] = useState(false);
  const [saveError, setSaveError] = useState('');
  const [failedSignature, setFailedSignature] = useState('');

  useEffect(() => {
    if (settings.data && !dirty) setConfig({ mode: 'manual', ...settings.data, apiKey: '' });
  }, [settings.data, dirty]);

  function change(key: string, value: any) {
    setDirty(true);
    setSaveError('');
    setConfig((current: any) => ({ ...current, [key]: value }));
  }

  const passScoreNum = Number(config.passScore);
  const payload = { ...config, passScore: passScoreNum };
  const signature = JSON.stringify(payload);
  const latestSignature = useRef(signature);
  latestSignature.current = signature;

  const save = useMutation({
    mutationFn: (value: any) => api('/api/grading', 'PUT', value),
    onMutate: () => setSaveError(''),
    onSuccess: (response, body) => {
      client.setQueryData(['grading', sessionId], (old: any) =>
        old ? { ...old, ...response } : response,
      );
      if (latestSignature.current === JSON.stringify(body)) {
        setConfig((old: any) => ({ ...old, ...response, apiKey: '' }));
        setDirty(false);
        setFailedSignature('');
      }
    },
    onError: (error: any, body) => {
      setSaveError(error?.message || 'Tự động lưu thất bại, vui lòng thử lại');
      setFailedSignature(JSON.stringify(body));
      toast.error(error.message);
    },
  });

  const aiConfigured = !!(
    settings.data?.endpoint &&
    settings.data?.model &&
    (settings.data?.hasKey ||
      settings.data?.provider === 'ollama' ||
      settings.data?.provider === 'custom')
  );

  const valid =
    String(config.passScore).trim() !== '' &&
    Number.isInteger(passScoreNum) &&
    passScoreNum >= 1 &&
    passScoreNum <= 100 &&
    (config.mode !== 'ai' ||
      (() => {
        try {
          const url = new URL(config.endpoint);
          if (!/^https?:$/.test(url.protocol)) return false;
        } catch {
          return false;
        }
        return (
          !!config.model.trim() &&
          (!!config.hasKey ||
            !!config.apiKey.trim() ||
            config.provider === 'ollama' ||
            config.provider === 'custom')
        );
      })());

  useEffect(() => {
    if (!dirty || !valid || save.isPending || failedSignature === signature) return;
    const timer = window.setTimeout(() => save.mutate(payload), 800);
    return () => window.clearTimeout(timer);
  }, [signature, dirty, valid, save.isPending, failedSignature]);

  return (
    <div className="space-y-4">
      <section className="space-y-2">
        <SectionHeading
          icon={Bot}
          title="Cài đặt chấm bài"
          action={
            <SaveStatus
              state={
                (save.isPending
                  ? 'saving'
                  : saveError
                    ? 'error'
                    : dirty
                      ? valid
                        ? 'pending'
                        : 'error'
                      : 'saved') as SaveState
              }
            />
          }
        />
        <Card className="gap-0 overflow-hidden py-0 shadow-xs">
          <CardContent className="px-4 sm:px-5">
            <ItemGroup className="divide-y divide-border/60">
              <Item size="sm" className="rounded-none px-0 py-4">
                <ItemContent>
                  <ItemTitle>Cách chấm bài</ItemTitle>
                </ItemContent>
                <Select value={config.mode || 'manual'} onValueChange={value => change('mode', value)}>
                  <SelectTrigger aria-label="Cách chấm bài" className="w-full sm:w-48">
                    <SelectValue>
                      {config.mode === 'ai' ? 'AI chấm tự động' : 'Phụ huynh chấm thủ công'}
                    </SelectValue>
                  </SelectTrigger>
                  <SelectContent>
                    <SelectItem value="manual">Phụ huynh chấm thủ công</SelectItem>
                    <SelectItem value="ai">AI chấm tự động</SelectItem>
                  </SelectContent>
                </Select>
              </Item>
              <Item size="sm" className="rounded-none px-0 py-4">
                <ItemContent>
                  <ItemTitle>Điểm đạt</ItemTitle>
                </ItemContent>
                <div className="flex items-center gap-2">
                  <Input
                    className="w-24 text-center"
                    aria-label="Điểm đạt"
                    type="number"
                    min={1}
                    max={100}
                    value={config.passScore}
                    onChange={event => change('passScore', event.target.value)}
                  />
                  <span className="text-sm text-muted-foreground">điểm</span>
                </div>
              </Item>
              {config.mode === 'ai' && (
                <Item size="sm" className="rounded-none px-0 py-4">
                  <ItemContent>
                    <ItemTitle>Dịch vụ AI</ItemTitle>
                    <ItemDescription className="text-xs">
                      Khi lỗi, bé có thể bỏ qua trước, phụ huynh cũng có thể chấm thủ công.
                    </ItemDescription>
                    {!aiConfigured && (
                      <p className="mt-1.5 text-xs leading-5 text-amber-600 dark:text-amber-400">
                        Chưa cấu hình API mô hình, vui lòng bấm "Đi tới cài đặt" bên phải.
                      </p>
                    )}
                  </ItemContent>
                  <div className="flex flex-wrap items-center justify-end gap-2 max-sm:basis-full">
                    <Badge variant={aiConfigured ? 'secondary' : 'outline'}>
                      {aiConfigured ? 'Đã cấu hình' : 'Chưa cấu hình'}
                    </Badge>
                    <span className="text-xs text-muted-foreground">
                      {settings.data?.model || 'Chưa chọn mô hình'}
                    </span>
                    <Button
                      variant="outline"
                      size="sm"
                      onClick={() => {
                        location.hash = '/settings/ai';
                      }}
                    >
                      Đi tới cài đặt
                    </Button>
                  </div>
                </Item>
              )}
            </ItemGroup>
          </CardContent>
        </Card>
      </section>

      <section className="space-y-2">
        <SectionHeading
          icon={ClipboardCheck}
          title="Bài chờ chấm"
          action={
            <Toolbar aria-label="Thanh công cụ bài chờ chấm" className="justify-end">
              <ToolbarGroup>
                <span className="inline-flex items-baseline gap-1 text-xs text-muted-foreground">
                  <b className="font-medium tabular-nums">{pending.data?.items?.length || 0}</b> bài
                </span>
                <Button variant="ghost" size="sm" onClick={() => pending.refetch()}>
                  <RefreshCw />
                  Làm mới
                </Button>
              </ToolbarGroup>
            </Toolbar>
          }
        />
        <Card className="gap-0 overflow-hidden py-0 shadow-xs">
          <CardContent className="px-4 sm:px-5">
            {pending.isLoading ? (
              <div className="flex items-center justify-center gap-2 py-12 text-sm text-muted-foreground">
                <LoaderCircle className="animate-spin" />
                Đang tải bài làm
              </div>
            ) : !pending.data?.items?.length ? (
              <Empty className="rounded-none border-0 py-12">
                <EmptyHeader>
                  <EmptyMedia variant="icon">
                    <ClipboardCheck />
                  </EmptyMedia>
                  <EmptyTitle>Chưa có bài chờ chấm</EmptyTitle>
                  <EmptyDescription>Chỉ câu tự luận và viết tay cần chấm, câu trắc nghiệm được chấm tự động.</EmptyDescription>
                </EmptyHeader>
              </Empty>
            ) : (
              pending.data.items.map((review: any) => (
                <PendingReviewCard
                  key={review.id}
                  review={review}
                  sessionId={sessionId}
                  ai={config.mode === 'ai'}
                />
              ))
            )}
          </CardContent>
        </Card>
      </section>

      <section className="space-y-2">
        <SectionHeading
          icon={History}
          title="Đã chấm"
          description="200 mục gần nhất"
          action={
            <Toolbar aria-label="Thanh công cụ bài đã chấm" className="justify-end">
              <ToolbarGroup>
                <span className="inline-flex items-baseline gap-1 text-xs text-muted-foreground">
                  <b className="font-medium tabular-nums">{gradedItems.length}</b> bài
                </span>
                <Button variant="ghost" size="sm" onClick={() => graded.refetch()}>
                  <RefreshCw />
                  Làm mới
                </Button>
              </ToolbarGroup>
            </Toolbar>
          }
        />
        <Card className="gap-0 overflow-hidden py-0 shadow-xs">
          <CardContent className="px-4 sm:px-5">
            {graded.isLoading ? (
              <div className="flex items-center justify-center gap-2 py-12 text-sm text-muted-foreground">
                <LoaderCircle className="animate-spin" />
                Đang tải lịch sử chấm bài
              </div>
            ) : !gradedItems.length ? (
              <Empty className="rounded-none border-0 py-12">
                <EmptyHeader>
                  <EmptyMedia variant="icon">
                    <History />
                  </EmptyMedia>
                  <EmptyTitle>Chưa có bài làm đã chấm</EmptyTitle>
                  <EmptyDescription>Sau khi chấm xong bài sẽ được lưu tại đây để xem lại bất cứ lúc nào.</EmptyDescription>
                </EmptyHeader>
              </Empty>
            ) : (
              gradedItems.map((review: any) => <GradedReviewItem key={review.id} review={review} />)
            )}
          </CardContent>
        </Card>
      </section>
    </div>
  );
}
