import {defaults} from './schema';
import {builtinProviders} from './ai-providers';
import math from '../../data/banks/math-100.json';

let config={...defaults,version:1};
let learning:any={usedMinutes:18,remainingSeconds:720,roundsDoneToday:1,extraPool:2,reason:'',free:false,override:null};
let questions:any[]=math.items.slice(0,12).map((q,i)=>({...q,id:'preview-'+i,type:'single',subject:i%3===0?'Tiếng Việt':i%3===1?'Tiếng Anh':'Toán',level:'Lớp 2',difficulty:1+(i%3),enabled:true,a:q.a.map(String),
 // #136 Kho câu sai: cứ 4 câu có 1 câu làm sai, có câu đúng và câu chưa làm để tiện xem trước bộ lọc
 stats:{presented:i%3+1,answered:i%3+1,correct:i%4===0?0:i%3+1,lastCorrect:i%4===0?false:i%4===1?true:null}}));
let device:any={name:'TV phòng khách · Xem trước',flavor:'tv',version:'0.3.10',ip:'127.0.0.1',port:5173,
 crashUpload:{consent:false,endpoint:'',builtInEndpoint:'',hasToken:false,builtInToken:false,pending:false},
 desktop:{supported:true,enabled:false,isDefault:false,homePackage:'com.android.tv.settings',homeLabel:'Màn hình chính hệ thống'},
 monitor:{service:true,overlay:true,usage:true,accessibility:true,accessibilityEnabled:true,notificationListener:true,notificationListenerConnected:true,gate:false,lastTickSeconds:1,lastError:''},
 autostart:{known:true,ok:true,pending:false,via:'boot',startedAfterSeconds:12,bootBroadcast:true,uptimeMinutes:320,accessibility:true},
 keepalive:{ignoringBattery:true,notifications:true,usbDebugging:false,developerOptions:false,sdk:34,manufacturer:'Xiaomi',brand:'Xiaomi',model:'Mi TV 6',android:'12',
  brandTip:'TV Xiaomi: Cài đặt → Ứng dụng → Quản lý ứng dụng → Học Trước Xem Sau → Tự khởi động, bật lên; đặt tiết kiệm pin thành "Không giới hạn"'}};
let grading:any={mode:'manual',passScore:60,provider:'deepseek',endpoint:'https://api.deepseek.com/v1',model:'deepseek-flash',vision:false,temperature:0,hasKey:false,providers:builtinProviders};
let integration:any={enabled:false,read:true,control:false,hasToken:false};
let dailyReport:any={enabled:false,channel:'auto',detectedChannel:'',hasUrl:false,urlHint:'',hasSecret:false,hour:21,minute:0,skipIfIdle:false,status:{}};
let speech:any={mode:'system',autoRead:false,readLanguage:'',readScope:'question',azureKeySet:false,aliyunSecretSet:false};
let children:any[]=[{id:'',name:'Bé 1',createdAt:Date.now()-86400000,active:true},{id:'c2',name:'Bé Hoa',createdAt:Date.now(),active:false}];
let automation:any={sources:[],autoAi:false,minimum:30,batch:10,masteryAttempts:5,masteryAccuracy:90,topic:'',types:['single','multiple','boolean'],running:false,status:{}};
let bankSources:any[]=[{name:'Ngân hàng chính thức',url:'https://cdn.jsdelivr.net/gh/drhuutrung91-art/StudyOnTV-vi@main/data/banks/open-play.json',official:true}];
const marketBanks=[
 {name:'Ngân hàng mẫu trắc nghiệm (16 câu)',subject:'Tổng hợp',level:'Tiểu học',count:16,author:'StudyOnTV-vi',license:'CC BY 4.0',description:'16 câu hỏi mẫu trắc nghiệm gồm 3 dạng: chọn 1 đáp án, nhiều đáp án và Đúng/Sai.',url:'https://cdn.jsdelivr.net/gh/drhuutrung91-art/StudyOnTV-vi@main/data/banks/open-play.json',source:'Ngân hàng chính thức'},
 {name:'Tính nhẩm lớp 2 (60 câu)',subject:'Toán',level:'Lớp 2',count:60,author:'Mẹ bé Hoa',license:'CC BY-SA 4.0',description:'Cộng trừ nhẩm trong phạm vi 100, độ khó tăng dần.',url:'https://example.com/banks/math-2.json',source:'Phụ huynh chia sẻ'}
];
const previewFetchedBank={name:'Kiến thức vui',items:[
 {q:'Một năm có mấy mùa?',type:'single',a:['2 mùa','3 mùa','4 mùa','5 mùa'],k:2,difficulty:1,subject:'Khoa học',level:'Tiểu học'},
 {q:'Mặt trời mọc ở hướng nào?',type:'single',a:['Hướng Đông','Hướng Tây','Hướng Nam','Hướng Bắc'],k:0,difficulty:1,subject:'Khoa học',level:'Tiểu học'},
 {q:'Đúng hay sai: Nước đóng băng ở 0°C.',type:'boolean',a:['Đúng','Sai'],k:0,difficulty:2,subject:'Khoa học',level:'Tiểu học'}
]};
// Giống LocalStore.stemKey phía App: bỏ khoảng trắng, dấu câu và phân biệt hoa thường
const stemKey=(stem:string)=>String(stem||'').toLowerCase().replace(/[\s,.?!;:()\[\]"'""''<>]/g,'');
let previewReviews:any[]=[
 {id:'review-graded',state:'graded',ts:Date.now()-3600000,gradedAt:Date.now()-3500000,score:85,source:'ai',
  feedback:'Hướng làm đúng, bước cuối viết nhầm đơn vị thành mét, đúng ra phải là kilômét.',
  question:{q:'Minh đạp xe mỗi phút đi được 250 mét, 12 phút đi được bao nhiêu kilômét?',modelAnswer:'250 × 12 = 3000 mét = 3 kilômét'},
  input:{text:'250×12=3000 mét, tức là 3 mét.'},
  result:{correct:true,passed:true}},
 {id:'review-pending',state:'pending',ts:Date.now()-120000,
  question:{q:'Giải phương trình $x^2-5x+6=0$, viết rõ các bước.',modelAnswer:'$(x-2)(x-3)=0$, nên $x=2$ hoặc $x=3$.',rubric:'Lập biểu thức 50 điểm, kết luận 50 điểm.'},
  input:{text:'x²-5x+6=0, (x-2)(x-3)=0, x=2 hoặc 3'}}
];
const update={current:'0.3.10',version:'0.3.10',checking:false,hasUpdate:false,mirrors:[],log:[],api:''};

function computePreviewStudy(){
 const wrongCount=questions.filter(q=>q.enabled!==false&&q.stats?.lastCorrect===false).length;
 const masteredCount=questions.filter(q=>q.enabled!==false&&Number(q.stats?.correct||0)>0).length;
 return {streakDays:5,todayAnswered:18,todayCorrect:15,dueCount:4,wrongCount,masteredCount,totalQuestions:questions.length};
}

// In-memory preview data: no device requests or persistent authentication.
export async function previewApi(path:string,method:string,body:any){
 const route=path.split('?')[0];
 const study=computePreviewStudy();
 const activeChild=children.find(c=>c.active)?.id||'';
 if(route==='/api/state')return structuredClone({config,learning,study,today:{answered:study.todayAnswered},questions:questions.length,repetition:{studied:8,due:study.dueCount},children,activeChild});
 if(route==='/api/apps')return{items:[
  {package:'com.android.systemui.screensaver',name:'Trình bảo vệ màn hình hệ thống'},
  {package:'com.example.onlineclass',name:'Học trực tuyến · Toán'},
  {package:'com.example.video',name:'Ứng dụng xem phim TV'},
  {package:'com.example.music',name:'Âm nhạc'},
 ]};
 if(route==='/api/children'){
  if(method==='POST'){const name=String(body.name||'').trim();if(!name||children.some(c=>c.name===name))throw new Error('Tên trống hoặc bị trùng');children.push({id:'preview-'+children.length,name,createdAt:Date.now(),active:false});}
  else if(method==='PUT'){children=children.map(c=>c.id===body.id?{...c,name:String(body.name||'').trim()}:c);}
  return structuredClone({items:children,active:children.find(c=>c.active)?.id||''});
 }
 if(route==='/api/children/switch'){children=children.map(c=>({...c,active:c.id===body.id}));return structuredClone({ok:true,items:children,active:body.id});}
 if(route==='/api/children/delete'){children=children.filter(c=>c.id!==body.id);return structuredClone({ok:true,items:children,active:children.find(c=>c.active)?.id||''});}
 if(route==='/api/system-settings')return{ok:true};
 if(route==='/api/remote'){
  if(body.action==='credit'){learning.remainingSeconds=Math.max(0,learning.remainingSeconds+body.minutes*60);learning.todayLimitMinutes=(learning.todayLimitMinutes??config.dailyMinutes)+body.minutes;return structuredClone({learning});}
  learning.override=body.action==='cancel'?null:{mode:body.action,untilShutdown:body.untilShutdown===true,remainingSeconds:body.untilShutdown?-1:(body.minutes||30)*60,at:Date.now()};
  return structuredClone({learning});
 }
 if(route==='/api/config'){if(method==='PUT')config={...config,...body,version:config.version+1};return structuredClone({config});}
 if(route==='/api/questions/generate'){
  const subj=body?.subject||'Toán';
  return {items:[
   {type:'single',q:`[Luyện tập biến thể] ${body?.topic||subj}: Tính $15 \\times 4 - 12 = ?$`,a:['46','48','52','60'],k:1,difficulty:2,subject:subj,level:body?.level||'Lớp 3',bank:body?.bank||'Ngân hàng mặc định',tip:'Tính phép nhân trước $15 \\times 4 = 60$, rồi tính phép trừ $60 - 12 = 48$.'},
   {type:'boolean',q:`[Củng cố đúng sai] Trong phép tính hỗn hợp không có dấu ngoặc, ta thực hiện nhân chia trước, cộng trừ sau.`,a:['Đúng','Sai'],k:0,difficulty:1,subject:subj,level:body?.level||'Lớp 3',bank:body?.bank||'Ngân hàng mặc định',tip:'Thứ tự cơ bản của bốn phép tính: nhân chia trước, cộng trừ sau.'}
  ],duplicates:0};
 }
 if(route==='/api/questions'){
  if(method==='POST'){const items=body.items||[body];let added=0;for(const item of items){const index=questions.findIndex(q=>q.id===item.id);if(index>=0){questions[index]={...item};added++;continue;}if(body.skipDuplicates&&questions.some(q=>stemKey(q.q)===stemKey(item.q)))continue;questions.push({...item,id:'preview-'+Date.now().toString(36)+'-'+Math.random().toString(36).slice(2,8)});added++;}return{ok:true,added,skipped:items.length-added};}
  // Trên thiết bị thật là lọc phía máy chủ + phân trang, bản xem trước mô phỏng trong bộ nhớ với cùng tham số
  const query=new URLSearchParams(path.split('?')[1]||'');
  const keyword=(query.get('search')||'').trim().toLowerCase();
  const all=query.get('all')==='1'||query.get('enabledOnly')==='false';
  const mastered=query.get('answerStatus')==='mastered';
  const wrong=!mastered&&query.get('wrong')==='1';
  const childQuestions=activeChild===''?questions:questions.map(q=>({...q,stats:undefined}));
  let list=childQuestions.filter(q=>(all||q.enabled!==false)
   &&(!keyword||(q.q+' '+q.tip+' '+(q.a||[]).join(' ')+' '+(q.subject||'')+' '+(q.level||'')).toLowerCase().includes(keyword))
   &&(!query.get('bank')||(q.bank||'Ngân hàng mặc định')===query.get('bank'))
   &&(!query.get('type')||(q.type||'single')===query.get('type'))
   &&(!query.get('subject')||(q.subject||'')===query.get('subject'))
   &&(!query.get('level')||(q.level||'')===query.get('level'))
   &&(!query.get('difficulty')||String(q.difficulty||2)===query.get('difficulty'))
   &&(!wrong||q.stats?.lastCorrect===false)
   &&(!mastered||(q.stats?.answered>0&&q.stats?.lastCorrect===true)));
  const sort=query.get('sort')||'random';
  if(sort==='diff')list=[...list].sort((a:any,b:any)=>(b.difficulty||2)-(a.difficulty||2));
  else if(sort==='type')list=[...list].sort((a:any,b:any)=>String(a.type).localeCompare(String(b.type))||(b.difficulty||2)-(a.difficulty||2));
  const offset=Number(query.get('offset')||0),limit=Number(query.get('limit')||500);
  return structuredClone({items:list.slice(offset,offset+limit),total:list.length,offset,limit,activeChild});
 }
 if(route==='/api/questions/meta'){
  const banks=[...new Set(questions.map((q:any)=>q.bank||'Ngân hàng mặc định'))].sort();
  const subjects=[...new Set(questions.map((q:any)=>q.subject).filter(Boolean))].sort();
  const levels=[...new Set(questions.map((q:any)=>q.level).filter(Boolean))].sort();
  return {banks,subjects,levels,total:questions.length,
   enabled:questions.filter((q:any)=>q.enabled!==false).length,
   paused:questions.filter((q:any)=>q.enabled===false).length,
   wrong:questions.filter((q:any)=>q.stats?.lastCorrect===false).length};
 }
 if(route==='/api/analytics'){
  const daily=Array.from({length:14},(_,i)=>{
   const d=new Date();d.setDate(d.getDate()-(13-i));
   const answered=10+(i%5)*4;
   const acc=i<7?74+(i%3)*4:84+(i%3)*4;
   return {label:d.toLocaleDateString('vi-VN',{month:'numeric',day:'numeric'}),answered,correct:Math.round(answered*acc/100),accuracy:acc,watch:18+(i%4)*6};
  });
  const forecast=Array.from({length:7},(_,i)=>{
   const d=new Date();d.setDate(d.getDate()+i);
   return {dayOffset:i,label:i===0?'Hôm nay':i===1?'Ngày mai':d.toLocaleDateString('vi-VN',{month:'numeric',day:'numeric'}),dueCount:[4,6,3,5,2,4,1][i]};
  });
  return {
   overview:{totalAnswered:186,accuracyPercent:84,recent7dAccuracy:88,prev7dAccuracy:79,streakDays:study.streakDays,dueNow:study.dueCount,wrongCount:study.wrongCount,masteredQuestions:study.masteredCount},
   maturity:{unseen:2,learning:3,young:4,mature:3},
   daily,
   bySubject:[
    {subject:'Toán',total:6,answered:82,accuracy:76,mastered:4,wrong:2},
    {subject:'Tiếng Việt',total:3,answered:54,accuracy:91,mastered:3,wrong:0},
    {subject:'Tiếng Anh',total:3,answered:50,accuracy:86,mastered:2,wrong:1},
   ],
   byBank:[{bank:'Ngân hàng mặc định',total:questions.length,covered:study.masteredCount,accuracy:84}],
   hardQuestions:questions.filter(q=>q.stats?.lastCorrect===false).map((q,idx)=>({...q,wrongTimes:3-idx,answered:4,correct:1,tip:q.tip||'Chú ý đọc kỹ đề và các bước tính nhớ.'})),
   forecast,
  };
 }
 if(route==='/api/backup'){
  const query=new URLSearchParams(path.split('?')[1]||'');
  const withQ=query.get('includeQuestions')!=='0';
  return structuredClone({format:'studyontv-backup',version:1,exportedAt:Date.now(),config,children,questions:withQ?questions:[]});
 }
 if(route==='/api/backup/restore'){
  const src=body?.backup||body||{};
  if(Array.isArray(src.children)&&src.children.length)children=src.children;
  if(Array.isArray(src.questions)&&src.questions.length){
   questions=body?.mode==='merge'?[...questions,...src.questions.filter((nq:any)=>!questions.some(oq=>oq.id===nq.id))]:src.questions;
  }
  return {ok:true,children:children.length,questions:questions.length};
 }
 if(route==='/api/password')return {ok:true,token:'preview-session-'+Date.now()};
 if(route==='/api/banks/market')return structuredClone({sources:bankSources,banks:bankSources.length>1?marketBanks.concat({...marketBanks[1],name:'Phụ huynh tự soạn 20 câu',url:'https://example.com/banks/parent.json',source:'Phụ huynh chia sẻ'}):marketBanks.filter(b=>b.source==='Ngân hàng chính thức'),failed:[]});
 if(route==='/api/banks/sources'){
  if(method==='POST'){const url=String(body.url||'').trim();if(!/^https?:\/\//.test(url))throw new Error('Vui lòng nhập địa chỉ http(s)');if(bankSources.some(s=>s.url===url))throw new Error('Địa chỉ này đã được thêm rồi');bankSources.push({name:String(body.name||'').trim()||'Nguồn ngân hàng tùy chỉnh',url,official:false});}
  else if(method==='DELETE')bankSources=bankSources.filter(s=>s.official||s.url!==body.url);
  return structuredClone({sources:bankSources});
 }
 if(route==='/api/banks/fetch')return{ok:true,data:structuredClone(previewFetchedBank)};
 if(route==='/api/speech/probe')return{ok:true,engine:'com.google.android.tts',language:'vi-VN',langStatus:0,hint:'Giọng nói cục bộ khả dụng (com.google.android.tts)'};
 if(route==='/api/speech/engines')return{defaultEngine:'com.google.android.tts',engines:[{name:'com.google.android.tts',label:'Google Chuyển văn bản thành giọng nói',default:true},{name:'com.example.voice',label:'Giọng nói khác',default:false}]};
 if(route==='/api/speech/install-voice')return{ok:true};
 if(route==='/api/speech/test')return{ok:true,mode:'system',reason:'ok',language:'vi-VN'};
 if(route==='/api/speech'){if(method==='PUT'){speech={...speech,...body,azureKeySet:body.clearKeys?false:!!body.azureKey||speech.azureKeySet,aliyunSecretSet:body.clearKeys?false:!!body.aliyunSecret||speech.aliyunSecretSet};delete speech.azureKey;delete speech.aliyunSecret;}return structuredClone(speech);}
 if(route==='/api/bank-automation'){if(method==='PUT')automation={...automation,...body};return structuredClone(automation);}
 if(route==='/api/bank-automation/sync'){automation.status={at:Date.now(),ok:true,sources:[]};return structuredClone(automation);}
 if(route==='/api/questions/clear'){const deleted=questions.length;questions=[];return{deleted};}
 if(route==='/api/questions/bank'&&method==='DELETE'){const before=questions.length;questions=questions.filter(q=>(q.bank||'Ngân hàng mặc định')!==body.bank);return{deleted:before-questions.length};}
 if(route==='/api/questions/pause'){questions=questions.map(q=>body.ids.includes(q.id)?{...q,enabled:body.enabled}:q);return{updated:body.ids.length};}
 if(route==='/api/questions/delete'){const count=questions.length;questions=questions.filter(q=>!body.ids.includes(q.id));return{deleted:count-questions.length};}
 if(route.startsWith('/api/questions/')&&method==='DELETE'){questions=questions.filter(q=>q.id!==decodeURIComponent(route.split('/').pop()!));return{ok:true};}
 if(route==='/api/device'){if(method==='PUT')device={...device,...body};return structuredClone(device);}
 if(route==='/api/device/launcher'){device.launcherHidden=!!body.hidden;return{ok:true,launcherHidden:device.launcherHidden};}
 if(route==='/api/device/desktop'){device.desktop={...device.desktop,enabled:!!body.enabled,isDefault:!!body.enabled&&device.desktop.isDefault};return structuredClone(device.desktop);}
 if(route==='/api/device/desktop/choose'){if(device.desktop.enabled)device.desktop.isDefault=true;return structuredClone(device.desktop);}
 if(route==='/api/device/crash'){
  const next={...device.crashUpload};
  if('consent' in body)next.consent=!!body.consent;
  if('endpoint' in body)next.endpoint=String(body.endpoint||'');
  if(body.token)next.hasToken=true;
  device.crashUpload=next;
  return{ok:true,crashUpload:structuredClone(next)};
 }
 if(route==='/api/grading'){if(method==='PUT')grading={...grading,...body};return structuredClone(grading);}
 if(route==='/api/grading/test')return{ok:true,message:'Mô hình phản hồi bình thường',ms:420};
 if(route==='/api/reviews'){
  const query=new URLSearchParams(path.split('?')[1]||'');
  const state=query.get('state')||'pending';
  const items=(state==='all'?previewReviews:previewReviews.filter(r=>r.state===state)).map(r=>structuredClone(r));
  if(query.get('view')==='summary')for(const r of items){if(r.input?.drawing){r.input.hasDrawing=true;delete r.input.drawing;}}
  return{items};
 }
 if(route.startsWith('/api/reviews/')&&method==='GET')return structuredClone(previewReviews.find(r=>r.id===route.split('/').pop())||{});
 if(route==='/api/coverage'){
  const covered=questions.filter(q=>Number(q.stats?.correct||0)>0).length;
  const pending=questions.filter(q=>Number(q.stats?.correct||0)===0);
  const percent=questions.length?Math.round(covered*100/questions.length):0;
  return{total:questions.length,covered,percent,pending:pending.length,untouched:pending.filter(q=>Number(q.stats?.presented||0)===0).length,
   banks:[{name:'Ngân hàng mặc định',total:questions.length,covered,percent}],
   items:pending.slice(0,20).map(q=>({id:q.id,q:q.q,bank:q.bank||'Ngân hàng mặc định',subject:q.subject,level:q.level,presented:Number(q.stats?.presented||0),answered:Number(q.stats?.answered||0)}))};
 }
 if(route==='/api/history')return{items:Array.from({length:7},(_,i)=>{const day=new Date();day.setDate(day.getDate()-i);return{label:day.toLocaleDateString('vi-VN',{month:'numeric',day:'numeric'}),watch:[18,32,25,40,16,35,28][i],answered:15+i*2,accuracy:80+i,rounds:2};})};
 if(route==='/api/events')return{items:[{type:'quiz_pass',ts:Date.now()-600000,payload:{minutes:10}},{type:'answer',ts:Date.now()-700000,payload:{correct:true}}]};
 if(route==='/api/update'||route==='/api/update/check')return structuredClone(update);
 if(route==='/api/integration'){if(method==='PUT')integration={...integration,...body};return structuredClone(integration);}
 if(route==='/api/daily-report'){
  if(method==='PUT'){
   const nextUrl=(body?.url||'').trim();
   const hasUrl=body?.clearUrl&&!nextUrl?false:(!!nextUrl||dailyReport.hasUrl);
   dailyReport={...dailyReport,enabled:!!body?.enabled,channel:body?.channel||'auto',hour:body?.hour??21,minute:body?.minute??0,skipIfIdle:!!body?.skipIfIdle,hasUrl,urlHint:hasUrl?(nextUrl?'https://example.com/••••':dailyReport.urlHint):'',hasSecret:body?.clearSecret&&!body?.secret?false:(!!body?.secret||dailyReport.hasSecret)};
  }
  return structuredClone(dailyReport);
 }
 if(route==='/api/daily-report/test'){
  return{ok:true,channel:'wecom',message:'Đã gửi báo cáo học tập hôm nay (Xem trước)',preview:'[Báo cáo học tập] Hôm nay · TV phòng khách\n[Bé 1]\n· Làm bài: 12 câu (đúng 83%, đạt 2 lượt)\n· Đã xem: 18 phút / Giới hạn 40 phút\n· Câu sai chưa xử lý: 3 câu · Cần ôn tập: 4 câu · Chuỗi ngày: 3 ngày'};
 }
 if(route==='/api/logs')return{lines:[]};
 if(route==='/api/peers'){
  return {
   self:{id:'preview-self',name:device.name,ip:'192.168.1.10',port:8099,host:'192.168.1.10:8099',version:device.version,isTv:device.flavor==='tv',questions:questions.length},
   peers:[
    {id:'preview-peer-1',name:'TV phòng ngủ',ip:'192.168.1.20',port:8099,host:'192.168.1.20:8099',version:'0.5.7',isTv:true,questions:48,lastSeenAt:Date.now()-2000,online:true},
    {id:'preview-peer-2',name:'MatePad phòng học',ip:'192.168.1.35',port:8099,host:'192.168.1.35:8099',version:'0.5.7',isTv:false,questions:32,lastSeenAt:Date.now()-5000,online:true},
   ],
  };
 }
 if(route==='/api/peers/probe'){
  const h=String(body?.host||'').trim();
  if(!h)throw new Error('Vui lòng nhập địa chỉ thiết bị trong mạng LAN hợp lệ');
  return {ok:true,peer:{id:'preview-probe-'+h,name:`Thiết bị ${h.split(':')[0]}`,host:h,version:'0.5.7',isTv:true,questions:24,online:true}};
 }
 if(route==='/api/peers/sync'){
  const targets=Array.isArray(body?.targets)?body.targets:[];
  const scopes=Array.isArray(body?.scopes)?body.scopes:[];
  return {
   ok:true,
   results:targets.map((t:any)=>({host:t.host,name:t.host==='192.168.1.20:8099'?'TV phòng ngủ':t.host==='192.168.1.35:8099'?'MatePad phòng học':t.host,ok:true,message:`Đã đồng bộ ${scopes.join(', ')} (mô phỏng xem trước)`})),
  };
 }
 if(route==='/api/holidays')return{year:new Date().getFullYear(),count:0};
 if(route==='/api/logout')return{ok:true};
 throw new Error('Xem trước phát triển chưa hỗ trợ thao tác này');
}
