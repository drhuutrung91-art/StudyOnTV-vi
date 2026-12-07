import { lazy, Suspense, useEffect, useReducer, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { api } from './api';
import { loadViewPref, saveViewPref } from '@/lib/view-prefs';
import BankAutomationPanel from './BankAutomationPanel';
import {
  activeFilterCount,
  buildQuery,
  defaultFilter,
  filterReducer,
  hasFilters,
  PAGE_SIZE,
  type Filter,
} from './components/bank/filters';
import BankActionsBar from './components/bank/BankActionsBar';
import QuestionFilters from './components/bank/QuestionFilters';
import QuestionList from './components/bank/QuestionList';
import QuestionDetailSheet from './components/bank/QuestionDetailSheet';
import QuestionFormDialog from './components/bank/QuestionFormDialog';
import QuestionImportDialog from './components/bank/QuestionImportDialog';
const BankMarketDialog = lazy(() => import('./components/bank/BankMarketDialog'));
const AiGenerateDialog = lazy(() => import('./components/bank/AiGenerateDialog'));
import { answerOf, blank, download, MathText, questionImages } from './components/bank/shared';

// GradingPage và các trang khác vẫn lấy 2 hàm tiện ích này từ đây
export { answerOf, MathText };

/**
 * Trang quản lý ngân hàng câu hỏi. Khi có nhiều câu hỏi (vài nghìn đến vài vạn câu) sẽ không tải toàn bộ một lần:
 * tìm kiếm, lọc, sắp xếp và phân trang đều do SQL phía thiết bị xử lý, mỗi lần chỉ lấy một trang, trình duyệt không lọc trên toàn bộ kho nữa.
 */
export default function QuestionBank({ sessionId, activeChild, answerRevision }: {
  sessionId: number;
  activeChild?: string;
  answerRevision?: string;
}) {
  const client = useQueryClient();
  const [filter, dispatch] = useReducer(
    filterReducer,
    defaultFilter,
    () => ({ ...defaultFilter, ...loadViewPref('questionBank.filter', defaultFilter) }),
  );
  const [page, setPage] = useState(0);
  const [search, setSearch] = useState(() => filter.search.trim());
  const [selectedIds, setSelected] = useState<string[]>([]);
  const [listChild, setListChild] = useState<string>();
  const [drawer, setDrawer] = useState<string | null>(null);
  const [form, setForm] = useState<any>(null);
  const [importing, setImporting] = useState(false);
  const [marketOpen, setMarketOpen] = useState(false);
  const [aiOpen, setAiOpen] = useState(false);
  const [remove, setRemove] = useState<any>(null);
  const [exporting, setExporting] = useState(false);

  useEffect(() => {
    saveViewPref('questionBank.filter', filter);
  }, [filter]);

  // Phản hồi tức thì ở ô nhập, debounce 300ms khi gửi request: gõ mỗi chữ mà quét SQL thiết bị sẽ bị giật
  useEffect(() => {
    const timer = setTimeout(() => {
      setSearch(filter.search.trim());
      setPage(0);
    }, 300);
    return () => clearTimeout(timer);
  }, [filter.search]);

  const statusFiltered = filter.answerStatus !== 'all';
  const statusRevision = statusFiltered ? answerRevision : undefined;
  const params = buildQuery(filter, page, search);
  const query = useQuery({
    queryKey: ['bank', sessionId, activeChild, filter.answerStatus, params, statusRevision],
    queryFn: () => api('/api/questions?' + params),
    staleTime: statusFiltered ? 0 : undefined,
    refetchOnWindowFocus: statusFiltered,
    placeholderData: (previous, previousQuery) =>
      !statusFiltered && previousQuery?.queryKey[2] === activeChild && previousQuery?.queryKey[3] === 'all'
        ? previous
        : undefined,
  });
  const fetching = query.isLoading || (statusFiltered && query.isFetching);
  const pageData = fetching || (statusFiltered && query.isError) ? undefined : query.data;
  const responseChild: string | undefined = pageData && !query.isPlaceholderData
    ? pageData.activeChild ?? activeChild
    : undefined;
  const childChanged = listChild !== undefined && responseChild !== undefined && listChild !== responseChild;
  const loading = fetching || childChanged;
  const selected = loading || !pageData ? [] : selectedIds;
  const mutationScope = statusFiltered && typeof pageData?.activeChild === 'string'
    ? '?' + new URLSearchParams({ expectedChild: pageData.activeChild })
    : '';

  useEffect(() => {
    if (responseChild !== undefined) setListChild(responseChild);
    if (childChanged) {
      setPage(0);
      setSelected([]);
      setDrawer(null);
      setRemove(null);
    }
  }, [responseChild, childChanged]);

  useEffect(() => {
    setSelected([]);
    setRemove(null);
  }, [activeChild, statusRevision]);

  const metaQuery = useQuery({
    queryKey: ['bank-meta', sessionId],
    queryFn: () => api('/api/questions/meta'),
    staleTime: 30000,
  });
  const meta = metaQuery.data || { banks: [], subjects: [], levels: [], paused: 0, wrong: 0, total: 0 };
  const items: any[] = loading ? [] : pageData?.items || [];
  const total = loading ? 0 : pageData?.total || 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));
  const current = drawer ? items.find((q: any) => q.id === drawer) || null : null;

  // Khi xóa hết trang cuối (hoặc sau khi lọc số trang giảm) thì lùi về trang trước, tránh dừng ở trang trống
  useEffect(() => {
    if (pageData && !query.isPlaceholderData && !childChanged && page >= pages) setPage(pages - 1);
  }, [page, pages, pageData, query.isPlaceholderData, childChanged]);
  // Nếu câu hỏi bị xóa / sau khi làm mới trang hiện tại không còn trong danh sách, tự đóng ngăn chi tiết
  useEffect(() => {
    if (pageData && drawer && !items.some((q: any) => q.id === drawer)) setDrawer(null);
  }, [pageData, items, drawer]);

  function invalidate() {
    client.invalidateQueries({ queryKey: ['bank'] });
    client.invalidateQueries({ queryKey: ['bank-meta'] });
  }
  function change(key: keyof Filter, value: string | boolean) {
    dispatch({ type: 'set', key, value });
    setPage(0);
    if (key === 'answerStatus') setSelected([]);
  }
  function reset() {
    dispatch({ type: 'reset' });
    setPage(0);
    setSelected([]);
  }
  function startEdit(q?: any, copy = false) {
    setDrawer(null);
    setForm(
      q
        ? {
            id: copy ? '' : q.id,
            type: q.type || 'single',
            q: q.q,
            opts: q.type === 'boolean' ? ['Đúng', 'Sai'] : [...(q.a || [])],
            optionImages: q.type === 'boolean' ? [] : (q.a || []).map((_: any, i: number) => (Array.isArray(q.optionImages) ? q.optionImages[i] || '' : '')),
            correct: q.type === 'multiple' ? [...(q.correctIndices || [])] : [q.k || 0],
            accepted: (q.answers || []).join('\n'),
            difficulty: q.difficulty || 2,
            tip: q.tip || '',
            modelAnswer: q.modelAnswer || '',
            rubric: q.rubric || '',
            subject: q.subject || '',
            level: q.level || '',
            bank: q.bank || 'Ngân hàng mặc định',
            image: q.image || '',
            images: questionImages(q),
            audio: q.audio || '',
            listen: q.listen || '',
            listenTimes: q.listenTimes != null ? String(q.listenTimes) : '5',
            listenRequired: !!q.listenRequired,
            listenRate: q.listenRate != null ? String(q.listenRate) : '',
            language: q.language ?? '',
            enabled: copy ? true : q.enabled,
          }
        // Khi tạo mới mặc định đưa vào ngân hàng đang chọn, tránh đưa nhầm vào "Ngân hàng mặc định"
        : { ...blank, bank: filter.bank === 'all' ? blank.bank : filter.bank },
    );
  }
  const toggle = (id: string) =>
    setSelected(list => (list.includes(id) ? list.filter(x => x !== id) : [...list, id]));

  const bulkDelete = useMutation({
    mutationFn: (ids: string[]) => api('/api/questions/delete' + mutationScope, 'POST', { ids }),
    onSuccess: (r: any) => {
      setSelected([]);
      invalidate();
      toast.success(`Đã xóa ${r.deleted} câu hỏi`);
    },
    onError: (e: any) => toast.error(e.message),
  });
  const bulkPause = useMutation({
    mutationFn: ({ ids, enabled }: { ids: string[]; enabled: boolean }) =>
      api('/api/questions/pause' + mutationScope, 'POST', { ids, enabled }),
    onSuccess: (r: any, { enabled }) => {
      setSelected([]);
      invalidate();
      toast.success(enabled ? `Đã khôi phục ${r.updated} câu hỏi` : `Đã tạm dừng ${r.updated} câu hỏi`);
    },
    onError: (e: any) => toast.error(e.message),
  });
  const deleting = useMutation({
    mutationFn: (id: string) => api('/api/questions/' + encodeURIComponent(id) + mutationScope, 'DELETE'),
    onSuccess: () => {
      setRemove(null);
      setDrawer(null);
      invalidate();
      toast.success('Đã xóa');
    },
    onError: (e: any) => toast.error(e.message),
  });
  const deleteBank = useMutation({
    mutationFn: (bank: string) => api('/api/questions/bank', 'DELETE', { bank, confirm: true }),
    onSuccess: (r: any) => {
      setSelected([]);
      setDrawer(null);
      dispatch({ type: 'set', key: 'bank', value: 'all' });
      setPage(0);
      invalidate();
      toast.success(`Đã xóa ngân hàng câu hỏi, tổng cộng ${r.deleted} câu`);
    },
    onError: (e: any) => toast.error(e.message),
  });
  const clearBank = useMutation({
    mutationFn: () => api('/api/questions/clear', 'POST', { confirm: true }),
    onSuccess: (r: any) => {
      setSelected([]);
      setDrawer(null);
      invalidate();
      toast.success(`Đã xóa sạch ngân hàng câu hỏi, đã xóa ${r.deleted} câu`);
    },
    onError: (e: any) => toast.error(e.message),
  });

  // Khi xuất sẽ lấy toàn bộ ngân hàng (gồm cả câu tạm dừng và ảnh nội tuyến cục bộ): gọi riêng toàn bộ, lật trang hằng ngày vẫn chỉ lấy 1 trang
  async function exportBank() {
    if (exporting) return;
    setExporting(true);
    try {
      const result = await api(
        '/api/questions?all=1&limit=50000&inlineMedia=1',
        'GET',
        undefined,
        60000,
      );
      const exported = (result.items || []).map((q: any) => {
        const item: any = { ...q };
        const imgs = questionImages(q);
        if (imgs.length) {
          item.images = imgs;
          item.image = imgs[0];
        }
        if (Array.isArray(q.optionImages) && q.optionImages.some(Boolean)) {
          item.optionImages = q.optionImages;
        }
        item.enabled = q.enabled !== false;
        return item;
      });
      download({ version: 2, items: exported }, 'studyontv-bank.json');
    } catch (e: any) {
      toast.error(e.message || 'Xuất thất bại');
    } finally {
      setExporting(false);
    }
  }

  return (
    <>
      <QuestionFilters
        filter={filter}
        onChange={change}
        onReset={reset}
        meta={meta}
        activeCount={activeFilterCount(filter)}
        actions={
          <BankActionsBar
            selectedCount={selected.length}
            totalCount={meta.total}
            loading={loading}
            exporting={exporting}
            bulkPausePending={bulkPause.isPending}
            bulkDeletePending={bulkDelete.isPending}
            clearBankPending={clearBank.isPending}
            onCreate={() => startEdit()}
            onOpenMarket={() => setMarketOpen(true)}
            onOpenImport={() => setImporting(true)}
            onOpenAi={() => setAiOpen(true)}
            onExport={exportBank}
            onPauseSelected={() => bulkPause.mutate({ ids: selected, enabled: false })}
            onDeleteSelected={() => bulkDelete.mutate(selected)}
            onClearBank={() => clearBank.mutate()}
          />
        }
      />

      <BankAutomationPanel sessionId={sessionId} />

      <QuestionList
        items={items}
        total={total}
        page={page}
        pages={pages}
        loading={loading}
        hasFilters={hasFilters(filter)}
        selected={selected}
        pausedCount={meta.paused}
        showAll={filter.showAll}
        bankFilter={filter.bank}
        banks={meta.banks}
        bulkPending={bulkDelete.isPending || bulkPause.isPending}
        deleteBankPending={deleteBank.isPending}
        onPage={setPage}
        onToggle={toggle}
        onToggleShowAll={() => change('showAll', !filter.showAll)}
        onBank={bank => change('bank', bank)}
        onToggleEnabled={(id, enabled) => bulkPause.mutate({ ids: [id], enabled })}
        onSelectPage={() => setSelected(list => [...new Set([...list, ...items.map((q: any) => q.id)])])}
        onSelectAll={checked =>
          setSelected(list =>
            checked
              ? [...new Set([...list, ...items.map((q: any) => q.id)])]
              : list.filter(id => !items.some((q: any) => q.id === id)),
          )
        }
        onClearSelection={() => setSelected([])}
        onOpen={setDrawer}
        onEdit={startEdit}
        onRemove={setRemove}
        onDeleteBank={bank => deleteBank.mutate(bank)}
        onBulkPause={enabled => bulkPause.mutate({ ids: selected, enabled })}
        onBulkDelete={() => bulkDelete.mutate(selected)}
        onReset={reset}
        onCreate={() => startEdit()}
        onOpenAi={() => setAiOpen(true)}
        onOpenMarket={() => setMarketOpen(true)}
        onOpenImport={() => setImporting(true)}
      />

      <QuestionDetailSheet
        current={current}
        items={items}
        togglePending={bulkPause.isPending}
        onNavigate={setDrawer}
        onClose={() => setDrawer(null)}
        onEdit={startEdit}
        onCopy={q => startEdit(q, true)}
        onToggleEnabled={q => bulkPause.mutate({ ids: [q.id], enabled: q.enabled === false })}
        onRemove={setRemove}
      />

      {form && (
        <QuestionFormDialog
          initial={form}
          meta={meta}
          onClose={() => setForm(null)}
          onSaved={message => {
            setForm(null);
            toast.success(message);
          }}
        />
      )}

      {importing && (
        <QuestionImportDialog
          open={importing}
          onOpenChange={setImporting}
          meta={meta}
          onImported={message => toast.success(message)}
        />
      )}

      {marketOpen && (
        <Suspense fallback={null}>
          <BankMarketDialog open={marketOpen} onOpenChange={setMarketOpen} sessionId={sessionId} />
        </Suspense>
      )}

      {aiOpen && (
        <Suspense fallback={null}>
          <AiGenerateDialog
            open={aiOpen}
            onOpenChange={setAiOpen}
            sessionId={sessionId}
            onOpenImport={() => setImporting(true)}
          />
        </Suspense>
      )}

      <Dialog
        open={!!remove && !!pageData && !childChanged}
        onOpenChange={v => {
          if (!v) setRemove(null);
        }}
      >
        <DialogContent>
          <DialogHeader>
            <DialogTitle>Xóa câu hỏi này?</DialogTitle>
            <DialogDescription>{remove?.q}</DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button variant="outline" onClick={() => setRemove(null)}>
              Hủy
            </Button>
            <Button variant="destructive" disabled={deleting.isPending} onClick={() => deleting.mutate(remove.id)}>
              Xóa
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  );
}
