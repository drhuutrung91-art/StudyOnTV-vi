import { BookX, ChartColumn, ChevronRight, Clock3, Pause, Play, Sparkles } from 'lucide-react';
import { ClearExtraPoolButton } from '@/components/ClearExtraPoolButton';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardFooter, CardHeader, CardTitle } from '@/components/ui/card';
import { Separator } from '@/components/ui/separator';

type Props = {
  sessionId: number;
  supervisionEnabled: boolean;
  config: any;
  learning: any;
  study: any;
  pending: boolean;
  onOpenUnlock: () => void;
  onOpenLock: () => void;
  onOpenCredit: () => void;
};

export default function DeviceControlCard({
  sessionId,
  supervisionEnabled,
  config,
  learning,
  study,
  pending,
  onOpenUnlock,
  onOpenLock,
  onOpenCredit,
}: Props) {
  return (
    <Card className="shadow-sm">
      <CardHeader>
        <CardTitle className="text-sm">Điều khiển thiết bị</CardTitle>
        <CardDescription>{supervisionEnabled ? 'Điều chỉnh tạm thời sẽ tự động khôi phục' : 'Truy cập nhanh quản lý học tập'}</CardDescription>
      </CardHeader>
      <CardContent className="space-y-1 px-3">
        {supervisionEnabled ? (
          <>
            <Button
              variant="ghost"
              className="h-auto w-full justify-start gap-3 px-3 py-3"
              disabled={pending}
              onClick={onOpenUnlock}
            >
              <span className="flex size-5 items-center justify-center text-muted-foreground">
                <Play className="size-4" />
              </span>
              <span className="text-start">
                <span className="block text-sm font-medium">Mở khóa tạm thời</span>
                <span className="block text-xs font-normal text-muted-foreground">Hết giờ tự động khôi phục quy tắc học</span>
              </span>
              <ChevronRight className="ms-auto" />
            </Button>
            <Button
              variant="ghost"
              className="h-auto w-full justify-start gap-3 px-3 py-3"
              disabled={pending}
              onClick={onOpenLock}
            >
              <span className="flex size-5 items-center justify-center text-muted-foreground">
                <Pause className="size-4" />
              </span>
              <span className="text-start">
                <span className="block text-sm font-medium">Tạm dừng sử dụng</span>
                <span className="block text-xs font-normal text-muted-foreground">Đặt thời lượng tạm khóa thiết bị</span>
              </span>
              <ChevronRight className="ms-auto" />
            </Button>
            <Button
              variant="ghost"
              className="h-auto w-full justify-start gap-3 px-3 py-3"
              disabled={pending}
              onClick={onOpenCredit}
            >
              <span className="flex size-5 items-center justify-center text-muted-foreground">
                <Clock3 className="size-4" />
              </span>
              <span className="text-start">
                <span className="block text-sm font-medium">Điều chỉnh thời gian còn lại</span>
                <span className="block text-xs font-normal text-muted-foreground">Thưởng thêm hoặc trừ bớt thời gian hôm nay</span>
              </span>
              <ChevronRight className="ms-auto" />
            </Button>
          </>
        ) : (
          <>
            <Button
              variant="ghost"
              className="h-auto w-full justify-start gap-3 px-3 py-3"
              onClick={() => (location.hash = '/bank')}
            >
              <span className="flex size-5 items-center justify-center text-muted-foreground">
                <Sparkles className="size-4" />
              </span>
              <span className="text-start">
                <span className="block text-sm font-medium">AI tạo đề củng cố câu sai</span>
                <span className="block text-xs font-normal text-muted-foreground">Tạo nhanh bài luyện tập nhắm vào điểm yếu</span>
              </span>
              <ChevronRight className="ms-auto" />
            </Button>
            <Button
              variant="ghost"
              className="h-auto w-full justify-start gap-3 px-3 py-3"
              onClick={() => (location.hash = '/wrong')}
            >
              <span className="flex size-5 items-center justify-center text-muted-foreground">
                <BookX className="size-4" />
              </span>
              <span className="text-start">
                <span className="block text-sm font-medium">Xem sổ câu sai</span>
                <span className="block text-xs font-normal text-muted-foreground">
                  Hiện có {study.wrongCount || 0} câu sai, có thể thêm nhanh vào danh sách luyện thêm
                </span>
              </span>
              <ChevronRight className="ms-auto" />
            </Button>
            <Button
              variant="ghost"
              className="h-auto w-full justify-start gap-3 px-3 py-3"
              onClick={() => (location.hash = '/records')}
            >
              <span className="flex size-5 items-center justify-center text-muted-foreground">
                <ChartColumn className="size-4" />
              </span>
              <span className="text-start">
                <span className="block text-sm font-medium">Xem tình hình học & đường cong ghi nhớ</span>
                <span className="block text-xs font-normal text-muted-foreground">Phân bố mức nắm vững, câu sai lặp lại và dự báo ôn tập</span>
              </span>
              <ChevronRight className="ms-auto" />
            </Button>
          </>
        )}
      </CardContent>
      <Separator />
      <CardContent className="space-y-2 py-4 text-sm">
        <div className="flex items-center justify-between gap-4">
          <span className="text-muted-foreground">Số câu mỗi lượt</span>
          <span>{config?.questionsPerRound || 0} câu</span>
        </div>
        <div className="flex items-center justify-between gap-4">
          <span className="text-muted-foreground">{supervisionEnabled ? 'Thưởng hoàn thành' : 'Phạm vi tự ôn tập'}</span>
          <span>
            {!supervisionEnabled
              ? config?.spacedScope === 'wrong_only'
                ? 'Chỉ ôn câu sai'
                : 'Tất cả câu hỏi'
              : config?.difficultyRewardEnabled
                ? 'Thưởng theo độ khó'
                : `${config?.sessionMinutes || 0} phút`}
          </span>
        </div>
        <div className="flex items-center justify-between gap-2 pt-1">
          <span className="text-muted-foreground">
            Chờ luyện thêm: <strong className="font-medium text-foreground tabular-nums">{learning.extraPool || 0}</strong> câu
          </span>
          <ClearExtraPoolButton
            sessionId={sessionId}
            count={Number(learning.extraPool) || 0}
            size="sm"
            className="h-7 px-2 text-xs"
          />
        </div>
      </CardContent>
      <CardFooter className="border-t pt-4">
        <Button variant="ghost" size="sm" onClick={() => (location.hash = '/rules')}>
          Điều chỉnh kế hoạch học
          <ChevronRight />
        </Button>
      </CardFooter>
    </Card>
  );
}
