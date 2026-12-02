import {useEffect,useRef,useState} from 'react';
import {useMutation,useQuery,useQueryClient} from '@tanstack/react-query';
import {toast} from 'sonner';
import {api} from './api';
import {Accordion,AccordionContent,AccordionItem,AccordionTrigger} from '@/components/ui/accordion';
import {SaveStatus,type SaveState} from '@/components/ui/save-status';
import {Button} from '@/components/ui/button';
import {Card,CardContent} from '@/components/ui/card';
import {Checkbox} from '@/components/ui/checkbox';
import {Field,FieldContent,FieldDescription,FieldError,FieldGroup,FieldLabel,FieldLegend,FieldSet,FieldTitle} from '@/components/ui/field';
import {Input} from '@/components/ui/input';
import {Separator} from '@/components/ui/separator';
import {Textarea} from '@/components/ui/textarea';
import {Switch} from '@/components/ui/switch';

const typeOptions:[string,string][]=[['single','Chọn 1 đáp án'],['multiple','Nhiều đáp án'],['boolean','Đúng / Sai'],['text','Điền khuyết'],['subjective','Tự luận']];
const inIntRange=(v:unknown,min:number,max:number)=>{const n=Number(v);return v!==''&&v!==null&&v!==undefined&&Number.isInteger(n)&&n>=min&&n<=max;};

export default function BankAutomationPanel({sessionId}:{sessionId:number}){
 const client=useQueryClient();
 const query=useQuery({queryKey:['bankAutomation',sessionId],queryFn:()=>api('/api/bank-automation'),refetchInterval:5000});
 const [dirty,setDirty]=useState(false),[form,setForm]=useState<any>({sources:[],autoAi:false,minimum:30,batch:10,masteryAttempts:5,masteryAccuracy:90,topic:'',types:['single','text']});
 const [saveError,setSaveError]=useState(''),[failedSignature,setFailedSignature]=useState('');
 const signature=JSON.stringify(form);
 const latestSignature=useRef(signature);
 latestSignature.current=signature;
 useEffect(()=>{if(query.data&&!dirty)setForm((old:any)=>({...old,...query.data}));},[query.data,dirty]);
 const field=(key:string,value:any)=>{setDirty(true);setSaveError('');setForm((f:any)=>({...f,[key]:value}));};
 const save=useMutation({
  mutationFn:(body:any)=>api('/api/bank-automation','PUT',body),
  onMutate:()=>setSaveError(''),
  onSuccess:(r,body)=>{
   client.setQueryData(['bankAutomation',sessionId],r);
   if(latestSignature.current===JSON.stringify(body)){
    setForm((old:any)=>({...old,...r}));
    setDirty(false);
    setFailedSignature('');
   }
  },
  onError:(e:any,body)=>{
   setSaveError(e?.message||'Tự động lưu thất bại, vui lòng thử lại');
   setFailedSignature(JSON.stringify(body));
   toast.error(e.message);
  },
 });
 const types:string[]=form.types||[];
 const trimmedSources=(form.sources||[]).map((s:any)=>({name:String(s?.name||'').trim(),url:String(s?.url||'').trim()}));
 const hasDraftSource=trimmedSources.some((s:any)=>!s.name||!s.url);
 const sourceNameTooLong=trimmedSources.some((s:any)=>s.name.length>40);
 const sourceInvalidUrl=trimmedSources.some((s:any)=>s.url&&!/^https?:\/\/\S+/.test(s.url));
 const sourceDupName=new Set(trimmedSources.map((s:any)=>s.name).filter(Boolean)).size!==trimmedSources.filter((s:any)=>s.name).length;
 const sourceDupUrl=new Set(trimmedSources.map((s:any)=>s.url).filter(Boolean)).size!==trimmedSources.filter((s:any)=>s.url).length;
 const sourcesValid=!hasDraftSource&&!sourceNameTooLong&&!sourceInvalidUrl&&!sourceDupName&&!sourceDupUrl;
 const missingTopic=!!form.autoAi&&!String(form.topic||'').trim();
 const topicTooLong=String(form.topic||'').trim().length>2000;
 const valid=sourcesValid&&inIntRange(form.minimum,1,500)&&inIntRange(form.batch,1,20)&&inIntRange(form.masteryAttempts,1,100)&&inIntRange(form.masteryAccuracy,50,100)&&(!form.autoAi||(types.length>0&&!missingTopic&&!topicTooLong));
 useEffect(()=>{if(!dirty||!valid||save.isPending||failedSignature===signature)return;const timer=window.setTimeout(()=>save.mutate(form),800);return()=>window.clearTimeout(timer);},[signature,dirty,valid,save.isPending,failedSignature]);
 const sync=useMutation({
  mutationFn:()=>api('/api/bank-automation/sync','POST',{}),
  onSuccess:()=>{
   client.invalidateQueries({queryKey:['bankAutomation',sessionId]});
   client.invalidateQueries({queryKey:['bank']});
   client.invalidateQueries({queryKey:['bank-meta']});
   toast.message('Đã bắt đầu đồng bộ, sau khi xong có thể làm mới ngân hàng câu hỏi');
  },
  onError:(e:any)=>toast.error(e.message),
 });
 const status=query.data?.status;
 const saveState:SaveState=save.isPending?'saving':(saveError||!valid)?'error':dirty?'pending':'saved';
 return <Card className="mt-5 gap-0 overflow-hidden py-0 shadow-xs">
  <Accordion type="single" collapsible>
   <AccordionItem value="automation" className="border-0">
   <AccordionTrigger className="px-5 py-4 hover:no-underline">
    <span className="me-auto text-start text-sm font-semibold">Ngân hàng từ xa & tự động bổ sung câu hỏi</span>
    <SaveStatus state={saveState}/>
   </AccordionTrigger>
   <AccordionContent className="border-t p-0">
   <CardContent className="p-4 sm:p-5">
    <FieldGroup className="gap-5">
    <FieldSet>
     <FieldLegend>Ngân hàng JSON từ xa</FieldLegend>
     <FieldDescription>Đồng bộ mỗi 15 phút; chỉ thay thế nguồn đó, nếu lỗi sẽ giữ nguyên dữ liệu cục bộ.</FieldDescription>
     <div className="space-y-2">
      {form.sources.map((source:any,i:number)=><div key={i} className="grid gap-2 rounded-xl border border-border/60 bg-muted/20 p-3 lg:grid-cols-[9rem_minmax(0,1fr)_auto_auto] lg:items-center">
       <Input aria-label="Tên ngân hàng từ xa" placeholder="Tên" value={source.name} onChange={e=>field('sources',form.sources.map((s:any,j:number)=>i===j?{...s,name:e.target.value}:s))}/>
       <Input aria-label="Địa chỉ JSON từ xa" placeholder="https://…/questions.json" value={source.url} onChange={e=>field('sources',form.sources.map((s:any,j:number)=>i===j?{...s,url:e.target.value}:s))}/>
       <Field orientation="horizontal" className="w-auto gap-2"><Checkbox id={`source-enabled-${i}`} checked={source.enabled!==false} onCheckedChange={checked=>field('sources',form.sources.map((s:any,j:number)=>i===j?{...s,enabled:checked===true}:s))}/><FieldLabel htmlFor={`source-enabled-${i}`} className="font-normal">Bật</FieldLabel></Field>
       <Button type="button" variant="ghost" size="sm" onClick={()=>field('sources',form.sources.filter((_:any,j:number)=>i!==j))}>Xóa nguồn</Button>
      </div>)}
     </div>
     <div className="flex flex-wrap items-center gap-3">
      <Button type="button" variant="outline" size="sm" disabled={form.sources.length>=20} onClick={()=>field('sources',[...form.sources,{name:'',url:'',enabled:true}])}>Thêm nguồn</Button>
      <FieldDescription className="text-xs">Sau khi xóa sẽ ngừng đồng bộ; câu hỏi đã tải cần xóa riêng.</FieldDescription>
     </div>
     {hasDraftSource&&<FieldDescription className="text-xs text-amber-600 dark:text-amber-400">Vui lòng nhập đầy đủ tên ngân hàng từ xa (1–40 ký tự) và địa chỉ http/https, nhập xong sẽ tự động lưu.</FieldDescription>}
     {sourceNameTooLong&&<FieldError>Tên ngân hàng từ xa không được quá 40 ký tự</FieldError>}
     {sourceInvalidUrl&&<FieldError>Địa chỉ từ xa phải bắt đầu bằng http:// hoặc https://</FieldError>}
     {sourceDupName&&<FieldError>Tên ngân hàng từ xa không được trùng nhau</FieldError>}
     {sourceDupUrl&&<FieldError>Mỗi địa chỉ từ xa chỉ được cấu hình một lần</FieldError>}
    </FieldSet>

    <Separator/>

    <FieldSet>
     <FieldLegend>Tự động bổ sung câu hỏi sau khi thành thạo</FieldLegend>
     <FieldDescription>Có thể tiêu tốn hạn mức AI; câu đã thành thạo sẽ tạm dừng giữ lại, thiếu câu sẽ tự động bổ sung.</FieldDescription>
     <Field orientation="responsive" className="border-b border-border/60 py-4">
      <FieldContent><FieldTitle>Bật tự động bổ sung câu hỏi bằng AI</FieldTitle></FieldContent>
      <div><Switch aria-label="Bật tự động bổ sung câu hỏi bằng AI" checked={!!form.autoAi} onCheckedChange={v=>field('autoAi',v)}/></div>
     </Field>
     {form.autoAi&&<>
      <Field orientation="responsive" className="border-b border-border/60 py-4"><FieldContent><FieldTitle>Số câu đang bật tối thiểu</FieldTitle></FieldContent><Input aria-label="Số câu đang bật tối thiểu" type="number" min={1} max={500} className="w-24" value={form.minimum} onChange={e=>field('minimum',Number(e.target.value))}/></Field>
      <Field orientation="responsive" className="border-b border-border/60 py-4"><FieldContent><FieldTitle>Số câu bổ sung mỗi đợt</FieldTitle></FieldContent><Input aria-label="Số câu bổ sung mỗi đợt" type="number" min={1} max={20} className="w-24" value={form.batch} onChange={e=>field('batch',Number(e.target.value))}/></Field>
      <Field orientation="responsive" className="border-b border-border/60 py-4"><FieldContent><FieldTitle>Số lần làm tối thiểu</FieldTitle></FieldContent><Input aria-label="Số lần làm tối thiểu" type="number" min={1} max={100} className="w-24" value={form.masteryAttempts} onChange={e=>field('masteryAttempts',Number(e.target.value))}/></Field>
      <Field orientation="responsive" className="border-b border-border/60 py-4"><FieldContent><FieldTitle>Tỷ lệ đúng thành thạo · %</FieldTitle></FieldContent><Input aria-label="Tỷ lệ đúng thành thạo" type="number" min={50} max={100} className="w-24" value={form.masteryAccuracy} onChange={e=>field('masteryAccuracy',Number(e.target.value))}/></Field>
      <Field orientation="responsive" className="border-b border-border/60 py-4">
       <FieldContent><FieldTitle>Dạng câu hỏi bổ sung</FieldTitle><FieldDescription className="text-xs">Chọn ít nhất một dạng câu hỏi.</FieldDescription>{form.autoAi&&types.length===0&&<FieldError>Vui lòng chọn ít nhất một dạng câu hỏi</FieldError>}</FieldContent>
       <div className="flex flex-wrap gap-x-4 gap-y-2">
        {typeOptions.map(([value,label])=><Field key={value} orientation="horizontal" className="w-auto gap-2">
         <Checkbox id={`auto-type-${value}`} checked={types.includes(value)} onCheckedChange={checked=>field('types',checked?[...types,value]:types.filter((t:string)=>t!==value))}/>
         <FieldLabel htmlFor={`auto-type-${value}`} className="font-normal">{label}</FieldLabel>
        </Field>)}
       </div>
      </Field>
      <div className="space-y-1.5 pt-3">
       <Textarea aria-label="Phạm vi tự động bổ sung" placeholder="Ví dụ: Toán lớp 4 học kỳ 1, phân số cơ bản, kèm giải thích" value={form.topic} onChange={e=>field('topic',e.target.value)}/>
       {missingTopic&&<FieldDescription className="text-xs text-amber-600 dark:text-amber-400">Vui lòng nhập phạm vi ra đề trước, nhập xong sẽ tự động lưu và bật tự động bổ sung.</FieldDescription>}
       {topicTooLong&&<FieldError>Phạm vi ra đề không được quá 2000 ký tự</FieldError>}
      </div>
     </>}
    </FieldSet>

    {status?.at&&<FieldDescription className="space-y-1 rounded-xl bg-muted/40 p-3 text-xs"><p>Lần chạy trước: {new Date(status.at).toLocaleString()} {status.message||''}</p>{(status.sources||[]).map((s:any)=><p key={s.name}>{s.name}: {s.ok?`đồng bộ ${s.imported} câu`:s.message}</p>)}{status.generated!==undefined&&<p>Tự động bổ sung {status.generated} câu; tạm dừng đã thành thạo {status.pausedMastered||0} câu</p>}</FieldDescription>}
    <div className="flex flex-wrap items-center justify-end gap-2"><Button type="button" variant="outline" onClick={()=>{client.invalidateQueries({queryKey:['bank']});client.invalidateQueries({queryKey:['bank-meta']});}}>Làm mới ngân hàng</Button><Button type="button" variant="outline" disabled={dirty||sync.isPending||query.data?.running} onClick={()=>sync.mutate()}>{query.data?.running?'Đang đồng bộ…':'Đồng bộ / bổ sung ngay'}</Button></div>
    </FieldGroup>
   </CardContent>
   </AccordionContent>
   </AccordionItem>
  </Accordion>
 </Card>;
}
