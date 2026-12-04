export type GenerationState = 'queued' | 'running';
type Request = (path: string, method?: string, body?: unknown) => Promise<any>;

function checkCancelled(signal?: AbortSignal) {
  if (signal?.aborted) throw new DOMException('Đã dừng chờ tạo đề', 'AbortError');
}

function pause(signal?: AbortSignal): Promise<void> {
  checkCancelled(signal);
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      signal?.removeEventListener('abort', cancel);
      resolve();
    }, 1000);
    function cancel() {
      clearTimeout(timer);
      reject(new DOMException('Đã dừng chờ tạo đề', 'AbortError'));
    }
    signal?.addEventListener('abort', cancel, { once: true });
  });
}

/** 短 HTTP 请求提交、轮询后台任务；兼容仍返回 items 的旧版 TV。 */
export async function generateQuestionCandidates(
  input: unknown,
  request: Request,
  signal?: AbortSignal,
  onState?: (state: GenerationState) => void,
) {
  checkCancelled(signal);
  const started = await request('/api/questions/generate', 'POST', input);
  checkCancelled(signal);
  if (Array.isArray(started.items)) return started;
  if (typeof started.jobId !== 'string' || !started.jobId) throw new Error('Thiết bị chưa tạo được yêu cầu, vui lòng thử lại');
  const path = `/api/questions/generate/${encodeURIComponent(started.jobId)}`;
  const deadline = Date.now() + 10 * 60_000;
  onState?.('queued');
  while (Date.now() < deadline) {
    checkCancelled(signal);
    const job = await request(path);
    checkCancelled(signal);
    if (job.state === 'done') {
      if (!Array.isArray(job.result?.items)) throw new Error('Kết quả tạo đề không hợp lệ, vui lòng thử lại');
      return job.result;
    }
    if (job.state === 'failed') throw new Error(job.message || 'Tạo câu hỏi thất bại, vui lòng thử lại');
    if (job.state !== 'queued' && job.state !== 'running') throw new Error('Không đọc được trạng thái tạo đề, vui lòng thử lại');
    onState?.(job.state);
    await pause(signal);
  }
  throw new Error('Tạo đề quá thời gian chờ, vui lòng kiểm tra dịch vụ AI rồi thử lại');
}
