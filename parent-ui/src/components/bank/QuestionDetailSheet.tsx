import {Check,Copy,ChevronLeft,ChevronRight,Pause,Pencil,Play,Trash2} from 'lucide-react';
import {resolveMediaUrl} from '@/api';
import {Button} from '@/components/ui/button';
import {Badge} from '@/components/ui/badge';
import {Field as UiField,FieldDescription,FieldGroup,FieldTitle} from '@/components/ui/field';
import {Sheet,SheetContent,SheetDescription,SheetFooter,SheetHeader,SheetTitle} from '@/components/ui/sheet';
import {Toolbar,ToolbarGroup} from '@/components/ui/toolbar';
import {MathText,Stars,answerOf,labels,questionImages} from './shared';

/** Ngăn kéo chi tiết câu hỏi: Câu trước / Câu sau chỉ lật trong trang hiện tại. */
export default function QuestionDetailSheet({current,items,togglePending,onNavigate,onClose,onEdit,onCopy,onToggleEnabled,onRemove}:{
 current:any;
 items:any[];
 togglePending?:boolean;
 onNavigate:(id:string|null)=>void;
 onClose:()=>void;
 onEdit:(q:any,copy?:boolean)=>void;
 onCopy:(q:any)=>void;
 onToggleEnabled?:(q:any)=>void;
 onRemove:(q:any)=>void;
}){
 const index=current?items.findIndex((q:any)=>q.id===current.id):-1;
 return <Sheet open={!!current} onOpenChange={open=>{if(!open)onClose();}}>
  <SheetContent className="w-full gap-0 p-0 sm:max-w-[520px]">
   {current&&<>
   <SheetHeader className="border-b px-5 py-4 pe-12">
    <SheetTitle>Chi tiết câu hỏi</SheetTitle>
    <SheetDescription className="font-mono"># {current.id.slice(0,8)}</SheetDescription>
   </SheetHeader>
   <div className="flex-1 overflow-y-auto px-5 py-4">
    <Toolbar className="mb-4 flex-wrap"><ToolbarGroup><Badge variant="secondary">{labels[current.type]||'Chọn 1'}</Badge><Stars n={current.difficulty||2}/>{current.enabled===false&&<Badge variant="outline">Đã tạm dừng</Badge>}</ToolbarGroup><ToolbarGroup className="text-xs text-muted-foreground">{current.subject&&<span>{current.subject}</span>}{current.level&&<span>· {current.level}</span>}</ToolbarGroup></Toolbar>
    <MathText text={current.q} className="mb-4 whitespace-pre-wrap text-sm font-medium leading-6"/>
    {questionImages(current).length>0&&<div className="mb-5 flex flex-wrap gap-2">{questionImages(current).map((src,i)=><img key={i} src={resolveMediaUrl(src)} alt={`Ảnh minh họa câu hỏi ${i+1}`} className="max-h-52 rounded-md border bg-muted/20 object-contain"/>)}</div>}
    {['single','multiple','boolean'].includes(current.type)&&<FieldGroup className="mb-5 gap-2">{(current.type==='boolean'?['Đúng','Sai']:current.a||[]).map((opt:string,i:number)=>{const on=current.type==='multiple'?(current.correctIndices||[]).includes(i):i===current.k;const optImg=Array.isArray(current.optionImages)?current.optionImages[i]:'';return <UiField key={i} orientation="horizontal" className={'gap-2.5 rounded-md border p-2.5 text-sm '+(on?'border-primary/40 bg-primary/5':'')}><span className={'flex size-5 shrink-0 items-center justify-center rounded-full border text-xs '+(on?'border-primary bg-primary text-primary-foreground':'text-muted-foreground')}>{on?<Check className="size-3"/>:String.fromCharCode(65+i)}</span><div className="min-w-0 flex-1 space-y-1.5">{optImg&&<img src={resolveMediaUrl(optImg)} alt={`Ảnh lựa chọn ${String.fromCharCode(65+i)}`} className="max-h-28 rounded border bg-muted/20 object-contain"/>}{String(opt||'').trim()&&<MathText text={opt} className="whitespace-pre-wrap"/>}</div></UiField>;})}</FieldGroup>}
    <FieldGroup className="mb-5 gap-3"><UiField><FieldTitle>{current.type==='text'?'Đáp án chấp nhận':current.type==='subjective'?'Đáp án tham khảo':'Đáp án'}</FieldTitle><MathText text={current.type==='text'?(current.answers||[]).join('\n'):answerOf(current)} className="whitespace-pre-wrap text-sm leading-6 text-foreground"/></UiField>{current.type==='subjective'&&current.rubric&&<UiField><FieldTitle>Tiêu chí chấm điểm</FieldTitle><MathText text={current.rubric} className="whitespace-pre-wrap text-sm leading-6 text-foreground"/></UiField>}{current.tip&&<UiField><FieldTitle>Giải thích</FieldTitle><MathText text={current.tip} className="whitespace-pre-wrap text-sm leading-6 text-muted-foreground"/></UiField>}</FieldGroup>
    <FieldGroup className="gap-2"><UiField><FieldTitle>Thông tin câu hỏi</FieldTitle><FieldDescription>Bộ đề: {current.bank||'Bộ đề mặc định'} · Đã ra {current.stats?.presented||0} lần · Đã trả lời {current.stats?.answered||0} lần · Tỷ lệ đúng {current.stats?.answered?Math.round(current.stats.correct/current.stats.answered*100):0}% · Lần gần nhất: {current.stats?.lastCorrect===false?'Sai':current.stats?.lastCorrect===true?'Đúng':'Chưa làm'}</FieldDescription></UiField><UiField><FieldTitle>Mã câu hỏi</FieldTitle><FieldDescription className="break-all font-mono">{current.id}</FieldDescription></UiField></FieldGroup>
   </div>
   <SheetFooter className="gap-0 border-t p-3">
    <Toolbar className="flex-wrap gap-2">
     <ToolbarGroup><Button size="sm" variant="outline" disabled={index<=0} onClick={()=>onNavigate(items[index-1]?.id||null)}><ChevronLeft/>Câu trước</Button><Button size="sm" variant="outline" disabled={index<0||index>=items.length-1} onClick={()=>onNavigate(items[index+1]?.id||null)}>Câu sau<ChevronRight/></Button></ToolbarGroup>
     <ToolbarGroup className="ms-auto">{onToggleEnabled&&<Button size="sm" variant={current.enabled===false?'outline':'ghost'} disabled={togglePending} onClick={()=>onToggleEnabled(current)}>{current.enabled===false?<><Play/>Khôi phục</>:<><Pause/>Tạm dừng</>}</Button>}<Button size="sm" variant="ghost" onClick={()=>onCopy(current)}><Copy/>Sao chép</Button><Button size="sm" onClick={()=>onEdit(current)}><Pencil/>Sửa</Button><Button size="sm" variant="ghost" className="text-destructive" onClick={()=>onRemove(current)}><Trash2/>Xóa</Button></ToolbarGroup>
    </Toolbar>
   </SheetFooter>
   </>}
  </SheetContent>
 </Sheet>;
}
