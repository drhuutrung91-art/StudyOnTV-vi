import { Download, Globe, MoreHorizontal, Plus, Sparkles, Trash2, Upload } from 'lucide-react';
import { Button } from '@/components/ui/button';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';

type Props = {
  selectedCount: number;
  totalCount: number;
  loading: boolean;
  exporting: boolean;
  bulkPausePending: boolean;
  bulkDeletePending: boolean;
  clearBankPending: boolean;
  onCreate: () => void;
  onOpenMarket: () => void;
  onOpenImport: () => void;
  onOpenAi: () => void;
  onExport: () => void;
  onPauseSelected: () => void;
  onDeleteSelected: () => void;
  onClearBank: () => void;
};

export default function BankActionsBar(props: Props) {
  return (
    <>
      <Button size="sm" onClick={props.onCreate}>
        <Plus />
        Thêm câu hỏi
      </Button>
      <Button variant="outline" size="sm" onClick={props.onOpenMarket}>
        <Globe />
        Kho bộ đề trực tuyến
      </Button>
      <Button variant="outline" size="sm" onClick={props.onOpenImport}>
        <Upload />
        Nhập Word/PDF/JSON
      </Button>
      <Button variant="outline" size="sm" onClick={props.onOpenAi}>
        <Sparkles />
        Tạo câu hỏi AI
      </Button>
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <Button variant="outline" size="icon" className="size-8" aria-label="Thêm thao tác bộ đề">
            <MoreHorizontal />
          </Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end" className="min-w-44">
          <DropdownMenuLabel>Xuất dữ liệu</DropdownMenuLabel>
          <DropdownMenuItem disabled={props.exporting} onSelect={props.onExport}>
            <Download />
            {props.exporting ? 'Đang xuất…' : 'Xuất toàn bộ câu hỏi'}
          </DropdownMenuItem>
          {props.selectedCount > 0 && (
            <>
              <DropdownMenuSeparator />
              <DropdownMenuLabel>Đã chọn {props.selectedCount} câu</DropdownMenuLabel>
              <DropdownMenuItem disabled={props.bulkPausePending} onSelect={props.onPauseSelected}>
                Tạm dừng mục đã chọn
              </DropdownMenuItem>
              <DropdownMenuItem
                variant="destructive"
                disabled={props.bulkDeletePending}
                onSelect={props.onDeleteSelected}
              >
                <Trash2 />
                Xóa mục đã chọn
              </DropdownMenuItem>
            </>
          )}
          <DropdownMenuSeparator />
          <DropdownMenuItem
            variant="destructive"
            disabled={props.loading || props.clearBankPending || !props.totalCount}
            onSelect={() => {
              if (window.confirm('Xác nhận xóa toàn bộ bộ đề (bao gồm cả câu đang tạm dừng)? Thao tác này không thể hoàn tác, bạn nên xuất sao lưu trước.')) {
                props.onClearBank();
              }
            }}
          >
            <Trash2 />
            Xóa toàn bộ bộ đề
          </DropdownMenuItem>
        </DropdownMenuContent>
      </DropdownMenu>
    </>
  );
}
