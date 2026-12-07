import { useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { ArchiveRestore, Download, HardDriveDownload, LoaderCircle, Upload } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { readFileText } from '@/document-import';
import { browserFileDropAvailable, singleFileDrop } from '@/file-drop';
import { download } from '@/components/bank/shared';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Field, FieldLabel } from '@/components/ui/field';
import { SettingItem, SettingsCard } from './DeviceSettingsFrame';

export default function DeviceBackupSection() {
  const client = useQueryClient();
  const [includeQuestions, setIncludeQuestions] = useState(true);
  const [exportingBackup, setExportingBackup] = useState(false);
  const [readingBackup, setReadingBackup] = useState(false);
  const backupFileRef = useRef<HTMLInputElement>(null);
  const [pendingBackup, setPendingBackup] = useState<{ fileName: string; data: any } | null>(null);
  const [restoreMode, setRestoreMode] = useState<'replace' | 'merge'>('replace');

  async function handleExportBackup() {
    if (exportingBackup) return;
    setExportingBackup(true);
    try {
      const data = await api(
        `/api/backup?includeQuestions=${includeQuestions ? 1 : 0}`,
        'GET',
        undefined,
        60000,
      );
      const now = new Date();
      const ymd = `${now.getFullYear()}${String(now.getMonth() + 1).padStart(2, '0')}${String(now.getDate()).padStart(2, '0')}`;
      download(data, `studyontv-backup-${ymd}.json`);
      toast.success('Đã xuất bản sao lưu toàn bộ thiết bị');
    } catch (error: any) {
      toast.error(error?.message || 'Xuất bản sao lưu thất bại');
    } finally {
      setExportingBackup(false);
    }
  }

  async function readBackupFile(file: File) {
    if (backupBusy) return;
    setReadingBackup(true);
    try {
      const text = (await readFileText(file)).replace(/^\uFEFF/, '').trim();
      const parsed = JSON.parse(text);
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        throw new Error('Định dạng tệp sao lưu không hợp lệ');
      }
      setRestoreMode('replace');
      setPendingBackup({ fileName: file.name, data: parsed });
    } catch (error: any) {
      toast.error(error?.message ? `Đọc bản sao lưu thất bại: ${error.message}` : 'Tệp sao lưu không phải JSON hợp lệ');
    } finally {
      setReadingBackup(false);
    }
  }

  const restoreBackup = useMutation({
    mutationFn: ({ data, mode }: { data: any; mode: 'replace' | 'merge' }) =>
      api(`/api/backup/restore?mode=${mode}`, 'POST', { backup: data, mode }, 60000),
    onSuccess: (res: any) => {
      const summary = res?.summary || res || {};
      const backupObj = pendingBackup?.data?.backup || pendingBackup?.data || {};
      const kidsCount =
        summary.children ??
        summary.childrenRestored ??
        summary.childCount ??
        (Array.isArray(backupObj.children) ? backupObj.children.length : 1);
      const qCount =
        summary.questions ??
        summary.questionsRestored ??
        summary.added ??
        summary.questionCount ??
        (Array.isArray(backupObj.questions)
          ? backupObj.questions.length
          : Array.isArray(backupObj.items)
            ? backupObj.items.length
            : 0);
      setPendingBackup(null);
      client.invalidateQueries();
      toast.success(
        res?.message || `Đã khôi phục ${kidsCount} hồ sơ trẻ, ${qCount} câu hỏi và dữ liệu học tập liên quan`,
      );
    },
    onError: (error: any) => toast.error(error?.message || 'Khôi phục bản sao lưu thất bại'),
  });
  const backupBusy = readingBackup || !!pendingBackup || restoreBackup.isPending;
  const canDrop = browserFileDropAvailable();

  return (
    <>
      <SettingsCard
        title="Sao lưu & Chuyển thiết bị"
        icon={HardDriveDownload}
        description="Đóng gói hồ sơ trẻ, quy tắc, lịch sử học và bộ đề để khôi phục trực tiếp khi đổi máy."
      >
        <SettingItem
          title="Xuất bản sao lưu"
          description="Xuất ra tệp JSON (không bao gồm mật khẩu và khóa bảo mật)."
          wideControl
        >
          <div className="flex flex-wrap items-center justify-end gap-3">
            <Field orientation="horizontal" className="w-auto gap-2">
              <Checkbox
                id="backup-include-questions"
                checked={includeQuestions}
                onCheckedChange={checked => setIncludeQuestions(checked === true)}
              />
              <FieldLabel htmlFor="backup-include-questions" className="font-normal text-xs">
                Bao gồm bộ đề và ảnh minh họa
              </FieldLabel>
            </Field>
            <Button size="sm" variant="outline" disabled={exportingBackup} onClick={handleExportBackup}>
              {exportingBackup ? <LoaderCircle className="animate-spin" /> : <Download />}
              {exportingBackup ? 'Đang đóng gói…' : 'Xuất sao lưu'}
            </Button>
          </div>
        </SettingItem>
        <SettingItem
          title="Khôi phục bản sao lưu"
          description="Chọn tệp JSON sao lưu, hỗ trợ ghi đè hoặc gộp vào dữ liệu hiện có."
          wideControl
        >
          <div
            className="flex flex-wrap items-center justify-end gap-2 rounded-md data-[file-drag]:bg-accent"
            {...(canDrop ? singleFileDrop(readBackupFile, backupBusy) : {})}
          >
            <input
              ref={backupFileRef}
              type="file"
              accept=".json,application/json,text/plain"
              tabIndex={-1}
              className="sr-only"
              onChange={event => {
                const file = event.currentTarget.files?.[0];
                event.currentTarget.value = '';
                if (file) void readBackupFile(file);
              }}
            />
            {canDrop && <span className="hidden text-xs text-muted-foreground can-hover:inline">Cũng có thể kéo thả tệp sao lưu vào đây</span>}
            <Button
              size="sm"
              variant="outline"
              disabled={backupBusy}
              onClick={() => backupFileRef.current?.click()}
            >
              {readingBackup ? <LoaderCircle className="animate-spin" /> : <Upload />}
              {readingBackup ? 'Đang đọc…' : 'Chọn tệp sao lưu'}
            </Button>
          </div>
        </SettingItem>
      </SettingsCard>

      <Dialog
        open={!!pendingBackup}
        onOpenChange={open => {
          if (!open && !restoreBackup.isPending) setPendingBackup(null);
        }}
      >
        <DialogContent className="sm:max-w-md">
          <DialogHeader>
            <DialogTitle className="flex items-center gap-2">
              <ArchiveRestore className="size-4 text-primary" />
              Xác nhận khôi phục bản sao lưu
            </DialogTitle>
            <DialogDescription>
              Tệp <span className="font-mono text-foreground">{pendingBackup?.fileName}</span>, hãy chọn cách khôi phục:
            </DialogDescription>
          </DialogHeader>
          <div className="space-y-2.5 py-2">
            <button
              type="button"
              onClick={() => setRestoreMode('replace')}
              className={`flex w-full flex-col items-start gap-1 rounded-lg border p-3 text-left transition-colors ${
                restoreMode === 'replace'
                  ? 'border-primary bg-primary/5 ring-1 ring-primary/30'
                  : 'border-border/70 hover:bg-muted/40'
              }`}
            >
              <span className="text-sm font-medium">Ghi đè toàn bộ (khuyên dùng khi đổi máy)</span>
              <span className="text-xs text-muted-foreground">
                Thay thế hồ sơ, quy tắc và bộ đề hiện tại của thiết bị bằng bản sao lưu.
              </span>
            </button>
            <button
              type="button"
              onClick={() => setRestoreMode('merge')}
              className={`flex w-full flex-col items-start gap-1 rounded-lg border p-3 text-left transition-colors ${
                restoreMode === 'merge'
                  ? 'border-primary bg-primary/5 ring-1 ring-primary/30'
                  : 'border-border/70 hover:bg-muted/40'
              }`}
            >
              <span className="text-sm font-medium">Gộp dữ liệu</span>
              <span className="text-xs text-muted-foreground">
                Giữ nguyên dữ liệu hiện có, gộp thêm bộ đề và hồ sơ từ bản sao lưu.
              </span>
            </button>
          </div>
          <DialogFooter>
            <Button variant="outline" disabled={restoreBackup.isPending} onClick={() => setPendingBackup(null)}>
              Hủy
            </Button>
            <Button
              disabled={restoreBackup.isPending || !pendingBackup}
              onClick={() =>
                pendingBackup && restoreBackup.mutate({ data: pendingBackup.data, mode: restoreMode })
              }
            >
              {restoreBackup.isPending ? <LoaderCircle className="animate-spin" /> : null}
              {restoreBackup.isPending ? 'Đang khôi phục…' : 'Xác nhận khôi phục'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  );
}
