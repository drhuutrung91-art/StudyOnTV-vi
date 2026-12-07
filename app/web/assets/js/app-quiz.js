(function () {
  'use strict';
  var app = window.SOTVApp;
  var $ = app.$;
  var state = app.state;

  function buildStartPayload(arg) {
    if (!arg) return {};
    if (typeof arg === 'string') {
      var base = {};
      if (state.lastStartOpts) {
        if (state.lastStartOpts.focus) base.focus = state.lastStartOpts.focus;
        if (state.lastStartOpts.memorizeFirst) base.memorizeFirst = true;
      }
      base.level = arg;
      return base;
    }
    var out = {};
    if (arg.level) out.level = arg.level;
    if (arg.focus) out.focus = arg.focus;
    if (arg.memorizeFirst) out.memorizeFirst = true;
    return out;
  }

  function start(arg, fromGate) {
    if (state.busy) return;
    var payload = buildStartPayload(arg);
    if (payload.focus) state.lastStartOpts = payload;
    else if (!arg) state.lastStartOpts = null;
    if (fromGate === true) payload.fromGate = true;
    state.busy = true;
    app.request('/api/quiz/start', payload, function (error, result) {
      state.busy = false;
      if (error) {
        app.show('quiz'); $('qText').textContent = error;
        $('qOptions').className = 'options solo';
        $('qOptions').innerHTML = '<button class="btn btn-primary focusable" data-action="retry">Thử lại</button>' +
          (app.isHubAvailable() ? '<button class="btn btn-ghost focusable" data-action="back-hub">Về trung tâm học tập</button>' : '');
        app.focusDefault();
        return;
      }
      app.clearRound(); // Clear saved round on new start or lock screen; re-saved below when a question renders.
      state.learning = result.status || state.learning;
      if (result.study) state.study = result.study;
      app.pill();
      if (result.wrongEmpty) {
        app.toast('Tuyệt vời! Tất cả câu sai hiện tại đã được xóa sạch 🎉');
        app.loadState(function () {
          if (app.isHubAvailable()) app.renderHub();
        });
        if (app.isHubAvailable()) app.renderHub();
        return;
      }
      if (result.dueEmpty) {
        app.toast('Đã hoàn thành toàn bộ câu ôn tập đến hạn hôm nay 🎉');
        app.loadState(function () {
          if (app.isHubAvailable()) app.renderHub();
        });
        if (app.isHubAvailable()) app.renderHub();
        return;
      }
      if (result.videoLesson) {
        state.lockReason = state.learning.reason; state.wasFree = !!state.learning.free;
        app.show('lock'); app.icon($('lockIcon'), 'pencil'); $('lockTitle').textContent = 'Video học tập công ích';
        $('lockDesc').textContent = 'Xem xong ' + Math.ceil(result.videoLesson.remainingSeconds / 60) + ' phút để nhận thời gian sử dụng';
        $('lockNote').textContent = 'Không tính thời gian khi tạm dừng và không thể tua để bỏ qua thời lượng học';
        $('lockActions').innerHTML = '<button class="btn btn-primary focusable" data-action="watch-lesson">Bắt đầu xem</button>';
        app.focusDefault(); return;
      }
      if (result.chooseLevel) {
        state.lockReason = state.learning.reason; state.wasFree = !!state.learning.free;
        app.show('lock'); app.icon($('lockIcon'), 'pencil'); $('lockTitle').textContent = 'Chọn khối lớp của bạn';
        $('lockDesc').textContent = 'Sau khi hoàn thành lượt này có thể chọn lại'; $('lockNote').textContent = ''; $('lockActions').innerHTML = '';
        result.chooseLevel.forEach(function (value) {
          var button = document.createElement('button');
          button.className = 'btn btn-primary focusable';
          button.textContent = value;
          button.setAttribute('data-action', 'choose-level');
          button.setAttribute('data-level', value);
          $('lockActions').appendChild(button);
        });
        app.focusDefault(); return;
      }
      if (result.heldFeedback) {
        // Fallback: avoid blank screen if held feedback lacks question payload.
        if (!result.question) { window.setTimeout(function () { start(); }, 800); return; }
        state.awaiting = false; state.reviewed = false;
        state.round = { question: result.question, mode: 'round', answered: 0, target: 1 };
        app.show('quiz'); renderQuestion(); state.busy = true; state.feedback = result.result; state.feedback.status = result.status;
        app.showFeedback(state.feedback, result.question, result.question.type === 'text' || result.question.type === 'subjective'); return;
      }
      if (result.pending) return app.pending(result.reviewId);
      if (result.reviewed) return app.reviewed(result);
      state.awaiting = false; state.reviewed = false;
      if (result.studyPhase === 'memorize' && Array.isArray(result.studyCards) && result.studyCards.length > 0) {
        state.round = result;
        var nextIdx = -1;
        for (var ci = 0; ci < result.studyCards.length; ci++) {
          if (!result.studyCards[ci].rated) { nextIdx = ci; break; }
        }
        if (nextIdx < 0) {
          if (result.focus === 'memorize') { app.finishFlashcards(result.studyCards.length); return; }
          nextIdx = 0;
        }
        state.cardIndex = nextIdx;
        state.cardRevealed = false;
        app.show('quiz');
        app.renderStudyCard();
        return;
      }
      if (result.blocked) return app.lock(result.blocked);
      if (result.free && !payload.focus) {
        app.renderHub();
        return;
      }
      if (result.watching && !payload.focus) {
        state.lockReason = '';
        app.show('lock'); $('lockTitle').textContent = 'Đã mở khóa thời gian sử dụng';
        var watchSeconds = (state.learning.remainingSeconds || 0) + (state.learning.freeQuotaSeconds || 0);
        $('lockDesc').textContent = 'Còn có thể sử dụng ' + Math.ceil(watchSeconds / 60) + ' phút';
        app.icon($('lockIcon'), 'check'); $('lockNote').textContent = '';
        $('lockActions').innerHTML = '<button class="btn btn-primary focusable" data-action="home">Về màn hình chính</button>' +
          '<button class="btn btn-ghost focusable" data-action="start-study" data-focus="quiz">Luyện tập tiếp</button>';
        app.focusDefault(); return;
      }
      if (!result.question) {
        if (result.quizEmpty) return quizEmpty(result.quizEmptyMessage);
        if (app.isHubAvailable()) { app.renderHub(); return; }
        return quizEmpty('Chưa có câu hỏi khả dụng, vui lòng nhờ phụ huynh thêm hoặc bật câu hỏi');
      }
      state.round = result;
      app.show('quiz'); renderQuestion();
    });
  }

  // Show clear guidance and retry button when the bank is empty or has no matching questions.
  function quizEmpty(message) {
    state.round = null; state.busy = false; app.clearRound();
    app.show('quiz');
    $('qText').textContent = message || 'Ngân hàng câu hỏi đang trống, vui lòng nhờ phụ huynh thêm câu hỏi';
    $('qOptions').className = 'options solo';
    $('qOptions').innerHTML = '<button class="btn btn-primary focusable" data-action="retry">Thử lại</button>' +
      (app.isHubAvailable() ? '<button class="btn btn-ghost focusable" data-action="back-hub">Về trung tâm học tập</button>' : '');
    app.focusDefault();
  }

  function renderStars(difficulty) {
    var raw = Number(difficulty);
    var count = isFinite(raw) && raw > 0 ? Math.max(1, Math.min(5, Math.round(raw))) : 2;
    return new Array(count + 1).join('★');
  }

  function renderQuestion() {
    var round = state.round;
    if (round && round.studyPhase === 'memorize') { app.renderStudyCard(); return; }
    var item = round.question;
    app.saveRound(); // Save current round so it can resume if the app process is killed.
    if (window._pendingInput) { state.draft = { nonce: round.nonce, text: window._pendingInput.text || '', drawing: window._pendingInput.drawing || '' }; window._pendingInput = null; }
    else if (!state.draft || state.draft.nonce !== round.nonce) state.draft = { nonce: round.nonce, text: '', drawing: '' };
    state.selected = [];
    if (window.SOTV_RICH) window.SOTV_RICH($('qText'), item.q);
    else $('qText').textContent = item.q;
    $('qIndex').textContent = round.mode === 'count' ? round.correct || 0 : round.mode === 'streak' ? round.streak : round.mode === 'practice' ? round.answered + 1 : Math.min(round.answered + 1, round.target);
    $('qTotal').textContent = round.mode === 'practice' ? ' câu' : '/ ' + round.target;
    $('qMode').textContent = (round.extra ? 'Nhiệm vụ luyện thêm' : round.focus === 'wrong' ? 'Vượt ải câu sai' : round.focus === 'due' ? 'Ôn tập ghi nhớ' : round.mode === 'streak' ? 'Đáp đúng liên tiếp' : round.mode === 'count' ? 'Đạt đủ số câu đúng' : round.mode === 'practice' ? 'Luyện tập tự do' : 'Nhiệm vụ lượt này') + ' · ' + renderStars(item.difficulty);
    $('qPool').textContent = round.extraPool > 0 ? 'Kho luyện thêm còn ' + round.extraPool + ' câu' : '';
    $('qDots').textContent = round.mode === 'streak' ? 'Đáp đúng liên tiếp ' + round.streak + ' câu' : '';
    var backHubBtn = $('quizBackHubBtn');
    if (backHubBtn) backHubBtn.style.display = app.isHubAvailable() ? '' : 'none';
    var qLength = app.speakable(item.q).length;
    $('qText').className = 'question' + (qLength > 120 ? ' longer' : qLength > 56 ? ' long' : '');
    if (item.listen) {
      // Listening questions only read the listening prompt, never the stem or options.
      if (state.speech && state.speech.autoRead) app.playListen(item);
      else app.nativeCall('stopReading');
    } else if (state.speech && state.speech.autoRead) app.nativeCall('readInLanguage', [app.readText(item), item.language || '']);
    else app.nativeCall('stopReading');
    renderMedia(item);
    var options = $('qOptions'); options.innerHTML = '';
    var longest = 0, optionCount = (item.a || []).length;
    (item.a || []).forEach(function (value) { longest = Math.max(longest, String(value).length); });
    // Compact layout for >4 options; full width for 1 option; flex fallback when CSS Grid is unsupported.
    options.className = 'options' + (optionCount > 4 ? ' many' : '') + (optionCount === 1 ? ' solo' : '') +
      (longest > 26 ? ' wordy' : '') + (app.supportsGrid() ? '' : ' no-grid');
    if (item.type === 'text' || item.type === 'subjective') {
      if (state.draft && state.draft._qid !== item.id) {
        state.draft._qid = item.id;
        state.draft.handwriteOpen = false;
        if (app.resetInlineHandwrite) app.resetInlineHandwrite();
      }
      var input = document.createElement('textarea'); input.id = 'writtenAnswer'; input.className = 'written-answer';
      input.placeholder = item.type === 'subjective' ? 'Viết suy nghĩ và câu trả lời của bạn…' : 'Vui lòng nhập đáp án'; input.maxLength = 10000; input.autocomplete = 'off'; input.rows = 4;
      input.value = state.draft.text;
      if (!app.isTv() && state.draft.handwriteOpen) input.style.display = 'none';
      input.oninput = function () { state.draft.text = input.value; };
      if (app.isTv()) {
        // On TV, pressing OK opens the native input dialog (IME / voice).
        input.readOnly = true; input.className += ' focusable'; input.setAttribute('data-action', 'type-answer');
        input.placeholder = 'Nhấn phím OK để nhập đáp án';
      }
      options.appendChild(input);
      if (app.isTv()) {
        // Keep input hint visible even when draft text hides the placeholder.
        var hint = document.createElement('div'); hint.className = 'tv-input-hint';
        hint.textContent = '▶  Nhấn phím OK trên điều khiển để mở bàn phím nhập';
        options.appendChild(hint);
        var tvActions = document.createElement('div'); tvActions.className = 'answer-actions';
        if (app.canVoice()) {
          var voiceBtn = document.createElement('button'); voiceBtn.className = 'btn btn-ghost focusable';
          voiceBtn.setAttribute('data-action', 'voice'); voiceBtn.textContent = 'Nhấn OK để trả lời bằng giọng nói';
          tvActions.appendChild(voiceBtn);
        }
        addSubmit(tvActions, 'Gửi đáp án');
        options.appendChild(tvActions);
      } else {
        var hwBox = document.createElement('div');
        hwBox.id = 'inlineHandwriteBox';
        hwBox.className = 'inline-handwrite';
        hwBox.style.display = state.draft.handwriteOpen ? '' : 'none';
        hwBox.innerHTML = '<div class="inline-hw-bar"><span class="inline-hw-title">Khung viết tay trả lời</span>' +
          '<div class="inline-hw-tools"><button type="button" class="inline-hw-btn focusable" data-action="hw-undo">Hoàn tác</button>' +
          '<button type="button" class="inline-hw-btn focusable" data-action="hw-clear">Xóa hết</button></div></div>' +
          '<canvas id="inlineHandwriteCanvas" class="inline-hw-canvas"></canvas>';
        options.appendChild(hwBox);
        var preview = document.createElement('img');
        preview.id = 'inlineDrawingPreview';
        preview.className = 'drawing-preview';
        preview.alt = 'Xem trước bài viết tay';
        if (state.draft.drawing && !state.draft.handwriteOpen) preview.src = state.draft.drawing;
        else preview.style.display = 'none';
        options.appendChild(preview);
        var actions = document.createElement('div'); actions.className = 'answer-actions';
        var inlineVoice = document.createElement('button');
        inlineVoice.id = 'voiceInputBtn';
        inlineVoice.className = 'btn btn-ghost focusable';
        inlineVoice.setAttribute('data-action', 'voice');
        inlineVoice.textContent = 'Giọng nói';
        actions.appendChild(inlineVoice);
        var hwToggle = document.createElement('button');
        hwToggle.id = 'handwriteToggleBtn';
        hwToggle.className = 'btn btn-ghost focusable';
        hwToggle.setAttribute('data-action', 'handwrite');
        hwToggle.textContent = state.draft.handwriteOpen ? 'Nhập chữ' : 'Viết tay';
        actions.appendChild(hwToggle);
        addSubmit(actions, 'Gửi đáp án');
        options.appendChild(actions);
        if (state.draft.handwriteOpen && app.bindHandwriteCanvas) {
          app.bindHandwriteCanvas();
          window.setTimeout(app.redrawInlineHandwrite, 0);
        }
      }
    } else {
      item.a.forEach(function (value, index) {
        var button = document.createElement('button'); button.className = 'option focusable';
        button.setAttribute('data-opt', index);
        var letter = document.createElement('span'); letter.className = 'letter'; letter.textContent = String.fromCharCode(65 + index);
        var body = document.createElement('span'); body.className = 'opt-body';
        button.appendChild(letter); button.appendChild(body); options.appendChild(button);
        var optImg = Array.isArray(item.optionImages) ? item.optionImages[index] : '';
        if (optImg && app.MEDIA_SRC_RE.test(optImg)) {
          var img = document.createElement('img'); img.className = 'opt-image'; img.src = optImg; img.alt = 'Đáp án ' + String.fromCharCode(65 + index);
          img.onload = function () { window.setTimeout(fitQuiz, 0); };
          body.appendChild(img);
        }
        if (String(value || '').trim()) {
          var label = document.createElement('span'); label.className = 'opt-text';
          body.appendChild(label);
          if (window.SOTV_RICH) window.SOTV_RICH(label, value); else label.textContent = value;
        }
      });
      if (item.type === 'multiple') addSubmit(options, 'Xác nhận đáp án');
      if (window.SOTV_MATH) window.SOTV_MATH(options);
    }
    // Keep Read Aloud in the footer so remote navigation among options stays clean.
    var readAloudBtn = $('readAloudBtn');
    if (readAloudBtn) {
      readAloudBtn.className = 'btn btn-ghost focusable read-aloud-btn';
      readAloudBtn.style.display = app.canRead() ? '' : 'none';
    }
    app.focusDefault();
    // Measure layout after math/images render (#141).
    window.setTimeout(fitQuiz, 0);
    app.markQuestionRendered(round.nonce);
  }

  // Fit quiz layout on TV across normal, compact, compact-2, and scrollable steps (#141).
  function fitQuiz() {
    var wrap = document.querySelector('#screen-quiz .quiz-wrap');
    if (!wrap) return;
    if (!app.isTv() || !state.round || state.screen !== 'quiz') { wrap.className = 'quiz-wrap'; return; }
    var head = wrap.querySelector('.quiz-head'), foot = wrap.querySelector('.quiz-foot');
    var question = $('qText'), options = $('qOptions');
    // Try non-scrolling layouts first, then fall back to scrolling #stage.
    var steps = ['', 'compact', 'compact-2'];
    for (var i = 0; i < steps.length; i++) {
      wrap.className = 'quiz-wrap' + (steps[i] ? ' ' + steps[i] : '');
      var headRect = head.getBoundingClientRect(), footRect = foot.getBoundingClientRect();
      var qRect = question.getBoundingClientRect(), optionsRect = options.getBoundingClientRect();
      if (qRect.top >= headRect.bottom + 6 && optionsRect.bottom <= footRect.top - 6) return;
    }
    wrap.className = 'quiz-wrap compact-2 scroll';
  }

  function renderMedia(item) {
    var box = $('qMedia'); box.innerHTML = '';
    var list = [], seen = {};
    if (Array.isArray(item.images)) item.images.forEach(function (u) { if (u && !seen[u]) { seen[u] = true; list.push(u); } });
    if (item.image && !seen[item.image]) list.unshift(item.image);
    list.forEach(function (src) {
      if (app.MEDIA_SRC_RE.test(src)) {
        var image = document.createElement('img');
        image.src = src; image.alt = 'Hình minh họa câu hỏi';
        image.className = 'question-media-image' + (list.length > 1 ? ' is-multi' : '');
        image.onload = function () { window.setTimeout(fitQuiz, 0); };
        box.appendChild(image);
      }
    });
    if (item.audio && /^(\/api\/media\/|https?:\/\/)/.test(item.audio)) {
      if (window.SOTVNative) { var play = document.createElement('button'); play.className = 'btn btn-ghost focusable'; play.setAttribute('data-action', 'play-audio'); play.textContent = 'Phát âm thanh câu hỏi'; box.appendChild(play); }
      else { var audio = document.createElement('audio'); audio.src = item.audio; audio.controls = true; audio.className = 'focusable'; audio.preload = 'none'; box.appendChild(audio); }
    }
    // Listening questions use TTS with listenTimes cap instead of audio files.
    if (item.listen && !item.audio) {
      var left = app.listenLeft(item);
      var listenBtn = document.createElement('button');
      listenBtn.id = 'listenBtn';
      listenBtn.className = 'btn btn-ghost' + (left > 0 ? ' focusable' : ' answered');
      listenBtn.textContent = left > 0 ? '▶ Nghe bài (còn ' + left + ' lần)' : 'Đã hết lượt nghe';
      listenBtn.disabled = left <= 0;
      if (window.SOTVNative) listenBtn.setAttribute('data-action', 'play-listen');
      else listenBtn.onclick = function () { app.playListen(item); };
      box.appendChild(listenBtn);
    }
  }

  function addSubmit(parent, value) {
    var button = document.createElement('button'); button.className = 'btn btn-primary focusable answer-submit';
    button.setAttribute('data-action', 'submit'); button.textContent = value; parent.appendChild(button);
  }

  app.buildStartPayload = buildStartPayload;
  app.start = start;
  app.quizEmpty = quizEmpty;
  app.renderStars = renderStars;
  app.renderQuestion = renderQuestion;
  app.fitQuiz = fitQuiz;
  app.renderMedia = renderMedia;
  app.addSubmit = addSubmit;
})();
