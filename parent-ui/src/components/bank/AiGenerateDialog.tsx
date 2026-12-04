import {useEffect,useRef,useState} from 'react';
import {useMutation,useQuery,useQueryClient} from '@tanstack/react-query';
import {BookOpen,ClipboardCopy,Copy,ExternalLink,FileJson,Loader2,RefreshCw,Sparkles,Target} from 'lucide-react';
import {toast} from 'sonner';
import {Alert,AlertDescription} from '@/components/ui/alert';
import {Badge} from '@/components/ui/badge';
import {Button} from '@/components/ui/button';
import {Checkbox} from '@/components/ui/checkbox';
import {Dialog,DialogContent,DialogFooter,DialogHeader,DialogTitle} from '@/components/ui/dialog';
import {Field as UiField,FieldDescription,FieldError,FieldGroup,FieldLabel,FieldTitle} from '@/components/ui/field';
import {Input} from '@/components/ui/input';
import {Tabs,TabsList,TabsTrigger} from '@/components/ui/tabs';
import {Textarea} from '@/components/ui/textarea';
import {Toolbar,ToolbarGroup} from '@/components/ui/toolbar';
import {api,getHost} from '@/api';
import {generateQuestionCandidates,type GenerationState} from '@/question-generation';
import {copyText} from '@/lib/clipboard';
import {ChoiceSelect,MathText,Stars,answerOf,labels} from './shared';

export type AiGeneratePreset={
 fromWrongBook?:boolean;
 subject?:string;
 level?:string;
 bank?:string;
 topic?:string;
 extra?:string;
};

const PROMPT_TEMPLATES:{label:string;subject:string;topic:string;extra:string}[]=[
 {label:'Tính toán & Toán có lời văn hay sai',subject:'Toán',topic:'Phép tính hỗn hợp, tính nhanh và bài toán có lời văn gắn với thực tế',extra:'Kết hợp các bẫy dễ nhầm do bất cẩn để tạo đáp án gây nhiễu, mỗi câu kèm hướng dẫn giải từng bước.'},
 {label:'Đọc hiểu & Ngữ văn',subject:'Tiếng Việt',topic:'Từ vựng, chính tả, biện pháp tu từ và đọc hiểu đoạn văn',extra:'Bao gồm phân biệt từ dễ viết sai chính tả và giải nghĩa từ trọng tâm.'},
 {label:'Từ vựng & Ngữ pháp Tiếng Anh',subject:'Tiếng Anh',topic:'Từ vựng thông dụng hằng ngày, các thì cơ bản và cụm từ cố định',extra:'Gần gũi ngữ cảnh giao tiếp hằng ngày, phần giải thích ghi rõ điểm ngữ pháp và dịch câu ví dụ.'},
 {label:'Suy luận & Đọc hiểu văn bản',subject:'Tiếng Việt',topic:'Tìm chi tiết trong đoạn văn, tóm tắt ý chính và suy luận logic',extra:'Đề bài đưa ra một đoạn văn ngắn hoặc tình huống thú vị để rèn kỹ năng trích xuất thông tin và suy luận.'},
 {label:'Khoa học thường thức & Thí nghiệm',subject:'Khoa học',topic:'Nguyên lý hiện tượng tự nhiên, kiến thức an toàn đời sống và thí nghiệm cơ bản',extra:'Gắn với hiện tượng đời sống và giải thích nguyên lý khoa học đằng sau.'},
 {label:'Kiểm tra tổng hợp trước kỳ thi',subject:'',topic:'Tổng hợp kiến thức trọng tâm bắt buộc trong học kỳ để tự kiểm tra',extra:'Phân bổ độ khó từ dễ đến khó, tập trung vào các lỗi thường gặp kèm giải thích chi tiết.'},
];

function resolveAgentBaseUrl():string{
 const raw=getHost();
 if(/^https?:\/\//i.test(raw))return raw;
 const target=raw||(typeof location!=='undefined'?location.host:'127.0.0.1:8099');
 const proto=typeof location!=='undefined'&&(!raw||raw===location.host)&&location.protocol==='https:'?'https:':'http:';
 return `${proto}//${target}`;
}

/** Tạo câu hỏi bằng AI: hỗ trợ «Luyện biến thể câu sai» và «Tạo theo chuyên đề/mẫu», hoặc giao cho Agent bên ngoài; xem trước trước khi lưu vào bộ đề */
export default function AiGenerateDialog({open,onOpenChange,sessionId,onOpenImport,initialPreset}:{
 open:boolean;
 onOpenChange:(open:boolean)=>void;
 sessionId:number;
 onOpenImport?:()=>void;
 initialPreset?:AiGeneratePreset|null;
}){
 const client=useQueryClient();
 const [aiTab,setAiTab]=useState<'api'|'agent'>(initialPreset?'api':'api');
 const [aiForm,setAiForm]=useState({
  fromWrongBook:false,
  topic:'',
  subject:'',
  level:'',
  bank:'Bộ đề mặc định',
  types:{single:true,multiple:true,boolean:true,text:true,subjective:false} as Record<string,boolean>,
  count:10,
  difficulty:'mixed',
  extra:'',
  withTip:true,
  skipDuplicates:true,
 });
 const [aiLoading,setAiLoading]=useState(false);
 const [aiPhase,setAiPhase]=useState<GenerationState>('queued');
 const generation=useRef<AbortController|null>(null);
 useEffect(()=>{
  setAiLoading(false);
  return()=>{generation.current?.abort();generation.current=null;};
 },[open,sessionId]);
 const [aiItems,setAiItems]=useState<any[]>([]);
 const [aiError,setAiError]=useState('');
 const grading=useQuery({queryKey:['grading',sessionId],queryFn:()=>api('/api/grading'),enabled:open});
 const metaQuery=useQuery({queryKey:['bank-meta',sessionId],queryFn:()=>api('/api/questions/meta'),enabled:open,staleTime:30000});
 const meta=metaQuery.data||{banks:[],subjects:[],levels:[],wrong:0};
 const configured=!!(grading.data?.endpoint&&grading.data?.model&&(grading.data?.hasKey||grading.data?.provider==='ollama'||grading.data?.provider==='custom'));
 const aiProvider=(grading.data?.providers||[]).find((p:any)=>p.id===grading.data?.provider)?.name||'AI';

 useEffect(()=>{
  if(!open)return;
  setAiError('');
  setAiItems([]);
  if(initialPreset){
   setAiTab('api');
   setAiForm(prev=>({
    ...prev,
    fromWrongBook:initialPreset.fromWrongBook??false,
    subject:initialPreset.subject??prev.subject,
    level:initialPreset.level??prev.level,
    bank:initialPreset.bank||(initialPreset.fromWrongBook?'Bộ đề củng cố câu sai':prev.bank),
    topic:initialPreset.topic??'',
    extra:initialPreset.extra??'',
   }));
  }
 },[open,initialPreset,sessionId]);

 const saveGenerated=useMutation({
  mutationFn:(items:any[])=>api('/api/questions','POST',{items}),
  onSuccess:(r:any)=>{
   client.invalidateQueries({queryKey:['bank']});
   client.invalidateQueries({queryKey:['bank-meta']});
   client.invalidateQueries({queryKey:['analytics']});
   toast.success(`Đã lưu ${r.added} câu vào bộ đề`);
   setAiItems([]);onOpenChange(false);
  },
  onError:(e:any)=>toast.error(e.message),
 });

 async function generate(){
  if(!configured)return toast.error('Vui lòng nhấn «Cài đặt» ở trên để cấu hình API mô hình trước');
  if(!aiForm.fromWrongBook&&!aiForm.topic.trim())return toast.error('Vui lòng nhập phạm vi ra đề hoặc chọn một mẫu ở trên');
  if(!Object.values(aiForm.types).some(Boolean))return toast.error('Vui lòng chọn ít nhất một loại câu hỏi');
  generation.current?.abort();
  const controller=new AbortController();
  generation.current=controller;
  setAiLoading(true);setAiError('');setAiPhase('queued');
  try{
   const fallbackSubject=aiForm.subject.trim();
   const fallbackLevel=aiForm.level.trim();
   const fallbackBank=aiForm.bank.trim()||'Bộ đề mặc định';
   const result=await generateQuestionCandidates({
    fromWrongBook:aiForm.fromWrongBook,
    topic:aiForm.topic.trim(),
    subject:fallbackSubject,
    level:fallbackLevel,
    bank:fallbackBank,
    types:Object.keys(aiForm.types).filter(k=>aiForm.types[k]),
    count:aiForm.count,
    difficulty:aiForm.difficulty,
    extra:aiForm.extra,
    withTip:aiForm.withTip,
    skipDuplicates:aiForm.skipDuplicates,
   },(path,method,body)=>api(path,method,body,undefined,controller.signal),controller.signal,setAiPhase);
   setAiItems((result.items||[]).map((q:any)=>({
    ...q,
    subject:q.subject||fallbackSubject,
    level:q.level||fallbackLevel,
    bank:q.bank||fallbackBank,
    include:true,
   })));
   const skipped=result.duplicates?`, bỏ qua ${result.duplicates} câu trùng`:'';
   toast.success(`Đã tạo ${(result.items||[]).length} câu${skipped}`);
  }catch(e:any){if(!controller.signal.aborted)setAiError(e.message);}
  finally{if(generation.current===controller){generation.current=null;setAiLoading(false);}}
 }

 const copy=async(value:string)=>{
  const r=await copyText(value);
  if(r==='ok')toast.success('Đã sao chép');
  else if(r==='empty')toast.error('Không có nội dung để sao chép');
  else toast.error('Sao chép thất bại, vui lòng bôi đen văn bản để sao chép thủ công');
 };

 const base=resolveAgentBaseUrl();
 const scopeDesc=[aiForm.level.trim(),aiForm.subject.trim(),aiForm.topic.trim()].filter(Boolean).join(' · ')||'(Nhập phạm vi kiến thức)';
 const agentPrompt=`Hãy tạo ${aiForm.count} câu hỏi cho ứng dụng «Học Trước Xem Sau», phạm vi: ${scopeDesc}${aiForm.fromWrongBook?' (tạo câu hỏi biến thể cùng dạng bài để củng cố các lỗi trẻ hay sai gần đây)':''}.\nChỉ trả về JSON: {"items":[{"type":"single","q":"Nội dung câu hỏi","a":["Lựa chọn A","Lựa chọn B"],"k":1,"difficulty":2,"subject":"${aiForm.subject.trim()||'Toán'}","level":"${aiForm.level.trim()||'Lớp 2'}","bank":"${aiForm.bank.trim()||'Bộ đề mặc định'}","tip":"Giải thích"}]}\ntype có thể là single / multiple (correctIndices) / boolean (a cố định ["Đúng","Sai"], k là 0 hoặc 1) / text (answers) / subjective (modelAnswer, rubric).\nĐộ khó 1-5, đề bài không dùng HTML. Chi tiết trường và ví dụ: https://github.com/drhuutrung91-art/StudyOnTV-vi/blob/main/docs/question-format.md`;
 const jsonPrompt=agentPrompt+`\n\nSau khi soạn xong hãy gọi: POST ${base}/api/questions\nHeader: Content-Type: application/json, Authorization: Bearer <Mã quản trị>\nBody: {"items":[Mảng câu hỏi]}`;
 const aiSelected=aiItems.filter((q:any)=>q.include).length;

 return <Dialog open={open} onOpenChange={onOpenChange}>
  <DialogContent className="grid max-h-[90dvh] grid-rows-[auto_auto_minmax(0,1fr)_auto] overflow-hidden p-0 sm:max-w-3xl">
   <DialogHeader className="border-b px-5 py-4">
    <DialogTitle className="flex items-center gap-2"><Sparkles className="size-4 text-primary"/>Tạo câu hỏi thông minh bằng AI & Biến thể câu sai</DialogTitle>
   </DialogHeader>
   <Tabs value={aiTab} onValueChange={value=>setAiTab(value as 'api'|'agent')} className="border-b px-5 py-2">
    <TabsList className="w-full justify-start sm:w-auto">
     <TabsTrigger value="api">Tạo nhanh qua API mô hình</TabsTrigger>
     <TabsTrigger value="agent">Nhờ Agent bên ngoài tạo đề</TabsTrigger>
    </TabsList>
   </Tabs>
   <div className="min-h-0 overflow-y-auto px-5 py-4">
    {aiTab==='api'?<>
     <Toolbar className="mb-4 flex-wrap gap-2">
      <ToolbarGroup className="min-w-0">
       <Badge variant={configured?'secondary':'outline'}>{configured?'Đã cấu hình':'Chưa cấu hình'}</Badge>
       <span className="truncate text-xs text-muted-foreground">{configured?`${aiProvider} · ${grading.data?.model}`:'Chưa cấu hình API mô hình, nhấn «Cài đặt» bên phải để thiết lập'}</span>
      </ToolbarGroup>
      <ToolbarGroup className="ms-auto"><Button size="sm" variant="ghost" onClick={()=>{onOpenChange(false);location.hash='/settings/ai';}}>Cài đặt</Button></ToolbarGroup>
     </Toolbar>
     {aiItems.length===0?<FieldGroup className="gap-4">
      <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
       <button
        type="button"
        onClick={()=>setAiForm(f=>({...f,fromWrongBook:true,bank:f.bank==='Bộ đề mặc định'?'Bộ đề củng cố câu sai':f.bank}))}
        className={`flex flex-col items-start gap-1 rounded-xl border p-3.5 text-left transition-colors ${aiForm.fromWrongBook?'border-primary bg-primary/5 ring-1 ring-primary/30':'border-border/70 hover:bg-muted/40'}`}
       >
        <div className="flex w-full items-center justify-between gap-2">
         <span className="flex items-center gap-1.5 text-sm font-semibold"><Target className="size-4 text-primary"/>🎯 Luyện biến thể câu sai</span>
         <Badge variant="secondary" className="text-[11px]">Gợi ý tăng điểm{meta.wrong?` · ${meta.wrong} câu sai`:''}</Badge>
        </div>
        <span className="text-xs leading-5 text-muted-foreground">Không cần viết prompt, tự động lấy câu sai gần đây của trẻ để tạo câu hỏi tương tự cùng dạng kiến thức</span>
       </button>
       <button
        type="button"
        onClick={()=>setAiForm(f=>({...f,fromWrongBook:false}))}
        className={`flex flex-col items-start gap-1 rounded-xl border p-3.5 text-left transition-colors ${!aiForm.fromWrongBook?'border-primary bg-primary/5 ring-1 ring-primary/30':'border-border/70 hover:bg-muted/40'}`}
       >
        <div className="flex w-full items-center justify-between gap-2">
         <span className="flex items-center gap-1.5 text-sm font-semibold"><BookOpen className="size-4 text-primary"/>📚 Tạo theo chuyên đề / mẫu</span>
         <Badge variant="outline" className="text-[11px]">Nhanh trong 10 giây</Badge>
        </div>
        <span className="text-xs leading-5 text-muted-foreground">Chọn nhanh mẫu theo môn học hoặc nhập kiến thức bài học để tạo đề luyện tập đồng bộ</span>
       </button>
      </div>

      {!aiForm.fromWrongBook&&(
       <UiField>
        <FieldLabel>Mẫu tạo đề nhanh (nhấn để điền ngay)</FieldLabel>
        <div className="flex flex-wrap gap-1.5">
         {PROMPT_TEMPLATES.map(tpl=>(
          <Button
           key={tpl.label}
           type="button"
           size="sm"
           variant="outline"
           className="h-7 rounded-full px-3 text-xs"
           onClick={()=>setAiForm(f=>({
            ...f,
            subject:tpl.subject||f.subject,
            topic:f.level?`${f.level} ${tpl.subject} - ${tpl.topic}`:`${tpl.subject?tpl.subject+' - ':''}${tpl.topic}`,
            extra:tpl.extra,
           }))}
          >
           {tpl.label}
          </Button>
         ))}
        </div>
       </UiField>
      )}

      <FieldGroup className="grid grid-cols-1 gap-3 sm:grid-cols-3">
       <UiField>
        <FieldLabel htmlFor="ai-subject">{aiForm.fromWrongBook?'Giới hạn môn câu sai (tùy chọn)':'Môn học'}</FieldLabel>
        <Input id="ai-subject" list="ai-meta-subjects" placeholder={aiForm.fromWrongBook?'Tất cả môn học':'Ví dụ: Toán'} value={aiForm.subject} onChange={e=>setAiForm({...aiForm,subject:e.target.value})}/>
        <datalist id="ai-meta-subjects">{(meta.subjects||[]).map((v:string)=><option key={v} value={v}/>)}</datalist>
       </UiField>
       <UiField>
        <FieldLabel htmlFor="ai-level">Lớp</FieldLabel>
        <Input id="ai-level" list="ai-meta-levels" placeholder="Ví dụ: Lớp 5" value={aiForm.level} onChange={e=>setAiForm({...aiForm,level:e.target.value})}/>
        <datalist id="ai-meta-levels">{(meta.levels||[]).map((v:string)=><option key={v} value={v}/>)}</datalist>
       </UiField>
       <UiField>
        <FieldLabel htmlFor="ai-bank">Lưu vào bộ đề</FieldLabel>
        <Input id="ai-bank" list="ai-meta-banks" placeholder="Bộ đề mặc định" value={aiForm.bank} onChange={e=>setAiForm({...aiForm,bank:e.target.value})}/>
        <datalist id="ai-meta-banks">{(meta.banks||[]).map((v:string)=><option key={v} value={v}/>)}</datalist>
       </UiField>
      </FieldGroup>

      <UiField>
       <FieldLabel htmlFor="ai-topic">{aiForm.fromWrongBook?'Bổ sung trọng tâm (tùy chọn, để trống sẽ tự phân tích câu sai)':'Phạm vi / Kiến thức trọng tâm'}</FieldLabel>
       <Input id="ai-topic" placeholder={aiForm.fromWrongBook?'Để trống để tự đọc các dạng bài hay sai gần đây, hoặc bổ sung thêm như: Tập trung bài toán phân số':'Ví dụ: Toán Lớp 5 - Cộng trừ phân số khác mẫu và tính nhanh'} value={aiForm.topic} onChange={e=>setAiForm({...aiForm,topic:e.target.value})}/>
       <FieldDescription>{aiForm.fromWrongBook?'Thiết bị sẽ tự chọn các câu trẻ làm sai gần đây làm mẫu, tạo câu hỏi mới cùng dạng kiến thức với số liệu/ngữ cảnh khác.':'Có thể ghi tên bộ sách, tên chương hoặc kiến thức còn yếu.'}</FieldDescription>
      </UiField>

      <UiField><FieldLabel>Loại câu hỏi</FieldLabel><FieldGroup data-slot="checkbox-group" className="flex flex-row flex-wrap gap-4">{Object.entries(labels).map(([k,v])=><UiField key={k} orientation="horizontal" className="w-auto"><Checkbox id={`ai-type-${k}`} checked={!!aiForm.types[k]} onCheckedChange={checked=>setAiForm({...aiForm,types:{...aiForm.types,[k]:checked===true}})}/><FieldLabel htmlFor={`ai-type-${k}`} className="font-normal">{v}</FieldLabel></UiField>)}</FieldGroup></UiField>
      <FieldGroup className="grid grid-cols-1 gap-4 sm:grid-cols-2">
       <UiField><FieldLabel htmlFor="ai-count">Số lượng</FieldLabel><ChoiceSelect id="ai-count" label="Số lượng tạo" value={String(aiForm.count)} onChange={value=>setAiForm({...aiForm,count:Number(value)})} options={[5,10,15,20].map(n=>[String(n),`${n} câu`])}/></UiField>
       <UiField><FieldLabel htmlFor="ai-difficulty">Độ khó</FieldLabel><ChoiceSelect id="ai-difficulty" label="Độ khó tạo đề" value={aiForm.difficulty} onChange={value=>setAiForm({...aiForm,difficulty:value})} options={[['mixed','Kết hợp (từ dễ đến khó)'],...[1,2,3,4,5].map(n=>[String(n),'Tất cả '+'★'.repeat(n)] as [string,string])]}/></UiField>
      </FieldGroup>
      <UiField><FieldLabel htmlFor="ai-extra">Yêu cầu thêm (tùy chọn)</FieldLabel><Textarea id="ai-extra" rows={2} placeholder="Ví dụ: Gắn với tình huống đời sống; không dùng số âm vượt chương trình; mỗi câu kèm giải thích từng bước dễ hiểu." value={aiForm.extra} onChange={e=>setAiForm({...aiForm,extra:e.target.value})}/></UiField>
      <FieldGroup data-slot="checkbox-group" className="flex flex-row flex-wrap gap-4">
       <UiField orientation="horizontal" className="w-auto"><Checkbox id="ai-with-tip" checked={aiForm.withTip} onCheckedChange={checked=>setAiForm({...aiForm,withTip:checked===true})}/><FieldLabel htmlFor="ai-with-tip" className="font-normal">Tự động tạo giải thích</FieldLabel></UiField>
       <UiField orientation="horizontal" className="w-auto"><Checkbox id="ai-skip-duplicates" checked={aiForm.skipDuplicates} onCheckedChange={checked=>setAiForm({...aiForm,skipDuplicates:checked===true})}/><FieldLabel htmlFor="ai-skip-duplicates" className="font-normal">Bỏ qua đề bài đã có</FieldLabel></UiField>
      </FieldGroup>
      <Alert><RefreshCw/><AlertDescription>Kết quả sẽ được xem trước trước khi lưu, tối đa 20 câu mỗi lần. API Key chỉ lưu trên thiết bị.</AlertDescription></Alert>
      {aiError&&<FieldError>{aiError}</FieldError>}
     </FieldGroup>:<>
      <Toolbar className="mb-3 flex-wrap gap-2"><ToolbarGroup><span className="text-xs text-muted-foreground">{aiItems.length} câu chờ xem trước · Sẽ lưu vào «{aiForm.bank.trim()||'Bộ đề mặc định'}»</span></ToolbarGroup><ToolbarGroup className="ms-auto"><Button size="sm" variant="ghost" onClick={()=>setAiItems([])}>Tạo lại</Button></ToolbarGroup></Toolbar>
      <FieldGroup className="gap-2.5">
       {aiItems.map((q:any,i:number)=>{
        const choiceOpts=['single','multiple'].includes(q.type)&&Array.isArray(q.a)?q.a:[];
        const correctSet=new Set<number>(q.type==='multiple'?(q.correctIndices||[]):typeof q.k==='number'?[q.k]:[]);
        return <UiField key={i} orientation="horizontal" className="items-start rounded-md border p-3">
         <Checkbox className="mt-1" checked={q.include} onCheckedChange={checked=>setAiItems(list=>list.map((x,j)=>j===i?{...x,include:checked===true}:x))}/>
         <div className="min-w-0 flex-1 space-y-1.5">
          <Toolbar className="flex-wrap gap-1.5">
           <ToolbarGroup>
            <Badge variant="secondary">{labels[q.type]||'Chọn 1'}</Badge>
            <Stars n={q.difficulty||2}/>
            {q.subject&&<span className="text-xs text-muted-foreground">{q.subject}</span>}
            {q.level&&<span className="text-xs text-muted-foreground">· {q.level}</span>}
           </ToolbarGroup>
          </Toolbar>
          <MathText text={q.q} className="whitespace-pre-wrap text-sm font-medium leading-6"/>
          {choiceOpts.length>0&&(
           <div className="grid grid-cols-1 gap-1 pt-0.5 sm:grid-cols-2">
            {choiceOpts.map((opt:string,oi:number)=>{
             const isRight=correctSet.has(oi);
             return <div key={oi} className={`flex items-start gap-1.5 rounded border px-2 py-1 text-xs ${isRight?'border-emerald-500/40 bg-emerald-500/10 font-medium text-foreground':'border-border/60 bg-muted/20 text-muted-foreground'}`}>
              <span className="shrink-0 font-mono">{String.fromCharCode(65+oi)}.</span>
              <MathText text={opt} className="min-w-0 flex-1 whitespace-pre-wrap"/>
             </div>;
            })}
           </div>
          )}
          <MathText text={'Đáp án: '+answerOf(q)} className="text-xs font-medium text-emerald-700 dark:text-emerald-400"/>
          {q.tip&&<MathText text={'Giải thích: '+q.tip} className="whitespace-pre-wrap text-xs leading-5 text-muted-foreground"/>}
         </div>
        </UiField>;
       })}
      </FieldGroup>
     </>}
    </>:<FieldGroup className="gap-5">
     <UiField>
      <FieldTitle className="flex items-center gap-2"><ClipboardCopy className="size-4 text-primary"/>Cách 1: Để Agent ghi trực tiếp vào bộ đề</FieldTitle>
      <FieldDescription>Gửi lệnh tạo đề cho Agent có thể truy cập mạng LAN và gọi công cụ; sau khi soạn xong, Agent sẽ ghi thẳng vào bộ đề.</FieldDescription>
      <div className="flex flex-wrap gap-1.5">{['WorkBuddy','Codex','Claude Code','ChatGPT','Gemini','Kimi','Qwen'].map(name=><Badge key={name} variant="outline">{name}</Badge>)}</div>
      <Alert><AlertDescription>Các công cụ trên là ứng dụng desktop hoặc dòng lệnh, không phải bản chat trên web. Bản web thường không truy cập được mạng LAN nội bộ hoặc ghi vào bộ đề.</AlertDescription></Alert>
      <ol className="list-decimal space-y-1 ps-4 text-sm leading-6 text-muted-foreground"><li>Đảm bảo Agent và thiết bị đang quản lý ({base}) nằm cùng mạng LAN</li><li>Sao chép lệnh tạo đề và gửi kèm mã quản trị cho Agent</li><li>Sau khi Agent ghi xong, quay lại đây để làm mới bộ đề</li></ol>
      <Toolbar className="flex-wrap"><ToolbarGroup><Button size="sm" onClick={()=>copy(jsonPrompt)}><Copy/>Sao chép lệnh tạo đề</Button><Button size="sm" variant="outline" onClick={()=>copy('https://github.com/drhuutrung91-art/StudyOnTV-vi/blob/main/docs/ai-api.md')}><ExternalLink/>Tài liệu API</Button></ToolbarGroup></Toolbar>
     </UiField>
     <UiField>
      <FieldTitle className="flex items-center gap-2"><FileJson className="size-4 text-primary"/>Cách 2: Chỉ xuất JSON rồi tự nhập</FieldTitle>
      <FieldDescription>Không cần đưa mã quản trị cho Agent. Yêu cầu Agent xuất JSON đúng định dạng, sau đó dán hoặc chọn tệp để nhập.</FieldDescription>
      <Toolbar className="flex-wrap"><ToolbarGroup><Button size="sm" variant="outline" onClick={()=>copy(agentPrompt)}><Copy/>Sao chép lệnh JSON</Button>{onOpenImport&&<Button size="sm" variant="outline" onClick={()=>{onOpenChange(false);onOpenImport();}}>Mở trình nhập</Button>}</ToolbarGroup></Toolbar>
     </UiField>
     <Alert><AlertDescription>Mã quản trị tương đương quyền phụ huynh, chỉ gửi cho Agent đáng tin cậy, không gửi vào nhóm công khai hoặc ảnh chụp màn hình. Đổi mật khẩu quản trị sẽ làm mã cũ hết hiệu lực ngay.</AlertDescription></Alert>
    </FieldGroup>}
   </div>
   <DialogFooter className="border-t px-5 py-3">
    {aiTab==='api'&&aiItems.length===0&&<><FieldDescription aria-live="polite" className="me-auto hidden sm:block">{!configured?'Vui lòng nhấn «Cài đặt» ở trên để cấu hình API mô hình':aiLoading?(aiPhase==='queued'?'Đang chờ lượt tạo đề…':'Đang tạo câu hỏi, hoàn tất sẽ hiện bản xem trước…'):aiForm.fromWrongBook?'Sẽ tự động phân tích câu sai gần đây để tạo đề củng cố':'Kết quả sẽ được xem trước'}</FieldDescription><Button variant="outline" onClick={()=>onOpenChange(false)}>{aiLoading?'Dừng chờ':'Hủy'}</Button><Button onClick={generate} disabled={aiLoading||!configured}>{aiLoading?<Loader2 className="size-4 animate-spin"/>:<Sparkles/>}{aiLoading?(aiPhase==='queued'?'Đang chờ…':'Đang tạo…'):aiForm.fromWrongBook?'Tạo ngay biến thể câu sai':'Tạo câu hỏi'}</Button></>}
    {aiTab==='api'&&aiItems.length>0&&<><Button variant="outline" className="me-auto" onClick={()=>setAiItems([])} disabled={saveGenerated.isPending}>Tạo lại</Button><Button disabled={!aiSelected||saveGenerated.isPending} onClick={()=>{const fbBank=aiForm.bank.trim()||'Bộ đề mặc định',fbSubj=aiForm.subject.trim(),fbLvl=aiForm.level.trim();saveGenerated.mutate(aiItems.filter((q:any)=>q.include).map(({include,...q}:any)=>({...q,bank:q.bank||fbBank,subject:q.subject||fbSubj,level:q.level||fbLvl})));}}>{saveGenerated.isPending?'Đang lưu…':`Lưu ${aiSelected} câu vào bộ đề`}</Button></>}
    {aiTab==='agent'&&<Button variant="outline" onClick={()=>onOpenChange(false)}>Đóng</Button>}
   </DialogFooter>
  </DialogContent>
 </Dialog>;
}
