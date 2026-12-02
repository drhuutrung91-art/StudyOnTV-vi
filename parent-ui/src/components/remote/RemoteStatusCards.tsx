import type { CSSProperties } from 'react';
import {
  ArrowUpRight,
  BookOpen,
  ChartColumn,
  ChevronRight,
  ClipboardCheck,
  Clock3,
  Pause,
  RotateCcw,
  Sparkles,
} from 'lucide-react';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import {
  Card,
  CardAction,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from '@/components/ui/card';
import {
  Item,
  ItemActions,
  ItemContent,
  ItemDescription,
  ItemGroup,
  ItemMedia,
  ItemTitle,
} from '@/components/ui/item';
import { MiniWatchBars } from './RemoteWatchCharts';

type Props = {
  state: any;
  learning: any;
  study: any;
  days: any[];
  pendingCount: number;
  supervisionEnabled: boolean;
  mode?: 'unlock' | 'lock' | 'indefinite';
  untilShutdown: boolean;
  title: string;
  used: number;
  limit: number | null;
  blocked: boolean;
  unlimited: boolean;
  remaining: number;
  pending: boolean;
  onCancelOverride: () => void;
  onOpenLock: () => void;
};

export default function RemoteStatusCards({
  state,
  learning,
  study,
  days,
  pendingCount,
  supervisionEnabled,
  mode,
  untilShutdown,
  title,
  used,
  limit,
  blocked,
  unlimited,
  remaining,
  pending,
  onCancelOverride,
  onOpenLock,
}: Props) {
  return (
    <>
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
        <Card className="h-full gap-4 rounded-md border-sky-200/70 bg-sky-50/55 shadow-sm sm:col-span-2 xl:col-span-1 dark:border-sky-400/15 dark:bg-sky-400/[0.055]">
          <CardHeader>
            <CardTitle className="flex items-center gap-2 text-sm">
              <Clock3 className="size-4 text-sky-600 dark:text-sky-400" />
              {supervisionEnabled ? 'Trạng thái sử dụng thiết bị' : 'Tiến độ học tập hôm nay'}
            </CardTitle>
            <CardDescription>
              <span className={`me-2 inline-block size-2 rounded-full ${blocked ? 'bg-rose-500' : 'bg-emerald-500'}`} />
              {title}
            </CardDescription>
            <CardAction>
              <Badge variant="outline" className="bg-background/70">
                {!supervisionEnabled ? 'Tự học chủ động' : mode ? 'Đang điều khiển từ xa' : 'Đang áp dụng quy tắc'}
              </Badge>
            </CardAction>
          </CardHeader>
          <CardContent className="flex flex-1 flex-col justify-end">
            {supervisionEnabled ? (
              <>
                <p className="text-xs text-muted-foreground">
                  {unlimited
                    ? 'Trạng thái quản lý'
                    : mode === 'lock'
                      ? 'Thời gian tạm dừng còn lại'
                      : mode === 'unlock'
                        ? untilShutdown
                          ? 'Thời hạn mở khóa tạm thời'
                          : 'Thời gian mở khóa còn lại'
                        : 'Thời gian sử dụng còn lại'}
                </p>
                <div className="mt-2 flex items-end gap-2">
                  <strong className="text-3xl font-semibold tracking-tight tabular-nums">
                    {unlimited
                      ? 'Không giới hạn'
                      : untilShutdown
                        ? 'Đến khi tắt máy'
                        : learning.free && !mode
                          ? 'Tự do'
                          : blocked && !mode
                            ? 'Tạm dừng'
                            : Math.ceil(remaining / 60)}
                  </strong>
                  {!unlimited && !untilShutdown && !(!mode && (learning.free || blocked)) && (
                    <span className="pb-1 text-sm text-muted-foreground">phút</span>
                  )}
                </div>
              </>
            ) : (
              <>
                <p className="text-xs text-muted-foreground">Số câu đã luyện hôm nay</p>
                <div className="mt-2 flex items-end gap-2">
                  <strong className="text-3xl font-semibold tracking-tight tabular-nums">
                    {study.todayAnswered || 0}
                  </strong>
                  <span className="pb-1 text-sm text-muted-foreground">
                    câu
                    {study.todayAnswered > 0
                      ? ` · Đúng ${Math.round(((study.todayCorrect || 0) * 100) / study.todayAnswered)}%`
                      : ''}
                  </span>
                </div>
              </>
            )}
          </CardContent>
          <CardFooter className="border-t border-sky-200/60 pt-4 dark:border-sky-400/10">
            {supervisionEnabled ? (
              <Button
                variant="outline"
                size="sm"
                className="bg-background/75"
                disabled={pending}
                onClick={() => (mode ? onCancelOverride() : onOpenLock())}
              >
                {mode ? <RotateCcw /> : <Pause />}
                {mode ? 'Khôi phục quy tắc học' : 'Tạm dừng sử dụng'}
              </Button>
            ) : (
              <Button
                variant="outline"
                size="sm"
                className="bg-background/75"
                onClick={() => (location.hash = '/records')}
              >
                <ChartColumn />
                Xem báo cáo tiến độ học
              </Button>
            )}
          </CardFooter>
        </Card>

        <Card className="h-full gap-4 rounded-md shadow-sm">
          <CardHeader>
            <CardTitle className="flex items-center gap-2 text-sm">
              <span className="flex size-5 items-center justify-center text-muted-foreground">
                <Clock3 className="size-4" />
              </span>
              Đã dùng hôm nay
            </CardTitle>
          </CardHeader>
          <CardContent className="flex flex-1 flex-col">
            <p className="text-2xl font-semibold tracking-tight tabular-nums">
              {Number(used.toFixed(1))}
              <span className="ms-1 text-sm font-normal text-muted-foreground">phút</span>
            </p>
            <p className="mt-1 text-xs text-muted-foreground">
              {!supervisionEnabled || limit === null ? 'Không giới hạn mỗi ngày' : `Giới hạn hôm nay ${limit} phút`}
            </p>
            <div className="mt-auto h-20 pt-3">
              {days.length > 0 && <MiniWatchBars days={days} />}
            </div>
          </CardContent>
        </Card>

        <Card className="h-full gap-4 rounded-md shadow-sm">
          <CardHeader>
            <CardTitle className="flex items-center gap-2 text-sm">
              <span className="flex size-5 items-center justify-center text-muted-foreground">
                <ClipboardCheck className="size-4" />
              </span>
              Nhiệm vụ học hôm nay
            </CardTitle>
          </CardHeader>
          <CardContent className="flex flex-1 flex-col items-center justify-between gap-3">
            <p className="self-start text-2xl font-semibold tracking-tight tabular-nums">
              {learning.roundsDoneToday || 0}
              <span className="ms-1 text-sm font-normal text-muted-foreground">
                / {state.config?.roundsPerDay || 0} lượt
              </span>
            </p>
            <div
              className="dashboard-ring"
              style={
                {
                  '--completion': `${Math.min(
                    100,
                    ((learning.roundsDoneToday || 0) /
                      Math.max(1, state.config?.roundsPerDay || 1)) *
                      100,
                  )}%`,
                } as CSSProperties
              }
            >
              <div>
                <strong>
                  {Math.max(
                    0,
                    (state.config?.roundsPerDay || 0) - (learning.roundsDoneToday || 0),
                  )}
                </strong>
                <span>lượt còn lại</span>
              </div>
            </div>
          </CardContent>
        </Card>
      </div>

      <Card className="gap-0 shadow-sm">
        <CardHeader>
          <CardTitle className="text-sm">Kế hoạch hôm nay</CardTitle>
          <CardAction>
            <Button variant="ghost" size="sm" onClick={() => (location.hash = '/rules')}>
              Điều chỉnh
              <ArrowUpRight />
            </Button>
          </CardAction>
        </CardHeader>
        <CardContent className="border-t p-0">
          <ItemGroup className="grid sm:grid-cols-2 lg:grid-cols-4">
            {[
              { icon: BookOpen, label: 'Số câu mỗi lượt', value: `${state.config?.questionsPerRound || 0} câu` },
              {
                icon: Clock3,
                label: supervisionEnabled ? 'Thưởng trả lời đúng' : 'Chế độ ghi nhớ',
                value: !supervisionEnabled
                  ? state.config?.memorizeFirst
                    ? 'Học thuộc trước khi làm'
                    : 'Thẻ ghi nhớ + Vượt ải'
                  : state.config?.difficultyRewardEnabled
                    ? 'Thưởng theo mức sao'
                    : `${state.config?.sessionMinutes || 0} phút`,
              },
              {
                icon: ClipboardCheck,
                label: 'Chờ chấm bài',
                value: `${pendingCount} bài`,
                href: '/grading',
              },
              {
                icon: Sparkles,
                label: supervisionEnabled ? 'Chờ luyện thêm' : 'Câu sai cần khắc phục',
                value: `${supervisionEnabled ? learning.extraPool || 0 : study.wrongCount || 0} câu`,
                href: '/wrong',
              },
            ].map(item => (
              <Item
                key={item.label}
                size="sm"
                className="rounded-none border-b px-4 py-3 last:border-b-0 sm:border-e sm:last:border-e-0 lg:border-b-0"
              >
                <ItemMedia variant="icon">
                  <item.icon />
                </ItemMedia>
                <ItemContent className="min-w-0 gap-0.5">
                  <ItemDescription>{item.label}</ItemDescription>
                  <ItemTitle className="truncate">{item.value}</ItemTitle>
                </ItemContent>
                {item.href && (
                  <ItemActions>
                    <Button
                      variant="ghost"
                      size="icon"
                      className="size-8"
                      aria-label={`Xem ${item.label}`}
                      onClick={() => (location.hash = item.href!)}
                    >
                      <ChevronRight />
                    </Button>
                  </ItemActions>
                )}
              </Item>
            ))}
          </ItemGroup>
        </CardContent>
      </Card>

      {pendingCount > 0 && (
        <Alert className="border-amber-200 bg-amber-50/55 dark:border-amber-400/20 dark:bg-amber-400/[0.055]">
          <ClipboardCheck className="text-amber-700 dark:text-amber-300" />
          <AlertDescription className="flex flex-wrap items-center gap-3">
            <span className="font-medium">Có {pendingCount} bài tập đang chờ chấm</span>
            <Button
              size="sm"
              variant="outline"
              className="ms-auto bg-background/70"
              onClick={() => (location.hash = '/grading')}
            >
              Đi chấm bài
            </Button>
          </AlertDescription>
        </Alert>
      )}
      {!state?.questions && (
        <Alert className="border-amber-200 bg-amber-50/55 dark:border-amber-400/20 dark:bg-amber-400/[0.055]">
          <BookOpen className="text-amber-700 dark:text-amber-300" />
          <AlertDescription className="flex flex-wrap items-center gap-3">
            <span className="font-medium">Bộ đề chưa có câu hỏi nào</span>
            <Button
              size="sm"
              variant="outline"
              className="ms-auto bg-background/70"
              onClick={() => (location.hash = '/bank')}
            >
              Thêm câu hỏi
            </Button>
          </AlertDescription>
        </Alert>
      )}
    </>
  );
}
