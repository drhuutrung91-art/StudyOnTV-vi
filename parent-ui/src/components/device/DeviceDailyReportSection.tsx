import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Bell, Send } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { Accordion, AccordionContent, AccordionItem, AccordionTrigger } from '@/components/ui/accordion';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Switch } from '@/components/ui/switch';
import { SettingItem, SettingsCard } from './DeviceSettingsFrame';

const CHANNEL_OPTIONS = [
  ['auto', 'Tự động nhận diện (khuyên dùng)'],
  ['telegram', 'Telegram Bot (khuyên dùng)'],
  ['wecom', 'Bot nhóm WeCom'],
  ['feishu', 'Bot nhóm Feishu / Lark'],
  ['dingtalk', 'Bot nhóm DingTalk'],
  ['bark', 'Bark (thông báo iPhone)'],
  ['serverchan', 'ServerChan (thông báo WeChat)'],
  ['custom', 'Webhook JSON tùy chỉnh'],
] as const;

const CHANNEL_LABELS: Record<string, string> = Object.fromEntries(CHANNEL_OPTIONS);

function placeholderFor(channel: string, localOnly: boolean) {
  if (localOnly) return 'http://192.168.1.20:8123/api/webhook/study';
  switch (channel) {
    case 'telegram':
      return 'https://api.telegram.org/bot123456:ABC.../sendMessage';
    case 'wecom':
      return 'https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=...';
    case 'feishu':
      return 'https://open.feishu.cn/open-apis/bot/v2/hook/...';
    case 'dingtalk':
      return 'https://oapi.dingtalk.com/robot/send?access_token=...';
    case 'bark':
      return 'https://api.day.app/DeviceKeyCuaBan';
    case 'serverchan':
      return 'https://sctapi.ftqq.com/SCTxxx.send';
    default:
      return 'Dán địa chỉ Telegram Bot / Webhook JSON / WeCom / Feishu';
  }
}

function pad2(n: number) {
  return String(Math.max(0, Math.min(59, Math.trunc(n) || 0))).padStart(2, '0');
}

export default function DeviceDailyReportSection({
  sessionId,
  localOnly,
}: {
  sessionId: number;
  localOnly: boolean;
}) {
  const client = useQueryClient();
  const query = useQuery({
    queryKey: ['daily-report', sessionId],
    queryFn: () => api('/api/daily-report'),
  });
  const data = query.data;

  const [enabled, setEnabled] = useState(false);
  const [channel, setChannel] = useState('auto');
  const [url, setUrl] = useState('');
  const [clearUrl, setClearUrl] = useState(false);
  const [secret, setSecret] = useState('');
  const [clearSecret, setClearSecret] = useState(false);
  const [timeValue, setTimeValue] = useState('21:00');
  const [skipIfIdle, setSkipIfIdle] = useState(false);
  const [dirty, setDirty] = useState(false);
  const [preview, setPreview] = useState('');

  useEffect(() => {
    if (!data || dirty) return;
    setEnabled(!!data.enabled);
    setChannel(data.channel || 'auto');
    setTimeValue(`${pad2(Number(data.hour ?? 21))}:${pad2(Number(data.minute ?? 0))}`);
    setSkipIfIdle(!!data.skipIfIdle);
    setUrl('');
    setClearUrl(false);
    setSecret('');
    setClearSecret(false);
  }, [data, dirty]);

  const parseTime = (raw: string) => {
    const [hStr, mStr] = raw.split(':');
    const hour = Math.max(0, Math.min(23, Number.parseInt(hStr || '21', 10) || 0));
    const minute = Math.max(0, Math.min(59, Number.parseInt(mStr || '0', 10) || 0));
    return { hour, minute };
  };

  const hasEffectiveUrl = !!url.trim() || (!!data?.hasUrl && !clearUrl);
  const showTelegramChatId =
    channel === 'telegram' ||
    (channel === 'auto' &&
      (url.toLowerCase().includes('api.telegram.org') || data?.detectedChannel === 'telegram'));
  const showDingTalkSecret =
    channel === 'dingtalk' ||
    (channel === 'auto' &&
      (url.toLowerCase().includes('oapi.dingtalk.com') || data?.detectedChannel === 'dingtalk'));

  const save = useMutation({
    mutationFn: () => {
      const { hour, minute } = parseTime(timeValue);
      return api('/api/daily-report', 'PUT', {
        enabled,
        channel,
        url: url.trim(),
        clearUrl: clearUrl && !url.trim(),
        secret: secret.trim(),
        clearSecret: clearSecret && !secret.trim(),
        hour,
        minute,
        skipIfIdle,
      });
    },
    onSuccess: (result: any) => {
      client.setQueryData(['daily-report', sessionId], result);
      setUrl('');
      setClearUrl(false);
      setSecret('');
      setClearSecret(false);
      setDirty(false);
      toast.success('Đã lưu cài đặt gửi báo cáo học tập hằng ngày');
    },
    onError: (err: any) => toast.error(err?.message || 'Lưu thất bại'),
  });

  const test = useMutation({
    mutationFn: () =>
      api('/api/daily-report/test', 'POST', {
        channel,
        url: url.trim(),
        clearUrl: clearUrl && !url.trim(),
        secret: secret.trim(),
        clearSecret: clearSecret && !secret.trim(),
      }),
    onSuccess: (result: any) => {
      if (result?.ok) {
        toast.success(result.message || 'Đã gửi báo cáo học tập hôm nay');
        if (result.preview) setPreview(result.preview);
      } else {
        toast.error(result?.message || 'Gửi thử thất bại');
      }
    },
    onError: (err: any) => toast.error(err?.message || 'Gửi thử thất bại'),
  });

  const lastStatus = data?.status;
  const detectedLabel = data?.detectedChannel ? CHANNEL_LABELS[data.detectedChannel] || data.detectedChannel : '';

  return (
    <SettingsCard
      title="Gửi báo cáo học tập hằng ngày"
      icon={Bell}
      description={
        localOnly
          ? 'Bản riêng tư nội bộ chỉ hỗ trợ gửi đến Webhook trên máy hoặc trong mạng LAN (như Home Assistant / Gotify nội bộ).'
          : 'Hằng ngày tự động gửi số câu đã làm, tỷ lệ đúng và thời gian xem về Telegram Bot hoặc Webhook để theo dõi từ xa.'
      }
      footer={
        <>
          <Button
            type="button"
            variant="outline"
            disabled={test.isPending || !hasEffectiveUrl}
            onClick={() => test.mutate()}
          >
            <Send />
            {test.isPending ? 'Đang gửi…' : 'Gửi ngay báo cáo hôm nay'}
          </Button>
          <Button type="button" disabled={save.isPending} onClick={() => save.mutate()}>
            {save.isPending ? 'Đang lưu…' : 'Lưu cài đặt'}
          </Button>
        </>
      }
    >
      <SettingItem
        title="Bật gửi định kỳ hằng ngày"
        description={
          lastStatus?.lastAttemptAt ? (
            <span className="inline-flex flex-wrap items-center gap-1.5">
              <Badge variant={lastStatus.ok ? 'secondary' : 'destructive'}>
                {lastStatus.ok ? 'Lần trước thành công' : 'Lần trước thất bại'}
              </Badge>
              <span>
                {new Date(lastStatus.lastAttemptAt).toLocaleString('vi-VN', { hour12: false })} ·{' '}
                {lastStatus.message}
              </span>
            </span>
          ) : (
            'Khi TV bật và có mạng, đến giờ hẹn hằng ngày sẽ tự động gửi một lần (không gửi trùng).'
          )
        }
      >
        <Switch
          aria-label="Bật gửi báo cáo học tập hằng ngày"
          checked={enabled}
          onCheckedChange={checked => {
            setEnabled(checked);
            setDirty(true);
          }}
        />
      </SettingItem>

      <SettingItem title="Kênh gửi thông báo" description="Khi dán trực tiếp địa chỉ, thường chỉ cần chọn «Tự động nhận diện».">
        <Select
          value={channel}
          onValueChange={value => {
            setChannel(value);
            setDirty(true);
          }}
        >
          <SelectTrigger aria-label="Kênh gửi thông báo" className="w-48">
            <SelectValue />
          </SelectTrigger>
          <SelectContent>
            {CHANNEL_OPTIONS.map(([value, label]) => (
              <SelectItem key={value} value={value}>
                {label}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
      </SettingItem>

      <SettingItem
        wideControl
        title="Địa chỉ Webhook"
        description={
          data?.hasUrl && !clearUrl
            ? `Đã lưu: ${data.urlHint}${detectedLabel ? ` (${detectedLabel})` : ''}; để trống khi lưu sẽ giữ nguyên địa chỉ cũ, địa chỉ không hiển thị dạng văn bản thuần.`
            : 'Địa chỉ chỉ lưu cục bộ trên TV, không xuất dạng văn bản thuần trong tệp sao lưu.'
        }
      >
        <div className="flex w-full items-center gap-2 sm:w-80">
          <Input
            aria-label="Địa chỉ Webhook"
            type="url"
            autoComplete="off"
            spellCheck={false}
            value={url}
            onChange={e => {
              setUrl(e.target.value);
              if (e.target.value) setClearUrl(false);
              setDirty(true);
            }}
            placeholder={
              data?.hasUrl && !clearUrl ? 'Đã lưu (nhập địa chỉ mới để thay thế)' : placeholderFor(channel, localOnly)
            }
          />
          {data?.hasUrl && !clearUrl && !url && (
            <Button
              type="button"
              variant="ghost"
              size="sm"
              onClick={() => {
                setClearUrl(true);
                setEnabled(false);
                setDirty(true);
              }}
            >
              Xóa
            </Button>
          )}
        </div>
      </SettingItem>

      {showTelegramChatId && (
        <SettingItem
          wideControl
          title="Telegram Chat ID"
          description={
            data?.hasSecret && !clearSecret
              ? 'Đã lưu Chat ID (nhập ID mới nếu muốn đổi). Có thể lấy qua @userinfobot hoặc ID nhóm (-100...).'
              : 'Nhập Chat ID người nhận hoặc nhóm gia đình (lấy từ @userinfobot), ví dụ: 123456789.'
          }
        >
          <div className="flex w-full items-center gap-2 sm:w-80">
            <Input
              aria-label="Telegram Chat ID"
              type="text"
              autoComplete="off"
              spellCheck={false}
              value={secret}
              onChange={e => {
                setSecret(e.target.value);
                if (e.target.value) setClearSecret(false);
                setDirty(true);
              }}
              placeholder={data?.hasSecret && !clearSecret ? 'Đã lưu (nhập Chat ID mới để thay thế)' : 'Ví dụ: 123456789'}
            />
            {data?.hasSecret && !clearSecret && !secret && (
              <Button
                type="button"
                variant="ghost"
                size="sm"
                onClick={() => {
                  setClearSecret(true);
                  setDirty(true);
                }}
              >
                Xóa
              </Button>
            )}
          </div>
        </SettingItem>
      )}

      {showDingTalkSecret && (
        <SettingItem
          wideControl
          title="Khóa ký DingTalk (tùy chọn)"
          description={
            data?.hasSecret && !clearSecret
              ? 'Đã lưu khóa ký; nếu bot chỉ đặt từ khóa (như «Học tập» hoặc «Báo cáo») thì không cần điền.'
              : 'Nhập khóa bắt đầu bằng SEC nếu bật bảo mật «Ký tên» trên bot DingTalk; nếu chọn «Từ khóa tùy chỉnh» có thể để trống.'
          }
        >
          <div className="flex w-full items-center gap-2 sm:w-80">
            <Input
              aria-label="Khóa ký DingTalk"
              type="password"
              autoComplete="off"
              value={secret}
              onChange={e => {
                setSecret(e.target.value);
                if (e.target.value) setClearSecret(false);
                setDirty(true);
              }}
              placeholder={data?.hasSecret && !clearSecret ? 'Đã lưu (nhập khóa mới để thay thế)' : 'SEC... (tùy chọn)'}
            />
            {data?.hasSecret && !clearSecret && !secret && (
              <Button
                type="button"
                variant="ghost"
                size="sm"
                onClick={() => {
                  setClearSecret(true);
                  setDirty(true);
                }}
              >
                Xóa
              </Button>
            )}
          </div>
        </SettingItem>
      )}

      <SettingItem title="Giờ gửi hằng ngày" description="Tính theo múi giờ thiết bị; nếu lúc đó đang tắt máy, khi bật lại trong ngày sẽ tự gửi bù một lần.">
        <Input
          aria-label="Giờ gửi hằng ngày"
          type="time"
          className="w-32"
          value={timeValue}
          onChange={e => {
            if (e.target.value) {
              setTimeValue(e.target.value);
              setDirty(true);
            }
          }}
        />
      </SettingItem>

      <SettingItem title="Bỏ qua nếu không có hoạt động" description="Không gửi báo cáo trống nếu trong ngày trẻ không trả lời câu hỏi cũng không xem TV.">
        <Switch
          aria-label="Bỏ qua khi không có dữ liệu"
          checked={skipIfIdle}
          onCheckedChange={checked => {
            setSkipIfIdle(checked);
            setDirty(true);
          }}
        />
      </SettingItem>

      {preview && (
        <div className="py-3.5">
          <p className="mb-1.5 text-xs font-medium text-muted-foreground">Xem trước nội dung báo cáo vừa gửi</p>
          <pre className="overflow-x-auto whitespace-pre-wrap rounded-lg bg-muted/45 p-3 text-xs leading-5">
            {preview}
          </pre>
        </div>
      )}

      <div className="py-3.5">
        <Accordion type="single" collapsible>
          <AccordionItem value="howto">
            <AccordionTrigger>Cách lấy địa chỉ gửi thông báo</AccordionTrigger>
            <AccordionContent className="space-y-1.5 text-xs leading-5 text-muted-foreground">
              <p>
                <strong>Telegram Bot (Khuyên dùng)</strong>: Tạo bot với <code>@BotFather</code> để lấy Token, nhắn <code>/start</code> cho bot, lấy Chat ID qua <code>@userinfobot</code>, rồi dán địa chỉ <code>https://api.telegram.org/bot&lt;TOKEN&gt;/sendMessage</code> và điền Chat ID.
              </p>
              <p>
                <strong>Webhook tùy chỉnh (Zalo OA / n8n / Home Assistant)</strong>: Chọn «Webhook JSON tùy chỉnh» và dán URL nhận JSON (<code>event</code>, <code>title</code>, <code>text</code>, <code>children</code>).
              </p>
              <p>
                <strong>WeCom</strong>: Ở góc trên bên phải nhóm gia đình chọn «Thêm bot nhóm» → sao chép địa chỉ Webhook (nhận trực tiếp trong WeChat).
              </p>
              <p>
                <strong>Feishu / DingTalk</strong>: Cài đặt nhóm → Bot nhóm → Thêm bot tùy chỉnh; DingTalk có thể đặt từ khóa hoặc khóa ký.
              </p>
              <p>
                <strong>iPhone (Bark)</strong>: Cài đặt ứng dụng mã nguồn mở miễn phí Bark, sao chép liên kết dạng <code>https://api.day.app/xxx</code>.
              </p>
              <p>
                <strong>ServerChan</strong>: Quét mã WeChat đăng nhập ServerChan và sao chép địa chỉ SendKey tương ứng.
              </p>
            </AccordionContent>
          </AccordionItem>
        </Accordion>
      </div>
    </SettingsCard>
  );
}
