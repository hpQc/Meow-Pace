(function (global) {
  'use strict';

  const AudioEngine = global.OmikujiAudio;
  const Fortunes = global.OmikujiFortunes;
  const SceneEngine = global.OmikujiSceneEngine;

  const STORAGE_KEYS = {
    SETTINGS: 'omikuji_settings_v1',
    PITY: 'omikuji_pity_v1',
    HISTORY: 'omikuji_history_v1'
  };

  function buildDefaultWeights() {
    const weights = {};
    Fortunes.TIER_ORDER.forEach((t) => {
      weights[t] = Fortunes.TIER_META[t].defaultWeight;
    });
    return weights;
  }

  function buildDefaultSettings() {
    return {
      forceTier: 'auto',
      pityThreshold: 10,
      stickCount: 64,
      weights: buildDefaultWeights(),
      sensitivity: 15,
      animSpeed: 1.0,
      cameraZoom: 1.0,
      dragShake: true,
      volume: 80,
      muted: false,
      vibrate: true,
      customPoem: '',
      customMeaning: ''
    };
  }

  function loadJson(key, fallback) {
    try {
      const raw = localStorage.getItem(key);
      return raw ? JSON.parse(raw) : fallback;
    } catch (_) {
      return fallback;
    }
  }

  function saveJson(key, value) {
    try {
      localStorage.setItem(key, JSON.stringify(value));
    } catch (_) {
      // Ignore storage quota errors
    }
  }

  // ---- Application State ----
  let settings = Object.assign(buildDefaultSettings(), loadJson(STORAGE_KEYS.SETTINGS, {}));
  settings.weights = Object.assign(buildDefaultWeights(), settings.weights || {});
  let pityCount = Number(loadJson(STORAGE_KEYS.PITY, 0)) || 0;
  let historyList = Array.isArray(loadJson(STORAGE_KEYS.HISTORY, [])) ? loadJson(STORAGE_KEYS.HISTORY, []) : [];

  let currentFortune = null;
  let shakeProgress = 0; // 0 .. 1
  let isHoldingShake = false;
  let holdStartedAt = 0;
  let autoShakeTimer = 0;
  let isDragging = false;
  let lastPointer = { x: 0, y: 0 };
  let lastMotion = { x: null, y: null, z: null };
  let motionCooldownUntil = 0;
  let nativeShakeMode = false;

  // ---- DOM References ----
  const el = {
    bgCanvas: document.getElementById('bg-canvas'),
    glCanvas: document.getElementById('gl-canvas'),
    fxCanvas: document.getElementById('fx-canvas'),
    focusVignette: document.getElementById('focus-vignette'),
    flashOverlay: document.getElementById('flash-overlay'),
    gachaCallout: document.getElementById('gacha-callout'),
    gachaCalloutText: document.getElementById('gacha-callout-text'),
    bottomControls: document.getElementById('bottom-controls'),
    shakeMeterFill: document.getElementById('shake-meter-fill'),
    promptHint: document.getElementById('prompt-hint'),
    btnMotionPerm: document.getElementById('btn-motion-perm'),
    btnShakeHold: document.getElementById('btn-shake-hold'),
    btnMute: document.getElementById('btn-mute'),
    btnHistory: document.getElementById('btn-history'),
    historyBadge: document.getElementById('history-badge'),
    btnSettings: document.getElementById('btn-settings'),
    pityPill: document.getElementById('pity-pill'),
    forcePill: document.getElementById('force-pill'),

    stickBanner: document.getElementById('stick-banner'),
    bannerStickNum: document.getElementById('banner-stick-num'),
    bannerTier: document.getElementById('banner-tier'),

    revealOverlay: document.getElementById('reveal-overlay'),
    resultStickNo: document.getElementById('result-stick-no'),
    resultTierBadge: document.getElementById('result-tier-badge'),
    resultTierRomaji: document.getElementById('result-tier-romaji'),
    resultPoem: document.getElementById('result-poem'),
    resultMeaning: document.getElementById('result-meaning'),
    resultAspects: document.getElementById('result-aspects'),
    btnTieFortune: document.getElementById('btn-tie-fortune'),
    btnDrawAgain: document.getElementById('btn-draw-again'),

    historyModal: document.getElementById('history-modal'),
    historySummary: document.getElementById('history-summary'),
    historyList: document.getElementById('history-list'),
    btnClearHistory: document.getElementById('btn-clear-history'),
    clearConfirmBar: document.getElementById('clear-confirm-bar'),
    btnConfirmClear: document.getElementById('btn-confirm-clear'),
    btnCancelClear: document.getElementById('btn-cancel-clear'),

    settingsModal: document.getElementById('settings-modal'),
    btnDebugShake: document.getElementById('btn-debug-shake'),
    btnDebugRattle: document.getElementById('btn-debug-sfx-rattle'),
    btnDebugRiser: document.getElementById('btn-debug-sfx-riser'),
    btnDebugGold: document.getElementById('btn-debug-sfx-gold'),
    setForceTier: document.getElementById('set-force-tier'),
    setPity: document.getElementById('set-pity'),
    valPity: document.getElementById('val-pity'),
    setSticks: document.getElementById('set-sticks'),
    valSticks: document.getElementById('val-sticks'),
    weightSliders: document.getElementById('weight-sliders'),
    btnResetWeights: document.getElementById('btn-reset-weights'),
    setSensitivity: document.getElementById('set-sensitivity'),
    valSensitivity: document.getElementById('val-sensitivity'),
    setSpeed: document.getElementById('set-speed'),
    valSpeed: document.getElementById('val-speed'),
    setZoom: document.getElementById('set-zoom'),
    valZoom: document.getElementById('val-zoom'),
    setDragShake: document.getElementById('set-drag-shake'),
    setVolume: document.getElementById('set-volume'),
    valVolume: document.getElementById('val-volume'),
    setVibrate: document.getElementById('set-vibrate'),
    setCustomPoem: document.getElementById('set-custom-poem'),
    setCustomMeaning: document.getElementById('set-custom-meaning'),
    btnResetAll: document.getElementById('btn-reset-all')
  };

  // ---- Initialize 3D Scene Engine ----
  const scene = new SceneEngine(el.bgCanvas, el.glCanvas, el.fxCanvas);
  window.addEventListener('resize', () => scene.resize());

  scene.onStateChange = function (nextState) {
    if (nextState === 'FOCUS_CHARGE') {
      el.bottomControls.classList.add('hidden-during-gacha');
      el.focusVignette.classList.add('active');
      el.gachaCallout.classList.add('visible');
      el.gachaCalloutText.textContent = currentFortune && currentFortune.tier === '大吉' ? '金光汇聚 · 神明降示' : '神意凝聚中…';
      AudioEngine.playFocusRiser(1.12 / settings.animSpeed);
      vibratePattern([25, 40, 35]);
    } else if (nextState === 'STICK_EMERGE') {
      el.gachaCallout.classList.remove('visible');
      AudioEngine.playStickPop();
      triggerFlash();
      vibratePattern([55, 30, 85]);
      setTimeout(() => {
        if (currentFortune) {
          AudioEngine.playRevealChord(currentFortune.tier);
        }
      }, Math.round(320 / settings.animSpeed));
    } else if (nextState === 'REVEALED') {
      openPaperSlip(currentFortune, true);
    } else if (nextState === 'IDLE') {
      el.focusVignette.classList.remove('active');
      el.gachaCallout.classList.remove('visible');
      el.bottomControls.classList.remove('hidden-during-gacha');
    }
  };

  function vibratePattern(pattern) {
    if (!settings.vibrate) return;
    try {
      if (global.NativeBridge && NativeBridge.vibrate) {
        NativeBridge.vibrate(pattern.join(','));
        return;
      }
    } catch (_) {}
    if (navigator.vibrate) {
      try { navigator.vibrate(pattern); } catch (_) {}
    }
  }

  function triggerFlash() {
    el.flashOverlay.classList.remove('burst');
    void el.flashOverlay.offsetWidth;
    el.flashOverlay.classList.add('burst');
  }

  // ---- Gacha Draw Execution ----
  function addShakeEnergy(amount, dirX = 0, dirZ = 0) {
    if (scene.state === 'FOCUS_CHARGE' || scene.state === 'STICK_EMERGE') return;
    if (!el.revealOverlay.hidden || !el.stickBanner.hidden) return;

    AudioEngine.ensureContext();
    scene.impulseShake(Math.min(1, amount * 2.2), dirX, dirZ);
    AudioEngine.playRattleBurst(Math.min(1, 0.55 + amount));

    shakeProgress = Math.min(1, shakeProgress + amount);
    updateShakeMeter();

    if (shakeProgress >= 1) {
      executeDraw();
    }
  }

  function executeDraw() {
    isHoldingShake = false;
    autoShakeTimer = 0;
    shakeProgress = 0;
    updateShakeMeter();

    const fortune = Fortunes.drawFortune(settings, pityCount);
    currentFortune = fortune;

    if (fortune.tier === '大吉') {
      pityCount = 0;
    } else {
      pityCount += 1;
    }
    saveJson(STORAGE_KEYS.PITY, pityCount);

    // Prepend to history
    historyList.unshift({
      id: fortune.id,
      timestamp: fortune.timestamp,
      tier: fortune.tier,
      stickNumber: fortune.stickNumber,
      stickLabel: fortune.stickLabel,
      poem: fortune.poem,
      meaning: fortune.meaning,
      aspects: fortune.aspects
    });
    if (historyList.length > 100) {
      historyList.length = 100;
    }
    saveJson(STORAGE_KEYS.HISTORY, historyList);

    refreshStatusPills();
    refreshHistoryUI();

    try {
      if (global.NativeBridge && NativeBridge.onDraw) {
        NativeBridge.onDraw(
          String(fortune.id || ''),
          String(fortune.tier || ''),
          Number(fortune.stickNumber || 0),
          String(fortune.meaning || '')
        );
      }
    } catch (_) {}

    scene.setTierVisual(fortune.meta.rgb, fortune.meta.hex, fortune.stickLabel);
    scene.startFocusCharge();
  }

  function triggerSimulatedShakeDraw() {
    if (scene.state === 'FOCUS_CHARGE' || scene.state === 'STICK_EMERGE') return;
    closeAllModals();
    resetStageForNewDraw();
    AudioEngine.ensureContext();
    autoShakeTimer = 0.65;
  }

  function updateShakeMeter() {
    el.shakeMeterFill.style.width = `${Math.round(shakeProgress * 100)}%`;
  }

  // Continuous loop for hold-to-shake, auto-shake, and passive decay
  let lastFrame = performance.now();
  function tickControls(now) {
    const dt = Math.min(0.05, (now - lastFrame) / 1000);
    lastFrame = now;

    if (autoShakeTimer > 0) {
      autoShakeTimer -= dt;
      addShakeEnergy(dt * 1.65, Math.sin(now * 0.03) * 0.7, Math.cos(now * 0.025) * 0.4);
    } else if (isHoldingShake) {
      addShakeEnergy(dt * 1.45, Math.sin(now * 0.035) * 0.6, 0);
    } else if (shakeProgress > 0 && scene.state !== 'FOCUS_CHARGE' && scene.state !== 'STICK_EMERGE') {
      shakeProgress = Math.max(0, shakeProgress - dt * 0.42);
      updateShakeMeter();
    }

    requestAnimationFrame(tickControls);
  }
  requestAnimationFrame(tickControls);

  // ---- Reveal Flow ----
  function showStickBanner(fortune) {
    if (!fortune) return;
    el.bannerStickNum.textContent = fortune.stickLabel;
    el.bannerTier.textContent = fortune.tier;
    el.stickBanner.style.setProperty('--tier-color', fortune.meta.hex);
    el.stickBanner.hidden = false;
  }

  function openPaperSlip(fortune, playSfx = true) {
    if (!fortune) return;
    const meta = Fortunes.TIER_META[fortune.tier] || Fortunes.TIER_META['吉'];

    el.stickBanner.hidden = true;
    el.resultStickNo.textContent = fortune.stickLabel;
    el.resultTierBadge.textContent = fortune.tier;
    el.resultTierBadge.style.color = fortune.tier === '凶' ? '#583199' : '#b52418';
    el.resultTierRomaji.textContent = `${meta.rarity} · ${meta.romaji}`;
    el.resultPoem.textContent = fortune.poem;
    el.resultMeaning.textContent = fortune.meaning;

    el.resultAspects.innerHTML = '';
    Object.keys(fortune.aspects).forEach((key) => {
      const cell = document.createElement('div');
      cell.className = 'aspect-item';
      const kSpan = document.createElement('span');
      kSpan.className = 'aspect-key';
      kSpan.textContent = key;
      const vSpan = document.createElement('span');
      vSpan.className = 'aspect-val';
      vSpan.textContent = fortune.aspects[key];
      cell.appendChild(kSpan);
      cell.appendChild(vSpan);
      el.resultAspects.appendChild(cell);
    });

    if (playSfx) {
      AudioEngine.playPaperUnfold();
    }
    el.revealOverlay.hidden = false;
  }

  function resetStageForNewDraw() {
    el.stickBanner.hidden = true;
    el.revealOverlay.hidden = true;
    shakeProgress = 0;
    updateShakeMeter();
    scene.resetToIdle();
  }

  el.stickBanner.addEventListener('click', () => {
    openPaperSlip(currentFortune, true);
  });

  el.btnTieFortune.addEventListener('click', () => {
    AudioEngine.playUiTick();
    resetStageForNewDraw();
  });

  el.btnDrawAgain.addEventListener('click', () => {
    AudioEngine.playUiTick();
    triggerSimulatedShakeDraw();
  });

  // ---- Input Handlers: Hold Button, Drag Cylinder, Keyboard, DeviceMotion ----
  function startHoldShake(e) {
    if (e.button !== undefined && e.button !== 0) return;
    if (scene.state === 'FOCUS_CHARGE' || scene.state === 'STICK_EMERGE') return;
    AudioEngine.ensureContext();
    isHoldingShake = true;
    holdStartedAt = performance.now();
    el.btnShakeHold.classList.add('pressing');
  }

  function endHoldShake() {
    if (!isHoldingShake) return;
    const heldMs = performance.now() - holdStartedAt;
    isHoldingShake = false;
    el.btnShakeHold.classList.remove('pressing');

    // Quick tap triggers smooth automatic shake-and-draw!
    if (heldMs < 220 && scene.state !== 'FOCUS_CHARGE' && scene.state !== 'STICK_EMERGE') {
      autoShakeTimer = 0.62;
    }
  }

  el.btnShakeHold.addEventListener('pointerdown', startHoldShake);
  window.addEventListener('pointerup', endHoldShake);
  window.addEventListener('pointercancel', endHoldShake);

  // Dragging directly on the 3D WebGL cylinder shakes it
  el.glCanvas.addEventListener('pointerdown', (e) => {
    if (!settings.dragShake) return;
    AudioEngine.ensureContext();
    isDragging = true;
    lastPointer = { x: e.clientX, y: e.clientY };
  });

  window.addEventListener('pointermove', (e) => {
    if (!isDragging || !settings.dragShake) return;
    const dx = e.clientX - lastPointer.x;
    const dy = e.clientY - lastPointer.y;
    lastPointer = { x: e.clientX, y: e.clientY };
    const dist = Math.hypot(dx, dy);
    if (dist > 4) {
      addShakeEnergy(Math.min(0.18, dist / 160), dx * 0.04, dy * 0.04);
    }
  });

  window.addEventListener('pointerup', () => {
    isDragging = false;
  });

  // Spacebar shortcut for desktop convenience
  window.addEventListener('keydown', (e) => {
    if (e.code === 'Space' && el.settingsModal.hidden && el.historyModal.hidden) {
      if (document.activeElement && ['INPUT', 'TEXTAREA', 'SELECT'].includes(document.activeElement.tagName)) return;
      e.preventDefault();
      if (!el.stickBanner.hidden) {
        openPaperSlip(currentFortune, true);
      } else if (!el.revealOverlay.hidden) {
        resetStageForNewDraw();
      } else if (!isHoldingShake && scene.state !== 'FOCUS_CHARGE' && scene.state !== 'STICK_EMERGE') {
        AudioEngine.ensureContext();
        isHoldingShake = true;
        holdStartedAt = performance.now();
        el.btnShakeHold.classList.add('pressing');
      }
    }
  });

  window.addEventListener('keyup', (e) => {
    if (e.code === 'Space' && isHoldingShake) {
      endHoldShake();
    }
  });

  // DeviceMotion Shake Detection (Mobile)
  function handleDeviceMotion(event) {
    if (nativeShakeMode) return;
    const acc = event.accelerationIncludingGravity || event.acceleration;
    if (!acc) return;
    const x = acc.x || 0;
    const y = acc.y || 0;
    const z = acc.z || 0;

    if (lastMotion.x !== null) {
      const delta = Math.abs(x - lastMotion.x) + Math.abs(y - lastMotion.y) + Math.abs(z - lastMotion.z);
      const now = performance.now();
      if (delta > settings.sensitivity && now > motionCooldownUntil) {
        motionCooldownUntil = now + 90;
        const normalized = Math.min(0.45, (delta - settings.sensitivity) / 28 + 0.16);
        addShakeEnergy(normalized, (x - lastMotion.x) * 0.05, (z - lastMotion.z) * 0.05);
      }
    }
    lastMotion = { x, y, z };
  }

  function initMotionSensors() {
    if (typeof DeviceMotionEvent === 'undefined') return;
    if (typeof DeviceMotionEvent.requestPermission === 'function') {
      el.btnMotionPerm.hidden = false;
      el.btnMotionPerm.addEventListener('click', async () => {
        try {
          const res = await DeviceMotionEvent.requestPermission();
          if (res === 'granted') {
            window.addEventListener('devicemotion', handleDeviceMotion);
            el.btnMotionPerm.hidden = true;
            el.promptHint.textContent = '摇一摇权限已开启 · 请摇晃手机抽签';
          }
        } catch (_) {
          el.btnMotionPerm.textContent = '传感器权限请求失败，请使用按钮抽签';
        }
      });
    } else {
      window.addEventListener('devicemotion', handleDeviceMotion);
    }
  }
  initMotionSensors();

  // ---- Modals & Drawers ----
  function closeAllModals() {
    el.historyModal.hidden = true;
    el.settingsModal.hidden = true;
    el.clearConfirmBar.hidden = true;
  }

  document.querySelectorAll('[data-close]').forEach((node) => {
    node.addEventListener('click', () => {
      AudioEngine.playUiTick();
      const targetId = node.getAttribute('data-close');
      const target = document.getElementById(targetId);
      if (target) target.hidden = true;
      el.clearConfirmBar.hidden = true;
    });
  });

  el.btnHistory.addEventListener('click', () => {
    AudioEngine.playUiTick();
    el.settingsModal.hidden = true;
    refreshHistoryUI();
    el.historyModal.hidden = false;
  });

  el.btnSettings.addEventListener('click', () => {
    AudioEngine.playUiTick();
    el.historyModal.hidden = true;
    syncSettingsUI();
    el.settingsModal.hidden = false;
  });

  el.btnMute.addEventListener('click', () => {
    AudioEngine.ensureContext();
    settings.muted = !settings.muted;
    AudioEngine.setMuted(settings.muted);
    saveSettings();
    syncAudioButton();
    if (!settings.muted) AudioEngine.playUiTick();
  });

  // ---- History Management ----
  function formatTime(ts) {
    const d = new Date(ts);
    const pad = (n) => String(n).padStart(2, '0');
    return `${d.getMonth() + 1}/${d.getDate()} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
  }

  function refreshHistoryUI() {
    const count = historyList.length;
    el.historySummary.textContent = `共 ${count} 次参拜记录`;
    el.btnClearHistory.disabled = count === 0;
    if (count > 0) {
      el.historyBadge.hidden = false;
      el.historyBadge.textContent = count > 99 ? '99+' : String(count);
    } else {
      el.historyBadge.hidden = true;
    }

    el.historyList.innerHTML = '';
    if (count === 0) {
      const empty = document.createElement('div');
      empty.className = 'history-empty';
      empty.textContent = '尚无抽签记录，快去摇一摇竹筒祈愿吧。';
      el.historyList.appendChild(empty);
      return;
    }

    historyList.forEach((item) => {
      const meta = Fortunes.TIER_META[item.tier] || Fortunes.TIER_META['吉'];
      const row = document.createElement('div');
      row.className = 'history-item';

      const pill = document.createElement('div');
      pill.className = 'history-tier-pill';
      pill.textContent = item.tier;
      pill.style.background = meta.badgeBg;
      pill.style.color = meta.badgeText;

      const body = document.createElement('div');
      body.className = 'history-item-body';
      const top = document.createElement('div');
      top.className = 'history-item-top';
      top.innerHTML = `<span>${item.stickLabel}</span><span>${formatTime(item.timestamp)}</span>`;
      const poem = document.createElement('p');
      poem.className = 'history-item-poem';
      poem.textContent = item.poem;
      body.appendChild(top);
      body.appendChild(poem);

      const delBtn = document.createElement('button');
      delBtn.className = 'history-del-btn';
      delBtn.type = 'button';
      delBtn.title = '删除此条';
      delBtn.textContent = '✕';
      delBtn.addEventListener('click', (e) => {
        e.stopPropagation();
        AudioEngine.playUiTick();
        historyList = historyList.filter((h) => h.id !== item.id);
        saveJson(STORAGE_KEYS.HISTORY, historyList);
        refreshHistoryUI();
      });

      row.addEventListener('click', () => {
        AudioEngine.playUiTick();
        el.historyModal.hidden = true;
        openPaperSlip(item, true);
      });

      row.appendChild(pill);
      row.appendChild(body);
      row.appendChild(delBtn);
      el.historyList.appendChild(row);
    });
  }

  el.btnClearHistory.addEventListener('click', () => {
    if (historyList.length === 0) return;
    AudioEngine.playUiTick();
    el.clearConfirmBar.hidden = false;
  });

  el.btnCancelClear.addEventListener('click', () => {
    AudioEngine.playUiTick();
    el.clearConfirmBar.hidden = true;
  });

  el.btnConfirmClear.addEventListener('click', () => {
    AudioEngine.playUiTick();
    historyList = [];
    saveJson(STORAGE_KEYS.HISTORY, historyList);
    el.clearConfirmBar.hidden = true;
    refreshHistoryUI();
  });

  // ---- Settings & Debug Controls ----
  function saveSettings() {
    saveJson(STORAGE_KEYS.SETTINGS, settings);
    applySettingsToRuntime();
  }

  function applySettingsToRuntime() {
    AudioEngine.setVolume((settings.volume || 0) / 100);
    AudioEngine.setMuted(settings.muted);
    scene.setStickCount(settings.stickCount);
    scene.setTuning({
      animSpeed: settings.animSpeed,
      cameraZoomScale: settings.cameraZoom
    });
    syncAudioButton();
    refreshStatusPills();
  }

  function syncAudioButton() {
    el.btnMute.classList.toggle('muted', Boolean(settings.muted || settings.volume === 0));
  }

  function refreshStatusPills() {
    const pityLimit = Number(settings.pityThreshold) || 0;
    if (pityLimit > 0) {
      el.pityPill.hidden = false;
      el.pityPill.textContent = `大吉保底: ${pityCount} / ${pityLimit}`;
    } else {
      el.pityPill.textContent = `已抽 ${historyList.length} 签`;
    }

    if (settings.forceTier && settings.forceTier !== 'auto') {
      el.forcePill.hidden = false;
      el.forcePill.textContent = `调试锁定: ${settings.forceTier}`;
    } else {
      el.forcePill.hidden = true;
    }
  }

  function renderWeightSliders() {
    el.weightSliders.innerHTML = '';
    const total = Fortunes.TIER_ORDER.reduce((sum, t) => sum + Math.max(0, Number(settings.weights[t] ?? 0)), 0);

    Fortunes.TIER_ORDER.forEach((tier) => {
      const val = Number(settings.weights[tier] ?? 0);
      const pct = total > 0 ? ((val / total) * 100).toFixed(1) : '0.0';

      const cell = document.createElement('label');
      cell.className = 'weight-cell';

      const head = document.createElement('div');
      head.className = 'weight-cell-head';
      head.innerHTML = `<span>${tier}</span><b>${val} (${pct}%)</b>`;

      const input = document.createElement('input');
      input.type = 'range';
      input.min = '0';
      input.max = '60';
      input.step = '1';
      input.value = String(val);

      input.addEventListener('input', () => {
        settings.weights[tier] = Number(input.value);
        saveSettings();
        updateWeightLabels();
      });

      cell.appendChild(head);
      cell.appendChild(input);
      el.weightSliders.appendChild(cell);
    });
  }

  function updateWeightLabels() {
    const total = Fortunes.TIER_ORDER.reduce((sum, t) => sum + Math.max(0, Number(settings.weights[t] ?? 0)), 0);
    const heads = el.weightSliders.querySelectorAll('.weight-cell-head b');
    Fortunes.TIER_ORDER.forEach((tier, idx) => {
      const val = Number(settings.weights[tier] ?? 0);
      const pct = total > 0 ? ((val / total) * 100).toFixed(1) : '0.0';
      if (heads[idx]) heads[idx].textContent = `${val} (${pct}%)`;
    });
  }

  function syncSettingsUI() {
    el.setForceTier.value = settings.forceTier;
    el.setPity.value = String(settings.pityThreshold);
    el.valPity.textContent = String(settings.pityThreshold);
    el.setSticks.value = String(settings.stickCount);
    el.valSticks.textContent = String(settings.stickCount);
    el.setSensitivity.value = String(settings.sensitivity);
    el.valSensitivity.textContent = String(settings.sensitivity);
    el.setSpeed.value = String(settings.animSpeed);
    el.valSpeed.textContent = `${Number(settings.animSpeed).toFixed(1)}x`;
    el.setZoom.value = String(settings.cameraZoom);
    el.valZoom.textContent = `${Number(settings.cameraZoom).toFixed(1)}x`;
    el.setDragShake.checked = Boolean(settings.dragShake);
    el.setVolume.value = String(settings.volume);
    el.valVolume.textContent = `${settings.volume}%`;
    el.setVibrate.checked = Boolean(settings.vibrate);
    el.setCustomPoem.value = settings.customPoem || '';
    el.setCustomMeaning.value = settings.customMeaning || '';
    renderWeightSliders();
  }

  // Bind setting listeners
  el.setForceTier.addEventListener('change', () => {
    settings.forceTier = el.setForceTier.value;
    saveSettings();
  });

  el.setPity.addEventListener('input', () => {
    settings.pityThreshold = Number(el.setPity.value);
    el.valPity.textContent = el.setPity.value;
    saveSettings();
  });

  el.setSticks.addEventListener('input', () => {
    settings.stickCount = Number(el.setSticks.value);
    el.valSticks.textContent = el.setSticks.value;
    saveSettings();
  });

  el.setSensitivity.addEventListener('input', () => {
    settings.sensitivity = Number(el.setSensitivity.value);
    el.valSensitivity.textContent = el.setSensitivity.value;
    saveSettings();
  });

  el.setSpeed.addEventListener('input', () => {
    settings.animSpeed = Number(el.setSpeed.value);
    el.valSpeed.textContent = `${settings.animSpeed.toFixed(1)}x`;
    saveSettings();
  });

  el.setZoom.addEventListener('input', () => {
    settings.cameraZoom = Number(el.setZoom.value);
    el.valZoom.textContent = `${settings.cameraZoom.toFixed(1)}x`;
    saveSettings();
  });

  el.setDragShake.addEventListener('change', () => {
    settings.dragShake = el.setDragShake.checked;
    saveSettings();
  });

  el.setVolume.addEventListener('input', () => {
    settings.volume = Number(el.setVolume.value);
    if (settings.volume > 0 && settings.muted) settings.muted = false;
    el.valVolume.textContent = `${settings.volume}%`;
    saveSettings();
  });

  el.setVibrate.addEventListener('change', () => {
    settings.vibrate = el.setVibrate.checked;
    saveSettings();
  });

  el.setCustomPoem.addEventListener('input', () => {
    settings.customPoem = el.setCustomPoem.value;
    saveSettings();
  });

  el.setCustomMeaning.addEventListener('input', () => {
    settings.customMeaning = el.setCustomMeaning.value;
    saveSettings();
  });

  el.btnResetWeights.addEventListener('click', () => {
    AudioEngine.playUiTick();
    settings.weights = buildDefaultWeights();
    saveSettings();
    renderWeightSliders();
  });

  el.btnResetAll.addEventListener('click', () => {
    AudioEngine.playUiTick();
    settings = buildDefaultSettings();
    saveSettings();
    syncSettingsUI();
  });

  // Debug quick triggers & audio testers
  el.btnDebugShake.addEventListener('click', () => {
    triggerSimulatedShakeDraw();
  });

  el.btnDebugRattle.addEventListener('click', () => {
    AudioEngine.ensureContext();
    AudioEngine.playRattleBurst(0.95);
  });

  el.btnDebugRiser.addEventListener('click', () => {
    AudioEngine.ensureContext();
    AudioEngine.playFocusRiser(1.1);
  });

  el.btnDebugGold.addEventListener('click', () => {
    AudioEngine.ensureContext();
    AudioEngine.playRevealChord('大吉');
  });

  // Initial hydrate
  applySettingsToRuntime();
  refreshHistoryUI();
  syncSettingsUI();
  // Native bridge hook (喵步同行 WebView)
  global.__omikujiDraw = function () { triggerSimulatedShakeDraw(); };
  global.__omikujiSetTheme = function (dark) { document.documentElement.setAttribute('data-theme', dark ? 'dark' : 'light'); };
  // Native shake / theme bridges
  global.__omikujiSetNativeShake = function (on) { nativeShakeMode = !!on; };
  global.__omikujiShake = function () { addShakeEnergy(0.55, 0.25, 0.12); };
})(window);
