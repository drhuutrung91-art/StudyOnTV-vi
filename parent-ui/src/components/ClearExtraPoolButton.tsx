import { useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { LoaderCircle, Trash2 } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from '@/components/ui/dialog';

export function ClearExtraPoolButton({
  sessionId,
  count,
  size = 'sm',
  variant = 'outline',
  className,
  onCleared,
}: {
  sessionId: number;
  count: number;
  size?: 'sm' | 'default' | 'lg';
  variant?: 'outline' | 'destructive' | 'ghost' | 'secondary';
  className?: string;
  onCleared?: () => void;
}) {
  const client = useQueryClient();
  const [open, setOpen] = useState(false);

  const clear = useMutation({
    mutationFn: () => api('/api/extra-pool/clear', 'POST', {}),
    onSuccess: (res: any) => {
      if (res?.learning) {
        client.setQueryData(['state', sessionId], (old: any) =>
          old ? { ...old, learning: res.learning } : old,
        );
      }
      client.invalidateQueries({ queryKey: ['state', sessionId] });
      client.invalidateQueries({ queryKey: ['wrong-questions', sessionId] });
      setOpen(false);
      const cleared = Number(res?.cleared ?? count) || 0;
      toast.success(cleared > 0 ? `Đã xóa danh sách luyện thêm (gỡ ${cleared} câu)` : 'Đã xóa danh sách luyện thêm');
      onCleared?.();
    },
    onError: (error: any) => toast.error(error?.message || 'Xóa danh sách luyện thêm thất bại'),
  });

  if (count <= 0) {
    return (
      <Button
        type="button"
        size={size}
        variant={variant}
        disabled
        className={className}
      >
        <Trash2 />
        Danh sách luyện thêm trống
      </Button>
    );
  }

  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild>
        <Button
          type="button"
          size={size}
          variant={variant}
          disabled={clear.isPending}
          className={className}
        >
          {clear.isPending ? <LoaderCircle className="animate-spin" /> : <Trash2 />}
          Xóa danh sách luyện thêm
        </Button>
      </DialogTrigger>
      <DialogContent className="max-w-md">
        <DialogHeader>
          <DialogTitle>Xác nhận xóa danh sách luyện thêm?</DialogTitle>
          <DialogDescription>
            Hiện có {count} câu đang chờ luyện thêm. Sau khi xóa, số câu chờ và hàng đợi luyện thêm sẽ về 0, nhưng bộ đề gốc và lịch sử câu sai sẽ không bị xóa.
          </DialogDescription>
        </DialogHeader>
        <DialogFooter>
          <Button
            type="button"
            variant="outline"
            disabled={clear.isPending}
            onClick={() => setOpen(false)}
          >
            Hủy
          </Button>
          <Button
            type="button"
            variant="destructive"
            disabled={clear.isPending}
            onClick={() => clear.mutate()}
          >
            {clear.isPending ? <LoaderCircle className="animate-spin" /> : null}
            Xác nhận xóa
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
