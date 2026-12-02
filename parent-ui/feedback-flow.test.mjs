import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

// Chạy script thật của trang học tập, chỉ giả lập đồng hồ, DOM và mạng để xác minh khôi phục sau khi tải lại vẫn theo đúng luồng giải thích.
const source = readFileSync(new URL('../app/web/assets/js/app-answer.js', import.meta.url), 'utf8');
function setup(config = {}) {
  let now = 1000, sequence = 0;
  const timers = new Map(), nodes = new Map(), calls = [];
  const state = { config, speech: {}, screen: 'quiz', busy: true, continuing: false };
  const rt = { pagePaused: false, nextTimer: null };
  const document = { hidden: false };
  const schedule = (fn, delay, interval = 0) => {
    const id = ++sequence;
    timers.set(id, { fn, at: now + Math.max(0, delay || 0), interval });
    return id;
  };
  const app = {
    state, rt, $: id => {
      if (!nodes.has(id)) nodes.set(id, { style: {}, classList: { add() {}, remove() {} }, focus() {} });
      return nodes.get(id);
    },
    all: () => [], focusables: () => [], isTv: () => true, canRead: () => false,
    formatOptionAnswer: () => 'Đáp án', nativeCall() {}, toast() {},
    clearNextTimer: () => { timers.delete(rt.nextTimer); rt.nextTimer = null; },
    request: (path, body, callback) => calls.push({ path, body, callback, at: now }),
  };
  const window = {
    SOTVApp: app,
    setTimeout: (fn, delay) => schedule(fn, delay), clearTimeout: id => timers.delete(id),
    setInterval: (fn, delay) => schedule(fn, delay, delay), clearInterval: id => timers.delete(id),
  };
  vm.runInNewContext(source, { window, document, Date: { now: () => now }, console });
  function advance(ms) {
    const until = now + ms;
    for (;;) {
      const next = [...timers].filter(([, t]) => t.at <= until).sort((a, b) => a[1].at - b[1].at)[0];
      if (!next) break;
      const [id, timer] = next;
      now = timer.at;
      if (timer.interval) timer.at += timer.interval; else timers.delete(id);
      timer.fn();
    }
    now = until;
  }
  function show(seconds, enabled = true, finished = false) {
    state.feedback = { correct: false, wrongAnswerNext: enabled, finished, correctIndices: [0], status: { feedbackSeconds: seconds } };
    app.showFeedback(state.feedback, { type: 'single', a: ['Đáp án'] }, false);
  }
  return { state, rt, document, app, calls, advance, show };
}

{
  const t = setup({ autoNextSeconds: 30 });
  t.show(3);
  t.advance(2999);
  t.app.proceed();
  assert.equal(t.calls.length, 0, 'Không được chuyển câu trước khi hết thời gian xem giải thích');
  t.advance(501);
  assert.equal(t.calls.length, 1, 'Khi giải thích đang khôi phục hết hạn phải tự động chuyển câu, không chờ thời gian tự chuyển chung');
  assert.equal(t.calls[0].path, '/api/quiz/continue');
  t.advance(10000);
  assert.equal(t.calls.length, 1, 'Không được gửi trùng khi yêu cầu đang xử lý');
}
{
  const t = setup();
  t.show(0, true, true);
  t.advance(500);
  assert.equal(t.calls.length, 1, 'Giải thích 0 giây và tổng kết câu cuối cũng phải tự động chuyển');
}
{
  const t = setup();
  t.show(1, false);
  t.advance(5000);
  assert.equal(t.calls.length, 0, 'Khi tắt công tắc và không đặt tự chuyển câu chung thì giữ chế độ thủ công');
}
{
  const t = setup({ autoNextSeconds: 2 });
  t.show(4, false);
  t.advance(3999);
  assert.equal(t.calls.length, 0);
  t.advance(501);
  assert.equal(t.calls.length, 1, 'Tự chuyển câu chung không được bỏ qua thời gian giải thích, khôi phục sau tải lại vẫn có hiệu lực');
}
for (const blocked of ['paused', 'hidden']) {
  const t = setup();
  t.show(1);
  if (blocked === 'paused') t.rt.pagePaused = true; else t.document.hidden = true;
  t.advance(2000);
  assert.equal(t.calls.length, 0, 'Trang ở nền không được tự động chuyển câu');
  t.rt.pagePaused = false; t.document.hidden = false;
  t.advance(1000);
  assert.equal(t.calls.length, 1, 'Khi quay lại trang phải tiếp tục tự động chuyển câu đã đến hạn');
}
{
  const t = setup();
  t.show(2);
  t.advance(1000);
  t.show(5);
  t.advance(4999);
  assert.equal(t.calls.length, 0, 'Vẽ lại giải thích phải dọn bộ đếm thời gian cũ');
  t.advance(501);
  assert.equal(t.calls.length, 1);
}
// Chế độ thuần học tập trước đây sau khi chấm xong sẽ về thẳng trung tâm học tập; tự động phản hồi phải được ưu tiên khôi phục theo trạng thái lượt từ máy chủ.
const routingSource = readFileSync(new URL('../app/web/assets/js/app.js', import.meta.url), 'utf8');
for (const automatic of [true, false]) {
  const actions = [], intervals = [];
  const state = {
    config: { supervisionEnabled: false, wrongAnswerNext: !automatic, playMode: 'count' },
    learning: { free: true, awaitingReview: false, autoFeedbackPending: automatic, reason: '' },
    screen: 'quiz', busy: false, children: [],
  };
  const app = {
    state, rt: {}, $: () => ({}),
    show: value => { state.screen = value; },
    bindEvents() {}, nativeCall() {}, applyFont() {}, applyTheme() {}, clearNextTimer() {}, clearResumeTimer() {}, hideFeedback() {},
    loadState: callback => callback(), isHubAvailable: () => true, isPureStudyMode: () => true,
    pollAllowed: () => true, overrideKey: () => '',
    renderHub: () => actions.push('hub'), start: () => actions.push('start'),
  };
  vm.runInNewContext(routingSource, {
    window: { SOTVApp: app, addEventListener() {}, setInterval: fn => intervals.push(fn), localStorage: { getItem() {} } },
    document: { readyState: 'complete', hidden: false, addEventListener() {} }, location: { hash: '#/quiz' },
  });
  assert.deepEqual(actions, [automatic ? 'start' : 'hub'], 'Mở lại trang thuần học tập phải khôi phục phản hồi tự động đang chờ, không đọc cấu hình hiện tại đã đổi');
  actions.length = 0;
  state.screen = 'lock'; state.awaiting = true;
  intervals[0]();
  assert.deepEqual(actions, [automatic ? 'start' : 'hub'], 'Sau khi chờ chấm xong, phản hồi tự động ưu tiên hơn trung tâm học tập, mặc định vẫn về trung tâm học tập');
}
console.log('PASS feedback flow: countdown, reload, zero seconds, completion, legacy, pause, timer cleanup, graded study routing');
