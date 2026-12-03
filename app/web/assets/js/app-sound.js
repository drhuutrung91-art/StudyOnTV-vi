(function () {
  'use strict';

  var audioCtx = null;

  function isEnabled() {
    var app = window.SOTVApp;
    if (app && app.state && app.state.config && app.state.config.soundEffects === false) {
      return false;
    }
    return true;
  }

  function getContext() {
    var Ctx = window.AudioContext || window.webkitAudioContext;
    if (!Ctx) return null;
    if (!audioCtx) audioCtx = new Ctx();
    if (audioCtx.state === 'suspended' && typeof audioCtx.resume === 'function') {
      audioCtx.resume().catch(function () {});
    }
    return audioCtx;
  }

  function playNote(ctx, freq, startOffset, duration, gainPeak, type) {
    var start = ctx.currentTime + startOffset;
    var osc = ctx.createOscillator();
    var gain = ctx.createGain();
    osc.type = type || 'triangle';
    osc.frequency.setValueAtTime(freq, start);
    gain.gain.setValueAtTime(0.0001, start);
    gain.gain.linearRampToValueAtTime(gainPeak, start + 0.012);
    gain.gain.exponentialRampToValueAtTime(0.0001, start + duration);
    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start(start);
    osc.stop(start + duration + 0.02);
  }

  function playWebAudio(kind) {
    try {
      var ctx = getContext();
      if (!ctx) return;
      if (kind === 'streak' || kind === 'finish') {
        playNote(ctx, 523.25, 0.00, 0.10, 0.16, 'triangle');
        playNote(ctx, 659.25, 0.075, 0.10, 0.17, 'triangle');
        playNote(ctx, 783.99, 0.15, 0.11, 0.18, 'triangle');
        playNote(ctx, 1046.50, 0.225, 0.22, 0.22, 'sine');
      } else if (kind === 'right' || kind === 'correct') {
        playNote(ctx, 523.25, 0.00, 0.12, 0.18, 'triangle');
        playNote(ctx, 659.25, 0.085, 0.18, 0.22, 'sine');
      } else if (kind === 'wrong' || kind === 'incorrect') {
        playNote(ctx, 349.23, 0.00, 0.13, 0.15, 'sine');
        playNote(ctx, 277.18, 0.11, 0.19, 0.14, 'sine');
      }
    } catch (e) {}
  }

  function play(kind) {
    if (!kind || !isEnabled()) return;
    var bridge = window.AndroidBridge;
    if (bridge && typeof bridge.playSound === 'function') {
      try {
        bridge.playSound(String(kind));
        return;
      } catch (e) {}
    }
    playWebAudio(String(kind));
  }

  window.SOTVSound = {
    play: play,
    playAnswer: function (correct, streak, finished) {
      if (correct) play(finished || (streak && streak >= 3) ? 'streak' : 'right');
      else play('wrong');
    }
  };
})();
