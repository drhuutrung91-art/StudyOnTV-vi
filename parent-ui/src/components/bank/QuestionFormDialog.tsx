import { useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { Button } from '@/components/ui/button';
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { Field as UiField, FieldDescription, FieldGroup } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Textarea } from '@/components/ui/textarea';
import { api } from '@/api';
import { ChoiceSelect, Field, labels, questionImages } from './shared';
import { compressImageFile } from './question-image';
import QuestionImageField from './QuestionImageField';
import QuestionOptionsEditor from './QuestionOptionsEditor';
import RichStemEditor from './RichStemEditor';
import type { BankMeta } from './QuestionFilters';

const MAX_IMAGES = 4;
/** Giá trị đánh dấu «Tạo bộ đề mới» trong danh sách chọn bộ đề, không lưu làm tên bộ đề thật */
const NEW_BANK = '__new_bank__';

/** Thêm / Sửa câu hỏi. Hỗ trợ định dạng văn bản, công thức và tải ảnh từ máy / dán ảnh chụp từ clipboard. */
export default function QuestionFormDialog({ initial, meta, onClose, onSaved }: {
  initial: any;
  meta: BankMeta;
  onClose: () => void;
  onSaved: (message: string) => void;
}) {
  const client = useQueryClient();
  const [form, setForm] = useState<any>(() => ({
    ...initial,
    images: questionImages(initial),
    optionImages: Array.isArray(initial.optionImages)
      ? initial.optionImages
      : (initial.opts || []).map(() => ''),
  }));
  const [uploading, setUploading] = useState(false);
  // Mặc định chọn từ các bộ đề có sẵn; chỉ chuyển sang nhập tay khi nhấn «Tạo bộ đề mới…»
  const [manualBank, setManualBank] = useState(false);
  const fileRef = useRef<HTMLInputElement>(null);
  const bankOptions = Array.from(new Set([...(meta.banks || []), form.bank].filter(Boolean))) as string[];

  const save = useMutation({
    mutationFn: (body: any) => api('/api/questions', 'POST', body),
    onSuccess: () => {
      client.invalidateQueries({ queryKey: ['bank'] });
      client.invalidateQueries({ queryKey: ['bank-meta'] });
      onSaved('Đã lưu câu hỏi');
    },
    onError: (e: any) => toast.error(e.message),
  });

  function field(key: string, value: any) {
    setForm((f: any) => ({ ...f, [key]: value }));
  }

  async function addImageFiles(files: File[]) {
    const current: string[] = form.images || [];
    const room = MAX_IMAGES - current.length;
    if (room <= 0) {
      toast.info(`Mỗi câu hỏi hỗ trợ tối đa ${MAX_IMAGES} ảnh minh họa`);
      return;
    }
    if (files.length > room) {
      toast.info(`Hỗ trợ tối đa ${MAX_IMAGES} ảnh minh họa, lần này chỉ thêm ${room} ảnh đầu tiên`);
    }
    const batch = files.slice(0, room);
    setUploading(true);
    try {
      const added: string[] = [];
      for (const file of batch) {
        added.push(await compressImageFile(file));
      }
      setForm((f: any) => {
        const next = [...(f.images || []), ...added].slice(0, MAX_IMAGES);
        return { ...f, images: next, image: next[0] || '' };
      });
      toast.success(`Đã thêm ${added.length} ảnh minh họa`);
    } catch (e: any) {
      toast.error(e?.message || 'Xử lý ảnh minh họa thất bại');
    } finally {
      setUploading(false);
      if (fileRef.current) fileRef.current.value = '';
    }
  }

  function addImageUrl(url: string) {
    setForm((f: any) => {
      const next = [...(f.images || []), url];
      return { ...f, images: next, image: next[0] || '' };
    });
  }

  function removeImage(index: number) {
    setForm((f: any) => {
      const next = (f.images || []).filter((_: string, i: number) => i !== index);
      return { ...f, images: next, image: next[0] || '' };
    });
  }

  async function setOptionImage(index: number, file: File) {
    setUploading(true);
    try {
      const dataUrl = await compressImageFile(file);
      setForm((f: any) => {
        const next = (f.opts || []).map((_: any, i: number) => (f.optionImages || [])[i] || '');
        next[index] = dataUrl;
        return { ...f, optionImages: next };
      });
      toast.success(`Đã thêm ảnh cho lựa chọn ${String.fromCharCode(65 + index)}`);
    } catch (e: any) {
      toast.error(e?.message || 'Xử lý ảnh lựa chọn thất bại');
    } finally {
      setUploading(false);
    }
  }

  function clearOptionImage(index: number) {
    setForm((f: any) => {
      const next = [...(f.optionImages || [])];
      next[index] = '';
      return { ...f, optionImages: next };
    });
  }

  function submit() {
    const f = form;
    const images: string[] = (f.images || []).filter(Boolean);
    const q: any = {
      q: f.q.trim(),
      type: f.type,
      difficulty: Number(f.difficulty),
      tip: f.tip,
      subject: f.subject.trim(),
      level: f.level.trim(),
      bank: f.bank.trim() || 'Bộ đề mặc định',
      image: images[0] || '',
      images,
      audio: f.audio.trim(),
      listen: String(f.listen || '').trim(),
      language: f.language,
    };
    if (f.enabled === false) q.enabled = false;
    if (!q.q) return toast.error('Vui lòng nhập đề bài');
    if (q.listen && q.audio) return toast.error('Chỉ được chọn một trong hai: văn bản nghe hoặc đường dẫn âm thanh');
    if (q.listen.length > 1000) return toast.error('Văn bản nghe không được vượt quá 1000 ký tự');
    if (q.listen) {
      q.listenTimes = Math.min(5, Math.max(1, Number(f.listenTimes) || 5));
      q.listenRequired = !!f.listenRequired;
      const listenRate = Number(f.listenRate);
      if (listenRate >= 0.7 && listenRate <= 1.5) q.listenRate = listenRate;
    }
    if (f.id) q.id = f.id;
    if (f.type === 'subjective') {
      q.modelAnswer = f.modelAnswer;
      q.rubric = f.rubric;
    } else if (f.type === 'text') {
      q.answers = f.accepted.split('\n').map((s: string) => s.trim()).filter(Boolean);
      if (!q.answers.length) return toast.error('Vui lòng nhập ít nhất một đáp án chấp nhận');
    } else {
      q.a = f.type === 'boolean' ? ['Đúng', 'Sai'] : f.opts.map((o: string) => o.trim());
      const optImgs: string[] = f.type === 'boolean' ? [] : q.a.map((_: string, i: number) => String((f.optionImages || [])[i] || '').trim());
      if (f.type !== 'boolean' && q.a.some((o: string, i: number) => !o && !optImgs[i])) {
        return toast.error('Chữ và ảnh của lựa chọn không được cùng trống, hãy xóa lựa chọn thừa');
      }
      if (q.a.length < 2) return toast.error('Cần ít nhất hai lựa chọn');
      if (optImgs.some(Boolean)) q.optionImages = optImgs;
      const correct = f.correct.filter((i: number) => i < q.a.length);
      if (!correct.length) return toast.error('Vui lòng nhấn vòng tròn bên trái lựa chọn để đánh dấu đáp án đúng');
      if (f.type === 'multiple') q.correctIndices = [...correct].sort((a, b) => a - b);
      else q.k = correct[0];
    }
    save.mutate(q);
  }

  const images: string[] = form.images || [];

  return (
    <Dialog open onOpenChange={open => { if (!open) onClose(); }}>
      <DialogContent className="grid max-h-[90dvh] w-[calc(100%-1.5rem)] grid-rows-[auto_minmax(0,1fr)_auto] gap-0 overflow-hidden p-0 sm:max-w-2xl">
        <DialogHeader className="border-b px-5 py-4">
          <DialogTitle>{form.id ? 'Sửa câu hỏi' : 'Thêm câu hỏi'}</DialogTitle>
          <DialogDescription>Hỗ trợ định dạng văn bản, công thức toán $...$, tải ảnh lên hoặc nhấn Ctrl+V để dán ảnh chụp màn hình.</DialogDescription>
        </DialogHeader>
        <div className="min-h-0 overflow-y-auto px-5 py-4">
          <FieldGroup className="gap-4">
            <Field label="Loại câu hỏi">
              <ChoiceSelect
                label="Loại câu hỏi"
                value={form.type}
                onChange={v => {
                  field('type', v);
                  if (v !== 'multiple') field('correct', [form.correct[0] ?? 0]);
                }}
                options={(['single', 'multiple', 'boolean'] as const).map(k => [k, labels[k]] as [string, string])}
              />
            </Field>

            <UiField>
              <div className="flex items-center justify-between">
                <label className="text-sm font-medium">Đề bài</label>
                <span className="text-xs text-muted-foreground">Có thể dán ảnh trực tiếp (Ctrl+V)</span>
              </div>
              <RichStemEditor
                value={form.q}
                onChange={v => field('q', v)}
                placeholder="Nhập câu hỏi, hỗ trợ in đậm/nghiêng/gạch chân/tô sáng, $công thức$, có thể dán ảnh chụp màn hình trực tiếp"
                rows={4}
                images={images}
                canAddImage={images.length < MAX_IMAGES && !uploading}
                onPickImages={() => fileRef.current?.click()}
                onPasteImages={files => void addImageFiles(files)}
              />
            </UiField>

            <QuestionImageField
              images={images}
              maxImages={MAX_IMAGES}
              uploading={uploading}
              fileRef={fileRef}
              onAddFiles={files => void addImageFiles(files)}
              onAddUrl={addImageUrl}
              onRemove={removeImage}
            />

            {['single', 'multiple', 'boolean'].includes(form.type) && (
              <QuestionOptionsEditor
                type={form.type}
                opts={form.opts}
                optionImages={form.optionImages || []}
                correct={form.correct}
                uploading={uploading}
                onChangeField={field}
                onSetOptionImage={(i, file) => void setOptionImage(i, file)}
                onClearOptionImage={clearOptionImage}
              />
            )}

            {form.type === 'text' && (
              <Field label="Đáp án chấp nhận, mỗi dòng một đáp án">
                <Textarea rows={3} value={form.accepted} onChange={e => field('accepted', e.target.value)} />
              </Field>
            )}
            {form.type === 'subjective' && (
              <>
                <Field label="Đáp án tham khảo">
                  <Textarea rows={3} value={form.modelAnswer} onChange={e => field('modelAnswer', e.target.value)} />
                </Field>
                <Field label="Tiêu chí chấm điểm">
                  <Textarea rows={2} value={form.rubric} onChange={e => field('rubric', e.target.value)} />
                </Field>
              </>
            )}

            <FieldGroup className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <Field label="Môn học">
                <Input list="bank-subjects" value={form.subject} onChange={e => field('subject', e.target.value)} placeholder="Ví dụ: Toán" />
                <datalist id="bank-subjects">{meta.subjects.map(v => <option key={v} value={v} />)}</datalist>
              </Field>
              <Field label="Lớp">
                <Input list="bank-levels" value={form.level} onChange={e => field('level', e.target.value)} placeholder="Ví dụ: Lớp 5" />
                <datalist id="bank-levels">{meta.levels.map(v => <option key={v} value={v} />)}</datalist>
              </Field>
            </FieldGroup>

            <FieldGroup className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <Field label="Tên bộ đề">
                {manualBank ? (
                  <div className="flex items-center gap-2">
                    <Input
                      value={form.bank}
                      onChange={e => field('bank', e.target.value)}
                      placeholder="Tên bộ đề mới (1–64 ký tự)"
                      autoFocus
                    />
                    <Button
                      type="button"
                      size="sm"
                      variant="ghost"
                      className="shrink-0"
                      onClick={() => {
                        setManualBank(false);
                        if (!String(form.bank || '').trim()) field('bank', meta.banks[0] || 'Bộ đề mặc định');
                      }}
                    >
                      Chọn có sẵn
                    </Button>
                  </div>
                ) : (
                  /* Dùng dropdown thay vì datalist để không bị lọc mất các bộ đề khác */
                  <Select
                    value={form.bank || undefined}
                    onValueChange={value => {
                      if (value === NEW_BANK) {
                        setManualBank(true);
                        field('bank', '');
                        return;
                      }
                      field('bank', value);
                    }}
                  >
                    <SelectTrigger className="w-full" aria-label="Tên bộ đề">
                      <SelectValue placeholder="Chọn bộ đề" />
                    </SelectTrigger>
                    <SelectContent>
                      {bankOptions.map(bank => (
                        <SelectItem key={bank} value={bank}>
                          {bank}
                        </SelectItem>
                      ))}
                      <SelectItem value={NEW_BANK}>+ Tạo bộ đề mới…</SelectItem>
                    </SelectContent>
                  </Select>
                )}
              </Field>
              <Field label="Đường dẫn âm thanh (tùy chọn)">
                <Input value={form.audio} onChange={e => field('audio', e.target.value)} placeholder="https://" />
              </Field>
            </FieldGroup>

            {/* Câu hỏi nghe: đoạn văn bản này chỉ dùng để đọc to, không hiển thị lên màn hình */}
            <FieldGroup className="gap-4 rounded-lg border p-4">
              <Field label="Văn bản nghe (tùy chọn, chỉ đọc không hiển thị)">
                <Textarea
                  rows={2}
                  value={form.listen || ''}
                  onChange={e => field('listen', e.target.value)}
                  placeholder="Ví dụ: The school bus leaves at a quarter past seven."
                />
              </Field>
              <FieldDescription>
                Nếu đã nhập văn bản nghe thì không nhập đường dẫn âm thanh (chỉ chọn một). Khi phát, thiết bị sẽ đọc đoạn văn bản này và không hiện lên màn hình — đề bài vẫn ghi «Nghe và chọn đáp án đúng.», các lựa chọn vẫn ghi như bình thường. Câu hỏi nghe tiếng Anh nhớ chọn «Ngôn ngữ đọc / trả lời giọng nói» là Tiếng Anh.
              </FieldDescription>
              {form.listen ? (
                <FieldGroup className="grid grid-cols-1 gap-4 sm:grid-cols-3">
                  <Field label="Số lần được phát">
                    <ChoiceSelect
                      label="Số lần được phát"
                      value={String(form.listenTimes || '5')}
                      onChange={v => field('listenTimes', v)}
                      options={[['1', '1 lần'], ['2', '2 lần'], ['3', '3 lần'], ['4', '4 lần'], ['5', '5 lần (mặc định)']]}
                    />
                  </Field>
                  <Field label="Bắt buộc nghe trước khi trả lời">
                    <ChoiceSelect
                      label="Bắt buộc nghe trước khi trả lời"
                      value={form.listenRequired ? 'yes' : 'no'}
                      onChange={v => field('listenRequired', v === 'yes')}
                      options={[['no', 'Không giới hạn'], ['yes', 'Phải nghe xong mới được nộp']]}
                    />
                  </Field>
                  <Field label="Tốc độ đọc riêng câu này">
                    <ChoiceSelect
                      label="Tốc độ đọc riêng câu này"
                      value={String(form.listenRate ?? '') || 'default'}
                      onChange={v => field('listenRate', v === 'default' ? '' : v)}
                      options={[['default', 'Theo cài đặt đọc'], ['0.8', '0.8× Chậm'], ['0.9', '0.9×'], ['1', '1× Bình thường'], ['1.1', '1.1×'], ['1.2', '1.2× Nhanh']]}
                    />
                  </Field>
                </FieldGroup>
              ) : null}
            </FieldGroup>

            <FieldGroup className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <Field label="Ngôn ngữ đọc / trả lời giọng nói">
                <ChoiceSelect
                  label="Ngôn ngữ đọc / trả lời giọng nói"
                  value={form.language || 'system'}
                  onChange={v => field('language', v === 'system' ? '' : v)}
                  options={[['vi-VN', 'Tiếng Việt'], ['en-US', 'Tiếng Anh (Mỹ)'], ['en-GB', 'Tiếng Anh (Anh)'], ['zh-CN', 'Tiếng Trung'], ['zh-HK', 'Tiếng Quảng Đông (Hồng Kông)'], ['zh-TW', 'Tiếng Quan Thoại (Đài Loan)'], ['system', 'Theo ngôn ngữ hệ thống']]}
                />
              </Field>
              <Field label="Mức độ khó (sao)">
                <ChoiceSelect
                  label="Mức độ khó (sao)"
                  value={String(form.difficulty)}
                  onChange={v => field('difficulty', Number(v))}
                  options={[1, 2, 3, 4, 5].map(s => [String(s), '★'.repeat(s)])}
                />
              </Field>
            </FieldGroup>

            <UiField>
              <label className="text-sm font-medium">Giải thích (hỗ trợ văn bản đa dạng & công thức)</label>
              <RichStemEditor
                value={form.tip}
                onChange={v => field('tip', v)}
                placeholder="Tùy chọn, hiển thị cho trẻ sau khi trả lời đúng hoặc sai"
                rows={2}
              />
            </UiField>
          </FieldGroup>
        </div>
        <DialogFooter className="border-t px-5 py-3">
          <Button variant="outline" onClick={onClose}>Hủy</Button>
          <Button disabled={save.isPending || uploading} onClick={submit}>
            {save.isPending ? 'Đang lưu…' : 'Lưu câu hỏi'}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
