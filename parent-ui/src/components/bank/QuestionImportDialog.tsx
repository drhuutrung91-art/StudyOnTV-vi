import {useEffect,useRef,useState} from 'react';
import {useMutation,useQueryClient} from '@tanstack/react-query';
import {Upload} from 'lucide-react';
import {toast} from 'sonner';
import {Button} from '@/components/ui/button';
import {Dialog,DialogContent,DialogDescription,DialogFooter,DialogHeader,DialogTitle} from '@/components/ui/dialog';
import {FieldDescription,FieldGroup} from '@/components/ui/field';
import {Input} from '@/components/ui/input';
import {Textarea} from '@/components/ui/textarea';
import {Toolbar,ToolbarGroup} from '@/components/ui/toolbar';
import {api} from '@/api';
import {extractDocument,parseQuestionText} from '@/document-import';
import {browserFileDropAvailable,singleFileDrop} from '@/file-drop';
import {normalizeBank,parseBankJson} from '@/question-import';
import {Field} from './shared';
import type {BankMeta} from './QuestionFilters';

/** Nhập bộ đề: JSON / Word / PDF / văn bản thuần, làm mới trang bộ đề sau khi nhập thành công */
export default function QuestionImportDialog({open,onOpenChange,meta,onImported}:{
 open:boolean;
 onOpenChange:(open:boolean)=>void;
 meta:BankMeta;
 onImported:(message:string)=>void;
}){
 const client=useQueryClient();
 const [importBank,setImportBank]=useState('Bộ đề mặc định');
 const [importSubject,setImportSubject]=useState('');
 const [importLevel,setImportLevel]=useState('');
 const [text,setText]=useState('');
 const [fileName,setFileName]=useState('');
 const [documentBusy,setDocumentBusy]=useState(false);
 const [parsedCount,setParsedCount]=useState<number|null>(null);
 const file=useRef<HTMLInputElement>(null);
 // Mỗi lần mở đều bắt đầu trống để tránh nhập trùng JSON đã dán lần trước
 useEffect(()=>{if(open){setText('');setFileName('');setParsedCount(null);}},[open]);
 const trimmed=text.replace(/^\uFEFF/,'').trim();
 const isJson=trimmed.startsWith('{')||trimmed.startsWith('[');
 const needsParse=!!trimmed&&!isJson;
 // Giữ lý do bỏ qua qua một lần gọi API để thông báo sau khi nhập thành công
 const pendingIssues=useRef<{index:number,reason:string}[]>([]);
 const importing=useMutation({
  mutationFn:(items:any[])=>api('/api/questions','POST',{items},60000),
  onSuccess:(r:any)=>{
   client.invalidateQueries({queryKey:['bank']});
   client.invalidateQueries({queryKey:['bank-meta']});
   client.invalidateQueries({queryKey:['analytics']});
   onOpenChange(false);
   onImported(`Đã nhập ${r.added} câu`);
   const skipped=pendingIssues.current;pendingIssues.current=[];
   if(skipped.length){
    const shown=skipped.slice(0,3).map(i=>`Câu ${i.index}: ${i.reason}`).join('; ');
    toast.warning(`Đã bỏ qua ${skipped.length} câu (${shown}${skipped.length>3?' v.v.':''})`,{duration:8000});
   }
  },
  onError:(e:any)=>{pendingIssues.current=[];toast.error(e.message);},
 });
 const busy=importing.isPending||documentBusy;
 const canDrop=browserFileDropAvailable();
 async function readDocument(f:File){
  if(busy)return;
  if(f.size>20000000)return toast.error('Tệp vượt quá 20 MB, vui lòng tách nhỏ để nhập');
  setDocumentBusy(true);
  try{
   setText(await extractDocument(f));
   setFileName(f.name);
   setParsedCount(null);
  }
  catch(error:any){toast.error(error.message||'Đọc tài liệu thất bại');}
  finally{setDocumentBusy(false);}
 }
 function importNow(){
  try{
   const raw=text.replace(/^\uFEFF/,'').trim();
   if(!raw)return toast.error('Vui lòng dán nội dung bộ đề hoặc chọn tệp trước');
   if(!raw.startsWith('{')&&!raw.startsWith('[')){
    const items=parseQuestionText(raw);
    setText(JSON.stringify({items},null,2));
    setParsedCount(items.length);
    toast.success(`Đã phân tích được ${items.length} câu hỏi, vui lòng nhấn «Xác nhận nhập bộ đề» bên dưới để hoàn tất`);
    return;
   }
   const result=normalizeBank(parseBankJson(raw));
   const allowedItems:any[]=[];
   const issues=[...result.issues];
   result.items.forEach((q:any,idx:number)=>{
    if(q.type==='text'||q.type==='subjective')issues.push({index:idx+1,reason:'Đã bỏ dạng điền từ / tự luận'});
    else allowedItems.push(q);
   });
   if(!allowedItems.length){
    const first=issues[0];
    return toast.error(first?`Không có câu hỏi trắc nghiệm hợp lệ để nhập: Câu ${first.index}: ${first.reason}`:'Bộ đề không được để trống');
   }
   pendingIssues.current=issues;
   const bank=importBank.trim()||'Bộ đề mặc định',subject=importSubject.trim(),level=importLevel.trim();
   importing.mutate(allowedItems.map((q:any)=>({...q,bank:q.bank||bank,subject:q.subject||subject,level:q.level||level})));
  }catch(error:any){toast.error(error.message||'Định dạng bộ đề không hợp lệ');}
 }
 return <Dialog open={open} onOpenChange={next=>{if(!next&&busy)return;onOpenChange(next);}}>
  <DialogContent
   className="group/import grid max-h-[90dvh] w-[calc(100%-1.5rem)] grid-rows-[auto_minmax(0,1fr)_auto] gap-0 overflow-hidden p-0 sm:max-w-2xl"
   onInteractOutside={e=>{if(busy)e.preventDefault();}}
   onEscapeKeyDown={e=>{if(busy)e.preventDefault();}}
   {...(canDrop?singleFileDrop(readDocument,busy):{})}
  >
   <DialogHeader className="border-b px-5 py-4">
    <DialogTitle>Nhập bộ đề</DialogTitle>
    <DialogDescription>Hỗ trợ tệp Word (.docx), PDF, văn bản thuần hoặc JSON; chọn tài liệu rồi làm theo 2 bước để phân tích và xác nhận nhập.</DialogDescription>
   </DialogHeader>
   <div className="min-h-0 overflow-y-auto px-5 py-4">
    <FieldGroup className="gap-4">
     <Field label="Nhập vào bộ đề"><Input value={importBank} onChange={e=>setImportBank(e.target.value)} placeholder="Bộ đề mặc định"/></Field>
     <FieldGroup className="grid grid-cols-1 gap-4 sm:grid-cols-2">
      <Field label="Môn học mặc định (tùy chọn)"><Input list="bank-subjects" value={importSubject} onChange={e=>setImportSubject(e.target.value)} placeholder="Ví dụ: Toán"/></Field>
      <Field label="Lớp mặc định (tùy chọn)"><Input list="bank-levels" value={importLevel} onChange={e=>setImportLevel(e.target.value)} placeholder="Ví dụ: Lớp 5"/></Field>
     </FieldGroup>
     <input className="sr-only" tabIndex={-1} type="file" ref={file} accept=".json,.docx,.pdf,.txt,application/json,text/plain,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document" onChange={e=>{
      const selected=e.currentTarget.files?.[0];
      e.currentTarget.value='';
      if(selected)void readDocument(selected);
     }}/>
     <div className="space-y-2 rounded-lg border border-border/70 bg-muted/25 p-3 group-data-[file-drag]/import:bg-accent">
      <div className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
       <span className={!parsedCount?'font-medium text-foreground':''}>1. Chọn Word / PDF / JSON hoặc dán văn bản</span>
       <span>→</span>
       <span className={parsedCount!==null?'font-medium text-primary':''}>2. Xem trước và xác nhận nhập</span>
      </div>
      <Toolbar className="flex-wrap gap-2">
       <ToolbarGroup><Button type="button" variant="outline" size="sm" disabled={busy} onClick={()=>{if(file.current){file.current.value='';file.current.click();}}}><Upload/>{documentBusy?'Đang đọc tài liệu…':'Chọn tệp Word / PDF / JSON'}</Button><span className="max-w-64 truncate text-xs text-muted-foreground">{fileName||'Chưa chọn tệp'}</span></ToolbarGroup>
      </Toolbar>
      {canDrop&&<FieldDescription className="hidden can-hover:block">Cũng có thể kéo thả tệp trực tiếp vào hộp thoại này</FieldDescription>}
     </div>
     {parsedCount!==null&&isJson&&(
      <div className="rounded-lg border border-emerald-500/30 bg-emerald-500/5 px-3 py-2 text-xs leading-5 text-emerald-700 dark:text-emerald-400">
       ✓ Đã phân tích thành công <b>{parsedCount}</b> câu hỏi và chuyển sang định dạng chuẩn. Sau khi kiểm tra xong, nhấn «Xác nhận nhập» bên dưới để lưu.
      </div>
     )}
     <Field label={isJson?'JSON bộ đề chuẩn (đã sẵn sàng nhập)':'Nội dung tài liệu / câu hỏi (hỗ trợ dán chữ Word/PDF hoặc JSON)'}>
      <FieldDescription>
       {needsParse
        ?'Hiện đang là văn bản thuần, nhấn «Phân tích câu hỏi từ tài liệu» ở dưới để tự động nhận diện đề bài, lựa chọn và đáp án trước khi xác nhận nhập.'
        :'Chỉ bổ sung phân loại mặc định cho các câu chưa có môn học / lớp, các câu đã có sẽ giữ nguyên.'}
      </FieldDescription>
      <Textarea
       aria-label="JSON bộ đề"
       className="min-h-52 font-mono text-xs"
       placeholder="Chọn tệp Word / PDF / JSON ở trên, hoặc dán trực tiếp văn bản câu hỏi / JSON bộ đề…"
       value={text}
       onChange={e=>{setText(e.target.value);if(parsedCount!==null)setParsedCount(null);}}
      />
     </Field>
     <datalist id="bank-subjects">{meta.subjects.map(v=><option key={v} value={v}/>)}</datalist>
     <datalist id="bank-levels">{meta.levels.map(v=><option key={v} value={v}/>)}</datalist>
    </FieldGroup>
   </div>
   <DialogFooter className="border-t px-5 py-3">
    <Button variant="outline" disabled={busy} onClick={()=>onOpenChange(false)}>Hủy</Button>
    <Button onClick={importNow} disabled={busy}>
     {importing.isPending
      ?'Đang nhập…'
      :needsParse
       ?'Phân tích câu hỏi (Bước 1)'
       :parsedCount!==null
        ?`Xác nhận nhập ${parsedCount} câu`
        :'Nhập bộ đề'}
    </Button>
   </DialogFooter>
  </DialogContent>
 </Dialog>;
}
