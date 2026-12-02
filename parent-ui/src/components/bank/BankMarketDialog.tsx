import {useState} from 'react';
import {useMutation,useQuery,useQueryClient} from '@tanstack/react-query';
import {Globe,RefreshCw,X} from 'lucide-react';
import {toast} from 'sonner';
import {Alert,AlertDescription} from '@/components/ui/alert';
import {Badge} from '@/components/ui/badge';
import {Button} from '@/components/ui/button';
import {Dialog,DialogClose,DialogContent,DialogHeader,DialogTitle} from '@/components/ui/dialog';
import {FieldGroup} from '@/components/ui/field';
import {Input} from '@/components/ui/input';
import {api} from '@/api';
import {normalizeBank} from '@/question-import';
import {Count} from './shared';

/** Kho bộ đề trực tuyến: đọc chỉ mục bộ đề chia sẻ, nhấn để tải và nhập vào bộ đề trên máy */
export default function BankMarketDialog({open,onOpenChange,sessionId}:{
 open:boolean;
 onOpenChange:(open:boolean)=>void;
 sessionId:number;
}){
 const client=useQueryClient();
 const [sourceUrl,setSourceUrl]=useState('');
 const [addingBank,setAddingBank]=useState('');
 const [addedBanks,setAddedBanks]=useState<string[]>([]);
 // Chỉ tải chỉ mục một lần khi mở hộp thoại, tránh làm chậm trang Bộ đề
 const market=useQuery({queryKey:['market',sessionId],queryFn:()=>api('/api/banks/market','GET',undefined,30000),enabled:open,staleTime:5*60*1000,retry:false});
 const sourceAdd=useMutation({mutationFn:(payload:any)=>api('/api/banks/sources','POST',payload),onSuccess:()=>{setSourceUrl('');client.invalidateQueries({queryKey:['market',sessionId]});toast.success('Đã thêm nguồn bộ đề trực tuyến');},onError:(e:any)=>toast.error(e.message)});
 const sourceRemove=useMutation({mutationFn:(url:string)=>api('/api/banks/sources','DELETE',{url}),onSuccess:()=>{client.invalidateQueries({queryKey:['market',sessionId]});toast.success('Đã gỡ nguồn bộ đề trực tuyến');},onError:(e:any)=>toast.error(e.message)});
 async function addBank(bank:any){
  if(addingBank)return;
  setAddingBank(bank.url);
  try{
   const fetched=await api('/api/banks/fetch','POST',{url:bank.url},30000);
   const result=normalizeBank(fetched.data);
   if(!result.items.length){
    const first=result.issues[0];
    throw new Error(first?`Không có câu hỏi hợp lệ để nhập: Câu ${first.index}: ${first.reason}`:'Bộ đề này đang trống');
   }
   const name=String(bank.name||'').trim()||'Bộ đề mặc định';
   const saved=await api('/api/questions','POST',{items:result.items.map((q:any)=>({...q,bank:q.bank||name})),skipDuplicates:true},60000);
   setAddedBanks(list=>[...list,bank.url]);
   client.invalidateQueries({queryKey:['bank']});client.invalidateQueries({queryKey:['bank-meta']});
   toast.success(saved.skipped?`Đã thêm ${saved.added} câu, bỏ qua ${saved.skipped} câu trùng`:`Đã thêm ${saved.added} câu`);
  }catch(error:any){toast.error(error.message||'Thêm thất bại');}
  finally{setAddingBank('');}
 }
 return <Dialog open={open} onOpenChange={onOpenChange}>
  <DialogContent showCloseButton={false} className="grid max-h-[90dvh] w-[calc(100%-1.5rem)] grid-rows-[auto_minmax(0,1fr)] gap-0 overflow-hidden p-0 sm:max-w-2xl">
   <DialogHeader className="relative border-b px-5 py-4 pe-24">
    <DialogTitle className="flex items-center gap-2"><Globe className="size-4 text-primary"/>Kho bộ đề trực tuyến</DialogTitle>
    <div className="absolute end-2 top-2 flex items-center gap-1">
     <Button type="button" variant="ghost" size="icon" aria-label="Làm mới kho bộ đề" disabled={market.isFetching} onClick={()=>market.refetch()}><RefreshCw className={market.isFetching?'animate-spin':''}/></Button>
     <DialogClose asChild><Button type="button" variant="ghost" size="icon" aria-label="Đóng"><X/></Button></DialogClose>
    </div>
   </DialogHeader>
   <div className="min-h-0 overflow-y-auto px-5 py-4">
    <FieldGroup className="gap-4">
     {market.isPending&&<p className="text-sm text-muted-foreground">Đang tải danh sách bộ đề…</p>}
     {market.isError&&<Alert variant="destructive"><AlertDescription>Tải thất bại: {(market.error as any)?.message||'Vui lòng kiểm tra kết nối mạng của TV'}</AlertDescription></Alert>}
     {(market.data?.banks||[]).map((bank:any)=>{
      const added=addedBanks.includes(bank.url),busy=addingBank===bank.url;
      return <div key={bank.url} className="flex items-start justify-between gap-3 rounded-md border p-3">
       <div className="min-w-0">
        <div className="flex flex-wrap items-center gap-2">
         <span className="truncate text-sm font-medium">{bank.name}</span>
         {bank.count?<Count value={bank.count} suffix="câu"/>:null}
         {bank.level?<Badge variant="outline">{bank.level}</Badge>:null}
         {bank.license?<Badge variant="outline">{bank.license}</Badge>:null}
        </div>
        <p className="mt-1 line-clamp-2 text-xs text-muted-foreground">{bank.description||bank.subject||'Chưa có mô tả'}</p>
        <p className="mt-1 truncate text-xs text-muted-foreground/70">{[bank.author&&`Tác giả: ${bank.author}`,bank.source&&`Từ ${bank.source}`].filter(Boolean).join(' · ')}</p>
       </div>
       <Button size="sm" variant={added?'outline':'secondary'} disabled={added||!!addingBank} onClick={()=>addBank(bank)}>{busy?'Đang thêm…':added?'Đã thêm':'Thêm'}</Button>
      </div>;
     })}
     {market.data&&!(market.data.banks||[]).length&&!market.isFetching&&<p className="text-sm text-muted-foreground">Hiện chưa có bộ đề nào ở đây.</p>}
     {(market.data?.failed||[]).map((item:any)=><Alert key={item.source}><AlertDescription>Tải {item.source} thất bại: {item.message}</AlertDescription></Alert>)}
    </FieldGroup>
    {(market.data?.sources||[]).filter((source:any)=>!source.official).length>0&&<div className="mt-4 flex flex-wrap gap-2">
     {(market.data?.sources||[]).filter((source:any)=>!source.official).map((source:any)=><Badge key={source.url} variant="secondary" className="gap-1 py-1">
      {source.name}
      <button type="button" aria-label={`Gỡ ${source.name}`} className="text-muted-foreground hover:text-foreground" disabled={sourceRemove.isPending} onClick={()=>sourceRemove.mutate(source.url)}><X className="size-3"/></button>
     </Badge>)}
    </div>}
    <div className="mt-4 flex items-center gap-2 border-t pt-3">
     <Input className="min-w-0 flex-1" aria-label="Địa chỉ chỉ mục bộ đề" value={sourceUrl} onChange={e=>setSourceUrl(e.target.value)} placeholder="https://…/index.json"/>
     <Button size="sm" variant="outline" disabled={sourceAdd.isPending||!sourceUrl.trim()} onClick={()=>sourceAdd.mutate({name:'',url:sourceUrl.trim()})}>{sourceAdd.isPending?'Đang thêm…':'Thêm nguồn'}</Button>
    </div>
   </div>
  </DialogContent>
 </Dialog>;
}
