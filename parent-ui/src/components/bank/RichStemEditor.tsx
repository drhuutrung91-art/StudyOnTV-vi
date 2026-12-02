import { useRef, useState } from 'react';
import { Bold, Code, Eye, Highlighter, ImagePlus, Italic, List, Pencil, Sigma, Underline } from 'lucide-react';
import { toast } from 'sonner';
import { resolveMediaUrl } from '@/api';
import { Button } from '@/components/ui/button';
import { Textarea } from '@/components/ui/textarea';
import { MathText } from './shared';

type Props = {
  value: string;
  onChange: (value: string) => void;
  placeholder?: string;
  rows?: number;
  images?: string[];
  onPasteImages?: (files: File[]) => void;
  onPickImages?: () => void;
  canAddImage?: boolean;
};

/** Khung soạn thảo văn bản đa dạng: hỗ trợ in đậm/nghiêng/gạch chân/tô sáng/danh sách/công thức, phím tắt, dán ảnh và xem trước trực tiếp */
export default function RichStemEditor({
  value,
  onChange,
  placeholder,
  rows = 4,
  images = [],
  onPasteImages,
  onPickImages,
  canAddImage = false,
}: Props) {
  const ref = useRef<HTMLTextAreaElement>(null);
  const [preview, setPreview] = useState(false);
  const [showLatexBar, setShowLatexBar] = useState(false);
  const hasLatex = /\$|\\[\[(]|\\begin\{/.test(value);

  const latexSnippets: Array<{ label: string; before: string; after: string; fallback: string; title: string }> = [
    { label: 'Cùng dòng $…$', before: '$', after: '$', fallback: 'x^2 + y^2 = z^2', title: 'Công thức LaTeX cùng dòng' },
    { label: 'Khối $$…$$', before: '\n$$\n', after: '\n$$\n', fallback: '\\frac{-b \\pm \\sqrt{b^2-4ac}}{2a}', title: 'Khối công thức căn giữa riêng' },
    { label: 'Phân số', before: '$\\frac{', after: '}{2}$', fallback: '1', title: 'Phân số \\frac{a}{b}' },
    { label: 'Căn bậc hai', before: '$\\sqrt{', after: '}$', fallback: 'x', title: 'Căn bậc hai \\sqrt{x}' },
    { label: 'Số mũ', before: '$x^{', after: '}$', fallback: '2', title: 'Lũy thừa / chỉ số trên' },
    { label: 'Chỉ số dưới', before: '$a_{', after: '}$', fallback: 'n', title: 'Chỉ số dưới' },
    { label: '×', before: '$\\times$', after: '', fallback: '', title: 'Dấu nhân \\times' },
    { label: '÷', before: '$\\div$', after: '', fallback: '', title: 'Dấu chia \\div' },
    { label: '°', before: '$90^{\\circ}$', after: '', fallback: '', title: 'Ký hiệu độ' },
    { label: 'Hệ phương trình', before: '$$\n\\begin{cases}\n', after: '\n\\end{cases}\n$$', fallback: 'x + y = 5 \\\\\nx - y = 1', title: 'Hệ phương trình' },
  ];

  function replaceRange(
    el: HTMLTextAreaElement,
    from: number,
    to: number,
    replacement: string,
    selectStart: number,
    selectEnd: number,
  ) {
    el.focus();
    try {
      if (typeof el.setRangeText === 'function') {
        el.setRangeText(replacement, from, to, 'end');
        el.setSelectionRange(selectStart, selectEnd);
        el.dispatchEvent(new Event('input', { bubbles: true }));
        if (el.value !== value) onChange(el.value);
        requestAnimationFrame(() => {
          if (document.activeElement === el) el.setSelectionRange(selectStart, selectEnd);
        });
        return;
      }
    } catch {}
    const next = value.slice(0, from) + replacement + value.slice(to);
    onChange(next);
    requestAnimationFrame(() => {
      el.focus();
      el.setSelectionRange(selectStart, selectEnd);
    });
  }

  function wrap(before: string, after: string, fallback: string) {
    const el = ref.current;
    if (!el) return;
    const start = el.selectionStart ?? value.length;
    const end = el.selectionEnd ?? value.length;
    const selected = value.slice(start, end) || fallback;
    const replacement = before + selected + after;
    const s = start + before.length;
    replaceRange(el, start, end, replacement, s, s + selected.length);
  }

  function insertLinePrefix(prefix: string) {
    const el = ref.current;
    if (!el) return;
    const start = el.selectionStart ?? value.length;
    const end = el.selectionEnd ?? value.length;
    const lineStart = start > 0 ? value.lastIndexOf('\n', start - 1) + 1 : 0;
    const lineEndIdx = value.indexOf('\n', end);
    const lineEnd = lineEndIdx < 0 ? value.length : lineEndIdx;
    const block = value.slice(lineStart, lineEnd);
    const lines = (block || 'Mục danh sách').split('\n').map(l => (l.startsWith(prefix) ? l : prefix + l));
    const replaced = lines.join('\n');
    replaceRange(el, lineStart, lineEnd, replaced, lineStart, lineStart + replaced.length);
  }

  function handleKeyDown(e: React.KeyboardEvent<HTMLTextAreaElement>) {
    if (!(e.ctrlKey || e.metaKey)) return;
    const k = e.key.toLowerCase();
    if (k === 'b') {
      e.preventDefault();
      wrap('**', '**', 'Chữ in đậm');
    } else if (k === 'i') {
      e.preventDefault();
      wrap('*', '*', 'Chữ in nghiêng');
    } else if (k === 'u') {
      e.preventDefault();
      wrap('__', '__', 'Chữ gạch chân');
    }
  }

  function handlePaste(e: React.ClipboardEvent<HTMLTextAreaElement>) {
    if (!onPasteImages) return;
    const files: File[] = [];
    for (const item of Array.from(e.clipboardData?.items || [])) {
      if (item.kind === 'file' && item.type.startsWith('image/')) {
        const file = item.getAsFile();
        if (file) files.push(file);
      }
    }
    if (!files.length) return;
    if (!canAddImage) {
      if (!e.clipboardData?.getData('text/plain')) {
        e.preventDefault();
        toast.info('Số lượng ảnh minh họa đã đạt tối đa hoặc đang tải lên');
      }
      return;
    }
    e.preventDefault();
    onPasteImages(files);
  }

  return (
    <div className="overflow-hidden rounded-md border bg-background">
      <div className="flex flex-wrap items-center gap-0.5 border-b bg-muted/40 px-1.5 py-1">
        {!preview && (
          <>
            <Button type="button" size="icon" variant="ghost" className="size-7" title="In đậm (Ctrl+B)" aria-label="In đậm" onClick={() => wrap('**', '**', 'Chữ in đậm')}>
              <Bold className="size-3.5" />
            </Button>
            <Button type="button" size="icon" variant="ghost" className="size-7" title="In nghiêng (Ctrl+I)" aria-label="In nghiêng" onClick={() => wrap('*', '*', 'Chữ in nghiêng')}>
              <Italic className="size-3.5" />
            </Button>
            <Button type="button" size="icon" variant="ghost" className="size-7" title="Gạch chân (Ctrl+U)" aria-label="Gạch chân" onClick={() => wrap('__', '__', 'Chữ gạch chân')}>
              <Underline className="size-3.5" />
            </Button>
            <Button type="button" size="icon" variant="ghost" className="size-7" title="Tô sáng" aria-label="Tô sáng" onClick={() => wrap('==', '==', 'Trọng tâm')}>
              <Highlighter className="size-3.5" />
            </Button>
            <Button type="button" size="icon" variant="ghost" className="size-7" title="Mã nội dòng" aria-label="Mã nội dòng" onClick={() => wrap('`', '`', 'code')}>
              <Code className="size-3.5" />
            </Button>
            <Button type="button" size="icon" variant="ghost" className="size-7" title="Danh sách gạch đầu dòng" aria-label="Danh sách gạch đầu dòng" onClick={() => insertLinePrefix('- ')}>
              <List className="size-3.5" />
            </Button>
            <Button
              type="button"
              size="sm"
              variant={showLatexBar ? 'secondary' : 'ghost'}
              className="h-7 gap-1 px-2 text-xs"
              title="Mẫu công thức toán LaTeX (hỗ trợ $...$ / $$...$$)"
              aria-label="Công thức toán"
              onClick={() => setShowLatexBar(v => !v)}
            >
              <Sigma className="size-3.5" />
              LaTeX
            </Button>
            {onPickImages && (
              <Button
                type="button"
                size="sm"
                variant="ghost"
                className="h-7 gap-1 px-2 text-xs"
                disabled={!canAddImage}
                title="Tải lên hoặc dán ảnh minh họa"
                onClick={onPickImages}
              >
                <ImagePlus className="size-3.5" />
                Ảnh
              </Button>
            )}
          </>
        )}
        <Button
          type="button"
          size="sm"
          variant={preview ? 'secondary' : 'ghost'}
          className="ms-auto h-7 gap-1 px-2 text-xs"
          onClick={() => setPreview(v => !v)}
        >
          {preview ? <><Pencil className="size-3.5" />Sửa</> : <><Eye className="size-3.5" />Xem trước</>}
        </Button>
      </div>
      {!preview && showLatexBar && (
        <div className="flex flex-wrap items-center gap-1 border-b bg-muted/20 px-2 py-1.5">
          {latexSnippets.map(s => (
            <Button
              key={s.label}
              type="button"
              size="sm"
              variant="outline"
              className="h-6 px-2 text-[11px]"
              title={s.title}
              onClick={() => wrap(s.before, s.after, s.fallback)}
            >
              {s.label}
            </Button>
          ))}
        </div>
      )}
      {preview ? (
        <div className="min-h-24 space-y-3 p-3 text-sm leading-6">
          {value.trim() ? (
            <MathText text={value} className="whitespace-pre-wrap" />
          ) : (
            <p className="text-muted-foreground">Chưa có nội dung</p>
          )}
          {images.length > 0 && (
            <div className="flex flex-wrap gap-2">
              {images.map((src, i) => (
                <img key={i} src={resolveMediaUrl(src)} alt={`Ảnh minh họa ${i + 1}`} className="max-h-36 rounded-md border object-contain" />
              ))}
            </div>
          )}
        </div>
      ) : (
        <>
          <Textarea
            ref={ref}
            rows={rows}
            value={value}
            placeholder={placeholder}
            onChange={e => onChange(e.target.value)}
            onKeyDown={handleKeyDown}
            onPaste={handlePaste}
            className="resize-y rounded-none border-0 shadow-none focus-visible:ring-0"
          />
          {hasLatex && (
            <div className="border-t bg-muted/20 px-3 py-2 text-xs">
              <div className="mb-1 text-[11px] font-medium text-muted-foreground">Xem trước LaTeX trực tiếp</div>
              <MathText text={value} className="whitespace-pre-wrap text-sm leading-6 text-foreground" />
            </div>
          )}
        </>
      )}
    </div>
  );
}
