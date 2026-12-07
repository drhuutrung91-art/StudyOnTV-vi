export type CheckLevel='ok'|'warn'|'unknown';

export interface KeepAliveCheck{
 id:string;
 title:string;
 level:CheckLevel;
 detail:string;
}

export interface KeepAliveSummary{
 level:CheckLevel;
 text:string;
 problems:number;
 pending:number;
}

export interface DebugStatus{
 usb:boolean;
 developer:boolean;
}

const VIA:Record<string,string>={boot:'Tín hiệu khởi động máy',accessibility:'Dịch vụ trợ năng',job:'Tác vụ định kỳ hệ thống',update:'Cập nhật ứng dụng',app:'Mở ứng dụng thủ công'};

function item(id:string,title:string,level:CheckLevel,detail:string):KeepAliveCheck{return{id,title,level,detail};}

function startedText(a:any):string{
 const via=VIA[a?.via]||a?.via||'';
 const seconds=Number(a?.startedAfterSeconds);
 const when=Number.isFinite(seconds)&&seconds>=0?(seconds<60?`${seconds} giây`:`${Math.round(seconds/60)} phút`):'';
 if(when)return `Khởi chạy sau khi bật máy lần này ${when}${via?` (${via})`:''}`;
 return via?`Khởi chạy lần này qua ${via}`:'Đã khởi chạy sau khi bật máy lần này';
}

export function keepAliveChecks(device:any):KeepAliveCheck[]{
 if(!device)return[];
 const monitor=device.monitor||{},keepalive=device.keepalive||{},autostart=device.autostart||{};
 const tv=device.flavor==='tv';
 const checks:KeepAliveCheck[]=[];

 const lastTick=Number(monitor.lastTickSeconds);
 if(!monitor.service){
  checks.push(item('service','Dịch vụ quản lý','warn','Dịch vụ chưa chạy. Hãy mở lại ứng dụng; nếu hay bị mất kết nối, vui lòng làm theo hướng dẫn theo hãng bên dưới để cho phép tự khởi động và chạy nền.'));
 }else if(Number.isFinite(lastTick)&&lastTick>10){
  checks.push(item('service','Dịch vụ quản lý','warn',`Dịch vụ đang chạy nhưng nhịp kiểm tra đã dừng ${lastTick} giây, có thể đã bị hệ thống đóng băng. Vui lòng mở lại ứng dụng hoặc khởi động lại thiết bị.`));
 }else{
  checks.push(item('service','Dịch vụ quản lý','ok',Number.isFinite(lastTick)&&lastTick>=0?`Đang chạy, vừa kiểm tra ${lastTick} giây trước`:'Đang chạy'));
 }

 checks.push(item('overlay','Cửa sổ nổi',monitor.overlay?'ok':'warn',
  monitor.overlay?'Có thể hiển thị nhắc nhở học tập':'Chưa có quyền cửa sổ nổi, đến giờ có thể không bật được trang học'));

 if(monitor.usage){
  checks.push(item('usage','Truy cập thống kê sử dụng','ok','Có thể thống kê thời gian sử dụng các ứng dụng khác'));
 }else if(monitor.accessibility){
  checks.push(item('usage','Truy cập thống kê sử dụng','ok','Quyền thống kê sử dụng chưa bật, đang dùng dịch vụ trợ năng thay thế'));
 }else{
  checks.push(item('usage','Truy cập thống kê sử dụng','warn','Không có quyền thống kê sử dụng hoặc trợ năng, không thể thống kê chính xác thời gian dùng ứng dụng khác'));
 }

 if(monitor.accessibility){
  checks.push(item('accessibility','Dịch vụ trợ năng','ok','Đã kết nối, có thể phản hồi kịp thời khi chuyển ứng dụng'));
 }else if(monitor.accessibilityEnabled){
  checks.push(item('accessibility','Dịch vụ trợ năng','unknown','Đã bật trong hệ thống, đang chờ dịch vụ kết nối'));
 }else if(tv){
  // #141: Nhiều TV như Xiaomi không có mục trợ năng trong cài đặt, báo "Cần xử lý" sẽ khiến phụ huynh không biết sửa ở đâu
  checks.push(item('accessibility','Dịch vụ trợ năng','unknown','Chưa bật, có thể bỏ qua. Nhiều TV không có mục cài đặt trợ năng; Cửa sổ nổi + Thống kê sử dụng đã đủ để tính giờ. Nếu cần tự động khôi phục khi hệ thống tắt, xem mục «Tự phục hồi trợ năng» bên dưới'));
 }else{
  checks.push(item('accessibility','Dịch vụ trợ năng','warn','Chưa bật. Đây là cách đánh thức nền ổn định nhất, khuyên dùng bật trong cài đặt hệ thống'));
 }

 // #222 / #219: Tự phục hồi trợ năng trên TV phụ thuộc quyền ADB một lần WRITE_SECURE_SETTINGS
 if(tv&&!monitor.accessibility){
  const selfHeal=!!keepalive.writeSecureSettings;
  const denied=!!keepalive.writeSecureSettingsDenied;
  if(selfHeal&&denied){
   checks.push(item('guard','Tự phục hồi trợ năng','warn',
    'Đã cấp quyền nhưng firmware thiết bị vẫn từ chối ghi cài đặt bảo mật, không thể tự khôi phục Trợ năng. Hãy dùng watchdog ngoài hoặc bật lại thủ công'));
  }else{
   checks.push(item('guard','Tự phục hồi trợ năng',selfHeal?'ok':'unknown',
    selfHeal
     ?'Đã cấp quyền: khi hệ thống tắt Trợ năng, ứng dụng sẽ tự khôi phục lại trong vài giây'
     :'Chưa cấp quyền: không thể tự khôi phục khi hệ thống tắt Trợ năng. Có thể bật gỡ lỗi mạng trên TV rồi chạy: adb shell pm grant com.studyontv.tv android.permission.WRITE_SECURE_SETTINGS'));
  }
 }

 if(monitor.notificationListener){
  checks.push(item('listener','Khôi phục qua lắng nghe thông báo','ok',
   monitor.notificationListenerConnected?'Đã kết nối, sau khi bị hệ thống buộc dừng sẽ tự kéo dịch vụ quản lý chạy lại':'Đã cấp quyền, đang chờ hệ thống kết nối'));
 }else{
  checks.push(item('listener','Khôi phục qua lắng nghe thông báo','unknown',
   'Chưa bật (tùy chọn). Giúp khôi phục dịch vụ quản lý khi bị hệ thống buộc dừng, không đọc nội dung thông báo; trên TV không có mục cài đặt có thể bật qua ADB'));
 }

 if(keepalive.ignoringBattery){
  checks.push(item('battery','Tối ưu hóa pin','ok','Đã bỏ qua tối ưu hóa pin, chạy nền khó bị hệ thống dọn dẹp'));
 }else if(tv){
  checks.push(item('battery','Tối ưu hóa pin','unknown','TV thường không có mục tối ưu hóa pin; nếu hệ thống có, hãy đặt là Không giới hạn'));
 }else{
  checks.push(item('battery','Tối ưu hóa pin','warn','Vẫn bị giới hạn bởi tối ưu hóa pin, không dùng lâu có thể bị hệ thống dọn dẹp'));
 }

 if(!tv&&Number(keepalive.sdk)>=33){
  checks.push(item('notifications','Thông báo',keepalive.notifications?'ok':'warn',
   keepalive.notifications?'Có thể hiển thị thông báo thường trực "Đang quản lý thời gian sử dụng"':'Thông báo đang bị tắt, khi dịch vụ nền gặp lỗi phụ huynh sẽ khó phát hiện'));
 }

 if(!autostart.known){
  checks.push(item('autostart','Tự khởi động khi bật máy','unknown','Thiết bị này không cung cấp số lần khởi động, không thể tự kiểm tra; khuyên dùng bật dịch vụ trợ năng'));
 }else if(autostart.pending){
  checks.push(item('autostart','Tự khởi động khi bật máy','unknown','Vừa cài đặt hoặc cập nhật, cần khởi động lại thiết bị một lần mới kiểm tra được có hiệu lực hay không'));
 }else if(autostart.ok){
  checks.push(item('autostart','Tự khởi động khi bật máy','ok',startedText(autostart)+(autostart.bootBroadcast?', đã nhận tín hiệu khởi động':'')));
 }else{
  checks.push(item('autostart','Tự khởi động khi bật máy','warn',`${startedText(autostart)}. Hệ thống có thể đã chặn tự khởi động khi bật máy, vui lòng làm theo hướng dẫn theo hãng bên dưới để cho phép.`));
 }

 return checks;
}

export function keepAliveSummary(device:any):KeepAliveSummary{
 if(!device)return{level:'unknown',text:'Đang đọc trạng thái thiết bị',problems:0,pending:0};
 const checks=keepAliveChecks(device);
 const problems=checks.filter(c=>c.level==='warn').length;
 const pending=checks.filter(c=>c.level==='unknown').length;
 if(problems>0)return{level:'warn',text:`${problems} mục cần xử lý`,problems,pending};
 if(pending>0)return{level:'unknown',text:`Cơ bản bình thường, ${pending} mục chờ xác nhận`,problems,pending};
 return{level:'ok',text:'Tất cả đều bình thường',problems:0,pending:0};
}

export function brandTip(device:any):string{
 if(device?.keepalive?.brandTip)return device.keepalive.brandTip;
 return device?.flavor==='tv'
  ?'Trong "Cài đặt → Quản lý ứng dụng" của TV, tìm "Học Trước Xem Sau", cho phép tự khởi động và cho phép chạy nền. Tên mục có thể hơi khác tùy hãng.'
  :'Trong "Cài đặt → Quản lý ứng dụng" của điện thoại, tìm "Học Trước Xem Sau", cho phép tự khởi động và hoạt động nền, đồng thời đặt chế độ pin thành "Không giới hạn".';
}

export function debugStatus(device:any):DebugStatus{
 const keepalive=device?.keepalive||{};
 return{usb:!!keepalive.usbDebugging,developer:!!keepalive.developerOptions};
}

export function debugText(device:any):string{
 const status=debugStatus(device);
 return `- Tùy chọn nhà phát triển: ${status.developer?'Đã bật':'Chưa bật'}\n- Gỡ lỗi USB: ${status.usb?'Đã bật':'Chưa bật'}`;
}