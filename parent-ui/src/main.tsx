import {Component,useEffect,useRef,useState,lazy,Suspense,type ErrorInfo,type ReactNode} from 'react';
import {root} from './react-root';
import {QueryClient,QueryClientProvider,useQuery} from '@tanstack/react-query';
import {AlertCircle,LoaderCircle,BookOpen,BookX,ClipboardCheck,SlidersHorizontal,ChartColumn,Leaf,LogOut,ArrowRight,ArrowLeftRight,LockKeyhole,Monitor,MonitorSmartphone,Settings,Sun,Moon,Laptop,ChevronsUpDown,Tv,Palette,KeyRound,CloudDownload,RadioTower,FileText,Bot,Eye,EyeOff,Gamepad2,House,ShieldCheck,Users,Search,Volume2,X,RefreshCw} from 'lucide-react';
import {Toaster,toast} from 'sonner';
import {Button} from '@/components/ui/button';
import {Dialog,DialogContent,DialogHeader,DialogTitle,DialogDescription} from '@/components/ui/dialog';
import {Card,CardHeader,CardTitle,CardContent,CardFooter} from '@/components/ui/card';
import {Checkbox} from '@/components/ui/checkbox';
import {Field,FieldContent,FieldError,FieldGroup,FieldLabel} from '@/components/ui/field';
import {Badge} from '@/components/ui/badge';
import {Alert,AlertDescription} from '@/components/ui/alert';
import {Separator} from '@/components/ui/separator';
import {InputGroup,InputGroupAddon,InputGroupButton,InputGroupInput} from '@/components/ui/input-group';
import {Tabs,TabsContent,TabsList,TabsTrigger} from '@/components/ui/tabs';
import {Sidebar,SidebarContent,SidebarFooter,SidebarGroup,SidebarGroupLabel,SidebarHeader,SidebarInset,SidebarMenu,SidebarMenuBadge,SidebarMenuButton,SidebarMenuItem,SidebarProvider,SidebarRail,SidebarTrigger,useSidebar} from '@/components/ui/sidebar';
import {DropdownMenu,DropdownMenuContent,DropdownMenuItem,DropdownMenuLabel,DropdownMenuSeparator,DropdownMenuTrigger,DropdownMenuRadioGroup,DropdownMenuRadioItem} from '@/components/ui/dropdown-menu';
import {api,getHost,setHost,setToken,enablePreview} from './api';
import {forgetHostSession,getRememberPreference,getSavedTokenForHost,restoreInitialSession,saveHostSession,setRememberPreference} from './session-storage';
import RemotePage from './RemotePage';
import DevicePanel from './DevicePanel';
import SpeechSettings from './SpeechSettings';
import KeepAlivePanel from './KeepAlivePanel';
import LogsPage from './LogsPage';
import AiSettings from './AiSettings';
import ChildrenPanel from './ChildrenPanel';
import FeedbackPanel from './FeedbackPanel';
import InstallPrompt from './InstallPrompt';
import TvRemoteSheet from './components/remote/TvRemoteSheet';
import {useIsMobile} from './hooks/use-mobile';
const RulesPage=lazy(()=>import('./RulesPage'));
const QuestionBank=lazy(()=>import('./QuestionBank'));
const WrongBookPage=lazy(()=>import('./WrongBookPage'));
const GradingPage=lazy(()=>import('./GradingPage'));
const RecordsPage=lazy(()=>import('./RecordsPage'));
const DevicesPage=lazy(()=>import('./DevicesPage'));
import './styles.css';

const client=new QueryClient({defaultOptions:{queries:{retry:false,staleTime:3000,refetchOnWindowFocus:false},mutations:{retry:false}}});

class ErrorBoundary extends Component<{resetKey?:string;children:ReactNode},{error:Error|null}>{
 state:{error:Error|null}={error:null};
 static getDerivedStateFromError(error:Error){return {error};}
 componentDidUpdate(prevProps:{resetKey?:string}){
  if(this.state.error&&prevProps.resetKey!==this.props.resetKey){
   this.setState({error:null});
  }
 }
 componentDidCatch(error:Error,info:ErrorInfo){
  console.error('[ErrorBoundary]',error,info);
 }
 render(){
  if(!this.state.error)return this.props.children;
  return <Card className="my-8 border-destructive/30 shadow-xs">
   <CardContent className="flex flex-col items-center gap-3 py-10 text-center">
    <AlertCircle className="size-8 text-destructive"/>
    <div className="space-y-1">
      <p className="text-sm font-semibold">Tải thành phần trang thất bại</p>
      <p className="max-w-md text-xs text-muted-foreground">Có thể do thiết bị vừa nâng cấp hoặc kết nối mạng LAN tạm thời gián đoạn. Hãy bấm thử lại hoặc tải lại trang để nạp tài nguyên mới nhất.</p>
     </div>
     <div className="flex flex-wrap items-center justify-center gap-2 pt-1">
      <Button size="sm" variant="outline" onClick={()=>this.setState({error:null})}><RefreshCw/>Thử tải lại</Button>
      <Button size="sm" onClick={()=>location.reload()}>Tải lại toàn trang</Button>
     </div>
    </CardContent>
   </Card>;
  }
}

type PageId='remote'|'rules'|'bank'|'wrong'|'grading'|'records'|'devices'|'settings';
const pages:{id:PageId,title:string,short:string,icon:any,description:string}[]=[
 {id:'remote',title:'Trang chủ',short:'Trang chủ',icon:House,description:'Trạng thái, chế độ học và tổng quan hôm nay'},
 {id:'grading',title:'Chấm bài',short:'Chấm bài',icon:ClipboardCheck,description:'Xử lý bài làm chờ chấm'},
 {id:'bank',title:'Ngân hàng',short:'Ngân hàng',icon:BookOpen,description:'Câu hỏi, phân loại và nhập xuất'},
 {id:'wrong',title:'Câu sai',short:'Câu sai',icon:BookX,description:'Lưu câu sai, lọc và thêm luyện tập nhanh'},
 {id:'rules',title:'Kế hoạch học',short:'Kế hoạch',icon:SlidersHorizontal,description:'Chế độ ghi nhớ, phạm vi, khung giờ và phần thưởng'},
 {id:'records',title:'Học tập & Nhật ký',short:'Học tập',icon:ChartColumn,description:'Chẩn đoán điểm yếu, đường cong trí nhớ và thời lượng dùng'},
 {id:'devices',title:'Đa thiết bị',short:'Thiết bị',icon:MonitorSmartphone,description:'Tìm thiết bị cùng mạng LAN, chuyển nhanh và đồng bộ hàng loạt'},
 {id:'settings',title:'Cài đặt',short:'Cài đặt',icon:Settings,description:'Thiết bị, sao lưu, giao diện, cập nhật và bảo mật'}];
type SectionId='device'|'children'|'keepalive'|'display'|'update'|'security'|'integration'|'logs'|'ai'|'speech';
const sections:{id:SectionId,title:string,icon:any}[]=[{id:'device',title:'Thiết bị',icon:Tv},{id:'children',title:'Hồ sơ bé',icon:Users},{id:'speech',title:'Đọc to',icon:Volume2},{id:'keepalive',title:'Duy trì nền',icon:ShieldCheck},{id:'display',title:'Giao diện & phản hồi',icon:Palette},{id:'update',title:'Cập nhật phiên bản',icon:CloudDownload},{id:'security',title:'Mật khẩu quản lý',icon:KeyRound},{id:'integration',title:'Thông báo & Tích hợp',icon:RadioTower},{id:'logs',title:'Nhật ký chẩn đoán',icon:FileText},{id:'ai',title:'API mô hình (Nâng cao)',icon:Bot}];
// Tìm kiếm toàn bảng: một ô tìm các mục cài đặt, trang khác và tính năng thường dùng, chọn để nhảy thẳng tới
type SearchEntry={id:string,page:PageId,section?:SectionId,where:string,title:string,keywords:string,anchor?:string};
const searchEntries:SearchEntry[]=[
 // Các mục cài đặt
 {id:'set-device',page:'settings',section:'device',where:'Cài đặt · Thiết bị',title:'Tên thiết bị và kết nối',keywords:'thiet bi ten doi ten ket noi ip cong thong tin'},
 {id:'set-backup',page:'settings',section:'device',where:'Cài đặt · Thiết bị',title:'Sao lưu dữ liệu và chuyển máy',keywords:'sao luu khoi phuc chuyen may xuat json'},
 {id:'set-children',page:'settings',section:'children',where:'Cài đặt · Hồ sơ bé',title:'Hồ sơ trẻ',keywords:'tre ho so ten nhieu be chuyen them'},
 {id:'set-speech',page:'settings',section:'speech',where:'Cài đặt · Đọc to',title:'Cài đặt đọc to',keywords:'doc to giong noi phat am am thanh cau hoi lua chon dap an giong doc toc do tts'},
 {id:'set-speech-auto',page:'settings',section:'speech',where:'Cài đặt · Đọc to',title:'Tự động đọc câu hỏi',keywords:'doc to tu dong cong tac cau hoi',anchor:'setting-auto-read'},
 {id:'set-speech-scope',page:'settings',section:'speech',where:'Cài đặt · Đọc to',title:'Nội dung đọc (Câu hỏi / Lựa chọn / Đáp án)',keywords:'doc to noi dung pham vi lua chon dap an cau hoi',anchor:'setting-read-scope'},
 {id:'set-speech-language',page:'settings',section:'speech',where:'Cài đặt · Đọc to',title:'Ngôn ngữ đọc',keywords:'doc to ngon ngu tieng viet tieng anh tieng trung he thong'},
 {id:'set-speech-mode',page:'settings',section:'speech',where:'Cài đặt · Đọc to',title:'Nguồn giọng đọc và nhận dạng giọng nói',keywords:'doc to giong noi nguon kenh deepseek azure aliyun nhan dang giong noi khoa'},
 {id:'set-keepalive',page:'settings',section:'keepalive',where:'Cài đặt · Duy trì nền',title:'Tự khởi động khi bật máy & duy trì chạy nền',keywords:'tu khoi dong chay nen pin toi uu quyen cua so noi tro nang xiaomi tcl'},
 {id:'set-display',page:'settings',section:'display',where:'Cài đặt · Giao diện & phản hồi',title:'Giao diện, cỡ chữ trang học và phản hồi',keywords:'giao dien chu de toi co chu phong chu phan hoi trang hoc'},
 {id:'set-update',page:'settings',section:'update',where:'Cài đặt · Cập nhật phiên bản',title:'Kiểm tra cập nhật',keywords:'cap nhat nang cap phien ban kiem tra tai apk'},
 {id:'set-security',page:'settings',section:'security',where:'Cài đặt · Mật khẩu quản lý',title:'Mật khẩu quản lý',keywords:'mat khau quan ly doi bao mat mo khoa'},
 {id:'set-daily-report',page:'settings',section:'integration',where:'Cài đặt · Thông báo & Tích hợp',title:'Gửi báo cáo học tập hằng ngày (Webhook)',keywords:'bao cao hang ngay day tin thong bao webhook'},
 {id:'set-integration',page:'settings',section:'integration',where:'Cài đặt · Thông báo & Tích hợp',title:'Tự động hóa gia đình',keywords:'tu dong hoa gia dinh tich hop token api mang lan home assistant'},
 {id:'set-logs',page:'settings',section:'logs',where:'Cài đặt · Nhật ký chẩn đoán',title:'Nhật ký chẩn đoán',keywords:'nhat ky chan doan loi ghi chep phan hoi'},
 {id:'set-ai',page:'settings',section:'ai',where:'Cài đặt · API mô hình',title:'API mô hình (Chấm bài & Tạo đề AI)',keywords:'ai mo hinh api key deepseek cham bai tao de hinh anh viet tay'},
 // Các trang khác
 {id:'home',page:'remote',where:'Trang chủ · Quản lý thiết bị',title:'Tổng quan hôm nay và chuyển chế độ học',keywords:'trang chu tong quan hoc thuan tuy khong khoa man hinh thoi gian con lai trang thai hom nay'},
 {id:'home-unlock',page:'remote',where:'Trang chủ · Điều khiển thiết bị',title:'Mở khóa tạm thời / Tạm dừng sử dụng / Tắt quản lý',keywords:'mo khoa tam thoi them gio tam dung tat quan ly khoi phuc khoa man hinh'},
 {id:'home-history',page:'remote',where:'Trang chủ · Lịch sử học tập',title:'Lịch sử học tập gần đây',keywords:'lich su hoc tap thoi gian su dung hang ngay gan day'},
 {id:'rules',page:'rules',where:'Kế hoạch học',title:'Kế hoạch học (thưởng làm bài, thứ tự ra đề, tự động ôn tập, khung giờ)',keywords:'ke hoach quy tac hoc ghi nho truoc kiem tra sau flashcard lap lai ngat quang thu tu'},
 {id:'rules-task',page:'rules',where:'Kế hoạch học · Nhiệm vụ',title:'Số câu mỗi lượt, ghi nhớ trước khi kiểm tra, thưởng & vị trí đếm ngược',keywords:'so cau thuong phut dat luot ty le dung ghi nho truoc dem nguoc vi tri goc'},
 {id:'rules-time',page:'rules',where:'Kế hoạch học · Khung giờ',title:'Khung giờ được dùng, khung giờ học trực tuyến, nghỉ ngơi',keywords:'khung gio thoi gian hoc truc tuyen nghi ngoi buoi toi thu ngay le'},
 {id:'rules-scope',page:'rules',where:'Kế hoạch học · Phạm vi & thứ tự ra đề',title:'Thứ tự ra đề, lớp, môn học và phạm vi ngân hàng',keywords:'lop mon hoc pham vi ngan hang do kho thu tu cau moi cau sai ngau nhien'},
 {id:'rules-more',page:'rules',where:'Kế hoạch học · Ôn tập & luyện thêm',title:'Đến giờ tự động ôn câu cũ, trả lời sai tự động luyện thêm',keywords:'luyen them cau sai on tap duong cong tri nho anki chi on cau sai mat khau mo khoa'},
 {id:'rules-guard-settings',page:'rules',where:'Kế hoạch học · Thời gian & bảo vệ',title:'Ngăn trẻ vào "Cài đặt hệ thống" gỡ cài đặt hoặc đổi giờ',keywords:'chong go cai dat cai dat he thong quan ly ung dung chan mat khau'},
 {id:'bank',page:'bank',where:'Ngân hàng',title:'Danh sách câu hỏi và bộ lọc',keywords:'ngan hang cau hoi tim kiem loc tam dung do kho mon hoc'},
 {id:'bank-import',page:'bank',where:'Ngân hàng · Nhập & Xuất',title:'Nhập / Xuất câu hỏi',keywords:'nhap json tai lieu xuat sao luu them cau hoi'},
 {id:'bank-ai',page:'bank',where:'Ngân hàng · AI tạo đề',title:'AI tạo bài tương tự từ câu sai & mẫu tạo đề',keywords:'ai tao de bien the cau sai ngan hang truc tuyen cho ngan hang chia se'},
 {id:'bank-auto',page:'bank',where:'Ngân hàng · Tự động bổ sung',title:'Ngân hàng từ xa & tự động bổ sung câu hỏi',keywords:'tu xa ngan hang dong bo tu dong bo sung nguon'},
 {id:'wrong',page:'wrong',where:'Câu sai',title:'Kho câu sai và quản lý nhóm luyện thêm',keywords:'cau sai so tay cau sai nhom luyen them xoa sach da thanh thao on tap'},
 {id:'grading',page:'grading',where:'Chấm bài',title:'Chờ chấm & AI chấm bài',keywords:'cham bai bai tap cho cham diem ai tu luan viet tay'},
 {id:'records',page:'records',where:'Học tập & Nhật ký',title:'Chẩn đoán học tập, câu sai hay lặp lại và độ vững trí nhớ',keywords:'hoc tap nhat ky thong ke tien do ty le dung thoi luong xu huong diem yeu'},
 {id:'devices',page:'devices',where:'Đa thiết bị',title:'Tìm thiết bị trong mạng LAN và chuyển nhanh',keywords:'da thiet bi mang lan tim kiem quet chuyen tv may tinh bang luu them ip'},
 {id:'devices-sync',page:'devices',where:'Đa thiết bị · Đồng bộ hàng loạt',title:'Đồng bộ hàng loạt kế hoạch học và ngân hàng câu hỏi',keywords:'dong bo hang loat da thiet bi ngan hang ke hoach doc to ai gop ghi de'},
];
const searchHits=(query:string,localOnly=false)=>{
 const q=query.trim().toLowerCase();
 if(!q)return [];
 const words=q.split(/\s+/).filter(Boolean);
 return searchEntries
  .filter(entry=>!localOnly||entry.section!=='update')
  .map(entry=>{
   const text=(entry.title+' '+entry.keywords+' '+entry.where).toLowerCase();
   return {entry,score:words.every(w=>text.includes(w))?words.filter(w=>entry.title.toLowerCase().includes(w)).length:0,ok:text.includes(q)||words.every(w=>text.includes(w))};
  })
  .filter(hit=>hit.ok)
  .sort((a,b)=>b.score-a.score)
  .slice(0,8)
  .map(hit=>hit.entry);
};

function restoreSession():boolean{
 const restored=restoreInitialSession();
 if(!restored)return false;
 try{
  setHost(restored.host);
  setToken(restored.token,false);
  return true;
 }catch{return false;}
}

/* ---------- Giao diện: Sáng / Tối / Theo hệ thống (tham khảo shadcn-admin ThemeProvider) ---------- */
type Theme='light'|'dark'|'system';
function readTheme():Theme{try{const v=localStorage.getItem('sotv-panel-theme');return v==='light'||v==='dark'?v:'system';}catch{return 'system';}}
function useTheme(){const[theme,set]=useState<Theme>(readTheme);useEffect(()=>{const media=window.matchMedia('(prefers-color-scheme: dark)');const apply=()=>{const dark=theme==='dark'||(theme==='system'&&media.matches);document.documentElement.classList.toggle('dark',dark);document.querySelector('meta[name=theme-color]')?.setAttribute('content',dark?'#15181a':'#f5f6f5');};apply();media.addEventListener('change',apply);return()=>media.removeEventListener('change',apply);},[theme]);return{theme,setTheme:(t:Theme)=>{try{localStorage.setItem('sotv-panel-theme',t);}catch{}set(t);}};}
function ThemeSwitch({theme,setTheme}:{theme:Theme,setTheme:(t:Theme)=>void}){return <DropdownMenu modal={false}><DropdownMenuTrigger asChild><Button variant="ghost" size="icon" aria-label="Chuyển giao diện sáng hoặc tối"><Sun className="size-[18px] scale-100 rotate-0 transition-all dark:scale-0 dark:-rotate-90"/><Moon className="absolute size-[18px] scale-0 rotate-90 transition-all dark:scale-100 dark:rotate-0"/></Button></DropdownMenuTrigger><DropdownMenuContent align="end"><DropdownMenuRadioGroup value={theme} onValueChange={v=>setTheme(v as Theme)}><DropdownMenuRadioItem value="light"><Sun/>Sáng</DropdownMenuRadioItem><DropdownMenuRadioItem value="dark"><Moon/>Tối</DropdownMenuRadioItem><DropdownMenuRadioItem value="system"><Laptop/>Theo hệ thống</DropdownMenuRadioItem></DropdownMenuRadioGroup></DropdownMenuContent></DropdownMenu>}

/* ---------- Định tuyến: #/rules, #/settings/update … (hỗ trợ nút quay lại trên điện thoại) ---------- */
function parseHash():{page:PageId,section:SectionId}{const [p,s]=location.hash.replace(/^#\/?/,'').split('/');return{page:(pages.some(x=>x.id===p)?p:'remote') as PageId,section:(sections.some(x=>x.id===s)?s:'device') as SectionId};}
function useRoute(){const[route,set]=useState(parseHash);useEffect(()=>{const on=()=>{set(parseHash());window.scrollTo({top:0});};window.addEventListener('hashchange',on);return()=>window.removeEventListener('hashchange',on);},[]);return{...route,go:(page:PageId,section?:SectionId)=>{location.hash='/'+page+(section?'/'+section:'');}};}

function App(){const[session,setSession]=useState(()=>restoreSession()?1:0),[next,setNext]=useState(2);const theme=useTheme();function logout(remote=true){if(remote)api('/api/logout','POST',{}).catch(()=>{});forgetHostSession(getHost());setToken('',false);setSession(0);client.clear();}function switchHost(targetHost:string,name?:string){try{setHost(targetHost);const saved=getSavedTokenForHost(getHost());client.clear();if(saved){setToken(saved,false);setSession(next);setNext(n=>n+1);toast.success(`Đã chuyển sang ${name||targetHost}`);}else{setToken('',false);setSession(0);toast.message(`Đã chuyển sang ${name||targetHost}, vui lòng nhập mật khẩu quản lý để đăng nhập`);}}catch(e:any){toast.error(e?.message||'Chuyển thiết bị thất bại');}}useEffect(()=>{const handler=()=>{logout(false);toast.error('Phiên đăng nhập đã hết hạn, vui lòng xác nhận lại mật khẩu quản lý');};window.addEventListener('session-expired',handler);return()=>window.removeEventListener('session-expired',handler);},[]);return <><Toaster richColors position="top-center" theme={theme.theme}/><InstallPrompt enabled={session!==0}/>{session?<Dashboard sessionId={session} logout={logout} onSwitchHost={switchHost} theme={theme}/>:<Login onLogin={()=>{setSession(next);setNext(n=>n+1);}} theme={theme}/>}</>}

function Login({onLogin,theme}:{onLogin:()=>void,theme:ReturnType<typeof useTheme>}){
 const[host,updateHost]=useState(getHost()),[secret,setSecret]=useState(''),[remember,setRemember]=useState(()=>getRememberPreference()),[busy,setBusy]=useState(false),[error,setError]=useState('');
 const[visible,setVisible]=useState(false),[accepted,setAccepted]=useState(true),[crashReports,setCrashReports]=useState(true),[crashTouched,setCrashTouched]=useState(false),[docType,setDocType]=useState<'terms'|'privacy'|null>(null);
 async function submit(e:any){e.preventDefault();if(busy)return;setError('');if(!accepted)return setError('Vui lòng đồng ý với Hướng dẫn sử dụng và Thông báo quyền riêng tư trước');if(!secret)return setError('Vui lòng nhập mật khẩu quản lý');if(secret.length<6)return setError('Mật khẩu quản lý tối thiểu 6 ký tự');setBusy(true);try{setHost(host);setRememberPreference(remember);const result=await api('/api/auth','POST',{passphrase:secret,remember});setToken(result.token,false);saveHostSession(getHost(),result.token,remember);if(crashTouched&&!result?.localOnly){const deviceInfo=await api('/api/device').catch(()=>null);if(!deviceInfo?.localOnly){await api('/api/device/crash','PUT',{consent:crashReports}).catch(()=>{});}}setSecret('');onLogin();}catch(e:any){setError(e.message==='Failed to fetch'?'Không thể kết nối thiết bị, vui lòng kiểm tra địa chỉ thiết bị và Wi-Fi':e.message);}finally{setBusy(false);}}
 return <main className="relative min-h-svh overflow-hidden bg-background">
  <div aria-hidden className="pointer-events-none absolute inset-0 bg-[linear-gradient(to_right,color-mix(in_oklab,var(--border)_45%,transparent)_1px,transparent_1px),linear-gradient(to_bottom,color-mix(in_oklab,var(--border)_45%,transparent)_1px,transparent_1px)] bg-[size:56px_56px] [mask-image:linear-gradient(to_bottom,black,transparent_78%)]"/>
  <header className="relative z-10 mx-auto flex h-16 w-full max-w-6xl items-center justify-between px-4 md:px-6"><div className="flex items-center gap-2 text-sm font-semibold"><span className="brand-icon size-8"><Leaf className="size-4"/></span><span>Học Trước Xem Sau</span></div><ThemeSwitch {...theme}/></header>
  <div className="relative z-10 mx-auto grid min-h-[calc(100svh-4rem)] w-full max-w-6xl items-center gap-8 px-4 pb-12 lg:grid-cols-[minmax(0,1fr)_400px] lg:gap-12 lg:px-6">
   <section className="hidden max-w-xl lg:block">
    <Badge variant="outline" className="bg-background px-3 py-1 text-xs font-normal text-muted-foreground">Bảng điều khiển phụ huynh</Badge>
    <h1 className="mt-4 text-3xl font-semibold leading-[1.2] tracking-[-0.02em]">Ôn tập khoa học và xử lý câu sai,<span className="block text-muted-foreground">quản lý thời gian màn hình hiệu quả.</span></h1>
    <div className="mt-6 grid max-w-md grid-cols-3 gap-2 text-xs text-muted-foreground">
     {['Nhớ trước kiểm tra sau · Flashcard','Luyện tương tự từ câu sai','Quản lý màn hình tùy chọn'].map(item=><div key={item} className="rounded-lg border border-border bg-card px-3 py-3">{item}</div>)}
    </div>
   </section>
   <Card className="w-full border-border bg-card shadow-sm" aria-labelledby="login-title">
    <CardHeader className="gap-1.5 px-5 pb-4 pt-5">
     <CardTitle id="login-title" className="text-2xl tracking-tight">Đăng nhập Quản lý phụ huynh</CardTitle>
     <p className="text-xs leading-5 text-muted-foreground">Mở "Học Trước Xem Sau → Cài đặt phụ huynh" trên TV hoặc điện thoại để xem địa chỉ thiết bị và mật khẩu quản lý</p>
    </CardHeader>
    <CardContent className="px-5 pb-5">
     <form onSubmit={submit} className="flex flex-col gap-4">
      <FieldGroup className="gap-4">
       <Field>
        <FieldLabel htmlFor="device-host">Địa chỉ thiết bị</FieldLabel>
        <InputGroup>
         <InputGroupAddon><Monitor/></InputGroupAddon>
         <InputGroupInput id="device-host" autoComplete="off" autoCapitalize="none" spellCheck={false} inputMode="url" required value={host} onChange={e=>updateHost(e.target.value)} placeholder="192.168.1.20:8099"/>
        </InputGroup>
       </Field>
       <Field>
        <FieldLabel htmlFor="management-secret">Mật khẩu quản lý</FieldLabel>
        <InputGroup>
         <InputGroupAddon><LockKeyhole/></InputGroupAddon>
         <InputGroupInput id="management-secret" type={visible?'text':'password'} autoComplete="current-password" required value={secret} onChange={e=>setSecret(e.target.value)} placeholder="Nhập mật khẩu quản lý"/>
         <InputGroupAddon align="inline-end"><InputGroupButton size="icon-sm" onClick={()=>setVisible(v=>!v)} aria-label={visible?'Ẩn mật khẩu':'Hiện mật khẩu'}>{visible?<EyeOff/>:<Eye/>}</InputGroupButton></InputGroupAddon>
        </InputGroup>
       </Field>
       <FieldGroup className="gap-3 pt-1">
        <Field orientation="horizontal" className="items-start gap-3">
         <Checkbox id="login-remember" className="mt-0.5" checked={remember} onCheckedChange={value=>setRemember(value===true)}/>
         <FieldContent><FieldLabel htmlFor="login-remember" className="font-normal">Ghi nhớ đăng nhập (30 ngày không cần nhập lại mật khẩu)</FieldLabel></FieldContent>
        </Field>
        <Field orientation="horizontal" className="items-start gap-3">
         <Checkbox id="login-accepted" className="mt-0.5" checked={accepted} onCheckedChange={value=>setAccepted(value===true)}/>
         <FieldContent>
          <div className="flex flex-wrap items-center gap-x-1 gap-y-0.5 text-sm"><FieldLabel htmlFor="login-accepted" className="font-normal">Tôi đã đọc và đồng ý</FieldLabel><Button type="button" variant="link" className="h-auto p-0 text-sm" onClick={()=>setDocType('terms')}>Hướng dẫn sử dụng</Button><span className="text-muted-foreground">và</span><Button type="button" variant="link" className="h-auto p-0 text-sm" onClick={()=>setDocType('privacy')}>Thông báo quyền riêng tư</Button></div>
         </FieldContent>
        </Field>
        <Field orientation="horizontal" className="items-start gap-3">
         <Checkbox id="crash-reports" className="mt-0.5" checked={crashReports} onCheckedChange={value=>{setCrashReports(value===true);setCrashTouched(true);}}/>
         <FieldContent><FieldLabel htmlFor="crash-reports" className="font-normal text-muted-foreground">Tham gia chương trình cải thiện trải nghiệm phần mềm</FieldLabel></FieldContent>
        </Field>
       </FieldGroup>
      </FieldGroup>
      <FieldError>{error}</FieldError>
      <Button className="w-full" type="submit" disabled={busy||!accepted}>{busy?'Đang đăng nhập…':'Đăng nhập'}<ArrowRight className="size-4"/></Button>
     </form>
    </CardContent>
    {import.meta.env.DEV&&<CardFooter className="border-t px-5 py-3"><Button type="button" variant="ghost" className="w-full text-xs text-muted-foreground" onClick={()=>{enablePreview();client.clear();onLogin();}}>Xem trước phát triển</Button></CardFooter>}
   </Card>
  </div>
  <Dialog open={docType!==null} onOpenChange={open=>{if(!open)setDocType(null);}}>
   <DialogContent className="max-w-lg">
    <DialogHeader>
     <DialogTitle>{docType==='terms'?'Hướng dẫn sử dụng':'Thông báo quyền riêng tư'}</DialogTitle>
     <DialogDescription asChild>
      <div className="space-y-2.5 pt-2 text-xs leading-6 text-muted-foreground">
       {docType==='terms'?(
        <>
         <p>1. <strong>Công cụ mã nguồn mở chạy cục bộ</strong>: "Học Trước Xem Sau (StudyOnTV)" là công cụ hỗ trợ học tập và quản lý thời gian màn hình tùy chọn chạy cục bộ trên thiết bị gia đình, phụ huynh vui lòng thiết lập nhiệm vụ học và thời gian nghỉ hợp lý.</p>
         <p>2. <strong>Chế độ áp dụng</strong>: Hỗ trợ chế độ "Chỉ học, không khóa màn hình" (không cần quyền khóa màn hình) và "Làm bài trước, xem TV sau". Trước khi bật quản lý thiết bị, vui lòng đảm bảo bạn có quyền giám hộ hoặc quản lý hợp pháp đối với thiết bị đó.</p>
         <p>3. <strong>Mật khẩu và sao lưu</strong>: Mật khẩu quản lý được lưu cục bộ trên thiết bị được quản lý, khuyên dùng định kỳ xuất bản sao lưu toàn máy tại "Cài đặt → Thiết bị" để khôi phục khi đổi máy.</p>
        </>
       ):(
        <>
         <p>1. <strong>Dữ liệu lưu cục bộ</strong>: Hồ sơ bé, ảnh minh họa câu hỏi, lịch sử làm bài, bài viết tay và quy tắc thời gian đều được lưu trong cơ sở dữ liệu SQLite cục bộ trên TV/máy tính bảng của bạn, chỉ truy cập qua mạng LAN gia đình, không có máy chủ tài khoản tập trung.</p>
         <p>2. <strong>Gọi dịch vụ bên thứ ba theo yêu cầu</strong>: Chỉ khi phụ huynh chủ động cấu hình và bật mô hình AI tạo đề/chấm bài hoặc đọc giọng nói đám mây thì nội dung câu hỏi hoặc bài làm liên quan mới được gửi trực tiếp tới nhà cung cấp bạn đã chọn; API Key chỉ được lưu cục bộ trên thiết bị của bạn.</p>
         <p>3. <strong>Chương trình cải thiện trải nghiệm phần mềm</strong>: Khi chọn "Tham gia chương trình cải thiện trải nghiệm phần mềm", ứng dụng khi gặp lỗi chỉ gửi thông tin chẩn đoán sự cố đã ẩn danh (không chứa thông tin cá nhân) kèm mẫu thiết bị và phiên bản để giúp tối ưu độ tương thích; bạn có thể tắt bất cứ lúc nào trong "Cài đặt → Thiết bị".</p>
        </>
       )}
      </div>
     </DialogDescription>
    </DialogHeader>
   </DialogContent>
  </Dialog>
 </main>;
}

function AppSidebar({page,go,pending,device,logout}:{page:PageId,go:(p:PageId)=>void,pending:number,device:any,logout:()=>void}){
 const groups:[string,PageId[]][]=[['Học tập',['remote','rules','bank','wrong','grading','records']],['Hệ thống',['devices','settings']]];
 const {isMobile,setOpenMobile}=useSidebar();
 const navigate=(p:PageId)=>{go(p);if(isMobile)setOpenMobile(false);};
 return <Sidebar collapsible="icon" variant="sidebar">
  <SidebarHeader><SidebarMenu><SidebarMenuItem><SidebarMenuButton size="lg" onClick={()=>navigate('remote')} tooltip="Học Trước Xem Sau"><span className="brand-icon size-8"><Leaf className="size-4"/></span><div className="grid flex-1 text-start text-sm leading-tight"><span className="truncate font-semibold">Học Trước Xem Sau</span><span className="truncate text-xs text-muted-foreground">Quản lý phụ huynh</span></div></SidebarMenuButton></SidebarMenuItem><SidebarMenuItem><SidebarMenuButton size="sm" isActive={page==='devices'} onClick={()=>navigate('devices')} tooltip={`Đổi thiết bị (hiện tại: ${device?.name||'Thiết bị được quản lý'})`} className="mt-1 text-xs text-muted-foreground"><ArrowLeftRight className="size-3.5 shrink-0"/><span className="truncate">{device?.name||'Thiết bị hiện tại'}</span><span className="ms-auto shrink-0 text-[11px] opacity-75">Đổi</span></SidebarMenuButton></SidebarMenuItem></SidebarMenu></SidebarHeader>
  <SidebarContent>{groups.map(([label,ids])=><SidebarGroup key={label}><SidebarGroupLabel>{label}</SidebarGroupLabel><SidebarMenu>{ids.map(id=>{const p=pages.find(x=>x.id===id)!;return <SidebarMenuItem key={id}><SidebarMenuButton isActive={page===id} tooltip={p.title} onClick={()=>navigate(id)}><p.icon/><span>{p.title}</span></SidebarMenuButton>{id==='grading'&&pending>0&&<SidebarMenuBadge>{pending}</SidebarMenuBadge>}</SidebarMenuItem>;})}</SidebarMenu></SidebarGroup>)}</SidebarContent>
  <SidebarFooter><SidebarMenu><SidebarMenuItem><DeviceMenu device={device} logout={logout} side="right"><SidebarMenuButton size="lg" className="data-[state=open]:bg-sidebar-accent"><span className="flex size-8 items-center justify-center text-muted-foreground"><Tv className="size-[18px]"/></span><div className="grid flex-1 text-start text-sm leading-tight"><span className="truncate font-semibold">{device?.name||'Thiết bị được quản lý'}</span><span className="truncate text-xs text-muted-foreground"><span className="me-1.5 inline-block size-1.5 rounded-full bg-emerald-500"/>{getHost()}</span></div><ChevronsUpDown className="ms-auto size-4"/></SidebarMenuButton></DeviceMenu></SidebarMenuItem></SidebarMenu></SidebarFooter>
  <SidebarRail/>
 </Sidebar>;}

function DeviceMenu({device,logout,children,side='bottom'}:{device:any,logout:()=>void,children:ReactNode,side?:'right'|'bottom'}){return <DropdownMenu modal={false}><DropdownMenuTrigger asChild>{children}</DropdownMenuTrigger><DropdownMenuContent className="min-w-56 rounded-lg" side={side} align="end" sideOffset={4}><DropdownMenuLabel className="font-normal"><div className="grid text-sm leading-tight"><span className="font-semibold">{device?.name||'Thiết bị được quản lý'}</span><span className="text-xs text-muted-foreground">{device?`${device.flavor==='tv'?'Bản TV':'Bản điện thoại / máy tính bảng'} v${device.version}`:getHost()}</span></div></DropdownMenuLabel><DropdownMenuSeparator/><DropdownMenuItem onClick={()=>{location.hash='/devices';}}><MonitorSmartphone/>Quản lý & đồng bộ đa thiết bị</DropdownMenuItem><DropdownMenuItem onClick={()=>{location.hash='/settings/device';}}><Settings/>Cài đặt thiết bị</DropdownMenuItem><DropdownMenuItem onClick={logout} variant="destructive"><LogOut/>Ngắt kết nối và kết nối lại</DropdownMenuItem></DropdownMenuContent></DropdownMenu>;}

function Header({title,children}:{title:string,children:ReactNode}){
 const isMobile=useIsMobile();
 return <header className="app-header sticky top-0 z-30 h-10"><div className="app-header-inner relative flex h-full items-center gap-2 px-3 md:px-5">{!isMobile&&<><SidebarTrigger variant="ghost"/><Separator orientation="vertical" className="h-5"/></>}<span className="md:hidden flex"><span className="brand-icon size-7"><Leaf className="size-4"/></span></span><h2 className="text-sm font-semibold truncate">{title}</h2><div className="ms-auto flex items-center gap-1">{children}</div></div></header>;}

function BottomNav({page,go,pending}:{page:PageId,go:(p:PageId)=>void,pending:number}){return <nav className="bottom-nav" aria-label="Điều hướng chính">{pages.map(p=><Button key={p.id} type="button" variant="ghost" aria-current={page===p.id?'page':undefined} onClick={()=>go(p.id)}><p.icon/><span>{p.short}</span>{p.id==='grading'&&pending>0&&<Badge className="badge" variant="destructive">{pending>99?'99+':pending}</Badge>}</Button>)}</nav>;}

function SettingsPage({section,go,sessionId,state,logout,localOnly}:{section:SectionId,go:(p:PageId,s:SectionId)=>void,sessionId:number,state:any,logout:()=>void,localOnly:boolean}){
 const visibleSections=localOnly?sections.filter(s=>s.id!=='update'):sections;
 const activeSection:SectionId=localOnly&&section==='update'?'device':section;
 return <Tabs value={activeSection} orientation="vertical" onValueChange={value=>go('settings',value as SectionId)} className="gap-4 xl:grid xl:grid-cols-[13.5rem_minmax(0,1fr)] xl:items-start xl:gap-6">
  <TabsList aria-label="Phân mục cài đặt" className="sticky top-10 z-20 -mx-4 flex w-[calc(100%+2rem)] flex-nowrap justify-start gap-1 overflow-x-auto bg-background/95 px-3 py-2 backdrop-blur xl:sticky xl:top-14 xl:mx-0 xl:block xl:w-full xl:space-y-1 xl:overflow-visible xl:bg-transparent xl:px-0 xl:py-0 xl:backdrop-blur-none">
   {visibleSections.map(s=><TabsTrigger key={s.id} value={s.id} className="shrink-0 whitespace-nowrap justify-start gap-2 px-3 max-[520px]:px-2.5 max-[520px]:text-xs xl:flex xl:w-full xl:justify-start"><s.icon/>{s.title}</TabsTrigger>)}
  </TabsList>
  <TabsContent value={activeSection} className="m-0 w-full min-w-0">{activeSection==='children'?<ChildrenPanel sessionId={sessionId}/>:activeSection==='speech'?<SpeechSettings sessionId={sessionId}/>:activeSection==='keepalive'?<KeepAlivePanel sessionId={sessionId}/>:activeSection==='display'?<FeedbackPanel state={state} sessionId={sessionId}/>:activeSection==='logs'?<LogsPage sessionId={sessionId}/>:activeSection==='ai'?<AiSettings sessionId={sessionId}/>:<DevicePanel sessionId={sessionId} only={activeSection} onPasswordChanged={logout} onOpenKeepAlive={()=>go('settings','keepalive')}/>}</TabsContent>
 </Tabs>;}

/** Tìm kiếm toàn bảng: chứa các phân mục cài đặt, trang khác và tính năng thường dùng, chọn để nhảy tới và cuộn đến mục cụ thể nếu cần */
function GlobalSearch({go,localOnly}:{go:(p:PageId,s?:SectionId)=>void,localOnly:boolean}){
 const[open,setOpen]=useState(false),[query,setQuery]=useState('');
 const hits=searchHits(query,localOnly);
 const jump=(entry:SearchEntry)=>{
  setOpen(false);setQuery('');
  go(entry.page,entry.section);
  if(entry.anchor)window.setTimeout(()=>document.getElementById(entry.anchor!)?.scrollIntoView({block:'center'}),150);
 };
 return <>
  <Button variant="ghost" size="icon" aria-label="Tìm kiếm cài đặt" onClick={()=>setOpen(true)}><Search className="size-[18px]"/></Button>
  <Dialog open={open} onOpenChange={setOpen}>
   <DialogContent className="top-20 max-h-[70vh] translate-y-0 gap-3 sm:max-w-lg">
    <DialogHeader><DialogTitle>Tìm kiếm</DialogTitle><DialogDescription>Tìm được cả cài đặt, trang và tính năng thường dùng, nhập từ khóa để chuyển nhanh.</DialogDescription></DialogHeader>
    <InputGroup className="h-9">
     <InputGroupAddon><Search/></InputGroupAddon>
     <InputGroupInput aria-label="Tìm kiếm cài đặt và trang" placeholder="Ví dụ: ghi nhớ trước, sao lưu, đọc to, nhập câu hỏi" value={query} autoFocus onChange={e=>setQuery(e.target.value)}
      onKeyDown={e=>{if(e.key==='Enter'&&hits[0]){e.preventDefault();jump(hits[0]);}else if(e.key==='Escape')setOpen(false);}}/>
     {query&&<InputGroupAddon align="inline-end"><InputGroupButton size="icon-xs" aria-label="Xóa tìm kiếm" onClick={()=>setQuery('')}><X/></InputGroupButton></InputGroupAddon>}
    </InputGroup>
    <div role="listbox" aria-label="Kết quả tìm kiếm" className="max-h-72 overflow-y-auto rounded-md border">
     {hits.length?hits.map(entry=><button key={entry.id} type="button" role="option" aria-selected={false} className="flex w-full items-center gap-2 px-3 py-2.5 text-left text-sm hover:bg-accent" onClick={()=>jump(entry)}>
      <span className="min-w-0 truncate">{entry.title}</span><span className="ms-auto shrink-0 text-xs text-muted-foreground">{entry.where}</span>
     </button>):<p className="px-3 py-6 text-center text-xs text-muted-foreground">{query.trim()?'Không có cài đặt phù hợp, hãy thử từ khóa khác.':'Nhập từ khóa để bắt đầu tìm kiếm'}</p>}
    </div>
   </DialogContent>
  </Dialog>
 </>;}

function Dashboard({sessionId,logout,onSwitchHost,theme}:{sessionId:number,logout:()=>void,onSwitchHost:(host:string,name?:string)=>void,theme:ReturnType<typeof useTheme>}){
 const isMobile=useIsMobile();
 const{page,section,go}=useRoute();
 const[remoteOpen,setRemoteOpen]=useState(false);
 const state=useQuery({queryKey:['state',sessionId],queryFn:()=>api('/api/state'),refetchInterval:5000});
 const today=state.data?.today;
 const answerRevision=typeof today?.answered==='number'?`${today.dayStart??''}:${today.answered}`:undefined;
 // Khi cài đặt cập nhật, tiến trình thiết bị khởi động lại khoảng 10 giây; đọc trạng thái cập nhật để phân biệt đang cài cập nhật với mất kết nối thật
 const updateSnapshot=useQuery({queryKey:['update',sessionId],queryFn:()=>api('/api/update'),enabled:false});
 const device=useQuery({queryKey:['device',sessionId],queryFn:()=>api('/api/device')});
 const reviews=useQuery({queryKey:['reviews',sessionId],queryFn:()=>api('/api/reviews'),refetchInterval:15000});
 const pending=reviews.data?.items?.length||0;
 const installingNow=!!updateSnapshot.data&&(updateSnapshot.data.installState==='downloading'||updateSnapshot.data.installState==='installing')&&Date.now()-updateSnapshot.dataUpdatedAt<120000;
 const offline=!!state.error;
 const [offlineSince,setOfflineSince]=useState(0);
 useEffect(()=>{if(state.isSuccess){setOfflineSince(0);return;}if(state.isError)setOfflineSince(prev=>prev||Date.now());},[state.isSuccess,state.isError]);
 const reconnecting=offline&&(installingNow||offlineSince===0||Date.now()-offlineSince<15000);
 const connected=!offline;
 const localOnly=!!device.data?.localOnly;
 const updateChecked=useRef(false);
 // Tự động kiểm tra phiên bản một lần khi mở trang quản lý phụ huynh; nếu bật tải nền tự động thì đợi tải gói cài đặt xong mới hiện thông báo
 useEffect(()=>{
  if(!device.data||device.data.localOnly||updateChecked.current)return;
  updateChecked.current=true;
  let stop=false;let tries=0;let idleMisses=0;
  api('/api/update/check','POST',{}).catch(()=>{});
  const timer=setInterval(async()=>{
   tries++;
   try{
    const u=await api('/api/update');
    if(stop)return;
    if(!u.checking){
     if(!u.hasUpdate||!u.latest){clearInterval(timer);return;}
     if(u.apkReady){clearInterval(timer);toast.message(`Phiên bản mới v${u.latest} đã tải xong`,{action:{label:'Cài đặt ngay',onClick:()=>go('settings','update')}});return;}
     if(!u.autoDownload){clearInterval(timer);toast.message(`Phát hiện phiên bản mới v${u.latest}, vui lòng nâng cấp`,{action:{label:'Đi tới cập nhật',onClick:()=>go('settings','update')}});return;}
     if(u.installState!=='downloading'&&++idleMisses>=2){clearInterval(timer);return;}
    }
   }catch{}
   if(tries>=90)clearInterval(timer);
  },2500);
  return()=>{stop=true;clearInterval(timer);};
 },[device.data?.localOnly,!!device.data]);
 const current=pages.find(p=>p.id===page)!;
 return <SidebarProvider>
  {!isMobile&&<AppSidebar page={page} go={go} pending={pending} device={device.data} logout={logout}/>}
  <SidebarInset className="min-w-0">
   <Header title={page==='remote'?(device.data?.name||'Thiết bị của tôi'):current.title}>
    <Badge
     variant="secondary"
     className={
      connected
       ? 'me-1 hidden sm:flex bg-emerald-50 text-emerald-700 dark:bg-emerald-400/10 dark:text-emerald-300'
       : 'me-1 hidden sm:flex bg-amber-50 text-amber-700 dark:bg-amber-400/10 dark:text-amber-300'
     }
    >
     <span className={`me-1.5 size-1.5 rounded-full ${connected?'bg-emerald-500':'bg-amber-500'}`}/>
     {connected?'Đã kết nối':reconnecting?'Đang kết nối lại':'Mất kết nối'}
    </Badge>
    <Button variant="ghost" size="icon" aria-label="Điều khiển TV từ xa" title="Điều khiển TV từ xa" onClick={()=>setRemoteOpen(true)}><Gamepad2 className="size-[18px]"/></Button>
    <GlobalSearch go={go} localOnly={localOnly}/><ThemeSwitch {...theme}/><div className="md:hidden"><DeviceMenu device={device.data} logout={logout}><Button variant="ghost" size="icon" aria-label="Thiết bị và kết nối"><Tv/></Button></DeviceMenu></div>
   </Header>
   <TvRemoteSheet open={remoteOpen} onOpenChange={setRemoteOpen} deviceName={device.data?.name}/>
   <main className="page-content px-4 pt-4 md:px-6 md:pt-5 w-full max-w-6xl mx-auto">
    <div className={page==='remote'?'hidden':'mb-4 flex items-end justify-between gap-4 border-b pb-4'}><h1 className="text-2xl font-semibold tracking-tight">{current.title}</h1><p className="hidden shrink-0 text-xs text-muted-foreground sm:block">{current.description}</p></div>
    {state.error&&(reconnecting
     ?<Alert className="mb-4"><LoaderCircle className="size-4 animate-spin"/><AlertDescription>{installingNow?'Thiết bị đang cài đặt bản cập nhật nên tạm ngắt kết nối ít giây, sẽ tự khôi phục sau khi hoàn tất.':'Đang kết nối lại với thiết bị…'}</AlertDescription></Alert>
     :<Alert variant="destructive" className="mb-4"><AlertCircle/><AlertDescription>Tạm thời không kết nối được thiết bị. Vui lòng kiểm tra thiết bị đã bật và cùng mạng LAN; nếu đang cập nhật, hãy chờ ít giây để tự khôi phục.</AlertDescription></Alert>)}
    <ErrorBoundary resetKey={`${page}-${section}`}>
     {page==='remote'&&<RemotePage state={state.data} sessionId={sessionId}/>}
     <Suspense fallback={<div className="flex items-center justify-center gap-2 py-16 text-sm text-muted-foreground"><LoaderCircle className="size-4 animate-spin"/>Đang tải…</div>}>
      {page==='rules'&&<RulesPage state={state.data} sessionId={sessionId}/>}
      {page==='bank'&&<QuestionBank key={sessionId} sessionId={sessionId} activeChild={state.data?.activeChild} answerRevision={answerRevision}/>}
      {page==='wrong'&&<WrongBookPage sessionId={sessionId} state={state.data}/>}
      {page==='grading'&&<GradingPage sessionId={sessionId}/>}
      {page==='records'&&<RecordsPage sessionId={sessionId}/>}
      {page==='devices'&&<DevicesPage sessionId={sessionId} device={device.data} questionCount={state.data?.questions} onSwitchHost={onSwitchHost}/>}
     </Suspense>
     {page==='settings'&&<SettingsPage section={section} go={go} sessionId={sessionId} state={state.data} logout={logout} localOnly={localOnly}/>}
    </ErrorBoundary>
   </main>
  </SidebarInset>
  <BottomNav page={page} go={p=>go(p)} pending={pending}/>
 </SidebarProvider>;}

root.render(<QueryClientProvider client={client}><App/></QueryClientProvider>);

if(import.meta.env.PROD&&'serviceWorker'in navigator){
 window.addEventListener('load',()=>{navigator.serviceWorker.register('./sw.js').catch(()=>{});});
}
