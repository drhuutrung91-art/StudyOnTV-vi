(function () {
  'use strict';
  var app = window.SOTVApp;
  var $ = app.$;
  var state = app.state;

  function lock(reason) {
    app.nativeCall('stopReading');
    if (app.isPureStudyMode() && reason !== 'settings') { app.renderHub(); return; }
    state.lockReason = reason;
    app.show('lock'); state.round = null; app.clearRound();
    if (reason === 'feedback') { app.start(); return; }
    if (reason === 'rest') {
      app.icon($('lockIcon'), 'clock'); $('lockTitle').textContent = 'Nghỉ ngơi một chút';
      $('lockDesc').textContent = 'Cần nghỉ thêm ' + Math.ceil((state.learning.restSeconds || 0) / 60) + ' phút';
      $('lockNote').textContent = 'Sau khi nghỉ xong sẽ tiếp tục kế hoạch học, số dư và hạn mức ngày không bị đặt lại'; $('lockActions').innerHTML = ''; app.focusDefault(); return;
    }
    if (reason === 'settings') {
      app.icon($('lockIcon'), 'hourglass');
      $('lockTitle').textContent = 'Không thể mở cài đặt hệ thống khi đang kiểm soát';
      $('lockDesc').textContent = 'Phụ huynh xác nhận mật khẩu quản lý để vào cài đặt tạm trong 2 phút, hoặc quay lại học tiếp.';
      $('lockNote').textContent = '';
      $('lockActions').innerHTML = '<button class="btn btn-primary focusable" data-action="return-learning">Quay lại trang học</button>' +
        (app.canUnlockSettings() ? '<button class="btn btn-ghost focusable" data-action="settings-unlock">Phụ huynh xác nhận vào cài đặt</button>' : '');
      appendUnlockButton();
      app.focusDefault(); return;
    }
    if (reason === 'locked') {
      var ov = state.learning.override || {};
      app.icon($('lockIcon'), 'lock');
      $('lockTitle').textContent = 'Phụ huynh đã tạm dừng sử dụng';
      $('lockDesc').textContent = ov.remainingSeconds > 0 ? 'Tự động khôi phục sau ' + app.left2(ov.remainingSeconds) : 'Khi cần sử dụng, vui lòng nhờ phụ huynh mở khóa';
      $('lockNote').textContent = '';
      $('lockActions').innerHTML = '';
      appendUnlockButton();
      app.focusDefault(); return;
    }
    app.icon($('lockIcon'), (reason === 'schedule' || reason === 'bedtime') ? 'clock' : 'hourglass');
    $('lockTitle').textContent = reason === 'bedtime' ? 'Đã đến giờ đi ngủ rồi 🌙' : reason === 'schedule' ? 'Chưa đến giờ được phép dùng' : reason === 'rounds' ? 'Đã hoàn thành toàn bộ nhiệm vụ hôm nay' : reason === 'quota' ? 'Đã dùng hết thời gian hôm nay' : 'Đã hết thời gian sử dụng';
    var when = '';
    if (state.learning.nextAvailableAt) {
      // Server formats the text in the parent's timezone when available.
      when = state.learning.nextAtText || '';
      if (!when) {
        // Fallback formatting: Today / Tomorrow / Day/Month HH:mm.
        var date = new Date(state.learning.nextAvailableAt);
        var hm = ('0' + date.getHours()).slice(-2) + ':' + ('0' + date.getMinutes()).slice(-2);
        var today = new Date(); today.setHours(0, 0, 0, 0);
        var days = Math.round((new Date(date.getFullYear(), date.getMonth(), date.getDate()) - today) / 86400000);
        when = days === 0 ? 'Hôm nay ' + hm : days === 1 ? 'Ngày mai ' + hm : date.getDate() + '/' + (date.getMonth() + 1) + ' ' + hm;
      }
    }
    $('lockDesc').textContent = reason === 'bedtime'
      ? ('Không xem TV từ ' + (state.config.bedtimeStart || '21:00') + ' đến ' + (state.config.bedtimeEnd || '06:00') + (when ? ' · Mở lại: ' + when : ''))
      : (when ? 'Lần mở tiếp theo: ' + when : reason === 'timeup' ? 'Hoàn thành nhiệm vụ học tập rồi mới dùng tiếp thiết bị' : 'Hiện chưa thể sử dụng');
    $('lockNote').textContent = reason === 'bedtime' ? 'Ngủ sớm giúp mắt khỏe và học tốt hơn vào ngày mai!' : (state.config.allDay ? '' : (app.scheduleText() ? 'Khung giờ cho phép: ' + app.scheduleText() : ''));
    if (reason === 'timeup' && (state.children || []).length > 1) {
      // With multiple children, show child chooser buttons so progress tracks per child.
      $('lockActions').innerHTML = '';
      app.appendChildChooser(true);
      $('lockNote').textContent = 'Chọn tên của mình để bắt đầu, tiến độ và thời gian được tính riêng từng bé';
    } else {
      $('lockActions').innerHTML = reason === 'timeup' ? '<button class="btn btn-primary focusable" data-action="start-quiz">Bắt đầu làm bài</button>' : '';
    }
    appendUnlockButton();
    app.focusDefault();
  }

  /**
   * Parent verification unlock on the lock screen (temporary 30-min unlock via TV remote).
   * Shown only when allowQuizUnlock is enabled in settings.
   */
  function appendUnlockButton() {
    if (!state.config.allowQuizUnlock || !app.canUnlock()) return;
    var button = document.createElement('button');
    button.className = 'btn btn-ghost focusable';
    button.setAttribute('data-action', 'parent-unlock');
    button.textContent = 'Phụ huynh xác nhận mở khóa';
    $('lockActions').appendChild(button);
  }

  function pair() {
    var raw = app.nativeCall('lanInfo'), info;
    try { info = JSON.parse(raw); } catch (e) {}
    if (!info) { app.nativeCall('openParent'); return; }
    app.show('pair');
    var port = info.port || window.location.port || 8080;
    var localUrl = 'http://127.0.0.1:' + port + '/admin/';
    var lanUrl = info.ip ? ('http://' + info.ip + ':' + port + '/admin/') : '';
    var displayUrl = lanUrl || localUrl;
    state.pairUrl = displayUrl;
    state.pairLocalUrl = localUrl;
    var urlEl = $('pairUrl');
    if (urlEl) {
      urlEl.textContent = displayUrl;
      if (urlEl.tagName === 'A') urlEl.setAttribute('href', localUrl);
    }
    if (!lanUrl) {
      $('pairQr').textContent = 'Chưa kết nối Wi-Fi, bạn có thể mở trực tiếp trang quản lý trên máy này';
    } else {
      var qr = window.qrcode(0, 'M'); qr.addData(lanUrl); qr.make(); $('pairQr').innerHTML = qr.createImgTag(8, 8);
    }
    app.focusDefault();
  }

  function openLocalAdmin() {
    window.location.href = state.pairLocalUrl || '/admin/';
  }

  function copyPairUrl() {
    var copyTarget = state.pairUrl || state.pairLocalUrl || '';
    if (!copyTarget) { app.toast('Chưa có địa chỉ để sao chép'); return; }
    var copied = app.nativeCall('copyText', [copyTarget]);
    if (copied === true) app.toast('Đã sao chép địa chỉ: ' + copyTarget);
    else app.toast('Sao chép thất bại, vui lòng tự nhập địa chỉ');
  }

  function requestParentUnlock() {
    if (!app.canUnlock()) { app.toast('Thiết bị hiện tại chưa hỗ trợ mở khóa bằng mật khẩu'); return; }
    state.unlockPending = true;
    state.unlockPendingAt = Date.now();
    var pendingAt = state.unlockPendingAt;
    // Timeout guard so cancelled/abandoned native prompts do not treat later answers as passwords.
    window.setTimeout(function () {
      if (state.unlockPendingAt === pendingAt) { state.unlockPending = false; state.unlockPendingAt = 0; }
    }, 180000);
    app.nativeCall('askParentPassword');
  }

  function requestSettingsUnlock() {
    if (!app.canUnlockSettings()) { app.toast('Thiết bị hiện tại chưa hỗ trợ xác nhận mật khẩu'); return; }
    state.settingsUnlockPending = true;
    state.settingsUnlockPendingAt = Date.now();
    var settingsPendingAt = state.settingsUnlockPendingAt;
    window.setTimeout(function () {
      if (state.settingsUnlockPendingAt === settingsPendingAt) { state.settingsUnlockPending = false; state.settingsUnlockPendingAt = 0; }
    }, 180000);
    app.nativeCall('askSettingsPassword');
  }

  function handleUnlockInput(result) {
    if (state.settingsUnlockPending) {
      state.settingsUnlockPending = false;
      state.settingsUnlockPendingAt = 0;
      var sPass = (result && result.text) || '';
      if (!sPass) { app.toast('Đã hủy xác nhận'); return true; }
      var sReply = null;
      try { sReply = JSON.parse(app.nativeCall('settingsUnlock', [sPass]) || 'null'); } catch (e) {}
      if (sReply && sReply.ok) {
        state.settingsGate = false;
        state.lockReason = '';
        app.toast('Xác nhận thành công, đã mở tạm cài đặt hệ thống trong 2 phút');
        return true;
      }
      app.toast(sReply && sReply.error === 'wrong' ? 'Sai mật khẩu, sai liên tiếp 5 lần sẽ cần chờ 1 phút' : 'Xác nhận thất bại, vui lòng thử lại');
      app.focusDefault();
      return true;
    }
    // Parent unlock returns a password; never save it into the quiz draft.
    if (state.unlockPending) {
      state.unlockPending = false;
      state.unlockPendingAt = 0;
      var pass = (result && result.text) || '';
      if (!pass) { app.toast('Đã hủy mở khóa'); return true; }
      var reply = null;
      try { reply = JSON.parse(app.nativeCall('quizUnlock', [pass]) || 'null'); } catch (e) {}
      if (reply && reply.ok) {
        if (reply.status) state.learning = reply.status;
        state.lockReason = '';
        app.toast('Đã mở khóa tạm thời 30 phút');
        app.nativeCall('resumePrevious');
        app.route();
        return true;
      }
      app.toast(reply && reply.error === 'wrong' ? 'Sai mật khẩu, sai liên tiếp 5 lần sẽ cần chờ 1 phút' : 'Mở khóa thất bại, vui lòng kiểm tra phụ huynh đã bật tính năng trong cài đặt chưa');
      app.focusDefault();
      return true;
    }
    return false;
  }

  app.lock = lock;
  app.appendUnlockButton = appendUnlockButton;
  app.pair = pair;
  app.openLocalAdmin = openLocalAdmin;
  app.copyPairUrl = copyPairUrl;
  app.requestParentUnlock = requestParentUnlock;
  app.requestSettingsUnlock = requestSettingsUnlock;
  app.handleUnlockInput = handleUnlockInput;
})();
