import { useState } from 'react';
import { CheckCircle2, Eye, EyeOff, KeyRound, LoaderCircle, Send, XCircle } from 'lucide-react';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Checkbox } from '@/components/ui/checkbox';
import { Field, FieldDescription, FieldLabel } from '@/components/ui/field';
import { InputGroup, InputGroupAddon, InputGroupButton, InputGroupInput } from '@/components/ui/input-group';
import { SectionHeading } from '@/components/ui/section-heading';
import { Separator } from '@/components/ui/separator';
import type { SyncMode, SyncScope, SyncTargetResult } from '@/peers';

const SYNC_SCOPES: { id: SyncScope; label: string; description: string }[] = [
  { id: 'config', label: 'Quy tắc học tập', description: 'Số câu hỏi, khung giờ, lớp, môn học và danh sách cho phép' },
  { id: 'questions', label: 'Câu hỏi trong bộ đề', description: 'Toàn bộ câu hỏi trên máy (có thể gộp hoặc ghi đè)' },
  { id: 'speech', label: 'Cài đặt đọc to', description: 'Tự động đọc, giọng đọc và tốc độ đọc' },
  { id: 'grading', label: 'Cấu hình AI', description: 'Mô hình và tham số chấm bài' },
];

type Props = {
  scopes: SyncScope[];
  mode: SyncMode;
  defaultPassword: string;
  selectedCount: number;
  pending: boolean;
  results: SyncTargetResult[] | null;
  onToggleScope: (scope: SyncScope) => void;
  onModeChange: (mode: SyncMode) => void;
  onDefaultPasswordChange: (value: string) => void;
  onSync: () => void;
  onFillHostPassword: (host: string) => void;
};

export default function BatchSyncSection({
  scopes,
  mode,
  defaultPassword,
  selectedCount,
  pending,
  results,
  onToggleScope,
  onModeChange,
  onDefaultPasswordChange,
  onSync,
  onFillHostPassword,
}: Props) {
  const [showDefaultPassword, setShowDefaultPassword] = useState(false);

  return (
    <section className="space-y-2.5">
      <SectionHeading
        icon={Send}
        title="Đồng bộ hàng loạt"
        description="Không ghi đè bộ đếm ngược, lịch sử học tập và mật khẩu trên thiết bị đích."
      />
      <Card className="shadow-xs">
        <CardContent className="space-y-5 pt-5">
          <div className="space-y-2.5">
            <div className="text-xs font-medium text-muted-foreground">Nội dung đồng bộ</div>
            <div className="grid gap-2.5 sm:grid-cols-2">
              {SYNC_SCOPES.map(item => {
                const checked = scopes.includes(item.id);
                return (
                  <label
                    key={item.id}
                    htmlFor={`scope-${item.id}`}
                    className={`flex cursor-pointer items-start gap-2.5 rounded-lg border p-3 transition-colors ${
                      checked ? 'border-primary/45 bg-primary/[0.03]' : 'hover:bg-accent/50'
                    }`}
                  >
                    <Checkbox
                      id={`scope-${item.id}`}
                      checked={checked}
                      onCheckedChange={() => onToggleScope(item.id)}
                      className="mt-0.5"
                    />
                    <div className="space-y-0.5">
                      <div className="text-sm font-medium leading-none">{item.label}</div>
                      <p className="text-xs leading-5 text-muted-foreground">{item.description}</p>
                    </div>
                  </label>
                );
              })}
            </div>
          </div>

          {scopes.includes('questions') && (
            <div className="space-y-2">
              <div className="text-xs font-medium text-muted-foreground">Cách đồng bộ bộ đề</div>
              <div className="grid gap-2.5 sm:grid-cols-2">
                <button
                  type="button"
                  onClick={() => onModeChange('merge')}
                  className={`rounded-lg border p-3 text-left transition-colors ${
                    mode === 'merge'
                      ? 'border-primary bg-primary/[0.04] ring-1 ring-primary/30'
                      : 'hover:bg-accent/50'
                  }`}
                >
                  <div className="flex items-center justify-between">
                    <span className="text-sm font-medium">Gộp (khuyên dùng)</span>
                    {mode === 'merge' && <Badge variant="secondary">Đã chọn</Badge>}
                  </div>
                  <p className="mt-1 text-xs text-muted-foreground">Giữ nguyên câu hỏi hiện có, chỉ bổ sung câu mới và cập nhật.</p>
                </button>
                <button
                  type="button"
                  onClick={() => onModeChange('replace')}
                  className={`rounded-lg border p-3 text-left transition-colors ${
                    mode === 'replace'
                      ? 'border-primary bg-primary/[0.04] ring-1 ring-primary/30'
                      : 'hover:bg-accent/50'
                  }`}
                >
                  <div className="flex items-center justify-between">
                    <span className="text-sm font-medium">Ghi đè</span>
                    {mode === 'replace' && <Badge variant="secondary">Đã chọn</Badge>}
                  </div>
                  <p className="mt-1 text-xs text-muted-foreground">Thay thế bộ đề trên thiết bị đích bằng bộ đề của máy này.</p>
                </button>
              </div>
            </div>
          )}

          <div className="space-y-2">
            <Field>
              <FieldLabel htmlFor="sync-default-password" className="text-xs font-medium text-muted-foreground">
                Mật khẩu quản trị thiết bị đích
              </FieldLabel>
              <InputGroup className="max-w-md">
                <InputGroupAddon>
                  <KeyRound className="size-4" />
                </InputGroupAddon>
                <InputGroupInput
                  id="sync-default-password"
                  type={showDefaultPassword ? 'text' : 'password'}
                  autoComplete="off"
                  placeholder="Nếu các thiết bị dùng chung mật khẩu thì nhập ở đây"
                  value={defaultPassword}
                  onChange={e => onDefaultPasswordChange(e.target.value)}
                />
                <InputGroupAddon align="inline-end">
                  <InputGroupButton
                    size="icon-sm"
                    aria-label={showDefaultPassword ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'}
                    onClick={() => setShowDefaultPassword(v => !v)}
                  >
                    {showDefaultPassword ? <EyeOff className="size-4" /> : <Eye className="size-4" />}
                  </InputGroupButton>
                </InputGroupAddon>
              </InputGroup>
              <FieldDescription>
                Chỉ dùng để xác thực lần này, không lưu lại; thiết bị khác mật khẩu có thể nhấn «Mật khẩu riêng» ở trên.
              </FieldDescription>
            </Field>
          </div>

          <Separator />

          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="text-xs text-muted-foreground">
              {selectedCount > 0 ? (
                <>
                  Đã chọn <span className="font-semibold text-foreground">{selectedCount}</span> thiết bị ·{' '}
                  <span className="font-semibold text-foreground">{scopes.length}</span> mục đồng bộ
                </>
              ) : (
                'Vui lòng chọn ít nhất 1 thiết bị đích ở danh sách phía trên'
              )}
            </div>
            <Button onClick={onSync} disabled={pending || selectedCount === 0 || scopes.length === 0}>
              {pending ? (
                <>
                  <LoaderCircle className="size-4 animate-spin" />
                  Đang đồng bộ…
                </>
              ) : (
                <>
                  <Send className="size-4" />
                  Đồng bộ tới thiết bị đã chọn ({selectedCount})
                </>
              )}
            </Button>
          </div>

          {results && results.length > 0 && (
            <div className="space-y-2 rounded-lg border bg-muted/20 p-3">
              <div className="text-xs font-semibold">Kết quả đồng bộ gần nhất</div>
              <div className="space-y-2">
                {results.map(res => (
                  <div
                    key={res.host}
                    className="flex flex-wrap items-start justify-between gap-2 rounded-md border bg-background px-3 py-2 text-xs"
                  >
                    <div className="flex min-w-0 items-start gap-2">
                      {res.ok ? (
                        <CheckCircle2 className="mt-0.5 size-4 shrink-0 text-emerald-600" />
                      ) : (
                        <XCircle className="mt-0.5 size-4 shrink-0 text-destructive" />
                      )}
                      <div className="min-w-0 space-y-0.5">
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="font-medium">{res.name || res.host}</span>
                          <span className="font-mono text-muted-foreground">{res.host}</span>
                        </div>
                        <p className={res.ok ? 'text-muted-foreground' : 'text-destructive'}>
                          {res.message || (res.ok ? 'Đồng bộ thành công' : 'Đồng bộ thất bại')}
                        </p>
                      </div>
                    </div>
                    {!res.ok && (
                      <Button
                        size="sm"
                        variant="ghost"
                        className="h-7 text-xs"
                        onClick={() => onFillHostPassword(res.host)}
                      >
                        <KeyRound className="size-3" />
                        Nhập mật khẩu riêng
                      </Button>
                    )}
                  </div>
                ))}
              </div>
            </div>
          )}
        </CardContent>
      </Card>
    </section>
  );
}
