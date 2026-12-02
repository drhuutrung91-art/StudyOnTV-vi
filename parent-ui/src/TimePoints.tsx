import {Button} from '@/components/ui/button';
import {Input} from '@/components/ui/input';
import {Select,SelectContent,SelectItem,SelectTrigger,SelectValue} from '@/components/ui/select';
import {FieldDescription} from '@/components/ui/field';
import {Plus,Trash2} from 'lucide-react';
import {useEffect,useState,type ReactNode} from 'react';
import type {ExemptWindow,TimePoint} from './schema';

const DAYS=['T2','T3','T4','T5','T6','T7','CN'];
const HOURS=Array.from({length:24},(_,i)=>String(i).padStart(2,'0'));
const MINUTES=Array.from({length:60},(_,i)=>String(i).padStart(2,'0'));

/** ID theo giây: trang HTTP mạng LAN không phải ngữ cảnh an toàn, không dùng được crypto.randomUUID. */
function newId(prefix:string){return prefix+Date.now().toString(36)+Math.random().toString(36).slice(2,8);}

/** Bộ chọn giờ bắt đầu / kết thúc chính xác đến phút (hai dropdown Giờ + Phút, đồng bộ phong cách các mục khác trong tab). */
export function TimePicker({value,onChange,label}:{value:string;onChange:(value:string)=>void;label:string}){
 const [hour,minute]=/^\d\d:\d\d$/.test(value)?value.split(':'):['00','00'];
 const set=(h:string,m:string)=>onChange(h+':'+m);
 return <div className="flex items-center gap-1" role="group" aria-label={label}>
  <Select value={hour} onValueChange={h=>set(h,minute)}>
   <SelectTrigger size="sm" aria-label={label+' Giờ'} className="w-[4.5rem]"><SelectValue>{hour}</SelectValue></SelectTrigger>
   <SelectContent className="max-h-64">{HOURS.map(h=><SelectItem key={h} value={h}>{h}</SelectItem>)}</SelectContent>
  </Select>
  <span className="text-xs text-muted-foreground">:</span>
  <Select value={minute} onValueChange={m=>set(hour,m)}>
   <SelectTrigger size="sm" aria-label={label+' Phút'} className="w-[4.5rem]"><SelectValue>{minute}</SelectValue></SelectTrigger>
   <SelectContent className="max-h-64">{MINUTES.map(m=><SelectItem key={m} value={m}>{m}</SelectItem>)}</SelectContent>
  </Select>
 </div>;
}

function DayPicker({value,onChange,label}:{value:number[];onChange:(value:number[])=>void;label:string}){
 const days=Array.isArray(value)?value:[];
 return <div className="flex flex-wrap gap-1" role="group" aria-label={label+' Thứ'}>
  {DAYS.map((name,index)=>{
   const on=days.includes(index);
   return <Button key={name} type="button" size="sm" variant={on?'default':'outline'} aria-pressed={on}
    aria-label={label+' '+name} title={name} className="size-8 px-0"
    onClick={()=>onChange(on?days.filter(v=>v!==index):[...days,index].sort((a,b)=>a-b))}>{name}</Button>;
  })}
 </div>;
}

function Row({label,children,onRemove}:{label:string;children:ReactNode;onRemove:()=>void}){
 return <div className="space-y-3 rounded-xl border border-border/70 bg-muted/20 p-3">
  <div className="flex items-start gap-2">{children}
   <Button type="button" variant="ghost" size="icon" aria-label={'Xóa '+label} title="Xóa" className="size-8 shrink-0 text-muted-foreground" onClick={onRemove}><Trash2/></Button>
  </div>
 </div>;
}

function TimeFields({start,end,onStart,onEnd,label}:{start:string;end:string;onStart:(v:string)=>void;onEnd:(v:string)=>void;label:string}){
 return <>
  <div className="space-y-1"><span className="text-xs text-muted-foreground">Bắt đầu</span><TimePicker value={start} onChange={onStart} label={label+' Bắt đầu'}/></div>
  <div className="space-y-1"><span className="text-xs text-muted-foreground">Kết thúc</span><TimePicker value={end} onChange={onEnd} label={label+' Kết thúc'}/></div>
 </>;
}

function DailyMinutesInput({value,onChange,label}:{value:number|undefined;onChange:(value:number)=>void;label:string}){
 const fallback=value!=null&&Number.isFinite(value)?Math.min(480,Math.max(1,Math.round(value))):60;
 const [text,setText]=useState(String(fallback));
 const [focused,setFocused]=useState(false);
 useEffect(()=>{if(!focused)setText(String(fallback));},[fallback,focused]);
 const commit=(raw:string)=>{
  const trimmed=raw.trim();
  const parsed=trimmed===''?1:Number(trimmed);
  const next=Number.isFinite(parsed)?Math.min(480,Math.max(1,Math.round(parsed))):1;
  setText(String(next));
  if(next!==value)onChange(next);
 };
 return <Input className="h-8 w-24 text-center" type="number" inputMode="numeric" min={1} max={480} aria-label={label} value={text}
  onFocus={()=>setFocused(true)}
  onChange={e=>{
   const raw=e.target.value;
   setText(raw);
   const trimmed=raw.trim();
   if(trimmed!==''){const n=Number(trimmed);if(Number.isInteger(n)&&n>=1&&n<=480)onChange(n);}
  }}
  onBlur={e=>{setFocused(false);commit(e.target.value);}}
  onKeyDown={e=>{if(e.key==='Enter'){e.preventDefault();e.currentTarget.blur();}}}/>;
}

export default function TimePoints({points,exempt,onPoints,onExempt}:{
 points:TimePoint[];exempt:ExemptWindow[];onPoints:(value:TimePoint[])=>void;onExempt:(value:ExemptWindow[])=>void;
}){
 const list=Array.isArray(points)?points:[];
 const windows=Array.isArray(exempt)?exempt:[];
 const update=(index:number,patch:Partial<TimePoint>)=>onPoints(list.map((item,i)=>i===index?{...item,...patch}:item));
 const updateExempt=(index:number,patch:Partial<ExemptWindow>)=>onExempt(windows.map((item,i)=>i===index?{...item,...patch}:item));
 const add=()=>onPoints([...list,{id:newId('tp_'),name:'Học trực tuyến',days:[0,2,4],start:'19:00',end:'20:00',mode:'free' as const}]);
 const addExempt=()=>onExempt([...windows,{id:newId('ex_'),name:'Người lớn sử dụng',days:[5,6],start:'21:30',end:'23:00'}]);

 return <div className="space-y-4">
  <div className="flex flex-wrap items-center justify-between gap-2">
   <span className="text-sm font-medium">Khung giờ học trực tuyến</span>
   <Button type="button" size="sm" variant="outline" onClick={add} disabled={list.length>=50}><Plus/>Thêm khung giờ học</Button>
  </div>
  {list.length===0?<FieldDescription className="text-xs">Sau khi thêm có thể đặt có trừ thời lượng hay không và giới hạn riêng.</FieldDescription>
   :list.map((item,index)=><Row key={item.id||index} label={item.name||'Học trực tuyến'} onRemove={()=>onPoints(list.filter((_,i)=>i!==index))}>
    <div className="w-full space-y-3">
     <div className="flex flex-wrap items-end gap-3">
      <div className="min-w-36 flex-1 space-y-1"><span className="text-xs text-muted-foreground">Tên</span>
       <Input className="h-8" maxLength={20} placeholder="Học Toán trực tuyến" aria-label={'Khung giờ học trực tuyến '+(index+1)+' Tên'} value={item.name} onChange={e=>update(index,{name:e.target.value})}/>
      </div>
      <div className="space-y-1"><span className="text-xs text-muted-foreground">Thứ</span>
       <DayPicker value={item.days} onChange={days=>update(index,{days})} label={'Khung giờ học trực tuyến '+(index+1)}/>
      </div>
     </div>
     <div className="flex flex-wrap items-end gap-3">
      <TimeFields start={item.start} end={item.end} label={'Khung giờ học trực tuyến '+(index+1)}
       onStart={start=>update(index,{start})} onEnd={end=>update(index,{end})}/>
      <div className="space-y-1"><span className="text-xs text-muted-foreground">Mục đích</span>
       <Select value={item.mode||'free'} onValueChange={value=>update(index,{mode:value as TimePoint['mode'],dailyMinutes:value==='counted'?(item.dailyMinutes??60):undefined})}>
        <SelectTrigger size="sm" aria-label={'Khung giờ học trực tuyến '+(index+1)+' Mục đích'} className="w-36"><SelectValue>{item.mode==='counted'?'Tính vào hạn mức':'Dùng tự do'}</SelectValue></SelectTrigger>
        <SelectContent>
         <SelectItem value="free">Dùng tự do (không trừ giờ)</SelectItem>
         <SelectItem value="counted">Tính vào hạn mức mỗi ngày</SelectItem>
        </SelectContent>
       </Select>
      </div>
      {item.mode==='counted'&&<div className="space-y-1"><span className="text-xs text-muted-foreground">Giới hạn mỗi ngày · phút</span>
       <DailyMinutesInput value={item.dailyMinutes} label={'Khung giờ học trực tuyến '+(index+1)+' giới hạn phút mỗi ngày'} onChange={dailyMinutes=>update(index,{dailyMinutes})}/>
      </div>}
     </div>
    </div>
   </Row>)}
  <FieldDescription className="text-xs">Áp dụng theo thứ thực tế (không bị ảnh hưởng bởi "Ngày lễ theo giờ Chủ nhật"); giờ kết thúc sớm hơn giờ bắt đầu nghĩa là qua nửa đêm, ví dụ 23:30–00:30.</FieldDescription>

  <div className="flex flex-wrap items-center justify-between gap-2 border-t border-border/60 pt-4">
   <span className="text-sm font-medium">Khung giờ miễn trừ cho người lớn</span>
   <Button type="button" size="sm" variant="outline" onClick={addExempt} disabled={windows.length>=50}><Plus/>Thêm miễn trừ</Button>
  </div>
  {windows.length===0?<FieldDescription className="text-xs">Đến giờ tự động mở khóa; độ ưu tiên cao hơn khung giờ học trực tuyến.</FieldDescription>
   :windows.map((item,index)=><Row key={item.id||index} label={item.name||'Miễn trừ người lớn'} onRemove={()=>onExempt(windows.filter((_,i)=>i!==index))}>
    <div className="w-full space-y-3">
     <div className="flex flex-wrap items-end gap-3">
      <div className="min-w-36 flex-1 space-y-1"><span className="text-xs text-muted-foreground">Tên</span>
       <Input className="h-8" maxLength={20} placeholder="Người lớn xem phim" aria-label={'Miễn trừ người lớn '+(index+1)+' Tên'} value={item.name} onChange={e=>updateExempt(index,{name:e.target.value})}/>
      </div>
      <div className="space-y-1"><span className="text-xs text-muted-foreground">Thứ</span>
       <DayPicker value={item.days} onChange={days=>updateExempt(index,{days})} label={'Miễn trừ người lớn '+(index+1)}/>
      </div>
     </div>
     <div className="flex flex-wrap items-end gap-3">
      <TimeFields start={item.start} end={item.end} label={'Miễn trừ người lớn '+(index+1)}
       onStart={start=>updateExempt(index,{start})} onEnd={end=>updateExempt(index,{end})}/>
     </div>
    </div>
   </Row>)}
 </div>;
}
