/**
 * Sao chép văn bản vào khay nhớ tạm, hỗ trợ 3 môi trường chạy:
 *
 * 1. WebView nhúng trong App —— dùng native bridge (ổn định nhất, Clipboard API trên Android WebView hay báo thành công giả)
 * 2. HTTPS / localhost —— dùng Clipboard API chuẩn
 * 3. HTTP mạng LAN (http://192.168.x.x:8099) —— không có navigator.clipboard trong ngữ cảnh không an toàn,
 *    chỉ có thể fallback bằng execCommand.
 *
 * Trường hợp 3 có bẫy: hộp thoại (Radix Dialog) có focus trap, khi chèn textarea tạm vào document.body,
 * focus lập tức bị kéo lại nút trong hộp thoại, vùng chọn thành rỗng, execCommand vẫn trả true,
 * báo "Đã sao chép" nhưng dán ra lại trống. Vì vậy phải chèn textarea vào bên trong hộp thoại,
 * và xác nhận thực sự có nội dung được chọn trước khi thực thi, nếu không báo lỗi đúng thực tế.
 */
function nativeBridge(): { copyText?: (v: string) => boolean } | null {
  const bridge = (window as any).SOTVNative;
  return bridge && typeof bridge.copyText === 'function' ? bridge : null;
}

function focusScope(value: string): HTMLTextAreaElement {
  const ta = document.createElement('textarea');
  ta.value = value;
  ta.setAttribute('readonly', 'readonly');
  ta.setAttribute('aria-hidden', 'true');
  ta.tabIndex = -1;
  ta.style.cssText = [
    'position:fixed', 'top:50%', 'left:50%', 'width:1px', 'height:1px',
    'padding:0', 'margin:0', 'border:0', 'outline:0', 'boxShadow:none',
    'background:transparent', 'color:transparent', 'opacity:0.01',
    'z-index:2147483647', 'pointer-events:none'
  ].join(';');
  return ta;
}

function copyWithExecCommand(value: string): boolean {
  // Chèn vào hộp thoại nếu đang mở để tránh focus trap; ngược lại chèn vào body
  const active = document.activeElement as HTMLElement | null;
  const dialog = active?.closest?.('[role="dialog"]') as HTMLElement | null;
  const host = dialog || document.body;
  const previous = active;
  const ta = focusScope(value);
  host.appendChild(ta);
  let copied = false;
  try {
    ta.focus({ preventScroll: true });
    ta.select();
    ta.setSelectionRange(0, value.length);
    // Kiểm tra then chốt: xác nhận vùng chọn thực sự có nội dung, tránh execCommand sao chép chuỗi rỗng mà vẫn báo thành công
    const selection = typeof document.getSelection === 'function' ? String(document.getSelection()) : '';
    if (selection && selection.length > 0) copied = document.execCommand('copy');
  } catch {
    copied = false;
  } finally {
    ta.remove();
    try { previous?.focus?.({ preventScroll: true }); } catch { /* bỏ qua */ }
  }
  return copied;
}

export type CopyResult = 'ok' | 'empty' | 'failed';

export async function copyText(text: string): Promise<CopyResult> {
  const value = text ?? '';
  if (!value) return 'empty';

  const bridge = nativeBridge();
  if (bridge?.copyText) {
    try { if (bridge.copyText(value)) return 'ok'; } catch { /* thử tiếp giải pháp trình duyệt */ }
  }

  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(value);
      return 'ok';
    }
  } catch { /* ngữ cảnh không an toàn hoặc bị từ chối, dùng fallback */ }

  return copyWithExecCommand(value) ? 'ok' : 'failed';
}
