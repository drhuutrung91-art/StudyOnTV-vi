import { useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { KeyRound, LoaderCircle } from 'lucide-react';
import { toast } from 'sonner';
import { api, setToken as setSessionToken } from '@/api';
import { Button } from '@/components/ui/button';
import { Field, FieldGroup, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { SettingsCard } from './DeviceSettingsFrame';

export default function DeviceSecuritySection({ onPasswordChanged }: { onPasswordChanged: () => void }) {
  const [password, setPassword] = useState({ current: '', next: '', confirm: '' });

  const changePassword = useMutation({
    mutationFn: () =>
      api('/api/password', 'POST', { current: password.current, password: password.next }),
    onSuccess: (res: any) => {
      setPassword({ current: '', next: '', confirm: '' });
      if (res?.token) {
        setSessionToken(res.token);
        toast.success('Đã đổi mật khẩu quản trị, phiên đăng nhập trên thiết bị này đã được tự động gia hạn');
      } else {
        toast.success('Đã đổi mật khẩu quản trị, vui lòng đăng nhập lại bằng mật khẩu mới');
        onPasswordChanged();
      }
    },
    onError: (error: any) => toast.error(error.message),
  });

  function submitPassword() {
    if (password.next.length < 6 || password.next.length > 64) {
      return toast.error('Mật khẩu mới phải từ 6–64 ký tự');
    }
    if (password.next !== password.confirm) return toast.error('Mật khẩu mới nhập lại không khớp');
    changePassword.mutate();
  }

  return (
    <SettingsCard
      title="Mật khẩu quản trị"
      icon={KeyRound}
      description="Sau khi đổi, các thiết bị khác cần đăng nhập lại."
      footer={
        <Button
          disabled={changePassword.isPending || !password.current || !password.next || !password.confirm}
          onClick={submitPassword}
        >
          {changePassword.isPending ? <LoaderCircle className="animate-spin" /> : null}
          Đổi mật khẩu
        </Button>
      }
    >
      <FieldGroup className="grid gap-4 py-4 sm:grid-cols-3">
        <Field>
          <FieldLabel htmlFor="current-password">Mật khẩu hiện tại</FieldLabel>
          <Input
            id="current-password"
            type="password"
            autoComplete="current-password"
            value={password.current}
            onChange={event => setPassword({ ...password, current: event.target.value })}
          />
        </Field>
        <Field>
          <FieldLabel htmlFor="new-password">Mật khẩu mới</FieldLabel>
          <Input
            id="new-password"
            type="password"
            autoComplete="new-password"
            placeholder="6–64 ký tự"
            value={password.next}
            onChange={event => setPassword({ ...password, next: event.target.value })}
          />
        </Field>
        <Field>
          <FieldLabel htmlFor="confirm-password">Xác nhận mật khẩu mới</FieldLabel>
          <Input
            id="confirm-password"
            type="password"
            autoComplete="new-password"
            value={password.confirm}
            onChange={event => setPassword({ ...password, confirm: event.target.value })}
          />
        </Field>
      </FieldGroup>
    </SettingsCard>
  );
}
