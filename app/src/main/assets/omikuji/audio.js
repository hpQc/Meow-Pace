(function (global) {
  'use strict';

  /**
   * Procedural Web Audio synthesizer for Japanese Omikuji bamboo rattle,
   * anime gacha focus riser, tier-specific reveal fanfare, and paper SFX.
   */
  class OmikujiAudioEngine {
    constructor() {
      this.ctx = null;
      this.masterGain = null;
      this.noiseBuffer = null;
      this.volume = 0.8;
      this.muted = false;
      this._lastRattleAt = 0;
    }

    ensureContext() {
      if (!this.ctx) {
        const AudioCtx = global.AudioContext || global.webkitAudioContext;
        if (!AudioCtx) return null;
        this.ctx = new AudioCtx();
        this.masterGain = this.ctx.createGain();
        this._applyMasterGain();
        this.masterGain.connect(this.ctx.destination);
        this.noiseBuffer = this._createNoiseBuffer(1.6);
      }
      if (this.ctx.state === 'suspended') {
        this.ctx.resume().catch(() => {});
      }
      return this.ctx;
    }

    _applyMasterGain() {
      if (!this.masterGain || !this.ctx) return;
      const target = this.muted ? 0 : this.volume;
      this.masterGain.gain.setTargetAtTime(target, this.ctx.currentTime, 0.015);
    }

    setVolume(v) {
      this.volume = Math.max(0, Math.min(1, v));
      this._applyMasterGain();
    }

    setMuted(muted) {
      this.muted = Boolean(muted);
      this._applyMasterGain();
    }

    _createNoiseBuffer(seconds) {
      const length = Math.floor(this.ctx.sampleRate * seconds);
      const buffer = this.ctx.createBuffer(1, length, this.ctx.sampleRate);
      const data = buffer.getChannelData(0);
      let b0 = 0;
      let b1 = 0;
      let b2 = 0;
      for (let i = 0; i < length; i++) {
        const white = Math.random() * 2 - 1;
        b0 = 0.99765 * b0 + white * 0.099046;
        b1 = 0.96300 * b1 + white * 0.2965164;
        b2 = 0.57000 * b2 + white * 1.0526913;
        data[i] = (b0 + b1 + b2 + white * 0.1848) * 0.18;
      }
      return buffer;
    }

    _playWoodTap(when, intensity = 0.7) {
      const ctx = this.ensureContext();
      if (!ctx) return;

      const amp = Math.max(0.08, Math.min(1, intensity));
      // Hollow bamboo cylinder resonance + stick clack
      const osc = ctx.createOscillator();
      const bodyFilter = ctx.createBiquadFilter();
      const gain = ctx.createGain();

      const baseFreq = 780 + Math.random() * 980;
      osc.type = 'triangle';
      osc.frequency.setValueAtTime(baseFreq * 1.25, when);
      osc.frequency.exponentialRampToValueAtTime(baseFreq * 0.68, when + 0.042);

      bodyFilter.type = 'bandpass';
      bodyFilter.frequency.setValueAtTime(1150 + Math.random() * 650, when);
      bodyFilter.Q.setValueAtTime(3.2, when);

      gain.gain.setValueAtTime(0.0001, when);
      gain.gain.linearRampToValueAtTime(0.24 * amp, when + 0.004);
      gain.gain.exponentialRampToValueAtTime(0.0008, when + 0.055);

      osc.connect(bodyFilter);
      bodyFilter.connect(gain);
      gain.connect(this.masterGain);
      osc.start(when);
      osc.stop(when + 0.065);

      // Dry bamboo scrape transient
      if (this.noiseBuffer) {
        const src = ctx.createBufferSource();
        src.buffer = this.noiseBuffer;
        const hp = ctx.createBiquadFilter();
        hp.type = 'bandpass';
        hp.frequency.setValueAtTime(2200 + Math.random() * 1400, when);
        hp.Q.setValueAtTime(2.0, when);

        const nGain = ctx.createGain();
        nGain.gain.setValueAtTime(0.0001, when);
        nGain.gain.linearRampToValueAtTime(0.18 * amp, when + 0.003);
        nGain.gain.exponentialRampToValueAtTime(0.0008, when + 0.032);

        src.connect(hp);
        hp.connect(nGain);
        nGain.connect(this.masterGain);
        src.start(when, Math.random() * 0.8, 0.04);
      }
    }

    playRattleBurst(intensity = 0.8) {
      const ctx = this.ensureContext();
      if (!ctx) return;

      const nowMs = performance.now();
      if (nowMs - this._lastRattleAt < 65) return;
      this._lastRattleAt = nowMs;

      const count = 2 + Math.floor(Math.random() * 3);
      const t0 = ctx.currentTime;
      for (let i = 0; i < count; i++) {
        const offset = i * (0.018 + Math.random() * 0.022);
        this._playWoodTap(t0 + offset, intensity * (0.65 + Math.random() * 0.45));
      }
    }

    playFocusRiser(durationSec = 1.15) {
      const ctx = this.ensureContext();
      if (!ctx) return;

      const now = ctx.currentTime;
      const dur = Math.max(0.45, durationSec);

      // 1. Sub-bass tension swell
      const subOsc = ctx.createOscillator();
      const subGain = ctx.createGain();
      subOsc.type = 'sine';
      subOsc.frequency.setValueAtTime(52, now);
      subOsc.frequency.exponentialRampToValueAtTime(118, now + dur);

      subGain.gain.setValueAtTime(0.001, now);
      subGain.gain.linearRampToValueAtTime(0.28, now + dur * 0.78);
      subGain.gain.exponentialRampToValueAtTime(0.001, now + dur + 0.06);

      subOsc.connect(subGain);
      subGain.connect(this.masterGain);
      subOsc.start(now);
      subOsc.stop(now + dur + 0.08);

      // 2. Shimmering gacha choir/aura sweep
      const shimmerFreqs = [330, 495, 660];
      shimmerFreqs.forEach((f, idx) => {
        const osc = ctx.createOscillator();
        const filt = ctx.createBiquadFilter();
        const g = ctx.createGain();

        osc.type = idx === 1 ? 'triangle' : 'sine';
        osc.frequency.setValueAtTime(f * 0.82, now);
        osc.frequency.exponentialRampToValueAtTime(f * 1.48, now + dur);

        filt.type = 'lowpass';
        filt.frequency.setValueAtTime(700, now);
        filt.frequency.exponentialRampToValueAtTime(5200, now + dur);

        g.gain.setValueAtTime(0.001, now);
        g.gain.linearRampToValueAtTime(0.085, now + dur * 0.85);
        g.gain.exponentialRampToValueAtTime(0.001, now + dur + 0.08);

        osc.connect(filt);
        filt.connect(g);
        g.connect(this.masterGain);
        osc.start(now);
        osc.stop(now + dur + 0.1);
      });

      // 3. Ascending crystalline chime ticks
      const chimeNotes = [587.33, 659.25, 783.99, 987.77, 1174.66];
      chimeNotes.forEach((freq, idx) => {
        const t = now + (dur * (0.22 + idx * 0.15));
        this._playBellTone(t, freq, 0.24, 0.065);
      });

      // 4. Air suction whoosh toward climax
      if (this.noiseBuffer) {
        const src = ctx.createBufferSource();
        src.buffer = this.noiseBuffer;
        const bp = ctx.createBiquadFilter();
        bp.type = 'bandpass';
        bp.frequency.setValueAtTime(350, now);
        bp.frequency.exponentialRampToValueAtTime(3600, now + dur);
        bp.Q.setValueAtTime(1.8, now);

        const ng = ctx.createGain();
        ng.gain.setValueAtTime(0.001, now);
        ng.gain.linearRampToValueAtTime(0.14, now + dur * 0.88);
        ng.gain.exponentialRampToValueAtTime(0.001, now + dur + 0.04);

        src.connect(bp);
        bp.connect(ng);
        ng.connect(this.masterGain);
        src.start(now, 0, dur + 0.05);
      }
    }

    playStickPop() {
      const ctx = this.ensureContext();
      if (!ctx) return;

      const now = ctx.currentTime;
      // Bamboo mouth pop
      this._playWoodTap(now, 1.0);
      this._playBellTone(now + 0.03, 1318.5, 0.45, 0.14);
    }

    _playBellTone(when, freq, duration, amp = 0.16) {
      const ctx = this.ctx;
      if (!ctx) return;

      const osc1 = ctx.createOscillator();
      const osc2 = ctx.createOscillator();
      const gain = ctx.createGain();

      osc1.type = 'sine';
      osc1.frequency.setValueAtTime(freq, when);

      // Slight metallic shimmer harmonic
      osc2.type = 'triangle';
      osc2.frequency.setValueAtTime(freq * 2.005, when);

      const g2 = ctx.createGain();
      g2.gain.setValueAtTime(0.22, when);

      gain.gain.setValueAtTime(0.0001, when);
      gain.gain.linearRampToValueAtTime(amp, when + 0.008);
      gain.gain.exponentialRampToValueAtTime(0.0008, when + duration);

      osc1.connect(gain);
      osc2.connect(g2);
      g2.connect(gain);
      gain.connect(this.masterGain);

      osc1.start(when);
      osc2.start(when);
      osc1.stop(when + duration + 0.02);
      osc2.stop(when + duration + 0.02);
    }

    _playKotoPluck(when, freq, duration = 0.85, amp = 0.18) {
      const ctx = this.ctx;
      if (!ctx) return;

      const osc = ctx.createOscillator();
      const filt = ctx.createBiquadFilter();
      const gain = ctx.createGain();

      osc.type = 'sawtooth';
      osc.frequency.setValueAtTime(freq, when);

      filt.type = 'lowpass';
      filt.frequency.setValueAtTime(freq * 6.5, when);
      filt.frequency.exponentialRampToValueAtTime(freq * 1.2, when + duration * 0.7);
      filt.Q.setValueAtTime(2.4, when);

      gain.gain.setValueAtTime(0.0001, when);
      gain.gain.linearRampToValueAtTime(amp, when + 0.006);
      gain.gain.exponentialRampToValueAtTime(0.0008, when + duration);

      osc.connect(filt);
      filt.connect(gain);
      gain.connect(this.masterGain);
      osc.start(when);
      osc.stop(when + duration + 0.03);
    }

    _playTaikoHit(when, amp = 0.35) {
      const ctx = this.ctx;
      if (!ctx) return;

      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = 'sine';
      osc.frequency.setValueAtTime(145, when);
      osc.frequency.exponentialRampToValueAtTime(46, when + 0.22);

      gain.gain.setValueAtTime(0.0001, when);
      gain.gain.linearRampToValueAtTime(amp, when + 0.008);
      gain.gain.exponentialRampToValueAtTime(0.0008, when + 0.45);

      osc.connect(gain);
      gain.connect(this.masterGain);
      osc.start(when);
      osc.stop(when + 0.48);
    }

    playRevealChord(tier) {
      const ctx = this.ensureContext();
      if (!ctx) return;

      const now = ctx.currentTime;

      if (tier === '大吉') {
        // SSR Golden Fanfare: Taiko + luminous pentatonic Lydian arpeggio + sparkle bells
        this._playTaikoHit(now, 0.38);
        const notes = [523.25, 659.25, 783.99, 987.77, 1174.66, 1567.98];
        notes.forEach((freq, i) => {
          const t = now + i * 0.058;
          this._playKotoPluck(t, freq, 1.35, 0.14);
          this._playBellTone(t + 0.01, freq * 2, 1.4, 0.095);
        });
        // Final golden shimmer chord
        [1046.5, 1318.5, 1567.98, 2093.0].forEach((f) => {
          this._playBellTone(now + 0.36, f, 1.8, 0.08);
        });
      } else if (tier === '吉' || tier === '中吉') {
        // SR Warm Fortune: Taiko + major pentatonic triad
        this._playTaikoHit(now, 0.26);
        const notes = [587.33, 739.99, 880.0, 1174.66];
        notes.forEach((freq, i) => {
          const t = now + i * 0.07;
          this._playKotoPluck(t, freq, 1.0, 0.13);
          this._playBellTone(t, freq * 1.5, 1.1, 0.075);
        });
      } else if (tier === '小吉' || tier === '末吉') {
        // R Serene Shrine Chime
        const notes = [659.25, 783.99, 987.77];
        notes.forEach((freq, i) => {
          this._playBellTone(now + i * 0.09, freq, 1.0, 0.11);
        });
      } else {
        // 凶: Deep Temple Bonsho Gong + mysterious Hirajoshi interval
        this._playTaikoHit(now, 0.32);
        [196, 293.66, 415.3].forEach((f, idx) => {
          this._playBellTone(now + idx * 0.04, f, 1.7, 0.12);
        });
        this._playKotoPluck(now + 0.16, 440, 1.1, 0.12);
        this._playKotoPluck(now + 0.28, 466.16, 1.2, 0.11);
      }
    }

    playPaperUnfold() {
      const ctx = this.ensureContext();
      if (!ctx || !this.noiseBuffer) return;

      const now = ctx.currentTime;
      const src = ctx.createBufferSource();
      src.buffer = this.noiseBuffer;

      const bp = ctx.createBiquadFilter();
      bp.type = 'bandpass';
      bp.frequency.setValueAtTime(1400, now);
      bp.frequency.exponentialRampToValueAtTime(3400, now + 0.14);
      bp.Q.setValueAtTime(1.1, now);

      const gain = ctx.createGain();
      gain.gain.setValueAtTime(0.001, now);
      gain.gain.linearRampToValueAtTime(0.16, now + 0.03);
      gain.gain.exponentialRampToValueAtTime(0.001, now + 0.24);

      src.connect(bp);
      bp.connect(gain);
      gain.connect(this.masterGain);
      src.start(now, 0.1, 0.28);
    }

    playUiTick() {
      const ctx = this.ensureContext();
      if (!ctx) return;
      this._playBellTone(ctx.currentTime, 1046.5, 0.09, 0.055);
    }
  }

  global.OmikujiAudio = new OmikujiAudioEngine();
})(window);
