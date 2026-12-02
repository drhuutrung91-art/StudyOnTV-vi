import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Bot, Settings2 } from 'lucide-react';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import {
  Card,
  CardContent,
} from '@/components/ui/card';
import {
  Item,
  ItemActions,
  ItemContent,
  ItemDescription,
  ItemGroup,
  ItemTitle,
} from '@/components/ui/item';
import { SectionHeading } from '@/components/ui/section-heading';
import { api } from './api';
import { builtinProviders } from './ai-providers';
import AiConfig from './AiConfig';

export default function AiSettings({ sessionId }: { sessionId: number }) {
  const [open, setOpen] = useState(false);
  const settings = useQuery({ queryKey: ['grading', sessionId], queryFn: () => api('/api/grading') });
  const data = settings.data;
  const ready = !!(
    data?.endpoint &&
    data?.model &&
    (data?.hasKey || data?.provider === 'ollama' || data?.provider === 'custom')
  );

  return (
    <>
      <section className="space-y-2">
        <SectionHeading
          icon={Bot}
          title="API mô hình"
          description="Dùng chung cho chấm bài và tạo đề"
          action={<Badge variant={ready ? 'secondary' : 'outline'}>{ready ? 'Đã cấu hình' : 'Chưa cấu hình'}</Badge>}
        />
      <Card className="gap-0 overflow-hidden py-0 shadow-xs">
        <CardContent className="px-4 sm:px-5">
          <ItemGroup className="divide-y divide-border/60">
            <Item size="sm" className="rounded-none px-0 py-4">
              <ItemContent>
                <ItemTitle>Trạng thái hiện tại</ItemTitle>
                <ItemDescription className="text-xs">
                  {data?.hasKey
                    ? 'API Key đã được lưu trên thiết bị này.'
                    : data?.provider === 'ollama'
                      ? 'Mô hình mạng LAN cục bộ (không cần API Key).'
                      : 'Chưa lưu API Key.'}
                </ItemDescription>
              </ItemContent>
            </Item>
            <Item size="sm" className="rounded-none px-0 py-4">
              <ItemContent>
                <ItemTitle>Nhà cung cấp / Mô hình</ItemTitle>
                <ItemDescription className="line-clamp-none text-xs">
                  {data?.model
                    ? `${builtinProviders.find(p => p.id === data.provider)?.name || data.provider || 'Tùy chỉnh'} · ${data.model}${data.vision ? ' · Hỗ trợ ảnh viết tay' : ''}`
                    : 'DeepSeek, Qwen, Zhipu, Kimi, Doubao hoặc Ollama'}
                </ItemDescription>
              </ItemContent>
              <ItemActions>
                <Button variant="outline" onClick={() => setOpen(true)}>
                  <Settings2 />
                  Cấu hình
                </Button>
              </ItemActions>
            </Item>
          </ItemGroup>
        </CardContent>
      </Card>
      </section>
      {open && <AiConfig sessionId={sessionId} onClose={() => setOpen(false)} />}
    </>
  );
}
