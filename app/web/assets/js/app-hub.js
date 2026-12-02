(function () {
  'use strict';
  var app = window.SOTVApp;
  var $ = app.$;
  var state = app.state;

  function isPinModalOpen() {
    var modal = $('pinModal');
    return !!(modal && modal.className.indexOf('show') >= 0);
  }
  function openPinModal(kid, afterMode, errorMsg) {
    var modal = $('pinModal'), input = $('pinInput'), err = $('pinError');
    if (!modal || !input) return;
    state.pinTarget = { id: kid.id, name: kid.name || app.childName(kid.id) || 'Bé này', afterMode: afterMode || 'hub' };
    if ($('pinTitle')) $('pinTitle').textContent = 'Chuyển sang "' + state.pinTarget.name + '"';
    if (err) err.textContent = errorMsg || '';
    input.value = '';
    input.readOnly = true;
    input.setAttribute('inputmode', 'none');
    modal.className = 'pin-modal show';
    app.setFocus(0);
  }
  function closePinModal() {
    var modal = $('pinModal'), input = $('pinInput'), err = $('pinError');
    if (modal) modal.className = 'pin-modal';
    if (input) { input.value = ''; try { input.blur(); } catch (e) {} }
    if (err) err.textContent = '';
    state.pinTarget = null;
    app.focusDefault();
  }
  function performChildSwitch(kidId, pin, afterMode, fromModal) {
    if (state.busy) return;
    var body = { id: kidId };
    if (fromModal || (pin !== undefined && pin !== null && pin !== '')) body.pin = String(pin || '');
    state.busy = true;
    app.request('/api/children/switch', body, function (error, result) {
      state.busy = false;
      if (error) {
        var code = result && result.error;
        if (code === 'child_pin_required' || code === 'child_pin_invalid') {
          var msg = (result && result.message) || (code === 'child_pin_invalid' ? 'Mật khẩu không đúng, vui lòng thử lại' : 'Vui lòng nhập mật khẩu chuyển đổi');
          if (!isPinModalOpen()) {
            var targetKid = app.findChild(kidId) || { id: kidId, name: app.childName(kidId) || 'Bé này' };
            openPinModal(targetKid, afterMode, msg);
          } else {
            if ($('pinError')) $('pinError').textContent = msg;
            if (code === 'child_pin_invalid' && $('pinInput')) $('pinInput').value = '';
            app.focusDefault();
          }
          return;
        }
        if (isPinModalOpen() && $('pinError')) $('pinError').textContent = error;
        else app.toast(error);
        return;
      }
      if (isPinModalOpen()) closePinModal();
      state.children = result.items || [];
      state.activeChild = result.active || '';
      state.chosen = true;
      app.pill();
      if (afterMode === 'hub') {
        app.loadState(function () { renderHub(); });
      } else if (afterMode === 'start') {
        app.loadState(function () { if (app.isHubAvailable()) renderHub(); else app.start(); });
      } else {
        app.loadState(function () { if (app.isHubAvailable()) renderHub(); else app.route(); });
      }
    });
  }

  function updateHubStats() {
    var study = state.study || {};
    var streak = study.streakDays || 0;
    var todayAns = study.todayAnswered || 0;
    var todayCor = study.todayCorrect || 0;
    var acc = todayAns > 0 ? Math.round(todayCor * 100 / todayAns) : 0;
    var mastered = study.masteredCount || 0;
    var due = study.dueCount || 0;
    var wrong = study.wrongCount || 0;
    var totalQ = study.totalQuestions || 0;
    if ($('hubStreak')) $('hubStreak').textContent = '🔥 Học liên tiếp ' + streak + ' ngày';
    if ($('hubToday')) $('hubToday').textContent = todayAns > 0 ? ('Hôm nay đã luyện ' + todayAns + ' câu (tỉ lệ đúng ' + acc + '%)') : 'Hôm nay chưa bắt đầu luyện tập';
    if ($('hubMastered')) $('hubMastered').textContent = 'Đã thành thạo ' + mastered + ' câu';
    if ($('hubDueBadge')) {
      $('hubDueBadge').textContent = due > 0 ? (due + ' câu đến hạn') : 'Hôm nay đã xong';
      $('hubDueBadge').className = 'hub-card-badge' + (due > 0 ? '' : ' hub-badge-ok');
    }
    if ($('hubWrongBadge')) {
      $('hubWrongBadge').textContent = wrong > 0 ? (wrong + ' câu sai') : 'Đã xóa hết 🎉';
      $('hubWrongBadge').className = 'hub-card-badge ' + (wrong > 0 ? 'hub-badge-warn' : 'hub-badge-ok');
    }
    if ($('hubCardBadge')) $('hubCardBadge').textContent = totalQ > 0 ? ('Tổng ' + totalQ + ' câu') : 'Thẻ ghi nhớ';
    if ($('hubTitle')) {
      var ov = state.learning && state.learning.override;
      $('hubTitle').textContent = app.isPureStudyMode() ? 'Trung tâm tự học' : (ov && ov.mode === 'unlock' ? 'Phụ huynh đã mở khóa tạm · Tự luyện tập' : 'Giờ học tự do');
    }
    if ($('hubSubtitle')) {
      var ov2 = state.learning && state.learning.override;
      $('hubSubtitle').textContent = app.isPureStudyMode()
        ? 'Học trước rồi thi, ôn tập định kỳ và xóa hết câu sai, mỗi ngày tiến bộ một chút'
        : (ov2 && ov2.mode === 'unlock'
          ? app.unlockExpiry(ov2) + ', chọn một chế độ bất kỳ để củng cố kiến thức'
          : (app.scheduleText() ? 'Khung giờ học: ' + app.scheduleText() + ', hiện có thể tự do luyện tập hoặc về màn hình chính' : 'Bắt đầu ôn tập và luyện đề bất cứ lúc nào, hoặc về màn hình chính'));
    }
  }

  function renderHub() {
    app.nativeCall('stopReading');
    state.round = null;
    state.awaiting = false;
    state.reviewed = false;
    state.lockReason = '';
    state.wasFree = !!(state.learning && state.learning.free);
    app.clearRound();
    app.hideFeedback();
    app.show('hub');
    updateHubStats();
    var kidsBox = $('hubChildren');
    if (kidsBox) {
      kidsBox.innerHTML = '';
      if ((state.children || []).length > 1) {
        (state.children || []).forEach(function (kid) {
          var btn = document.createElement('button');
          var isAct = kid.id === state.activeChild || !!kid.active;
          btn.className = 'btn ' + (isAct ? 'btn-primary' : 'btn-ghost') + ' focusable hub-child-btn';
          btn.setAttribute('data-action', 'hub-switch-child');
          btn.setAttribute('data-child', kid.id);
          btn.textContent = (isAct ? '✓ ' : '') + (kid.hasPin ? '🔒 ' : '') + kid.name;
          kidsBox.appendChild(btn);
        });
      }
    }
    var actionsBox = $('hubActions');
    if (actionsBox) {
      actionsBox.innerHTML = '';
      if (app.isPureStudyMode() || (state.learning && (state.learning.canExit || state.learning.free))) {
        var homeBtn = document.createElement('button');
        homeBtn.className = 'btn btn-ghost focusable';
        homeBtn.setAttribute('data-action', 'home');
        homeBtn.textContent = 'Thoát về màn hình chính';
        actionsBox.appendChild(homeBtn);
      }
    }
    if ($('hubNote')) $('hubNote').textContent = '';
    app.focusDefault();
  }

  /**
   * When multiple children are configured, ask who is studying once on entry;
   * each child has separate progress, quota, and history.
   */
  function appendChildChooser(isStart) {
    (state.children || []).forEach(function (kid) {
      var button = document.createElement('button');
      button.className = 'btn ' + (kid.active ? 'btn-primary' : 'btn-ghost') + ' focusable';
      button.setAttribute('data-action', 'start-as-child');
      button.setAttribute('data-child', kid.id);
      var label = (kid.hasPin ? '🔒 ' : '') + kid.name;
      button.textContent = isStart ? 'Bắt đầu học · ' + label : label;
      $('lockActions').appendChild(button);
    });
  }

  function chooseChild() {
    state.lockReason = state.learning.reason || 'timeup'; // Prevent the 2-second poll from overwriting this screen.
    state.wasFree = !!state.learning.free;
    app.show('lock'); app.icon($('lockIcon'), 'pencil');
    $('lockTitle').textContent = 'Ai đang học vậy?';
    $('lockDesc').textContent = 'Mỗi bé được ghi nhận tiến độ học và thời gian sử dụng riêng';
    $('lockActions').innerHTML = '';
    appendChildChooser(false);
    $('lockNote').textContent = 'Chọn tên của mình để bắt đầu; phụ huynh có thể thêm hoặc đổi tên trong "Cài đặt → Bé"';
    app.focusDefault();
  }

  function handlePinAction(action, el) {
    if (action === 'pin-digit') {
      var pIn = $('pinInput');
      var digit = el.getAttribute('data-digit') || '';
      if (pIn && pIn.value.length < 20) pIn.value += digit;
      if ($('pinError')) $('pinError').textContent = '';
      return true;
    }
    if (action === 'pin-clear') {
      if ($('pinInput')) $('pinInput').value = '';
      if ($('pinError')) $('pinError').textContent = '';
      return true;
    }
    if (action === 'pin-back') {
      var pBack = $('pinInput');
      if (pBack && pBack.value.length > 0) pBack.value = pBack.value.slice(0, -1);
      if ($('pinError')) $('pinError').textContent = '';
      return true;
    }
    if (action === 'pin-cancel') {
      closePinModal();
      return true;
    }
    if (action === 'pin-confirm' && state.pinTarget) {
      var pVal = $('pinInput') ? $('pinInput').value : '';
      if (!pVal) {
        if ($('pinError')) $('pinError').textContent = 'Vui lòng nhập mật khẩu chuyển đổi';
        return true;
      }
      performChildSwitch(state.pinTarget.id, pVal, state.pinTarget.afterMode, true);
      return true;
    }
    return false;
  }

  function handlePinKeydown(event) {
    if (event.keyCode === 27) { closePinModal(); event.preventDefault(); return true; }
    if (event.target && event.target.id === 'pinInput' && !event.target.readOnly) {
      if (event.keyCode === 13) { app.activate($('pinConfirm')); event.preventDefault(); }
      return true;
    }
    if (event.keyCode >= 48 && event.keyCode <= 57) {
      var pKeyIn = $('pinInput');
      if (pKeyIn && pKeyIn.value.length < 20) pKeyIn.value += String(event.keyCode - 48);
      if ($('pinError')) $('pinError').textContent = '';
      event.preventDefault();
      return true;
    }
    if (event.keyCode >= 96 && event.keyCode <= 105) {
      var pNumIn = $('pinInput');
      if (pNumIn && pNumIn.value.length < 20) pNumIn.value += String(event.keyCode - 96);
      if ($('pinError')) $('pinError').textContent = '';
      event.preventDefault();
      return true;
    }
    if (event.keyCode === 8) {
      var pDelIn = $('pinInput');
      if (pDelIn && pDelIn.value.length > 0) pDelIn.value = pDelIn.value.slice(0, -1);
      if ($('pinError')) $('pinError').textContent = '';
      event.preventDefault();
      return true;
    }
    return false;
  }

  function handleHubSwitchChild(el) {
    if (state.busy) return;
    var hubKid = el.getAttribute('data-child');
    if (hubKid === state.activeChild) return;
    var hubKidObj = app.findChild(hubKid);
    if (hubKidObj && hubKidObj.hasPin) {
      openPinModal(hubKidObj, 'hub');
      return;
    }
    performChildSwitch(hubKid, '', 'hub', false);
  }

  function handleStartAsChild(el) {
    if (state.busy) return;
    var kidId = el.getAttribute('data-child');
    var wantStart = !state.chosen || state.lockReason === 'timeup';
    if (kidId === state.activeChild) {
      state.chosen = true;
      if (app.isHubAvailable()) renderHub(); else if (wantStart) app.start();
      return;
    }
    var kidObj = app.findChild(kidId);
    var afterMode = wantStart ? 'start' : 'route';
    if (kidObj && kidObj.hasPin) {
      openPinModal(kidObj, afterMode);
      return;
    }
    performChildSwitch(kidId, '', afterMode, false);
  }

  app.isPinModalOpen = isPinModalOpen; app.openPinModal = openPinModal; app.closePinModal = closePinModal;
  app.performChildSwitch = performChildSwitch; app.updateHubStats = updateHubStats; app.renderHub = renderHub;
  app.appendChildChooser = appendChildChooser; app.chooseChild = chooseChild;
  app.handlePinAction = handlePinAction; app.handlePinKeydown = handlePinKeydown;
  app.handleHubSwitchChild = handleHubSwitchChild; app.handleStartAsChild = handleStartAsChild;
})();
