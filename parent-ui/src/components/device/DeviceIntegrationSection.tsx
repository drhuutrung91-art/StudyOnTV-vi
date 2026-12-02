import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Copy, RadioTower } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { copyText } from '@/lib/clipboard';
import { Accordion, AccordionContent, AccordionItem, AccordionTrigger } from '@/components/ui/accordion';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Field, FieldLabel } from '@/components/ui/field';
import { Switch } from '@/components/ui/switch';
import { Textarea } from '@/components/ui/textarea';
import { SettingItem, SettingsCard } from './DeviceSettingsFrame';

export default function DeviceIntegrationSection({
  sessionId,
  deviceData,
}: {
  sessionId: number;
  deviceData: any;
}) {
  const client = useQueryClient();
  const integration = useQuery({
    queryKey: ['integration', sessionId],
    queryFn: () => api('/api/integration'),
  });
  const [scope, setScope] = useState({ read: true, control: false });
  const [issued, setIssued] = useState('');

  useEffect(() => {
    if (integration.data) {
      setScope({ read: !!integration.data.read, control: !!integration.data.control });
    }
  }, [integration.data?.read, integration.data?.control, integration.data?.hasToken]);

  const issue = useMutation({
    mutationFn: () => api('/api/integration', 'POST', scope),
    onSuccess: (result: any) => {
      setIssued(result.token);
      client.setQueryData(['integration', sessionId], result.integration);
      toast.success('Đã tạo mã tích hợp');
    },
    onError: (error: any) => toast.error(error.message),
  });
  const patch = useMutation({
    mutationFn: (body: any) => api('/api/integration', 'PUT', body),
    onSuccess: (result: any) => {
      client.setQueryData(['integration', sessionId], result);
      toast.success('Đã lưu');
    },
    onError: (error: any) => {
      if (integration.data) {
        setScope({ read: !!integration.data.read, control: !!integration.data.control });
      }
      toast.error(error.message);
    },
  });
  const revoke = useMutation({
    mutationFn: () => api('/api/integration', 'DELETE'),
    onSuccess: (result: any) => {
      client.setQueryData(['integration', sessionId], result);
      setIssued('');
      toast.success('Đã thu hồi mã tích hợp');
    },
    onError: (error: any) => toast.error(error.message),
  });

  const copy = async (value: string) => {
    const result = await copyText(value);
    if (result === 'ok') toast.success('Đã sao chép');
    else toast.error('Sao chép thất bại, vui lòng bôi đen văn bản để sao chép thủ công');
  };

  const integrationBase = `http://${deviceData?.ip || 'IP-thiet-bi'}:${deviceData?.port || 8099}`;
  const displayToken = issued || '<Mã tích hợp>';
  const stateCurl = `curl "${integrationBase}/api/state" -H "Authorization: Bearer ${displayToken}"`;
  const unlockCurl = `curl -X POST "${integrationBase}/api/remote" -H "Authorization: Bearer ${displayToken}" -H "Content-Type: application/json" -d '{"action":"unlock","minutes":30}'`;
  const haYaml = `sensor:\n  - platform: rest\n    name: Học Trước Xem Sau\n    resource: ${integrationBase}/api/state\n    headers:\n      Authorization: Bearer <Mã tích hợp>\n    value_template: "{{ value_json.learning.remainingSeconds }}"\n    json_attributes:\n      - learning\n      - today\n    scan_interval: 60`;

  return (
    <>
      <SettingsCard
        title="Nhà thông minh"
        icon={RadioTower}
        description="Dùng cho Home Assistant và các hệ thống tương tự, có thể thu hồi bất kỳ lúc nào."
      >
        <SettingItem title="Bật API tích hợp" description="Chỉ chấp nhận yêu cầu trong cùng mạng LAN.">
          <Switch
            aria-label="Bật API nhà thông minh"
            checked={!!integration.data?.enabled}
            onCheckedChange={enabled => patch.mutate({ enabled })}
          />
        </SettingItem>
        <SettingItem
          title="Mã tích hợp"
          description={
            integration.data?.hasToken
              ? `${integration.data.hint} · Tạo lúc ${new Date(integration.data.createdAt).toLocaleString('vi-VN', { hour12: false })}`
              : 'Chưa tạo. Mã chỉ hiển thị một lần duy nhất khi tạo.'
          }
        >
          <Button
            variant="outline"
            onClick={() => issue.mutate()}
            disabled={issue.isPending || (!scope.read && !scope.control)}
          >
            {integration.data?.hasToken ? 'Tạo lại' : 'Tạo mã'}
          </Button>
          {integration.data?.hasToken && (
            <Button
              variant="ghost"
              onClick={() => {
                if (window.confirm('Sau khi thu hồi, các hệ thống đang dùng mã này sẽ ngắt kết nối ngay lập tức. Bạn chắc chắn chứ?')) revoke.mutate();
              }}
              disabled={revoke.isPending}
            >
              Thu hồi
            </Button>
          )}
        </SettingItem>
        <SettingItem title="Quyền hạn" description="Chỉ đọc: xem trạng thái; Điều khiển: mở khóa hoặc tạm dừng.">
          <div className="grid w-full gap-3 sm:w-auto sm:grid-cols-2">
            <Field orientation="horizontal" className="w-auto">
              <Checkbox
                id="integration-read"
                checked={scope.read}
                onCheckedChange={read => {
                  if (!read && !scope.control) return toast.error('Cần giữ lại ít nhất một quyền');
                  setScope({ ...scope, read: !!read });
                  patch.mutate({ read: !!read });
                }}
              />
              <FieldLabel htmlFor="integration-read" className="font-normal">
                Chỉ đọc
              </FieldLabel>
            </Field>
            <Field orientation="horizontal" className="w-auto">
              <Checkbox
                id="integration-control"
                checked={scope.control}
                onCheckedChange={control => {
                  if (!control && !scope.read) return toast.error('Cần giữ lại ít nhất một quyền');
                  setScope({ ...scope, control: !!control });
                  patch.mutate({ control: !!control });
                }}
              />
              <FieldLabel htmlFor="integration-control" className="font-normal">
                Điều khiển
              </FieldLabel>
            </Field>
          </div>
        </SettingItem>
        <div className="py-3.5">
          <Accordion type="single" collapsible>
            <AccordionItem value="examples">
              <AccordionTrigger>Ví dụ API & Cấu hình Home Assistant</AccordionTrigger>
              <AccordionContent className="space-y-4">
                {[
                  ['Đọc trạng thái', stateCurl],
                  ['Mở khóa tạm thời 30 phút', unlockCurl],
                  ['Home Assistant REST sensor', haYaml],
                ].map(([label, value]) => (
                  <div key={label} className="space-y-2">
                    <div className="flex items-center justify-between gap-3">
                      <span className="text-xs font-medium">{label}</span>
                      <Button size="sm" variant="ghost" onClick={() => copy(value)}>
                        <Copy />
                        Sao chép
                      </Button>
                    </div>
                    <pre className="overflow-x-auto rounded-lg bg-muted/45 p-3 text-xs">{value}</pre>
                  </div>
                ))}
                <p className="text-xs leading-5 text-muted-foreground">
                  Chỉ mở trong cùng mạng LAN, không mở port ra ngoài Internet.
                </p>
              </AccordionContent>
            </AccordionItem>
          </Accordion>
        </div>
      </SettingsCard>

      <Dialog
        open={!!issued}
        onOpenChange={open => {
          if (!open) setIssued('');
        }}
      >
        <DialogContent>
          <DialogHeader>
            <DialogTitle>Sao chép mã tích hợp</DialogTitle>
            <DialogDescription>Mã chỉ hiển thị lần này, hãy lưu vào trình quản lý mật khẩu.</DialogDescription>
          </DialogHeader>
          <Textarea
            aria-label="Mã tích hợp"
            className="min-h-20 break-all font-mono text-xs"
            readOnly
            value={issued}
          />
          <DialogFooter>
            <Button variant="outline" onClick={() => setIssued('')}>
              Đã lưu
            </Button>
            <Button onClick={() => copy(issued)}>
              <Copy />
              Sao chép mã
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  );
}
