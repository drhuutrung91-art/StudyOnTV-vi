import { LoaderCircle } from 'lucide-react';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Field, FieldDescription, FieldError, FieldGroup, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';

type Props = {
  open: boolean;
  hostInput: string;
  error: string;
  pending: boolean;
  onOpenChange: (open: boolean) => void;
  onHostChange: (value: string) => void;
  onSubmit: () => void;
};

export default function AddPeerDialog({
  open,
  hostInput,
  error,
  pending,
  onOpenChange,
  onHostChange,
  onSubmit,
}: Props) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>Thêm thiết bị</DialogTitle>
          <DialogDescription>Hỗ trợ IP mạng LAN, Tailscale/VPN hoặc tên miền.</DialogDescription>
        </DialogHeader>
        <form
          onSubmit={e => {
            e.preventDefault();
            onSubmit();
          }}
          className="space-y-4"
        >
          <FieldGroup>
            <Field>
              <FieldLabel htmlFor="manual-peer-host">Địa chỉ thiết bị</FieldLabel>
              <Input
                id="manual-peer-host"
                autoFocus
                autoComplete="off"
                autoCapitalize="none"
                spellCheck={false}
                placeholder="192.168.1.20 hoặc https://tv.example.com"
                value={hostInput}
                onChange={e => onHostChange(e.target.value)}
              />
              <FieldDescription>Cổng mặc định HTTP :8099 / HTTPS :443</FieldDescription>
              <FieldError>{error}</FieldError>
            </Field>
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              Hủy
            </Button>
            <Button type="submit" disabled={pending || !hostInput.trim()}>
              {pending ? (
                <>
                  <LoaderCircle className="size-4 animate-spin" />
                  Đang kết nối…
                </>
              ) : (
                'Kết nối & Lưu'
              )}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
