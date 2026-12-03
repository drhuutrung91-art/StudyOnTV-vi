import {z} from 'zod';
const count=(min:number,max:number)=>z.coerce.number({invalid_type_error:'Vui lòng nhập số hợp lệ'}).int('Vui lòng nhập số nguyên').min(min,`Tối thiểu ${min}`).max(max,`Tối đa ${max}`);
export const timePattern=/^([01]\d|2[0-3]):[0-5]\d$/;
const minute=z.string().regex(timePattern,'Vui lòng chọn giờ hợp lệ (chính xác đến phút)');
const weekDays=z.array(z.coerce.number().int().min(0).max(6)).min(1,'Vui lòng chọn ít nhất một ngày').max(7);
const sameTime=(v:{start?:string,end?:string},ctx:z.RefinementCtx)=>{
 if(v.start!==undefined&&v.start===v.end)ctx.addIssue({code:'custom',path:['end'],message:'Giờ bắt đầu và kết thúc không được giống nhau'});
};
/** Khung giờ học trực tuyến: days dùng thứ thực tế (0=Thứ 2 … 6=Chủ nhật), không bị ảnh hưởng bởi quy tắc ngày lễ theo Chủ nhật. */
export const timePointSchema=z.object({id:z.string().default(''),name:z.string().trim().min(1,'Vui lòng nhập tên').max(20,'Tên tối đa 20 ký tự'),days:weekDays,start:minute,end:minute,mode:z.enum(['free','counted']).default('free'),dailyMinutes:count(1,480).optional()}).superRefine((v,ctx)=>{
 sameTime(v,ctx);
 if(v.mode==='counted'&&v.dailyMinutes===undefined)ctx.addIssue({code:'custom',path:['dailyMinutes'],message:'Tính vào hạn mức cần nhập 1–480 phút'});
});
export const exemptWindowSchema=z.object({id:z.string().default(''),name:z.string().trim().min(1,'Vui lòng nhập tên').max(20,'Tên tối đa 20 ký tự'),days:weekDays,start:minute,end:minute}).superRefine(sameTime);
export type TimePoint=z.infer<typeof timePointSchema>;
export type ExemptWindow=z.infer<typeof exemptWindowSchema>;
/** Tùy chọn múi giờ (giá trị = tên IANA), đồng bộ với DeviceClock.ZONES phía Android; rỗng = theo thiết bị */
export const zoneOptions:[string,string][]=[['','Theo thiết bị'],['UTC','UTC'],['Asia/Ho_Chi_Minh','Việt Nam (GMT+7)'],['Asia/Shanghai','Trung Quốc · Giờ Bắc Kinh'],['Asia/Hong_Kong','Hồng Kông'],['Asia/Taipei','Đài Bắc'],['Asia/Tokyo','Nhật Bản'],['Asia/Seoul','Hàn Quốc'],['Asia/Singapore','Singapore'],['Asia/Dubai','Dubai'],['Europe/London','Anh'],['Europe/Paris','Pháp / Trung Âu'],['Europe/Berlin','Đức'],['Europe/Moscow','Moscow'],['America/New_York','Miền Đông Hoa Kỳ'],['America/Chicago','Miền Trung Hoa Kỳ'],['America/Denver','Miền Núi Hoa Kỳ'],['America/Los_Angeles','Miền Tây Hoa Kỳ'],['America/Sao_Paulo','São Paulo'],['Australia/Sydney','Sydney'],['Pacific/Auckland','Auckland']];
const zoneIds=zoneOptions.map(([value])=>value);
export const ruleSchema=z.object({
 supervisionEnabled:z.boolean().default(true),
 memorizeFirst:z.boolean().default(false),
 spacedScope:z.enum(['all','wrong_only']).default('all'),
 dailyMinutes:count(1,480),sessionMinutes:count(1,120),questionsPerRound:count(1,100),roundsPerDay:count(1,100),passRatio:z.coerce.number().gt(0).max(1),playMode:z.enum(['round','streak','practice','count']),timezone:z.string().default('').refine(v=>zoneIds.includes(v),{message:'Múi giờ không được hỗ trợ'}),allDay:z.boolean(),windowStart:z.string(),windowEnd:z.string(),bedtimeEnabled:z.boolean().default(false),bedtimeStart:minute.default('21:00'),bedtimeEnd:minute.default('06:00'),extraEnabled:z.boolean(),wrongThreshold:count(1,100),extraQuestions:count(1,100),difficultyRewardEnabled:z.boolean(),difficultyRewards:z.record(z.coerce.number().min(0.1).max(120)),spacedRepetitionEnabled:z.boolean(),coverageFirst:z.boolean().default(true),newFirst:z.boolean().default(false),wrongFirst:z.boolean().default(false),scheduleMode:z.enum(['allow','control']),blockSettingsDuringControl:z.boolean().default(true),shuffleOptions:z.boolean().default(false),showCountdown:z.boolean().default(true),countdownPosition:z.enum(['top-right','top-left','bottom-right','bottom-left']).default('top-right'),weekSlots:z.array(z.string().regex(/^[01]{48}$/)).length(7),holidayMode:z.enum(['sunday','normal']).default('sunday'),quizSubjects:z.array(z.string()).default([]),quizLevels:z.array(z.string()).default([]),gradeSubjects:z.record(z.string(),z.array(z.string())).default({}),dailyFreeMinutes:count(0,120).default(0),bootFreeMinutes:count(0,120).default(0),bootFreeIntervalMinutes:count(0,1440).default(0),dailyLimitEnabled:z.boolean().default(true),roundsLimitEnabled:z.boolean().default(true),restEnabled:z.boolean().default(false),restWatchMinutes:count(1,480).default(40),restMinutes:count(1,120).default(10),wrongReviewSeconds:count(0,300).default(0),wrongAnswerNext:z.boolean().default(false),fontScale:count(75,200).default(100),childSelectLevel:z.boolean().default(false),trafficAssistEnabled:z.boolean().default(false),backgroundAnchorEnabled:z.boolean().default(true),forceFullscreenGate:z.boolean().default(false),allowQuizUnlock:z.boolean().default(false),watchWhitelist:z.array(z.string().regex(/^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$/,'Định dạng tên gói ứng dụng không hợp lệ')).max(100,'Tối đa 100 ứng dụng').default([]),quizBanks:z.array(z.string()).default([]),learningContent:z.enum(['quiz','video','alternate']).default('quiz'),educationalVideos:z.array(z.string().url()).max(50).default([]),videoMinutes:count(1,30).default(1),timePoints:z.array(timePointSchema).max(50,'Tối đa 50 khung giờ học trực tuyến').default([]),exemptWindows:z.array(exemptWindowSchema).max(50,'Tối đa 50 khung giờ miễn trừ người lớn').default([])
}).superRefine((c,ctx)=>{if(c.learningContent!=='quiz'&&!c.educationalVideos.length)ctx.addIssue({code:'custom',path:['educationalVideos'],message:'Chế độ video cần ít nhất một liên kết video trực tiếp'});if(c.educationalVideos.some(url=>!/^https?:\/\//.test(url)))ctx.addIssue({code:'custom',path:['educationalVideos'],message:'Vui lòng sử dụng địa chỉ video HTTP/HTTPS'});if(!c.allDay){if(!timePattern.test(c.windowStart))ctx.addIssue({code:'custom',path:['windowStart'],message:'Vui lòng chọn giờ bắt đầu hợp lệ'});if(!timePattern.test(c.windowEnd))ctx.addIssue({code:'custom',path:['windowEnd'],message:'Vui lòng chọn giờ kết thúc hợp lệ'});if(timePattern.test(c.windowStart)&&c.windowStart===c.windowEnd)ctx.addIssue({code:'custom',path:['windowEnd'],message:'Giờ bắt đầu và kết thúc không được giống nhau, nếu dùng cả ngày hãy bật "Quản lý cả ngày"'});}if(c.bedtimeEnabled&&c.bedtimeStart===c.bedtimeEnd)ctx.addIssue({code:'custom',path:['bedtimeEnd'],message:'Giờ bắt đầu đi ngủ và giờ mở lại vào buổi sáng không được giống nhau'});});
export type Rules=z.infer<typeof ruleSchema>;
export const defaults:Rules={supervisionEnabled:true,memorizeFirst:false,spacedScope:'all',dailyMinutes:40,sessionMinutes:10,questionsPerRound:5,roundsPerDay:3,passRatio:.6,playMode:'round',timezone:'',allDay:true,windowStart:'18:30',windowEnd:'20:00',bedtimeEnabled:false,bedtimeStart:'21:00',bedtimeEnd:'06:00',extraEnabled:true,wrongThreshold:3,extraQuestions:2,difficultyRewardEnabled:false,difficultyRewards:{1:1,2:2,3:3,4:4,5:5},spacedRepetitionEnabled:false,coverageFirst:true,newFirst:false,wrongFirst:false,scheduleMode:'allow',blockSettingsDuringControl:true,shuffleOptions:false,showCountdown:true,countdownPosition:'top-right',weekSlots:Array(7).fill('1'.repeat(48)),holidayMode:'sunday',quizSubjects:[],quizLevels:[],gradeSubjects:{} as Record<string,string[]>,dailyFreeMinutes:0,bootFreeMinutes:0,bootFreeIntervalMinutes:0,dailyLimitEnabled:true,roundsLimitEnabled:true,restEnabled:false,restWatchMinutes:40,restMinutes:10,wrongReviewSeconds:0,wrongAnswerNext:false,fontScale:100,childSelectLevel:false,trafficAssistEnabled:false,backgroundAnchorEnabled:true,forceFullscreenGate:false,allowQuizUnlock:false,watchWhitelist:[],quizBanks:[],learningContent:'quiz',educationalVideos:[],videoMinutes:1,timePoints:[],exemptWindows:[]};
/** Chuẩn hóa ánh xạ môn học theo từng lớp (ST-604): bỏ khóa lớp rỗng, loại trùng và xóa khoảng trắng thừa ở tên môn. */
export function normalizeGradeSubjects(raw:unknown):Record<string,string[]>{
 if(!raw||typeof raw!=='object'||Array.isArray(raw))return {};
 const out:Record<string,string[]>={};
 for(const [rawKey,rawVal] of Object.entries(raw as Record<string,unknown>)){
  const key=rawKey.trim();
  if(!key)continue;
  const list=Array.isArray(rawVal)?rawVal:[];
  const seen=new Set<string>();
  const cleaned:string[]=[];
  for(const item of list){
   if(typeof item!=='string')continue;
   const subject=item.trim();
   if(!subject||seen.has(subject))continue;
   seen.add(subject);
   cleaned.push(subject);
  }
  out[key]=cleaned;
 }
 return out;
}
/** Chuẩn hóa khung giờ học trực tuyến trong cấu hình cũ: khi mode === 'counted', bổ sung mặc định 60 phút và giới hạn trong 1–480. */
export function normalizeTimePoints(points:unknown):TimePoint[]{
 if(!Array.isArray(points))return [];
 return points.map(raw=>{
  const item=raw as TimePoint;
  if(item?.mode!=='counted')return item;
  const n=item.dailyMinutes===undefined||item.dailyMinutes===null||(item.dailyMinutes as unknown)===''?NaN:Number(item.dailyMinutes);
  const dailyMinutes=Number.isFinite(n)?Math.min(480,Math.max(1,Math.round(n))):60;
  return {...item,dailyMinutes};
 });
}
export function normalizeRules(config?:Partial<Rules>|null):Rules{
 const merged={...defaults,...(config||{})};
 return {...merged,timePoints:normalizeTimePoints(merged.timePoints),gradeSubjects:normalizeGradeSubjects(merged.gradeSubjects)};
}
export function weekFrom(start:string,end:string){const chars=Array(48).fill('0');const min=(s:string)=>{const[h,m]=s.split(':').map(Number);return h*60+m;};const a=min(start),b=min(end);for(let i=0;i<48;i++){const t=i*30;if((a<b&&t>=a&&t<b)||(a>b&&(t>=a||t<b)))chars[i]='1';}return Array(7).fill(chars.join(''));}
export function segments(allDay:boolean,start:string,end:string){if(allDay)return[{left:0,width:100}];if(!timePattern.test(start)||!timePattern.test(end)||start===end)return[];const min=(s:string)=>{const [h,m]=s.split(':').map(Number);return h*60+m;};const s=min(start)/14.4,e=min(end)/14.4;return s<e?[{left:s,width:e-s}]:[{left:s,width:100-s},{left:0,width:e}];}
