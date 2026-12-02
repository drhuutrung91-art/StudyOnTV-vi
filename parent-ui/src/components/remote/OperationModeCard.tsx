import { BookOpen, ChartColumn, Check, Flame, GraduationCap, Repeat2 } from 'lucide-react';
import { Badge } from '@/components/ui/badge';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';

type Props = {
  supervisionEnabled: boolean;
  quickStudy: boolean;
  study: any;
  questionCount?: number;
  pending: boolean;
  onPatchConfig: (patch: Record<string, any>) => void;
};

export default function OperationModeCard({
  supervisionEnabled,
  quickStudy,
  study,
  questionCount,
  pending,
  onPatchConfig,
}: Props) {
  return (
    <Card className="gap-3 border-primary/20 bg-gradient-to-br from-primary/[0.04] via-card to-card py-4 shadow-xs">
      <CardHeader className="pb-0">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <CardTitle className="flex items-center gap-2 text-sm">
            <GraduationCap className="size-4 text-primary" />
            Chọn chế độ hoạt động
          </CardTitle>
          {Number(study.streakDays) > 0 && (
            <Badge variant="secondary" className="gap-1">
              <Flame className="size-3.5 text-amber-500" />
              Học liên tiếp {study.streakDays} ngày
            </Badge>
          )}
        </div>
        <CardDescription className="text-xs">
          Chuyển đổi nhanh bất kỳ lúc nào: chỉ dùng để ôn luyện, hoặc làm bài xong mới được xem TV.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        <div className="grid gap-2.5 sm:grid-cols-2">
          <button
            type="button"
            disabled={pending}
            onClick={() => {
              if (supervisionEnabled) onPatchConfig({ supervisionEnabled: false });
            }}
            className={`flex flex-col items-start gap-1 rounded-xl border p-3.5 text-left transition-colors ${
              !supervisionEnabled
                ? 'border-primary bg-primary/5 ring-1 ring-primary/30'
                : 'border-border/70 bg-background/60 hover:bg-muted/40'
            }`}
          >
            <div className="flex w-full items-center justify-between gap-2">
              <span className="text-sm font-semibold">📚 Chỉ học tập, không khóa màn hình</span>
              {!supervisionEnabled && (
                <Badge variant="default" className="h-5 px-1.5 text-[11px]">
                  <Check className="me-0.5 size-3" />
                  Đang bật
                </Badge>
              )}
            </div>
            <span className="text-xs leading-5 text-muted-foreground">
              Không giới hạn xem TV, trẻ có thể mở lên làm bài, học thuộc và ôn câu sai bất cứ lúc nào
            </span>
          </button>
          <button
            type="button"
            disabled={pending}
            onClick={() => {
              if (!supervisionEnabled) onPatchConfig({ supervisionEnabled: true });
            }}
            className={`flex flex-col items-start gap-1 rounded-xl border p-3.5 text-left transition-colors ${
              supervisionEnabled
                ? 'border-primary bg-primary/5 ring-1 ring-primary/30'
                : 'border-border/70 bg-background/60 hover:bg-muted/40'
            }`}
          >
            <div className="flex w-full items-center justify-between gap-2">
              <span className="text-sm font-semibold">⏳ Làm bài trước, xem TV sau</span>
              {supervisionEnabled && (
                <Badge variant="default" className="h-5 px-1.5 text-[11px]">
                  <Check className="me-0.5 size-3" />
                  Đang bật
                </Badge>
              )}
            </div>
            <span className="text-xs leading-5 text-muted-foreground">
              Trả lời đúng để tích lũy thời gian xem, hết giờ tự động hiện câu hỏi và giới hạn thời lượng hằng ngày
            </span>
          </button>
        </div>

        {!supervisionEnabled && (
          <div className="rounded-xl border border-border/70 bg-background/80 p-3.5">
            <div className="mb-2.5 flex flex-wrap items-center justify-between gap-2">
              <span className="text-xs font-semibold text-foreground">🚀 3 bước bắt đầu tăng điểm nhanh</span>
              <span className="text-xs text-muted-foreground">
                Hôm nay đã luyện {study.todayAnswered || 0} câu · Chờ ôn {study.dueCount || 0} câu ·{' '}
                <button
                  type="button"
                  className="font-medium text-primary underline-offset-4 hover:underline"
                  onClick={() => (location.hash = '/wrong')}
                >
                  {study.wrongCount || 0} câu sai
                </button>
              </span>
            </div>
            <div className="grid gap-2 sm:grid-cols-3">
              <button
                type="button"
                onClick={() => {
                  location.hash = '/bank';
                }}
                className="flex items-center justify-between gap-2 rounded-lg border border-border/60 bg-card px-3 py-2.5 text-left text-xs transition-colors hover:bg-accent"
              >
                <div>
                  <div className="font-medium">1. Nhập bộ đề hoặc AI tạo đề</div>
                  <div className="mt-0.5 text-[11px] text-muted-foreground">
                    {questionCount ? `Đã có ${questionCount} câu` : 'Tạo theo mẫu trong 10 giây'}
                  </div>
                </div>
                <BookOpen className="size-4 shrink-0 text-primary" />
              </button>
              <button
                type="button"
                disabled={pending}
                onClick={() => {
                  if (!quickStudy) {
                    onPatchConfig({
                      memorizeFirst: true,
                      spacedRepetitionEnabled: true,
                    });
                  } else {
                    location.hash = '/rules';
                  }
                }}
                className="flex items-center justify-between gap-2 rounded-lg border border-border/60 bg-card px-3 py-2.5 text-left text-xs transition-colors hover:bg-accent"
              >
                <div>
                  <div className="font-medium">2. Bật học thuộc trước & tự động ôn</div>
                  <div className="mt-0.5 text-[11px] text-muted-foreground">
                    {quickStudy ? 'Đã bật ✓' : 'Nhấn để bật ngay'}
                  </div>
                </div>
                <Repeat2 className="size-4 shrink-0 text-primary" />
              </button>
              <button
                type="button"
                onClick={() => {
                  location.hash = '/records';
                }}
                className="flex items-center justify-between gap-2 rounded-lg border border-border/60 bg-card px-3 py-2.5 text-left text-xs transition-colors hover:bg-accent"
              >
                <div>
                  <div className="font-medium">3. Theo dõi điểm yếu ở trang Tiến độ</div>
                  <div className="mt-0.5 text-[11px] text-muted-foreground">
                    Xem danh sách câu hay sai và tạo đề tương tự
                  </div>
                </div>
                <ChartColumn className="size-4 shrink-0 text-primary" />
              </button>
            </div>
          </div>
        )}
      </CardContent>
    </Card>
  );
}
