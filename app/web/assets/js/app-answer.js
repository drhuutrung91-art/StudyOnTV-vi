(function () {
  'use strict';
  var app = window.SOTVApp;
  var $ = app.$;
  var all = app.all;
  var state = app.state;
  var rt = app.rt;

  var PRAISE = ['Tuyệt vời!', 'Đúng rồi!', 'Hoàn toàn chính xác!', 'Giỏi quá!', 'Làm tốt lắm, tiếp tục phát huy nhé!', 'Xuất sắc! Con làm ngày càng thành thạo rồi'];
  var ENCOURAGE = ['Không sao đâu, nhớ đáp án đúng là được nhé', 'Suýt nữa thì đúng rồi, cố lên ở câu sau nhé!', 'Sai sót cũng là một phần của việc học', 'Đừng nản nhé, thử lại nào!'];

  function phrase(list, fallback) {
    var pool = (list && list.length ? list : fallback).filter(function (v) { return v && String(v).trim(); });
    if (!pool.length) pool = fallback;
    return String(pool[Math.floor(Math.random() * pool.length)]);
  }

  function choose(index) {
    // During the input guard window, drop option selection/submission while keeping read-aloud and input usable.
    if (state.busy || !state.round || app.questionInputBlocked()) return;
    if (state.round.question.type === 'multiple') {
      var pos = state.selected.indexOf(index);
      if (pos < 0) state.selected.push(index); else state.selected.splice(pos, 1);
      all('#qOptions [data-opt]').forEach(function (el) {
        if (state.selected.indexOf(+el.getAttribute('data-opt')) >= 0) el.classList.add('selected');
        else el.classList.remove('selected');
      });
      // For multiple-choice, only toggle selection and keep focus until user moves to submit.
    } else { state.selected = [index]; submit(); }
  }

  function submit() {
    if (state.busy || !state.round || app.questionInputBlocked()) return;
    var round = state.round, item = round.question, written = $('writtenAnswer');
    // Required listening: disallow submit before playing audio at least once.
    if (item.listenRequired && item.listen && app.listenLeft(item) === app.listenCap(item)) { app.toast('Vui lòng nghe phần nghe trước khi trả lời'); return; }
    if (written ? (!written.value.trim() && !state.draft.drawing) : !state.selected.length) { app.toast('Vui lòng nhập hoặc chọn đáp án trước'); return; }
    state.busy = true;
    app.request('/api/quiz/answer', { roundId: round.id, nonce: round.nonce, selections: state.selected, text: written ? written.value : '', drawing: state.draft ? state.draft.drawing : '' }, function (error, result) {
      if (error) {
        state.busy = false;
        if ((result && result.error === 'round_missing') || String(error).indexOf('round_missing') >= 0 || String(error).toLowerCase().indexOf('cập nhật') >= 0) {
          app.clearRound();
          state.round = null;
          hideFeedback();
          app.toast('Câu hỏi đã được cập nhật, đang tải câu hỏi mới nhất');
          app.start(state.lastStartOpts);
          return;
        }
        app.toast(error);
        return;
      }
      if (result.pending) { state.busy = false; pending(result.reviewId); return; }
      if (result.blocked) { state.busy = false; app.lock(result.blocked); return; }
      // Recover cleanly when parent deletes the active question mid-round.
      if (result.recovered) {
        hideFeedback(); state.draft = null;
        if (result.quizEmpty) return app.quizEmpty(result.quizEmptyMessage);
        state.busy = false; app.start(state.lastStartOpts); return;
      }
      if (!result.correctIndices) { state.busy = false; hideFeedback(); app.start(state.lastStartOpts); return; }
      state.learning = result.status || state.learning;
      if (result.study) state.study = result.study;
      // Sync local cache immediately after advancing or finishing round.
      if (result.finished) app.clearRound();
      else if (result.next && result.next.nonce) app.saveRound(result.next);
      app.pill();
      all('#qOptions [data-opt]').forEach(function (el) {
        var i = +el.getAttribute('data-opt');
        if (result.correctIndices.indexOf(i) >= 0) el.className += ' right';
        else if (state.selected.indexOf(i) >= 0) el.className += ' wrong';
      });
      state.feedback = result;
      if (window.SOTVSound) {
        var streakCount = (result.next && result.next.streak) || result.streak || 0;
        window.SOTVSound.playAnswer(!!result.correct, streakCount, !!result.finished);
      }
      showFeedback(result, item, written);
    });
  }

  // Share the same countdown between fresh answers and restored held feedback.
  function showFeedback(result, item, written) {
    app.clearNextTimer(); state.feedbackAutoAt = null;
    var box = $('qFeedback'), c = state.config, right = !!result.correct;
    var title = right ? phrase(c.praisePhrases, PRAISE) : phrase(c.encouragePhrases, ENCOURAGE);
    var streakCount = (result.next && result.next.streak) || result.streak || 0;
    if (right && streakCount >= 3) title = '🔥 Trả lời đúng liên tiếp ' + streakCount + ' câu! ' + title;
    if (result.repeatedQuestion) title += ' · Phạm vi hiện tại chỉ có câu này, tiếp tục luyện tập';
    var answer = '';
    if (!right) {
      if (written) answer = result.answerText;
      else answer = (result.correctIndices || []).map(function (i) { return app.formatOptionAnswer(item, i); }).join('   ');
    }
    box.className = 'feedback show ' + (right ? 'is-right' : 'is-wrong');
    $('fbIcon').textContent = right ? '✓' : '!';
    $('fbTitle').textContent = title;
    if (answer) {
      if (window.SOTV_RICH) window.SOTV_RICH($('fbAnswer'), 'Đáp án đúng: ' + answer);
      else $('fbAnswer').textContent = 'Đáp án đúng: ' + answer;
    } else {
      $('fbAnswer').innerHTML = '';
    }
    if (window.SOTV_RICH && result.tip) window.SOTV_RICH($('fbTip'), 'Giải thích: ' + result.tip);
    else $('fbTip').textContent = result.tip ? 'Giải thích: ' + result.tip : '';
    // Auto read after answering: read correct answer per readScope, plus explanation if present.
    if (state.speech && state.speech.autoRead) {
      var fbParts = [];
      if (app.readScope() === 'questionOptionsAnswer') {
        var spokenAnswer = written ? app.speakable(result.answerText || '')
          : (result.correctIndices || []).map(function (i) { return app.formatSpokenOption(item, i); }).join(', ');
        if (spokenAnswer) fbParts.push('Đáp án đúng: ' + spokenAnswer);
      }
      var spokenTip = result.tip ? app.speakable(result.tip) : '';
      if (spokenTip) fbParts.push('Giải thích: ' + spokenTip);
      if (fbParts.length) app.nativeCall('readInLanguage', [fbParts.join('. '), item.language || '']);
    }
    var fbRead = $('fbReadAloud');
    if (fbRead) fbRead.style.display = app.canRead() ? '' : 'none';
    var go = $('fbNext');
    state.feedbackUntil = Date.now() + ((result.status && result.status.feedbackSeconds) || 0) * 1000;
    go.textContent = result.finished ? 'Xem kết quả' : 'Tiếp tục';
    updateFeedbackClock();
    go.className = 'btn ' + (right ? 'btn-primary' : 'btn-danger') + ' focusable';
    // Keep focus on Continue while feedback overlay covers footer buttons.
    all('#qOptions .focusable').forEach(function (el) { el.classList.remove('focusable'); el.classList.add('answered'); });
    var list = app.focusables(); for (var i = 0; i < list.length; i++) if (list[i] === go) { app.setFocus(i); break; }
    if (!app.isTv()) go.focus();
    var auto = +c.autoNextSeconds || 0;
    if (!right && result.wrongAnswerNext) state.feedbackAutoAt = Date.now();
    else if (auto > 0) state.feedbackAutoAt = Date.now() + auto * 1000 + 200;
    if (state.feedbackAutoAt !== null) {
      rt.nextTimer = window.setTimeout(updateFeedbackClock, Math.max(0, state.feedbackUntil - Date.now(), state.feedbackAutoAt - Date.now()));
    }
  }

  function hideFeedback() {
    app.clearNextTimer(); state.feedbackAutoAt = null;
    $('qFeedback').className = 'feedback'; state.feedback = null;
  }

  function updateFeedbackClock() {
    if (!state.feedback) return;
    var seconds = Math.max(0, Math.ceil(((state.feedbackUntil || 0) - Date.now()) / 1000)), go = $('fbNext');
    go.disabled = seconds > 0;
    go.textContent = seconds > 0 ? 'Xem giải thích · ' + seconds + ' giây' : state.feedback.finished ? 'Xem kết quả' : 'Tiếp tục';
    if (seconds === 0 && state.feedbackAutoAt != null && Date.now() >= state.feedbackAutoAt &&
        state.screen === 'quiz' && !rt.pagePaused && !document.hidden) proceed();
  }
  window.setInterval(updateFeedbackClock, 500);

  function proceed() {
    var result = state.feedback;
    if (!result || state.continuing || rt.pagePaused || document.hidden || (state.feedbackUntil || 0) > Date.now()) return;
    state.continuing = true;
    app.request('/api/quiz/continue', {}, function (error, response) {
      state.continuing = false;
      if (error) { state.feedbackAutoAt = null; app.clearNextTimer(); app.toast(error); return; }
      result.status = response.status; state.learning = response.status || state.learning;
      if (response.study) state.study = response.study;
      proceedReady(result);
    });
  }

  function proceedReady(result) {
    if (!result) return;
    app.clearNextTimer();
    hideFeedback();
    state.busy = false;
    if (state.screen !== 'quiz') return;
    if (result.finished) {
      var prevRound = state.round;
      state.round = null; app.clearRound();
      if (app.isPureStudyMode() || (state.learning && state.learning.free && !(result.rewardMinutes > 0))) {
        app.loadState();
        app.show('lock');
        app.icon($('lockIcon'), 'check');
        $('lockTitle').textContent = result.passed === false ? 'Đã kết thúc lượt luyện tập' : 'Hoàn thành lượt vượt ải 🎉';
        $('lockDesc').textContent = result.passed === false
          ? 'Câu sai đã tự động được thêm vào sổ ôn tập. Xem lại giải thích trước khi thử lại sẽ dễ đạt điểm tối đa hơn!'
          : (prevRound && prevRound.focus === 'wrong' ? 'Đã củng cố xong câu sai! Kiên trì ôn tập sẽ không dễ mắc lỗi nữa nhé' : 'Làm tốt lắm! Mức độ ghi nhớ của con lại tăng thêm một bậc rồi');
        $('lockNote').textContent = '';
        var againFocus = (prevRound && prevRound.focus) || 'quiz';
        var againMem = prevRound && prevRound.focus === 'wrong' ? ' data-memorize="1"' : '';
        $('lockActions').innerHTML = '<button class="btn btn-primary focusable" data-action="back-hub">Về trung tâm học tập</button>' +
          '<button class="btn btn-ghost focusable" data-action="start-study" data-focus="' + againFocus + '"' + againMem + '>Làm thêm lượt nữa</button>' +
          '<button class="btn btn-ghost focusable" data-action="home">Về màn hình chính</button>';
        app.focusDefault();
        return;
      }
      if (result.passed) {
        if (result.status && result.status.reason) { app.lock(result.status.reason); app.toast('Phần thưởng đã được lưu, có thể sử dụng khi đến khung giờ cho phép'); return; }
        var reward = Math.round((result.rewardMinutes || 0) * 10) / 10;
        state.lockReason = '';
        app.show('lock'); $('lockTitle').textContent = 'Hoàn thành nhiệm vụ'; app.icon($('lockIcon'), 'check');
        $('lockDesc').textContent = reward > 0 ? 'Đã mở khóa ' + reward + ' phút' : 'Hôm nay đã nhận đủ thời gian thưởng rồi, hãy sử dụng thời gian hiện có nhé'; $('lockNote').textContent = '';
        $('lockActions').innerHTML = '<button class="btn btn-primary focusable" data-action="resume">Bắt đầu sử dụng</button>';
        app.focusDefault();
        // Return to the previous app after unlocking (#68 / #74).
        rt.resumeTimer = window.setTimeout(function () {
          rt.resumeTimer = null;
          if (state.screen === 'lock' && !state.lockReason) app.nativeCall('resumePrevious');
        }, 2500);
      } else { app.toast('Lượt này chưa đạt, hãy thử lại một lượt khác'); app.start(state.lastStartOpts); }
    } else if (result.next) {
      state.round = result.next; app.renderQuestion();
      if (result.repeatedQuestion) app.toast('Phạm vi hiện tại chỉ có câu này, tiếp tục luyện tập');
    }
    else app.quizEmpty(result.quizEmptyMessage);
  }

  function reviewed(result) {
    state.awaiting = false; state.reviewed = true; state.review = result;
    if (window.SOTVSound && result && result.result) {
      window.SOTVSound.playAnswer(!!result.result.correct, 0, !!(result.result.finished && result.result.passed));
    }
    app.show('lock'); app.icon($('lockIcon'), result.result.correct ? 'check' : 'pencil');
    $('lockTitle').textContent = 'Đã chấm xong · ' + result.score + ' điểm';
    $('lockDesc').textContent = result.feedback || 'Đã lưu kết quả chấm bài lần này';
    $('lockNote').textContent = result.result.correct ? 'Câu này đạt' : 'Xem nhận xét rồi tiếp tục luyện tập';
    $('lockActions').innerHTML = '<button class="btn btn-primary focusable" data-action="review-continue">' + (result.result.finished && result.result.passed && !app.isPureStudyMode() ? 'Tiếp tục sử dụng' : 'Tiếp tục làm bài') + '</button>';
    if (window.SOTV_MATH) window.SOTV_MATH($('lockDesc'));
    app.focusDefault();
  }

  function pending(id) {
    state.awaiting = true; state.reviewed = false;
    app.show('lock'); app.icon($('lockIcon'), 'check'); $('lockTitle').textContent = 'Đã lưu đáp án';
    $('lockDesc').textContent = 'Đang chờ phụ huynh hoặc AI chấm bài, đạt yêu cầu sẽ tiếp tục nhiệm vụ';
    $('lockNote').textContent = '';
    $('lockActions').innerHTML = '<button class="btn btn-primary focusable" data-action="retry">Xem kết quả chấm</button><button class="btn btn-ghost focusable" data-action="skip-review">Bỏ qua câu này trước</button>' +
      (app.isHubAvailable() ? '<button class="btn btn-ghost focusable" data-action="back-hub">Về trung tâm học tập</button>' : '');
    app.focusDefault();
  }

  function reviewContinue() {
    if (state.busy) return;
    state.busy = true;
    app.request('/api/quiz/review', { reviewId: state.review.reviewId }, function (error, result) {
      state.busy = false;
      if (error) { app.toast(error); return; }
      var finished = state.review.result.finished && state.review.result.passed;
      state.reviewed = false;
      if (finished && !app.isPureStudyMode() && !result.status.reason && result.status.remainingSeconds > 0) app.nativeCall('resumePrevious');
      else if (app.isHubAvailable()) app.renderHub();
      else app.start();
    });
  }

  function skipReview() {
    if (state.busy) return;
    state.busy = true;
    app.request('/api/quiz/skip', {}, function (error) {
      state.busy = false;
      if (error) { app.toast(error); return; }
      state.awaiting = false; state.reviewed = false;
      if (app.isHubAvailable()) app.renderHub(); else app.start();
    });
  }

  function readQuizAloud() {
    // For listening questions, tapping Read Aloud plays the listening track without spoiling stem/options.
    var readItem = state.round ? state.round.question : null;
    var feedback = state.feedback;
    if (readItem && readItem.listen) {
      if (!feedback) {
        if (!app.playListen(readItem)) app.toast('Phần nghe của câu này đã phát đủ ' + app.listenCap(readItem) + ' lần');
        return;
      }
      var listenParts = [];
      if (app.readScope() === 'questionOptionsAnswer') {
        var listenCorrect = (feedback.correctIndices || []).map(function (i) {
          return app.formatSpokenOption(readItem, i);
        }).join(', ') || app.speakable(feedback.answerText || '');
        if (listenCorrect) listenParts.push('Đáp án đúng: ' + listenCorrect);
      }
      if (feedback.tip) {
        var listenTip = app.speakable(feedback.tip);
        if (listenTip) listenParts.push('Giải thích: ' + listenTip);
      }
      if (listenParts.length) {
        rt.lastListenAttempt = null;
        app.nativeCall('readInLanguage', [listenParts.join('. '), readItem.language || '']);
        return;
      }
      if (!app.playListen(readItem)) app.toast('Phần nghe của câu này đã phát đủ ' + app.listenCap(readItem) + ' lần');
      return;
    }
    // After answering, read stem + options (per readScope) + correct answer + explanation.
    var spoken = readItem ? app.readText(readItem) : '';
    if (feedback && readItem) {
      if (app.readScope() === 'questionOptionsAnswer') {
        var correct = (feedback.correctIndices || []).map(function (i) {
          return app.formatSpokenOption(readItem, i);
        }).join(', ') || app.speakable(feedback.answerText || '');
        if (correct) spoken = app.joinSpokenParts([spoken, 'Đáp án đúng: ' + correct], readItem);
      }
      if (feedback.tip) {
        var fbManualTip = app.speakable(feedback.tip);
        if (fbManualTip) spoken = app.joinSpokenParts([spoken, 'Giải thích: ' + fbManualTip], readItem);
      }
    }
    rt.lastListenAttempt = null;
    app.nativeCall('readInLanguage', [spoken, readItem ? readItem.language || '' : '']);
  }

  app.choose = choose; app.submit = submit; app.showFeedback = showFeedback;
  app.hideFeedback = hideFeedback; app.updateFeedbackClock = updateFeedbackClock;
  app.proceed = proceed; app.proceedReady = proceedReady;
  app.reviewed = reviewed; app.pending = pending;
  app.reviewContinue = reviewContinue; app.skipReview = skipReview; app.readQuizAloud = readQuizAloud;
})();
