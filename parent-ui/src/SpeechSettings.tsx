import {useEffect,useRef,useState} from 'react';
import {useMutation,useQuery,useQueryClient} from '@tanstack/react-query';
import {Volume2} from 'lucide-react';
import {api} from './api';
import {Button} from '@/components/ui/button';
import {Card,CardContent} from '@/components/ui/card';
import {SectionHeading} from '@/components/ui/section-heading';
import {SaveStatus,type SaveState} from '@/components/ui/save-status';
import {Field,FieldDescription,FieldError,FieldGroup,FieldLabel} from '@/components/ui/field';
import {Input} from '@/components/ui/input';
import {Item,ItemActions,ItemContent,ItemDescription,ItemGroup,ItemTitle} from '@/components/ui/item';
import {Select,SelectContent,SelectItem,SelectTrigger,SelectValue} from '@/components/ui/select';
import {Switch} from '@/components/ui/switch';

// deepseek: Tổng hợp giọng nói DeepSeek. TV cũ (Huawei Smart Screen, TCL...) thường không có bộ đọc TTS tích hợp, chọn cái này mới có tiếng
const modes=['system','edge','auto','deepseek','azure','aliyun'];
const modeLabels:Record<string,string>={system:'Giọng nói hệ thống cục bộ',edge:'Giọng nói Microsoft Edge (Miễn phí)',auto:'Tự động',deepseek:'Giọng nói DeepSeek (Khuyên dùng)',azure:'Azure',aliyun:'Alibaba Cloud'};
// Mỗi kênh giải thích rõ sự khác biệt và điều kiện trong 1 câu, phụ huynh không phải đoán vì sao bấm đọc không có tiếng (#128)
const modeHints:Record<string,string>={
 system:'Dùng được ngoại tuyến; nếu không có tiếng hãy bấm "Kiểm tra giọng cục bộ" bên dưới',
 edge:'Đọc trực tuyến miễn phí, lỗi tự động chuyển về giọng cục bộ',
 auto:'Ưu tiên Cloud Key, nếu không sẽ lần lượt dùng giọng cục bộ và Edge miễn phí',
 deepseek:'Chất lượng tốt nhất, cần DeepSeek Key',
 azure:'Cần Azure Region và Key',
 aliyun:'Cần Alibaba Cloud AppKey và AccessKey',
};
const speechRates:[string,string][]=[['0.8','0.8x (Chậm hơn)'],['1','1.0x (Bình thường)'],['1.2','1.2x (Nhanh hơn)'],['1.4','1.4x (Nhanh)']];
const edgeVoices:[string,string][]=[['auto','Tự động chọn theo ngôn ngữ câu hỏi'],['vi-VN-HoaiMyNeural','Hoài My (Tiếng Việt - Nữ)'],['vi-VN-NamMinhNeural','Nam Minh (Tiếng Việt - Nam)'],['zh-CN-XiaoxiaoNeural','Xiaoxiao (Nữ Phổ thông)'],['zh-CN-YunxiNeural','Yunxi (Nam Phổ thông)'],['zh-CN-YunjianNeural','Yunjian (Nam thuyết minh Phổ thông)'],['zh-CN-XiaoyiNeural','Xiaoyi (Giọng trẻ em/Nữ Phổ thông)'],['zh-HK-HiuGaaiNeural','HiuGaai (Nữ Quảng Đông)'],['zh-TW-HsiaoChenNeural','HsiaoChen (Nữ Đài Loan)'],['en-US-JennyNeural','Jenny (Tiếng Anh - Mỹ)'],['en-GB-SoniaNeural','Sonia (Tiếng Anh - Anh)']];
const deepseekVoices:[string,string][]=[['stella','stella (Nữ)'],['tide','tide (Nam)']];
const recognizeModes:[string,string][]=[['system','Nhận dạng của hệ thống thiết bị'],['auto','Tự động (dùng DeepSeek nếu có Key)'],['deepseek','Chuyển lời nói DeepSeek']];
/** #126: Ngôn ngữ đọc cấp thiết bị. Rỗng = theo nhãn của từng câu hỏi, "system" = theo ngôn ngữ hệ thống */
const readLanguages:[string,string][]=[['auto','Theo nhãn từng câu hỏi'],['system','Theo ngôn ngữ hệ thống thiết bị'],['vi-VN','Tiếng Việt (Việt Nam)'],['en-US','Tiếng Anh (Mỹ)'],['en-GB','Tiếng Anh (Anh)'],['zh-CN','Tiếng Trung (Phổ thông)'],['zh-HK','Tiếng Quảng Đông'],['zh-TW','Tiếng Trung (Đài Loan)']];
const readLanguageValue=(value:any)=>(readLanguages.some(([v])=>v===value)?value:'auto');
/** Nội dung đọc: chỉ đọc đề bài, đề bài kèm lựa chọn, thêm đáp án đúng (đáp án chỉ đọc sau khi trả lời, không lộ trước) */
const readScopes:[string,string][]=[['question','Chỉ đọc câu hỏi'],['questionOptions','Câu hỏi và lựa chọn'],['questionOptionsAnswer','Câu hỏi, lựa chọn và đáp án']];
const readScopeValue=(value:any)=>(readScopes.some(([v])=>v===value)?value:'question');
const labels:Record<string,string>={azureRegion:'Vùng Azure',azureVoice:'Giọng Azure',azureKey:'Azure Key',aliyunAppKey:'Alibaba Cloud AppKey',aliyunAccessKeyId:'Alibaba Cloud AccessKey ID',aliyunSecret:'Alibaba Cloud AccessKey Secret',aliyunVoice:'Giọng Alibaba Cloud',deepseekKey:'DeepSeek API Key',deepseekVoice:'Giọng DeepSeek',recognizeMode:'Nhận dạng giọng nói khi làm bài'};
const azureFields=['azureRegion','azureVoice','azureKey'],aliyunFields=['aliyunAppKey','aliyunAccessKeyId','aliyunSecret','aliyunVoice'],deepseekFields=['deepseekKey','deepseekVoice'];

function validate(form:any){
 const errors:Record<string,string>={};
 if(!modes.includes(form.mode))errors.mode='Vui lòng chọn nguồn giọng đọc hợp lệ';
 if(String(form.readLanguage??'')!=='' && readLanguageValue(form.readLanguage)==='auto')errors.readLanguage='Vui lòng chọn ngôn ngữ đọc hợp lệ';
 if(form.recognizeMode&&!recognizeModes.some(([value])=>value===form.recognizeMode))errors.recognizeMode='Vui lòng chọn phương thức nhận dạng giọng nói hợp lệ';
 if(form.deepseekVoice&&!deepseekVoices.some(([value])=>value===form.deepseekVoice))errors.deepseekVoice='Vui lòng chọn giọng DeepSeek hợp lệ';
 if(form.readScope&&!readScopes.some(([value])=>value===form.readScope))errors.readScope='Vui lòng chọn nội dung đọc hợp lệ';
 for(const key of [...azureFields,...aliyunFields,...deepseekFields]){
  const limit=key==='azureKey'||key==='aliyunSecret'?500:200;
  if(String(form[key]??'').length>limit)errors[key]=`${labels[key]} không được vượt quá ${limit} ký tự`;
 }
 if(!/^[a-z0-9-]*$/.test(String(form.azureRegion??'').trim()))errors.azureRegion='Vùng Azure chỉ được chứa chữ thường, số và dấu gạch ngang';
 return errors;
}

export default function SpeechSettings({sessionId}:{sessionId:number}){
 const client=useQueryClient();
 const query=useQuery({queryKey:['speech',sessionId],queryFn:()=>api('/api/speech')});
 const [form,setForm]=useState<any>({mode:'auto',autoRead:false}),[dirty,setDirty]=useState(false);
 const [saved,setSaved]=useState(false),[saveError,setSaveError]=useState(''),[failedSignature,setFailedSignature]=useState('');
 const [customDeepseekKey,setCustomDeepseekKey]=useState(false);
 // #128 Tự kiểm tra giọng nói cục bộ: việc dò có thể chặn phía thiết bị từ vài trăm ms đến 3 giây, chỉ chạy khi bấm nút, không tự lưu
 const [probe,setProbe]=useState<any>(null),[probing,setProbing]=useState(false),[testing,setTesting]=useState(false);
 const errors=validate(form),validationError=Object.values(errors)[0]||'';
 const signature=JSON.stringify(form),latestSignature=useRef(signature);
 latestSignature.current=signature;
 const dirtyRef=useRef(dirty);
 dirtyRef.current=dirty;
 // Giữ lại Key đã nhập trong ô khi làm mới cài đặt: nếu tự động lưu xong mà xóa trắng, người nhập chậm sẽ bị mất một nửa, trông như "không lưu được"
 useEffect(()=>{if(query.data&&!dirty)setForm((old:any)=>({...query.data,azureKey:old.azureKey,aliyunSecret:old.aliyunSecret,deepseekKey:old.deepseekKey}));},[query.data,dirty]);
 const change=(key:string,value:any)=>{setDirty(true);setSaved(false);setSaveError('');setForm((old:any)=>({...old,[key]:value}));};
 const checkTts=async()=>{
  setProbing(true);
  try{
   const probeUrl=`/api/speech/probe?language=${encodeURIComponent(form.readLanguage||'')}`;
   const [result,engines]=await Promise.all([api(probeUrl),api('/api/speech/engines')]);
   setProbe({...result,engines:engines?.engines||[]});
  }catch(e:any){setProbe({ok:false,hint:'Kiểm tra thất bại: '+(e?.message||'Vui lòng thử lại')});}
  finally{setProbing(false);}
 };
 const testSpeak=async()=>{
  setTesting(true);
  try{
   const result=await api('/api/speech/test','POST',{text:'Hôm nay thời tiết thật đẹp'});
   const ok=result?.ok!==false&&result?.reason!=='engine-unavailable';
   setProbe((old:any)=>({...old,testOk:ok,testHint:ok?'Đã gửi TV đọc một câu: nghe thấy tiếng nghĩa là cài đặt hiện tại đọc bình thường':`Đọc thất bại: ${result?.message||result?.reason||'Nguyên nhân không xác định'}`}));
  }catch(e:any){setProbe((old:any)=>({...old,testOk:false,testHint:'Thử nghiệm thất bại: '+(e?.message||'Vui lòng thử lại')}));}
  finally{setTesting(false);}
 };
 const installVoice=async()=>{
  try{
   const result=await api('/api/speech/install-voice','POST',{});
   if(!result?.ok)setProbe((old:any)=>({...old,hint:'TV này không có mục "Cài đặt dữ liệu giọng nói", vui lòng vào Cài đặt → Trợ năng → Chuyển văn bản thành giọng nói để cài gói ngôn ngữ'}));
  }catch(e:any){setProbe((old:any)=>({...old,hint:'Mở trang cài đặt thất bại: '+(e?.message||'Vui lòng cài trong cài đặt hệ thống')}));}
 };
 const save=useMutation({
  mutationFn:(body:any)=>{const {clearKeys:_c,...payload}=body||{};return api('/api/speech','PUT',payload);},
  onMutate:()=>setSaveError(''),
  onSuccess:(r,body)=>{
   client.setQueryData(['speech',sessionId],r);
   if(latestSignature.current===JSON.stringify(body)){setForm((old:any)=>({...r,azureKey:old.azureKey,aliyunSecret:old.aliyunSecret,deepseekKey:old.deepseekKey}));setDirty(false);setSaved(true);setFailedSignature('');}
  },
  onError:(e:any,body)=>{setSaveError(e.message||'Tự động lưu thất bại, vui lòng thử lại');setFailedSignature(JSON.stringify(body));}
 });
 const clearKeys=useMutation({
  mutationFn:()=>api('/api/speech','PUT',{clearKeys:true}),
  onMutate:()=>{
   setSaveError('');setSaved(false);setFailedSignature('');setDirty(false);
   setForm((old:any)=>{const {clearKeys:_c,...rest}=old||{};return {...rest,azureKey:'',aliyunSecret:'',deepseekKey:''};});
  },
  onSuccess:r=>{
   client.setQueryData(['speech',sessionId],r);
   if(!dirtyRef.current){
    setForm((old:any)=>({...r,azureKey:old.azureKey,aliyunSecret:old.aliyunSecret,deepseekKey:old.deepseekKey}));
    setSaved(true);
   }else{
    setForm((old:any)=>({...old,azureKeySet:r.azureKeySet,aliyunSecretSet:r.aliyunSecretSet,deepseekKeySet:r.deepseekKeySet,deepseekInherited:r.deepseekInherited}));
   }
  },
  onError:(e:any)=>setSaveError(e?.message||'Xóa khóa thất bại, vui lòng thử lại'),
 });
 const busy=save.isPending||clearKeys.isPending;
 useEffect(()=>{
  // Chỉ cấm lưu khi "chưa từng đọc được cài đặt": sau khi đã đọc được thì dù lần làm mới nào lỗi vẫn có giá trị form đáng tin cậy
  if(!dirty||validationError||!query.data||busy||failedSignature===signature)return;
  const timer=window.setTimeout(()=>save.mutate(form),700);
  return()=>window.clearTimeout(timer);
 },[dirty,validationError,query.data,busy,failedSignature,signature]);
 const saveState:SaveState=busy?'saving':saveError?'error':dirty?(validationError?'error':'pending'):saved?'saved':'idle';
 const edgeVisible=form.mode==='edge',azureVisible=form.mode==='azure',aliyunVisible=form.mode==='aliyun';
 const deepseekVisible=form.mode==='deepseek';
 const hiddenErrors=Object.entries(errors).filter(([key])=>!((azureFields.includes(key)&&azureVisible)||(aliyunFields.includes(key)&&aliyunVisible)||(deepseekFields.includes(key)&&deepseekVisible)||key==='mode'||key==='recognizeMode'));
 const input=(key:string,label:string,password=false)=>{
  const error=errors[key],id=`speech-${key}`;
  return <Field key={key} data-invalid={!!error}>
   <FieldLabel htmlFor={id}>{label}</FieldLabel>
   <Input id={id} aria-label={label} aria-invalid={!!error} type={password?'password':'text'} autoComplete="off" value={form[key]||''} placeholder={password&&form[key+'Set']?'Để trống để giữ nguyên':''} onChange={e=>change(key,e.target.value)}/>
   {password&&form[key+'Set']&&<FieldDescription className="text-xs">Khóa đã được lưu, để trống sẽ giữ nguyên giá trị cũ.</FieldDescription>}
   <FieldError>{error}</FieldError>
  </Field>;
 };

 return <section className="space-y-2">
  <SectionHeading icon={Volume2} title="Đọc câu hỏi" description='TV không có giọng đọc tích hợp hãy chọn "Tự động" hoặc "Giọng nói DeepSeek"' action={<SaveStatus state={saveState}/>}/>
  <Card className="gap-0 overflow-hidden py-0 shadow-xs">
  <CardContent className="px-4 sm:px-5">
   <ItemGroup className="divide-y divide-border/60">
    <Item size="sm" className="rounded-none px-0 py-4" id="setting-auto-read">
     <ItemContent><ItemTitle>Tự động đọc câu hỏi</ItemTitle></ItemContent>
     <ItemActions><Switch aria-label="Tự động đọc câu hỏi" checked={!!form.autoRead} onCheckedChange={value=>change('autoRead',value)}/></ItemActions>
    </Item>
    <Item size="sm" className="rounded-none px-0 py-4" id="setting-read-scope" data-invalid={!!errors.readScope}>
     <ItemContent><ItemTitle>Nội dung đọc</ItemTitle><ItemDescription className="text-xs">Chọn "và đáp án" sẽ đọc sau khi trả lời, không lộ trước.</ItemDescription><FieldError>{errors.readScope}</FieldError></ItemContent>
     <ItemActions>
      <Select value={readScopeValue(form.readScope)} onValueChange={value=>change('readScope',value)}>
       <SelectTrigger aria-label="Nội dung đọc" aria-invalid={!!errors.readScope} className="w-full sm:w-52"><SelectValue>{readScopes.find(([value])=>value===readScopeValue(form.readScope))?.[1]}</SelectValue></SelectTrigger>
       <SelectContent>{readScopes.map(([value,label])=><SelectItem key={value} value={value}>{label}</SelectItem>)}</SelectContent>
      </Select>
     </ItemActions>
    </Item>
    <Item size="sm" className="rounded-none px-0 py-4" data-invalid={!!errors.readLanguage}>
     <ItemContent><ItemTitle>Ngôn ngữ đọc</ItemTitle><ItemDescription className="text-xs">Chọn "Theo ngôn ngữ hệ thống thiết bị" nếu muốn dùng ngôn ngữ mặc định của máy.</ItemDescription><FieldError>{errors.readLanguage}</FieldError></ItemContent>
     <ItemActions>
      <Select value={readLanguageValue(form.readLanguage)} onValueChange={value=>change('readLanguage',value==='auto'?'':value)}>
       <SelectTrigger aria-label="Ngôn ngữ đọc" aria-invalid={!!errors.readLanguage} className="w-full sm:w-52"><SelectValue>{readLanguages.find(([value])=>value===readLanguageValue(form.readLanguage))?.[1]}</SelectValue></SelectTrigger>
       <SelectContent>{readLanguages.map(([value,label])=><SelectItem key={value} value={value}>{label}</SelectItem>)}</SelectContent>
      </Select>
     </ItemActions>
    </Item>
    <Item size="sm" className="rounded-none px-0 py-4" data-invalid={!!errors.mode}>
     <ItemContent><ItemTitle>Nguồn giọng đọc</ItemTitle><ItemDescription className="text-xs">{modeHints[form.mode]||'Tự động ưu tiên dùng Cloud Key đã cấu hình.'}</ItemDescription><FieldError>{errors.mode}</FieldError></ItemContent>
     <ItemActions>
     <Select value={form.mode} onValueChange={value=>change('mode',value)}>
      <SelectTrigger aria-label="Nguồn giọng đọc" aria-invalid={!!errors.mode} className="w-full sm:w-52"><SelectValue>{modeLabels[form.mode]||'Vui lòng chọn'}</SelectValue></SelectTrigger>
      <SelectContent>{modes.map(value=><SelectItem key={value} value={value}>{modeLabels[value]}</SelectItem>)}</SelectContent>
     </Select>
     </ItemActions>
    </Item>
    <Item size="sm" className="rounded-none px-0 py-4">
     <ItemContent><ItemTitle>Tốc độ đọc</ItemTitle><ItemDescription className="text-xs">Áp dụng cho giọng nói hệ thống cục bộ và giọng Edge miễn phí.</ItemDescription></ItemContent>
     <ItemActions>
      <Select value={String(form.speechRate??1)} onValueChange={value=>change('speechRate',Number(value))}>
       <SelectTrigger aria-label="Tốc độ đọc" className="w-full sm:w-52"><SelectValue>{speechRates.find(([v])=>Number(v)===(Number(form.speechRate)||1))?.[1]||'1.0x (Bình thường)'}</SelectValue></SelectTrigger>
       <SelectContent>{speechRates.map(([value,label])=><SelectItem key={value} value={value}>{label}</SelectItem>)}</SelectContent>
      </Select>
     </ItemActions>
    </Item>
    <div className="space-y-2 py-4">
     <div className="flex flex-wrap items-center gap-2">
      <span className="text-sm font-medium">Kiểm tra giọng cục bộ</span>
      <Button type="button" variant="outline" size="sm" disabled={probing} onClick={checkTts}>{probing?'Đang kiểm tra…':'Kiểm tra giọng cục bộ'}</Button>
      <Button type="button" variant="outline" size="sm" disabled={testing} onClick={testSpeak}>{testing?'Đang đọc…':'Thử đọc'}</Button>
      {probe?.langStatus===-1&&<Button type="button" variant="outline" size="sm" onClick={installVoice}>Đi cài gói ngôn ngữ</Button>}
     </div>
     <p className="text-xs leading-5 text-muted-foreground">
      Bấm để kiểm tra khi TV đọc không có tiếng.
     </p>
     {probe?.hint&&<p className={`text-xs leading-5 ${probe.ok?'text-emerald-600':'text-amber-600'}`}>{probe.ok?'✓ ':'⚠ '}{probe.hint}</p>}
     {probe?.testHint&&<p className={`text-xs leading-5 ${probe.testOk?'text-emerald-600':'text-amber-600'}`}>{probe.testHint}</p>}
     {probe?.engines?.length>0&&<details className="text-xs text-muted-foreground">
      <summary>Công cụ giọng nói đã cài ({probe.engines.length})</summary>
      <ul className="mt-1 space-y-0.5">
       {probe.engines.map((engine:any)=><li key={engine.name}>{engine.label}{engine.default?' (Mặc định)':''}<span className="ml-1 opacity-60">{engine.name}</span></li>)}
      </ul>
     </details>}
    </div>
    <Item size="sm" className="rounded-none px-0 py-4" data-invalid={!!errors.recognizeMode}>
     <ItemContent><ItemTitle>Nhận dạng giọng nói khi làm bài</ItemTitle><ItemDescription className="text-xs">Dùng cho câu hỏi nói; nếu máy không có bộ nhận dạng và đã có DeepSeek Key sẽ tự động dùng đám mây.</ItemDescription><FieldError>{errors.recognizeMode}</FieldError></ItemContent>
     <ItemActions>
     <Select value={form.recognizeMode||'system'} onValueChange={value=>change('recognizeMode',value)}>
      <SelectTrigger aria-label="Nhận dạng giọng nói khi làm bài" aria-invalid={!!errors.recognizeMode} className="w-full sm:w-52"><SelectValue>{recognizeModes.find(([value])=>value===(form.recognizeMode||'system'))?.[1]}</SelectValue></SelectTrigger>
      <SelectContent>{recognizeModes.map(([value,label])=><SelectItem key={value} value={value}>{label}</SelectItem>)}</SelectContent>
     </Select>
     </ItemActions>
    </Item>
    {edgeVisible&&<div className="py-4">
     <Field>
      <FieldLabel htmlFor="speech-edgeVoice">Giọng Edge</FieldLabel>
      <Select value={form.edgeVoice||'auto'} onValueChange={value=>change('edgeVoice',value==='auto'?'':value)}>
       <SelectTrigger id="speech-edgeVoice" aria-label="Giọng Edge" className="w-full sm:w-64"><SelectValue>{edgeVoices.find(([value])=>value===(form.edgeVoice||'auto'))?.[1]||'Tự động chọn theo ngôn ngữ câu hỏi'}</SelectValue></SelectTrigger>
       <SelectContent>{edgeVoices.map(([value,label])=><SelectItem key={value} value={value}>{label}</SelectItem>)}</SelectContent>
      </Select>
      <FieldDescription className="text-xs">Dịch vụ trực tuyến miễn phí, khi lỗi tự động chuyển về giọng cục bộ.</FieldDescription>
     </Field>
    </div>}
    {deepseekVisible&&<div className="grid gap-4 py-4 sm:grid-cols-2">
     {form.deepseekInherited&&!customDeepseekKey?(
      <Field>
       <FieldLabel>DeepSeek API Key</FieldLabel>
       <div className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-emerald-500/30 bg-emerald-500/5 px-3 py-2 text-xs text-emerald-700 dark:text-emerald-400">
        <span>✓ Đang dùng chung DeepSeek Key của "API mô hình"</span>
        <button type="button" className="underline underline-offset-2 opacity-80 hover:opacity-100" onClick={()=>setCustomDeepseekKey(true)}>Ghi đè riêng</button>
       </div>
       <FieldDescription className="text-xs">Cần DeepSeek Key chính thức và còn số dư, không hỗ trợ dịch vụ trung gian bên thứ ba.</FieldDescription>
      </Field>
     ):input('deepseekKey','DeepSeek API Key',true)}
     <Field data-invalid={!!errors.deepseekVoice}>
      <FieldLabel htmlFor="speech-deepseekVoice">Giọng DeepSeek</FieldLabel>
      <Select value={form.deepseekVoice||'stella'} onValueChange={value=>change('deepseekVoice',value)}>
       <SelectTrigger id="speech-deepseekVoice" aria-label="Giọng DeepSeek" className="w-full"><SelectValue>{deepseekVoices.find(([value])=>value===(form.deepseekVoice||'stella'))?.[1]}</SelectValue></SelectTrigger>
       <SelectContent>{deepseekVoices.map(([value,label])=><SelectItem key={value} value={value}>{label}</SelectItem>)}</SelectContent>
      </Select>
      <FieldDescription className="text-xs">Tính phí theo ký tự, khoảng 1,5 RMB / 10.000 ký tự.</FieldDescription>
      <FieldError>{errors.deepseekVoice}</FieldError>
     </Field>
    </div>}
    {azureVisible&&<div className="grid gap-4 py-4 sm:grid-cols-2">{input('azureRegion','Vùng Azure, ví dụ eastasia')}{input('azureVoice','Giọng Azure (có thể để trống)')}{input('azureKey','Azure Key',true)}</div>}
    {aliyunVisible&&<div className="grid gap-4 py-4 sm:grid-cols-2">{input('aliyunAppKey','Alibaba Cloud AppKey')}{input('aliyunAccessKeyId','Alibaba Cloud AccessKey ID')}{input('aliyunSecret','Alibaba Cloud AccessKey Secret',true)}{input('aliyunVoice','Giọng Alibaba Cloud, ví dụ xiaoyun')}</div>}
    {hiddenErrors.length>0&&<div className="py-3"><FieldError>Chuyển về nguồn giọng tương ứng để sửa: {hiddenErrors.map(([key,message])=>`${labels[key]||key}: ${message}`).join('; ')}</FieldError></div>}
    {((!query.data&&query.isError)||saveError)&&<div className="flex flex-wrap items-center justify-between gap-2 py-3">
     <FieldError>{!query.data?'Không thể đọc cài đặt đọc to, tạm thời không thể sửa.':saveError}</FieldError>
     {/* Khi không đọc được cài đặt thì không được lấy giá trị mặc định ghi đè lên thiết bị, chỉ có thể tải lại; nếu lưu lỗi thì thử lại nguyên trạng */}
     <Button type="button" variant="outline" size="sm" disabled={busy} onClick={()=>{setSaveError('');setFailedSignature('');if(!query.data)query.refetch();else if(clearKeys.isError&&!dirty)clearKeys.mutate();else save.mutate(form);}}>Thử lại</Button>
    </div>}
   </ItemGroup>
   <div className="flex justify-end gap-2 border-t py-3">
    <Button type="button" variant="outline" size="sm" disabled={busy||!query.data} onClick={()=>{if(confirm('Xóa các khóa dịch vụ đọc to đã lưu?'))clearKeys.mutate();}}>{clearKeys.isPending?'Đang xóa…':'Xóa khóa'}</Button>
   </div>
  </CardContent>
 </Card>
 </section>;
}
