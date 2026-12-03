import {useEffect,useRef,useState} from 'react';
import {useMutation,useQueryClient} from '@tanstack/react-query';
import {MessageCircleHeart} from 'lucide-react';
import {toast} from 'sonner';
import {Button} from '@/components/ui/button';
import {Card,CardContent} from '@/components/ui/card';
import {SectionHeading} from '@/components/ui/section-heading';
import {SaveStatus,type SaveState} from '@/components/ui/save-status';
import {Field,FieldDescription,FieldError,FieldGroup,FieldLabel,FieldLegend,FieldSet} from '@/components/ui/field';
import {Input} from '@/components/ui/input';
import {Item,ItemActions,ItemContent,ItemDescription,ItemGroup,ItemTitle} from '@/components/ui/item';
import {Textarea} from '@/components/ui/textarea';
import {Switch} from '@/components/ui/switch';
import {api} from './api';

const lines=(v:string)=>v.split('\n').map(s=>s.trim()).filter(Boolean);
const phraseError=(items:string[])=>{
 const long=items.findIndex(s=>s.length>40);
 if(long>=0)return `Câu thứ ${long+1} vượt quá 40 ký tự`;
 return items.length>30?'Tối đa 30 câu':'';
};
const themes=[
 {id:'kids',name:'Tiểu học (Khuyên dùng)',note:'Màu sắc tươi sáng, chữ to rõ, thân thiện cho học sinh Lớp 2',bg:'linear-gradient(180deg,#EEF6FF 0%,#FFFDF6 100%)',card:'#FFFFFF',text:'#1E293B',focus:'#EFF6FF',ring:'#2563EB'},
 {id:'dark',name:'Tối',note:'Phù hợp buổi tối và phòng khách',bg:'#141414',card:'#222222',text:'#E8E8E8',focus:'#2A2A2A',ring:'rgba(229,229,229,.72)'},
 {id:'light',name:'Sáng',note:'Phù hợp phòng sáng ban ngày',bg:'#F4F4F4',card:'#FFFFFF',text:'#1E1E1E',focus:'#FFFFFF',ring:'rgba(30,30,30,.5)'},
 {id:'system',name:'Theo hệ thống',note:'Theo chế độ tối của TV',bg:'linear-gradient(135deg,#141414 50%,#F4F4F4 50%)',card:'#999999',text:'#999999',focus:'#B3B3B3',ring:'rgba(120,120,120,.7)'}];

/** Phản hồi trả lời (kiểu Duolingo): hiển thị kết quả và lời khích lệ bên dưới câu hỏi, bé bấm "Tiếp tục" để sang câu kế tiếp */
export default function FeedbackPanel({state,sessionId}:{state:any,sessionId:number}){
 const client=useQueryClient();
 const config=state?.config;
 const [praise,setPraise]=useState(''),[encourage,setEncourage]=useState(''),[auto,setAuto]=useState('0'),[dirty,setDirty]=useState(false);
 const [saved,setSaved]=useState(false),[saveError,setSaveError]=useState(''),[failedSignature,setFailedSignature]=useState('');
 const praiseItems=lines(praise),encourageItems=lines(encourage);
 const seconds=Number(auto);
 const autoError=auto.trim()===''||!Number.isInteger(seconds)||seconds<0||seconds>30?'Vui lòng nhập số nguyên từ 0–30':'';
 const praiseError=phraseError(praiseItems),encourageError=phraseError(encourageItems);
 const valid=!autoError&&!praiseError&&!encourageError;
 const payload={praisePhrases:praiseItems,encouragePhrases:encourageItems,autoNextSeconds:seconds};
 const signature=JSON.stringify(payload);
 const latestSignature=useRef(signature);
 latestSignature.current=signature;
 useEffect(()=>{if(config&&!dirty){setPraise((config.praisePhrases||[]).join('\n'));setEncourage((config.encouragePhrases||[]).join('\n'));setAuto(String(config.autoNextSeconds??0));}},[config]);
 const theme=useMutation({mutationFn:(id:string)=>api('/api/config','PUT',{theme:id}),onSuccess:()=>{client.invalidateQueries({queryKey:['state',sessionId]});toast.success('Đã áp dụng giao diện, màn hình TV sẽ cập nhật sau vài giây');},onError:(e:any)=>toast.error(e.message)});
 const soundMut=useMutation({mutationFn:(enabled:boolean)=>api('/api/config','PUT',{soundEffects:enabled}),onSuccess:()=>client.invalidateQueries({queryKey:['state',sessionId]}),onError:(e:any)=>toast.error(e.message)});
 const save=useMutation({
  mutationFn:(body:typeof payload)=>api('/api/config','PUT',body),
  onMutate:()=>setSaveError(''),
  onSuccess:(_,body)=>{
   if(latestSignature.current===JSON.stringify(body)){setDirty(false);setSaved(true);setFailedSignature('');}
   client.invalidateQueries({queryKey:['state',sessionId]});
  },
  onError:(e:any,body)=>{setSaveError(e.message||'Tự động lưu thất bại, vui lòng thử lại');setFailedSignature(JSON.stringify(body));}
 });
 useEffect(()=>{
  if(!dirty||!valid||save.isPending||failedSignature===signature)return;
  const timer=window.setTimeout(()=>save.mutate(payload),700);
  return()=>window.clearTimeout(timer);
 },[dirty,valid,save.isPending,failedSignature,signature]);
 const change=(setter:(value:string)=>void,value:string)=>{setDirty(true);setSaved(false);setSaveError('');setter(value);};
 function restoreDefaults(){setDirty(true);setSaved(false);setSaveError('');setPraise('');setEncourage('');}
 const saveState:SaveState=save.isPending?'saving':saveError?'error':dirty?(valid?'pending':'error'):saved?'saved':'idle';
 const current=['kids','dark','light','system'].includes(config?.theme)?config.theme:'kids';
 const soundEnabled=config?.soundEffects!==false;

 return <section className="space-y-2">
  <SectionHeading icon={MessageCircleHeart} title="Giao diện & phản hồi" action={<SaveStatus state={saveState}/>}/>
  <Card className="gap-0 overflow-hidden py-0 shadow-xs">
  <CardContent className="px-4 sm:px-5">
   <ItemGroup className="divide-y divide-border/60">
    <Item size="sm" className="flex-col items-stretch rounded-none px-0 py-4">
     <FieldSet className="gap-3">
     <FieldLegend variant="label" className="mb-0">Giao diện trang học trên TV</FieldLegend>
     <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
      {themes.map(t=>{
       const on=current===t.id;
       return <Button key={t.id} type="button" variant={on?'secondary':'outline'} aria-pressed={on} disabled={theme.isPending} onClick={()=>theme.mutate(t.id)} className="h-auto min-w-0 flex-col items-stretch justify-start gap-1.5 whitespace-normal rounded-lg p-1.5 text-left">
        <div className="flex h-14 w-full flex-col justify-between rounded-md p-2 sm:h-16" style={{background:t.bg}}>
         <div className="h-1.5 w-8 rounded-full" style={{background:t.text,opacity:.85}}/>
         <div className="flex gap-1"><div className="h-4 flex-1 rounded-sm sm:h-5" style={{background:t.focus,boxShadow:`inset 0 0 0 2px ${t.ring}`}}/><div className="h-4 flex-1 rounded-sm sm:h-5" style={{background:t.card}}/></div>
        </div>
        <div className="w-full px-0.5 pb-0.5"><div className="text-xs font-medium">{t.name}{on&&' ✓'}</div><div className="line-clamp-1 text-xs leading-4 text-muted-foreground">{t.note}</div></div>
       </Button>;
      })}
     </div>
    </FieldSet>
    </Item>
    <Item size="sm" className="rounded-none px-0 py-4">
     <ItemContent>
      <ItemTitle>Âm thanh hiệu ứng đúng / sai</ItemTitle>
      <ItemDescription className="text-xs">Phát âm báo vui nhộn khi bé trả lời đúng, đạt chuỗi liên tiếp hoặc cần thử lại.</ItemDescription>
     </ItemContent>
     <Switch aria-label="Âm thanh hiệu ứng đúng / sai" checked={soundEnabled} disabled={soundMut.isPending} onCheckedChange={v=>soundMut.mutate(v)}/>
    </Item>
    <Item size="sm" className="rounded-none px-0 py-4" data-invalid={!!autoError}>
     <ItemContent>
      <ItemTitle>Sang câu tiếp theo</ItemTitle>
      <ItemDescription className="text-xs">0 nghĩa là bé tự bấm "Tiếp tục" thủ công.</ItemDescription>
      <FieldError>{autoError}</FieldError>
     </ItemContent>
     <div className="flex items-center gap-2"><Input aria-label="Số giây tự động sang câu tiếp theo" aria-invalid={!!autoError} className="h-8 w-16 text-center" type="number" min={0} max={30} value={auto} onChange={e=>change(setAuto,e.target.value)}/><span className="text-xs text-muted-foreground">giây tự chuyển</span></div>
    </Item>
    <div className="grid gap-4 py-4 sm:grid-cols-2">
      <Field data-invalid={!!praiseError}>
       <FieldLabel htmlFor="feedback-praise">Khi trả lời đúng (mỗi dòng một câu, hiện ngẫu nhiên)</FieldLabel>
       <Textarea id="feedback-praise" aria-invalid={!!praiseError} className="min-h-24 resize-y" rows={4} value={praise} onChange={e=>change(setPraise,e.target.value)}/>
       <FieldError>{praiseError}</FieldError>
      </Field>
      <Field data-invalid={!!encourageError}>
       <FieldLabel htmlFor="feedback-encourage">Khi trả lời sai (sau đó sẽ hiện đáp án đúng)</FieldLabel>
       <Textarea id="feedback-encourage" aria-invalid={!!encourageError} className="min-h-24 resize-y" rows={4} value={encourage} onChange={e=>change(setEncourage,e.target.value)}/>
       <FieldError>{encourageError}</FieldError>
      </Field>
    </div>
    {saveError&&<div className="py-3"><FieldError>{saveError}</FieldError></div>}
   </ItemGroup>
   <div className="flex justify-end gap-2 border-t py-3">
    <Button type="button" variant="ghost" size="sm" disabled={save.isPending} onClick={restoreDefaults}>Khôi phục mặc định</Button>
   </div>
  </CardContent>
 </Card>
 </section>;
}
