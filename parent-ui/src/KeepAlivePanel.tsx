import {useMutation,useQuery,useQueryClient} from '@tanstack/react-query';
import {ShieldCheck,RefreshCw,Copy,CircleCheck,CircleAlert,CircleHelp,Settings} from 'lucide-react';
import {toast} from 'sonner';
import {Button} from '@/components/ui/button';
import {Switch} from '@/components/ui/switch';
import {api} from './api';
import {copyText} from './lib/clipboard';
import {Panel,Row} from './RulesPage';
import {keepAliveChecks,keepAliveSummary,brandTip,debugStatus,debugText,type CheckLevel} from './keepalive';

const VIA:Record<string,string>={boot:'Tín hiệu khởi động',accessibility:'Dịch vụ trợ năng',job:'Tác vụ định kỳ hệ thống',update:'Cập nhật ứng dụng',app:'Mở ứng dụng'};
const LEVEL:Record<CheckLevel,{icon:any,label:string,className:string}> = {
 ok:{icon:CircleCheck,label:'Bình thường',className:'text-green-600 dark:text-green-400'},
 warn:{icon:CircleAlert,label:'Cần xử lý',className:'text-amber-600 dark:text-amber-400'},
 unknown:{icon:CircleHelp,label:'Chờ xác nhận',className:'text-muted-foreground'}
};
const BANNER:Record<CheckLevel,string> = {
 ok:'border-green-600/30 bg-green-600/10 text-green-700 dark:text-green-400',
 warn:'border-amber-600/30 bg-amber-600/10 text-amber-700 dark:text-amber-400',
 unknown:'border-border bg-secondary/50 text-muted-foreground'
};

function uptime(minutes:number){
 if(!Number.isFinite(minutes)||minutes<0)return 'Không rõ';
 const hours=Math.floor(minutes/60),rest=Math.round(minutes%60);
 return hours?`${hours} giờ ${rest} phút`:`${rest} phút`;
}

function selfCheckText(device:any){
 const lines=[`Học Trước Xem Sau · Tự kiểm tra duy trì chạy nền`,`Thiết bị: ${device.name||'Chưa đặt tên'} (${device.flavor==='tv'?'Bản TV':'Bản điện thoại / máy tính bảng'} v${device.version})`];
 if(device.keepalive)lines.push(`Mẫu máy: ${[device.keepalive.manufacturer,device.keepalive.model].filter(Boolean).join(' ')||'Không rõ'} · Android ${device.keepalive.android||'Không rõ'}`);
 lines.push(`Kết quả kiểm tra: ${keepAliveSummary(device).text}`);
 for(const check of keepAliveChecks(device))lines.push(`- ${check.title}: ${check.detail}`);
 lines.push(debugText(device));
 if(device.monitor?.lastError)lines.push(`Lỗi bật cửa sổ gần nhất: ${device.monitor.lastError}`);
 return lines.join('\n');
}

export default function KeepAlivePanel({sessionId}:{sessionId:number}){
 const qc=useQueryClient();
 const device=useQuery({queryKey:['device',sessionId],queryFn:()=>api('/api/device'),refetchInterval:5000});
 const adbHeal=useMutation({
  mutationFn:(enabled:boolean)=>api('/api/device/adb-heal','PUT',{enabled}),
  onSuccess:()=>{qc.invalidateQueries({queryKey:['device',sessionId]});toast.success('Đã cập nhật cài đặt tự khôi phục ADB mạng');},
  onError:(e:any)=>toast.error(e?.message||'Không thể lưu cài đặt')
 });
 const data=device.data;
 const checks=keepAliveChecks(data);
 const summary=keepAliveSummary(data);
 const debug=debugStatus(data);
 const LevelIcon=LEVEL[summary.level].icon;
 const autostart=data?.autostart;
 const openSystemSettings=async()=>{
  try{
   const result=await api('/api/system-settings','POST',{});
   if(result?.ok===false)toast.error('Thiết bị này không có trang cài đặt hệ thống có thể mở');
   else toast.success('Đã mở cài đặt hệ thống trên thiết bị');
  }catch(e:any){toast.error(e.message||'Không thể mở cài đặt hệ thống');}
 };
 const copy=async()=>{
  if(!data)return;
  const result=await copyText(selfCheckText(data));
  if(result==='ok')toast.success('Đã sao chép thông tin tự kiểm tra, có thể gửi cho nhà phát triển');
  else toast.error('Sao chép thất bại, vui lòng chọn chữ và sao chép thủ công');
 };

 return <Panel title="Tự kiểm tra chạy nền" icon={ShieldCheck} description="Kiểm tra chạy nền và tự khôi phục sau khởi động lại; làm mới mỗi 5 giây" hint={device.isFetching?'Đang kiểm tra…':undefined}>
  {device.error&&<p role="alert" className="rounded-xl border border-destructive/30 bg-destructive/10 p-3 text-sm text-destructive">Không thể đọc trạng thái thiết bị: {(device.error as any).message||'Vui lòng xác nhận thiết bị vẫn ở cùng mạng LAN'}</p>}
  {!data&&device.isLoading&&<p className="text-sm text-muted-foreground py-3">Đang đọc trạng thái thiết bị…</p>}
  {data&&!data.keepalive&&<p className="rounded-xl border bg-secondary/40 p-3 text-sm text-muted-foreground">Phiên bản ứng dụng trên thiết bị hiện tại chưa hỗ trợ mục tự kiểm tra này. Vui lòng cập nhật ứng dụng trên thiết bị được quản lý trước.</p>}

  {data?.keepalive&&<>
   <div role="status" className={`flex items-start gap-3 rounded-xl border p-4 mb-2 ${BANNER[summary.level]}`}>
    <LevelIcon className="size-5 shrink-0 mt-0.5"/>
    <div className="min-w-0">
     <div className="font-semibold text-sm">{summary.text}</div>
     <p className="mt-1 text-xs leading-5 opacity-90">{summary.level==='ok'?'Mọi mục duy trì chạy nền và tự khởi động đều bình thường.':summary.level==='warn'?'Xử lý theo gợi ý bên dưới rồi bấm "Kiểm tra lại".':'Khởi động lại thiết bị một lần để xác nhận tự khởi động.'}</p>
    </div>
   </div>

   {checks.map(check=>{
    const style=LEVEL[check.level],Icon=style.icon;
    return <Row key={check.id} title={check.title} note={check.detail}>
     <span className={`inline-flex shrink-0 whitespace-nowrap items-center gap-1.5 text-sm ${style.className}`}><Icon className="size-4 shrink-0"/>{style.label}</span>
    </Row>;
   })}

   <div className="rounded-xl border bg-secondary/30 p-4 mt-4">
    <h4 className="text-sm font-medium">Trạng thái gỡ lỗi</h4>
    <p className="mt-1 text-xs leading-5 text-muted-foreground">Công tắc gỡ lỗi hệ thống, không ảnh hưởng việc quản lý học tập.</p>
    <dl className="mt-3 grid gap-x-6 gap-y-2 text-sm sm:grid-cols-2">
     <div className="flex justify-between gap-3"><dt className="text-muted-foreground">Tùy chọn nhà phát triển</dt><dd>{debug.developer?'Đã bật':'Chưa bật'}</dd></div>
     <div className="flex justify-between gap-3"><dt className="text-muted-foreground">Gỡ lỗi USB</dt><dd>{debug.usb?'Đã bật':'Chưa bật'}</dd></div>
    </dl>
    {data.flavor==='tv'&&<div className="mt-3 flex items-center justify-between gap-3 border-t pt-3">
     <div className="min-w-0">
      <div className="text-sm font-medium">Tự khôi phục ADB mạng khi khởi động</div>
      <p className="mt-0.5 text-xs leading-5 text-muted-foreground">Tự động bật lại gỡ lỗi mạng và tắt giới hạn hết hạn 7 ngày trên TV Xiaomi/Redmi (cần quyền WRITE_SECURE_SETTINGS).</p>
     </div>
     <Switch checked={!!data.keepalive.autoHealAdb} disabled={adbHeal.isPending} onCheckedChange={enabled=>adbHeal.mutate(enabled)} aria-label="Tự khôi phục ADB mạng khi khởi động"/>
    </div>}
   </div>

   {autostart&&<div className="rounded-xl border bg-secondary/30 p-4 mt-4">
    <h4 className="text-sm font-medium">Kết quả tự khởi động lại</h4>
    <dl className="mt-3 grid gap-x-6 gap-y-2 text-sm sm:grid-cols-2">
     <div className="flex justify-between gap-3"><dt className="text-muted-foreground">Tín hiệu khởi động</dt><dd>{!autostart.known?'Không thể xác định':autostart.bootBroadcast?'Đã nhận':'Chưa nhận'}</dd></div>
     <div className="flex justify-between gap-3"><dt className="text-muted-foreground">Cách khởi chạy</dt><dd>{autostart.via?(VIA[autostart.via]||autostart.via):'Chưa ghi nhận'}</dd></div>
     <div className="flex justify-between gap-3"><dt className="text-muted-foreground">Thời gian khởi chạy</dt><dd>{Number(autostart.startedAfterSeconds)>=0?`${Math.round(Number(autostart.startedAfterSeconds))} giây`:'Chưa ghi nhận'}</dd></div>
     <div className="flex justify-between gap-3"><dt className="text-muted-foreground">Thời gian chạy lần này</dt><dd>{uptime(Number(autostart.uptimeMinutes))}</dd></div>
    </dl>
    {autostart.pending&&<p className="mt-3 rounded-lg bg-amber-600/10 px-3 py-2 text-xs leading-5 text-amber-700 dark:text-amber-400">Vui lòng khởi động lại thiết bị một lần, sau khi bật máy quay lại trang này để xem kết quả.</p>}
    {!autostart.known&&<p className="mt-3 text-xs leading-5 text-muted-foreground">Thiết bị không hỗ trợ đếm số lần khởi động, khuyên dùng bật trợ năng dự phòng.</p>}
   </div>}

   <div className="rounded-xl border border-amber-600/25 bg-amber-600/5 p-4 mt-4">
    <h4 className="text-sm font-medium">Hướng dẫn tự khởi động theo hãng</h4>
    <p className="mt-2 text-sm leading-6 text-muted-foreground">{brandTip(data)}</p>
    <p className="mt-2 text-xs leading-5 text-muted-foreground">Sau khi sửa, bấm "Kiểm tra lại" (có thể trễ vài giây).</p>
   </div>

   {!!data.monitor?.lastError&&<Row title="Lỗi bật cửa sổ gần nhất" note={data.monitor.lastError}><span className="text-xs text-muted-foreground">Có thể gửi kèm thông tin tự kiểm tra để phản hồi</span></Row>}

   <div className="flex flex-wrap gap-2 pt-4">
    <Button variant="outline" onClick={()=>device.refetch()} disabled={device.isFetching}><RefreshCw className={device.isFetching?'animate-spin':''}/>{device.isFetching?'Đang kiểm tra…':'Kiểm tra lại'}</Button>
    <Button variant="ghost" onClick={copy}><Copy/>Sao chép thông tin</Button>
    <Button variant="ghost" onClick={openSystemSettings}><Settings/>Mở cài đặt hệ thống</Button>
   </div>
   {data.keepalive&&<p className="mt-3 text-xs leading-5 text-muted-foreground">Thông tin thiết bị: {[data.keepalive.manufacturer,data.keepalive.model].filter(Boolean).join(' ')||'Không rõ mẫu'} · Android {data.keepalive.android||'Không rõ'} · Ứng dụng v{data.version}</p>}
  </>}
 </Panel>;
}