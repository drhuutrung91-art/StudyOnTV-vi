import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  BookCheck,
  BookX,
  CheckCircle2,
  LoaderCircle,
  PlusCircle,
  Search,
  Sparkles,
  X,
} from 'lucide-react';
import { toast } from 'sonner';
import { api } from './api';
import { useViewPref } from '@/lib/view-prefs';
import { ClearExtraPoolButton } from './components/ClearExtraPoolButton';
import { FilterSelect } from './components/bank/shared';
import WrongQuestionCard, { type WrongQuestionItem } from './components/wrong-book/WrongQuestionCard';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Checkbox } from '@/components/ui/checkbox';
import { InputGroup, InputGroupAddon, InputGroupButton, InputGroupInput } from '@/components/ui/input-group';

interface WrongQuestionsResponse {
  items: WrongQuestionItem[];
  total: number;
  extraPool: number;
  extraQueueIds: string[];
}

export default function WrongBookPage({ sessionId, state }: { sessionId: number; state?: any }) {
  const client = useQueryClient();
  const [subject, setSubject] = useViewPref<string>('wrongBook.subject', '__all__', (v): v is string => typeof v === 'string');
  const [level, setLevel] = useViewPref<string>('wrongBook.level', '__all__', (v): v is string => typeof v === 'string');
  const [keyword, setKeyword] = useViewPref<string>('wrongBook.keyword', '', (v): v is string => typeof v === 'string');
  const [debouncedKeyword, setDebouncedKeyword] = useState(() => keyword.trim());
  const [selected, setSelected] = useState<string[]>([]);

  useEffect(() => {
    const timer = window.setTimeout(() => setDebouncedKeyword(keyword.trim()), 250);
    return () => window.clearTimeout(timer);
  }, [keyword]);

  const bankMeta = useQuery({
    queryKey: ['bank-meta', sessionId],
    queryFn: () => api('/api/questions/meta'),
  });

  const queryString = useMemo(() => {
    const params = new URLSearchParams();
    if (subject !== '__all__') params.set('subject', subject);
    if (level !== '__all__') params.set('level', level);
    if (debouncedKeyword) params.set('q', debouncedKeyword);
    const qs = params.toString();
    return qs ? `?${qs}` : '';
  }, [subject, level, debouncedKeyword]);

  const wrongQuery = useQuery<WrongQuestionsResponse>({
    queryKey: ['wrong-questions', sessionId, subject, level, debouncedKeyword],
    queryFn: () => api(`/api/wrong-questions${queryString}`),
  });

  const items: WrongQuestionItem[] = wrongQuery.data?.items || [];
  const total = Number(wrongQuery.data?.total ?? items.length) || 0;
  const extraPool = Number(wrongQuery.data?.extraPool ?? state?.learning?.extraPool ?? 0) || 0;
  const extraQueueSet = useMemo(
    () => new Set<string>(Array.isArray(wrongQuery.data?.extraQueueIds) ? wrongQuery.data.extraQueueIds : []),
    [wrongQuery.data?.extraQueueIds],
  );

  // Khi danh sách thay đổi, dọn các ID đã chọn không còn trong danh sách hiện tại
  useEffect(() => {
    const valid = new Set(items.map(it => it.id));
    setSelected(prev => {
      const next = prev.filter(id => valid.has(id));
      return next.length === prev.length ? prev : next;
    });
  }, [items]);

  const subjectOptions = useMemo<[string, string][]>(() => {
    const set = new Set<string>(bankMeta.data?.subjects || []);
    items.forEach(it => {
      if (it.subject) set.add(it.subject);
    });
    return [['__all__', 'Tất cả môn học'], ...Array.from(set).map(s => [s, s] as [string, string])];
  }, [bankMeta.data?.subjects, items]);

  const levelOptions = useMemo<[string, string][]>(() => {
    const set = new Set<string>(bankMeta.data?.levels || []);
    items.forEach(it => {
      if (it.level) set.add(it.level);
    });
    return [['__all__', 'Tất cả lớp'], ...Array.from(set).map(l => [l, l] as [string, string])];
  }, [bankMeta.data?.levels, items]);

  const addExtra = useMutation({
    mutationFn: (ids: string[]) => api('/api/wrong-questions/extra-pool', 'POST', { ids }),
    onSuccess: (res: any, ids: string[]) => {
      if (res?.learning) {
        client.setQueryData(['state', sessionId], (old: any) =>
          old ? { ...old, learning: res.learning } : old,
        );
      }
      client.invalidateQueries({ queryKey: ['wrong-questions', sessionId] });
      client.invalidateQueries({ queryKey: ['state', sessionId] });
      const addedSet = new Set(ids);
      setSelected(prev => prev.filter(id => !addedSet.has(id)));
      const added = Number(res?.added ?? 0);
      const nextPool = Number(res?.extraPool ?? extraPool);
      if (added > 0) {
        toast.success(`Đã thêm vào nhóm luyện thêm (mới ${added} câu, hiện tổng ${nextPool} câu)`);
      } else {
        toast.message(`Các câu đã chọn đều có trong nhóm luyện thêm (hiện tổng ${nextPool} câu)`);
      }
    },
    onError: (error: any) => toast.error(error?.message || 'Thêm vào nhóm luyện thêm thất bại'),
  });

  const markMastered = useMutation({
    mutationFn: (ids: string[]) => api('/api/wrong-questions/master', 'POST', { ids }),
    onSuccess: (res: any, ids: string[]) => {
      if (res?.study) {
        client.setQueryData(['state', sessionId], (old: any) =>
          old ? { ...old, study: res.study } : old,
        );
      }
      client.invalidateQueries({ queryKey: ['wrong-questions', sessionId] });
      client.invalidateQueries({ queryKey: ['state', sessionId] });
      client.invalidateQueries({ queryKey: ['bank', sessionId] });
      const doneSet = new Set(ids);
      setSelected(prev => prev.filter(id => !doneSet.has(id)));
      const updated = Number(res?.updated ?? ids.length);
      toast.success(`Đã đánh dấu thành thạo ${updated} câu sai`);
    },
    onError: (error: any) => toast.error(error?.message || 'Đánh dấu thành thạo thất bại'),
  });

  const allSelected = items.length > 0 && selected.length === items.length;
  const toggleAll = () => setSelected(allSelected ? [] : items.map(it => it.id));
  const toggleOne = (id: string) =>
    setSelected(prev => (prev.includes(id) ? prev.filter(x => x !== id) : [...prev, id]));

  const hasFilter = subject !== '__all__' || level !== '__all__' || !!debouncedKeyword;
  const resetFilters = () => {
    setSubject('__all__');
    setLevel('__all__');
    setKeyword('');
    setDebouncedKeyword('');
  };

  const unqueuedVisibleIds = items.filter(it => !extraQueueSet.has(it.id)).map(it => it.id);
  const busy = addExtra.isPending || markMastered.isPending;

  return (
    <div className="space-y-4 pb-6">
      <div className="grid gap-3 sm:grid-cols-2">
        <Card className="gap-0 py-4 shadow-xs">
          <CardContent className="flex items-center justify-between gap-3 px-4 sm:px-5">
            <div className="min-w-0">
              <p className="text-xs text-muted-foreground">Câu sai hiện tại</p>
              <div className="mt-1 flex items-baseline gap-1.5">
                <span className="text-2xl font-semibold tabular-nums">{total}</span>
                <span className="text-xs text-muted-foreground">câu{hasFilter ? ' (đã lọc)' : ''}</span>
              </div>
            </div>
            <Button
              type="button"
              size="sm"
              disabled={busy || items.length === 0 || unqueuedVisibleIds.length === 0}
              onClick={() => addExtra.mutate(unqueuedVisibleIds)}
            >
              {addExtra.isPending ? <LoaderCircle className="animate-spin" /> : <Sparkles />}
              {unqueuedVisibleIds.length === 0 && items.length > 0
                ? 'Tất cả đã ở nhóm luyện thêm'
                : 'Thêm tất cả vào luyện thêm'}
            </Button>
          </CardContent>
        </Card>

        <Card className="gap-0 py-4 shadow-xs">
          <CardContent className="flex items-center justify-between gap-3 px-4 sm:px-5">
            <div className="min-w-0">
              <p className="text-xs text-muted-foreground">Còn lại trong nhóm luyện thêm</p>
              <div className="mt-1 flex items-baseline gap-1.5">
                <span className="text-2xl font-semibold tabular-nums">{extraPool}</span>
                <span className="text-xs text-muted-foreground">
                  câu{extraQueueSet.size > 0 ? ` (gồm ${extraQueueSet.size} câu sai chỉ định)` : ''}
                </span>
              </div>
            </div>
            <ClearExtraPoolButton sessionId={sessionId} count={extraPool} />
          </CardContent>
        </Card>
      </div>

      <Card className="gap-0 py-3 shadow-xs">
        <CardContent className="flex flex-col gap-2.5 px-4 sm:flex-row sm:items-center sm:px-5">
          <div className="grid grid-cols-2 gap-2 sm:flex sm:w-auto sm:shrink-0">
            <div className="sm:w-32">
              <FilterSelect
                label="Lọc theo môn học"
                value={subject}
                onChange={setSubject}
                options={subjectOptions}
              />
            </div>
            <div className="sm:w-32">
              <FilterSelect
                label="Lọc theo lớp"
                value={level}
                onChange={setLevel}
                options={levelOptions}
              />
            </div>
          </div>
          <InputGroup className="h-8 flex-1">
            <InputGroupAddon>
              <Search />
            </InputGroupAddon>
            <InputGroupInput
              aria-label="Tìm từ khóa câu sai"
              placeholder="Tìm từ khóa đề bài, giải thích…"
              value={keyword}
              onChange={e => setKeyword(e.target.value)}
            />
            {keyword && (
              <InputGroupAddon align="inline-end">
                <InputGroupButton
                  size="icon-xs"
                  aria-label="Xóa tìm kiếm"
                  onClick={() => {
                    setKeyword('');
                    setDebouncedKeyword('');
                  }}
                >
                  <X />
                </InputGroupButton>
              </InputGroupAddon>
            )}
          </InputGroup>
          {hasFilter && (
            <Button type="button" size="sm" variant="ghost" onClick={resetFilters}>
              Đặt lại bộ lọc
            </Button>
          )}
        </CardContent>
      </Card>

      {items.length > 0 && (
        <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-border/70 bg-muted/30 px-3.5 py-2">
          <label className="flex cursor-pointer items-center gap-2 text-xs text-muted-foreground">
            <Checkbox checked={allSelected} onCheckedChange={toggleAll} aria-label="Chọn tất cả danh sách hiện tại" />
            <span>
              {selected.length > 0 ? `Đã chọn ${selected.length} / ${items.length} câu` : `Chọn tất cả (tổng ${items.length} câu)`}
            </span>
          </label>
          <div className="flex flex-wrap items-center gap-2">
            <Button
              type="button"
              size="sm"
              variant="outline"
              disabled={busy || selected.length === 0}
              onClick={() => addExtra.mutate(selected)}
            >
              <PlusCircle />
              Thêm vào luyện thêm{selected.length > 0 ? ` (${selected.length})` : ''}
            </Button>
            <Button
              type="button"
              size="sm"
              variant="outline"
              disabled={busy || selected.length === 0}
              onClick={() => markMastered.mutate(selected)}
            >
              <CheckCircle2 />
              Đánh dấu đã thành thạo{selected.length > 0 ? ` (${selected.length})` : ''}
            </Button>
          </div>
        </div>
      )}

      {wrongQuery.isLoading ? (
        <div className="flex items-center justify-center gap-2 py-16 text-sm text-muted-foreground">
          <LoaderCircle className="size-4 animate-spin" />
          Đang tải kho câu sai…
        </div>
      ) : wrongQuery.isError ? (
        <Card className="py-10 text-center shadow-xs">
          <CardContent className="space-y-2">
            <p className="text-sm font-medium text-destructive">Tải kho câu sai thất bại</p>
            <p className="text-xs text-muted-foreground">
              {(wrongQuery.error as any)?.message || 'Vui lòng xác nhận thiết bị đang ở cùng mạng LAN rồi thử lại'}
            </p>
            <Button type="button" size="sm" variant="outline" onClick={() => wrongQuery.refetch()}>
              Thử lại
            </Button>
          </CardContent>
        </Card>
      ) : items.length === 0 ? (
        <Card className="py-12 text-center shadow-xs">
          <CardContent className="flex flex-col items-center gap-2.5">
            {hasFilter ? (
              <BookX className="size-8 text-muted-foreground/60" />
            ) : (
              <BookCheck className="size-8 text-emerald-500/80" />
            )}
            <p className="text-sm font-medium">
              {hasFilter ? 'Không có câu sai nào khớp điều kiện lọc' : 'Hiện chưa có câu sai cần ôn lại'}
            </p>
            <p className="max-w-sm text-xs text-muted-foreground">
              {hasFilter
                ? 'Bạn có thể đổi sang môn học, lớp khác hoặc xóa từ khóa rồi xem lại.'
                : 'Các câu bé làm sai sẽ tự động được lưu tại đây để tiện đưa vào nhóm luyện thêm hoặc xem giải thích.'}
            </p>
            {hasFilter && (
              <Button type="button" size="sm" variant="outline" className="mt-1" onClick={resetFilters}>
                Xóa bộ lọc
              </Button>
            )}
          </CardContent>
        </Card>
      ) : (
        <div className="space-y-3">
          {items.map(item => (
            <WrongQuestionCard
              key={item.id}
              item={item}
              checked={selected.includes(item.id)}
              inQueue={extraQueueSet.has(item.id)}
              busy={busy}
              onToggle={toggleOne}
              onAddExtra={id => addExtra.mutate([id])}
              onMarkMastered={id => markMastered.mutate([id])}
            />
          ))}
        </div>
      )}
    </div>
  );
}
