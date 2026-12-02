import {useState} from 'react';
import {useQuery,useQueryClient} from '@tanstack/react-query';
import {Users,Plus,Check,Pencil,Trash2,Lock} from 'lucide-react';
import {toast} from 'sonner';
import {Badge} from '@/components/ui/badge';
import {Button} from '@/components/ui/button';
import {Input} from '@/components/ui/input';
import {api} from './api';
import {Panel} from './RulesPage';

/**
 * Hồ sơ nhiều trẻ (#132).
 *
 * Mỗi bé có một bộ riêng: quy tắc học tập, tiến độ học / ôn tập, phần thưởng và thời lượng miễn phí, thời gian sử dụng và nhật ký phát triển.
 * Ngân hàng câu hỏi, cài đặt đọc to, cấu hình AI / chấm bài dùng chung cho cả gia đình.
 * Trên TV ở màn hình "Bắt đầu làm bài" sẽ liệt kê tất cả các bé, bé tự chọn tên để bắt đầu, không cần gọi phụ huynh chuyển giúp mỗi lần.
 */
export default function ChildrenPanel({sessionId}:{sessionId:number}){
 const client=useQueryClient();
 const query=useQuery({queryKey:['children',sessionId],queryFn:()=>api('/api/children')});
 const [adding,setAdding]=useState('');
 const [addingPin,setAddingPin]=useState('');
 const [editing,setEditing]=useState<{id:string,name:string,pin:string,hasPin:boolean}|null>(null);
 const [busy,setBusy]=useState('');
 const items:any[]=query.data?.items||[];
 const refresh=()=>{
  client.invalidateQueries({queryKey:['children',sessionId]});
  client.invalidateQueries({queryKey:['state',sessionId]});
  client.invalidateQueries({queryKey:['history',sessionId]});
  client.invalidateQueries({queryKey:['events',sessionId]});
  client.invalidateQueries({queryKey:['coverage',sessionId]});
  client.invalidateQueries({queryKey:['analytics',sessionId]});
  client.invalidateQueries({queryKey:['reviews',sessionId]});
  client.invalidateQueries({queryKey:['reviews-graded',sessionId]});
 };
 const run=async(key:string,path:string,method:'POST'|'PUT',body:any,message:string)=>{
  setBusy(key);
  try{await api(path,method,body);refresh();toast.success(message);return true;}
  catch(e:any){toast.error(e.message||'Thao tác thất bại, vui lòng thử lại');return false;}
  finally{setBusy('');}
 };

 return <Panel title="Hồ sơ trẻ" icon={Users} description="Lịch sử tách riêng theo từng bé, dùng chung ngân hàng câu hỏi và cài đặt." hint={query.isFetching?'Đang tải…':undefined}>
  {query.error&&<p role="alert" className="rounded-xl border border-destructive/30 bg-destructive/10 p-3 text-sm text-destructive">Không thể tải hồ sơ trẻ: {(query.error as any).message||'Vui lòng xác nhận thiết bị vẫn ở cùng mạng LAN'}</p>}
  <div className="divide-y divide-border/60">
   {items.map((child:any)=><div key={child.id} className="flex flex-wrap items-center gap-2 py-3.5 first:pt-0 last:pb-0">
    {editing?.id===child.id
     ? <>
        <Input aria-label="Tên bé" className="h-9 w-36" maxLength={12} value={editing.name} onChange={e=>setEditing({...editing,name:e.target.value})}/>
        <Input aria-label="Mật khẩu chuyển đổi" type="password" inputMode="numeric" autoComplete="new-password" className="h-9 w-48" maxLength={12}
         placeholder={editing.hasPin?'Mật khẩu chuyển đổi (để trống giữ nguyên)':'Mật khẩu chuyển đổi (tùy chọn)'}
         value={editing.pin} onChange={e=>setEditing({...editing,pin:e.target.value})}/>
        <Button size="sm" disabled={busy==='rename'||!editing.name.trim()} onClick={async()=>{
         const body:any={id:editing.id,name:editing.name};
         if(editing.pin.trim())body.pin=editing.pin.trim();
         if(await run('rename','/api/children','PUT',body,'Đã lưu'))setEditing(null);
        }}><Check/>Lưu</Button>
        {editing.hasPin&&<Button size="sm" variant="outline" disabled={busy==='clear-pin'} onClick={async()=>{
         if(await run('clear-pin','/api/children','PUT',{id:editing.id,name:editing.name,pin:''},'Đã xóa mật khẩu chuyển đổi'))setEditing(null);
        }}>Xóa mật khẩu</Button>}
        <Button size="sm" variant="ghost" onClick={()=>setEditing(null)}>Hủy</Button>
       </>
     : <>
        <span className="text-sm font-medium">{child.name}</span>
        {child.active&&<Badge variant="secondary">Đang sử dụng</Badge>}
        {child.hasPin&&<Badge variant="outline" className="gap-1"><Lock className="size-3"/>Đã đặt mật khẩu</Badge>}
        <div className="ms-auto flex items-center gap-1">
         {!child.active&&<Button size="sm" variant="outline" disabled={busy==='switch'} onClick={()=>run('switch','/api/children/switch','POST',{id:child.id},`Đã chuyển sang ${child.name}`)}>Chuyển sang bé này</Button>}
         <Button size="sm" variant="ghost" aria-label={`Sửa ${child.name}`} onClick={()=>setEditing({id:child.id,name:child.name,pin:'',hasPin:!!child.hasPin})}><Pencil/></Button>
         <Button size="sm" variant="ghost" aria-label={`Xóa ${child.name}`} disabled={busy==='delete'||child.id===''}
          onClick={()=>{if(confirm(`Xóa "${child.name}"? Lịch sử học tập, thời gian sử dụng và tiến độ ôn tập của bé sẽ bị xóa cùng lúc, các câu hỏi vẫn được giữ lại.`))run('delete','/api/children/delete','POST',{id:child.id},'Đã xóa');}}><Trash2/></Button>
        </div>
       </>}
   </div>)}
  </div>
  {items.length>0&&<p className="mt-3 text-xs leading-5 text-muted-foreground">Không thể xóa bé đầu tiên; có thể đặt mật khẩu để tránh chuyển nhầm.</p>}
  <div className="mt-4 flex flex-wrap items-center gap-2 border-t pt-4">
   <Input aria-label="Tên bé mới" className="h-9 w-36" maxLength={12} placeholder="Ví dụ: Minh" value={adding} onChange={e=>setAdding(e.target.value)}/>
   <Input aria-label="Mật khẩu chuyển đổi cho bé mới" type="password" inputMode="numeric" autoComplete="new-password" className="h-9 w-48" maxLength={12} placeholder="Mật khẩu chuyển đổi (tùy chọn)" value={addingPin} onChange={e=>setAddingPin(e.target.value)}/>
   <Button size="sm" disabled={busy==='add'||items.length>=8||!adding.trim()}
    onClick={async()=>{
     const body:any={name:adding};
     if(addingPin.trim())body.pin=addingPin.trim();
     if(await run('add','/api/children','POST',body,'Đã thêm')){setAdding('');setAddingPin('');}
    }}><Plus/>Thêm bé</Button>
   <span className="text-xs text-muted-foreground">Tối đa 8 bé</span>
  </div>
 </Panel>;
}
