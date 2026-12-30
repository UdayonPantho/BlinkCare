(() => {
  const STAGES = [
    {
      type: 'SLOW_BLINKS',
      stepNumber: 1,
      title: 'Slow Blinks',
      shortLabel: 'Slow',
      durationSeconds: 15,
      reps: 5,
      instruction: 'Close your eyes gently, pause for 2 seconds, then open. Repeat 5 times.'
    },
    {
      type: 'SQUEEZE_BLINKS',
      stepNumber: 2,
      title: 'Squeeze Blinks',
      shortLabel: 'Squeeze',
      durationSeconds: 15,
      reps: 4,
      instruction: 'Close, lightly squeeze your lids for 2 seconds, then relax and open. Repeat 3–5 times without pressing hard.'
    },
    {
      type: 'FAR_FOCUS',
      stepNumber: 3,
      title: 'Far Focus',
      shortLabel: '20 ft',
      durationSeconds: 20,
      reps: 1,
      instruction: 'Look at something about 20 feet (6 m) away and blink naturally.'
    },
    {
      type: 'EYE_CIRCLES',
      stepNumber: 4,
      title: 'Eye Circles',
      shortLabel: 'Circles',
      durationSeconds: 10,
      reps: 2,
      instruction: 'With your head still, slowly circle your eyes once clockwise, then once counter-clockwise.'
    }
  ];

  const TOTAL_BREAK_SECONDS = 60;
  const CIRCUMFERENCE = 2 * Math.PI * 84; // 527.78

  let appState = null;
  let pendingPauseReason = null;
  let audioCtx = null;

  const webcamMonitor = new window.DesktopWebcamMonitor(document.getElementById('hiddenWebcam'));

  // Gentle Web Audio chimes (soft harmonic bell, zero external audio assets needed)
  function playGentleChime(type = 'break') {
    try {
      if (!audioCtx) audioCtx = new (window.AudioContext || window.webkitAudioContext)();
      if (audioCtx.state === 'suspended') audioCtx.resume();
      const now = audioCtx.currentTime;
      const notes = type === 'distance' ? [440, 392] : [523.25, 659.25];
      notes.forEach((freq, idx) => {
        const osc = audioCtx.createOscillator();
        const gain = audioCtx.createGain();
        osc.type = 'sine';
        osc.frequency.setValueAtTime(freq, now + idx * 0.16);
        gain.gain.setValueAtTime(0.001, now + idx * 0.16);
        gain.gain.exponentialRampToValueAtTime(0.12, now + idx * 0.16 + 0.04);
        gain.gain.exponentialRampToValueAtTime(0.0008, now + idx * 0.16 + 0.48);
        osc.connect(gain);
        gain.connect(audioCtx.destination);
        osc.start(now + idx * 0.16);
        osc.stop(now + idx * 0.16 + 0.5);
      });
    } catch (_) {}
  }

  function showToast(msg) {
    const el = document.getElementById('toast');
    el.textContent = msg;
    el.classList.remove('hidden');
    clearTimeout(showToast._t);
    showToast._t = setTimeout(() => el.classList.add('hidden'), 2600);
  }

  function formatMmSs(sec) {
    const c = Math.max(0, Math.floor(sec || 0));
    const m = Math.floor(c / 60);
    const s = c % 60;
    return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
  }

  function formatHoursMin(sec) {
    const c = Math.max(0, Math.floor(sec || 0));
    const h = Math.floor(c / 3600);
    const m = Math.floor((c % 3600) / 60);
    if (h > 0) return `${h}h ${m}m`;
    if (m > 0) return `${m}m`;
    return `${c}s`;
  }

  // Tab navigation
  document.querySelectorAll('.nav-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      const target = btn.dataset.tab;
      document.querySelectorAll('.nav-btn').forEach((b) => b.classList.toggle('active', b === btn));
      document.querySelectorAll('.tab-panel').forEach((p) => {
        p.classList.toggle('active', p.id === `tab-${target}`);
      });
    });
  });

  // Render full state
  function renderState(state) {
    appState = state;
    const { settings, stats, monitor } = state;

    document.documentElement.setAttribute('data-theme', settings.theme === 'light' ? 'light' : 'dark');
    webcamMonitor.syncState(settings, monitor.status);

    // Home header & status pill
    document.getElementById('homeSubtitle').textContent =
      `Every ${settings.intervalMinutes} min · Keep ${settings.minDistanceInches}+ in away`;

    const pill = document.getElementById('statusPill');
    const pillLabel = document.getElementById('statusLabel');
    pill.className = 'status-pill';
    if (monitor.status === 'PAUSED_MANUAL') {
      pill.classList.add('paused');
      pillLabel.textContent = monitor.pauseReason && monitor.pauseReason !== 'MANUAL' ? monitor.pauseReason : 'Paused';
    } else if (monitor.status === 'PAUSED_IDLE') {
      pill.classList.add('paused');
      pillLabel.textContent = 'Idle';
    } else if (monitor.status === 'REMINDER_DUE') {
      pill.classList.add('due');
      pillLabel.textContent = 'Blink Due';
    } else if (monitor.status === 'EXERCISE_IN_PROGRESS') {
      pillLabel.textContent = 'On Break';
    } else {
      pillLabel.textContent = 'Tracking';
    }

    // Pause banner
    const pauseBanner = document.getElementById('pauseBanner');
    if (monitor.status === 'PAUSED_MANUAL') {
      pauseBanner.classList.remove('hidden');
      const reasonLabels = { MEETING: 'Meeting', GAMING: 'Gaming', PRESENTATION: 'Presentation' };
      const label = reasonLabels[monitor.pauseReason];
      document.getElementById('pauseBannerTitle').textContent = label ? `Paused for ${label}` : 'Reminders Paused';
      document.getElementById('pauseBannerSub').textContent =
        monitor.pauseRemainingSeconds > 0
          ? `Auto-resumes in ${formatHoursMin(monitor.pauseRemainingSeconds)}`
          : 'Paused until you click Resume';
    } else {
      pauseBanner.classList.add('hidden');
    }

    document.getElementById('autoResetBanner').classList.toggle('hidden', !monitor.lastAutoResetNotice);

    // Countdown dial
    document.getElementById('dialTime').textContent = formatMmSs(monitor.remainingSeconds);
    document.getElementById('dialSub').textContent =
      monitor.status === 'REMINDER_DUE'
        ? 'Time to blink 👀'
        : monitor.snoozeRemainingSeconds > 0
          ? 'Snoozed reminder'
          : `Active ${formatMmSs(monitor.elapsedActiveSeconds)} / ${formatMmSs(monitor.targetSeconds)}`;

    const circle = document.getElementById('dialProgressCircle');
    circle.style.strokeDashoffset = String(CIRCUMFERENCE * (1 - monitor.progressFraction));
    circle.style.stroke = monitor.status === 'REMINDER_DUE' ? 'var(--amber)' : 'var(--primary)';

    document.getElementById('togglePauseBtn').textContent =
      monitor.status === 'PAUSED_MANUAL' ? 'Resume' : 'Pause';
    document.getElementById('idleHint').textContent =
      `Counts active PC time only · auto-resets after ${settings.longIdleResetMinutes}m idle or locked.`;

    // Quick pause chips active highlight
    document.querySelectorAll('.pause-mode-chip').forEach((chip) => {
      const selected =
        monitor.status === 'PAUSED_MANUAL' && monitor.pauseReason === chip.dataset.reason;
      chip.classList.toggle('selected', selected);
    });

    // 20-Inch Viewing Distance Card
    const dist = monitor.distanceState;
    const distCard = document.getElementById('distanceCard');
    const distTitle = document.getElementById('distTitle');
    const distDetail = document.getElementById('distDetail');
    const gaugeWrap = document.getElementById('distGaugeWrap');
    const gaugeFill = document.getElementById('distGaugeFill');

    distCard.classList.toggle('danger', Boolean(dist.isTooClose));
    distTitle.classList.toggle('too-close', Boolean(dist.isTooClose));

    if (!settings.distanceMonitorEnabled) {
      distTitle.textContent = 'Distance Guard Off';
      distDetail.textContent = 'Turn on in Settings to monitor viewing distance';
      gaugeWrap.classList.add('hidden');
    } else if (dist.isSnoozed) {
      distTitle.textContent = 'Distance Alerts Snoozed';
      distDetail.textContent = 'Snoozed for 10 minutes';
      gaugeWrap.classList.add('hidden');
    } else if (dist.isTooClose && dist.currentDistanceInches != null) {
      distTitle.textContent = `Too Close · ${Math.round(dist.currentDistanceInches)}" (< ${settings.minDistanceInches}")`;
      distDetail.textContent = `Move back to ${settings.minDistanceInches}+ in (~50 cm) · reminds every 12s`;
    } else if (dist.currentDistanceInches != null) {
      distTitle.textContent = `Safe Distance · ${Math.round(dist.currentDistanceInches)}" ✓`;
      distDetail.textContent = `Checks every ${settings.distanceCheckIntervalSeconds}s on-device · Goal: ≥ ${settings.minDistanceInches}"`;
    } else {
      distTitle.textContent = `Monitoring ${settings.minDistanceInches}"+ Distance`;
      distDetail.textContent = dist.statusDetail || 'Looking for face in webcam view...';
    }

    if (settings.distanceMonitorEnabled && dist.currentDistanceInches != null) {
      gaugeWrap.classList.remove('hidden');
      const pct = Math.min(100, Math.max(6, (dist.currentDistanceInches / 36) * 100));
      gaugeFill.style.width = `${pct}%`;
      gaugeFill.classList.toggle('too-close', Boolean(dist.isTooClose));
      document.getElementById('distTargetLabel').textContent = `Target: ${settings.minDistanceInches}"+`;
    }

    // Home CTA & today metrics
    document.getElementById('breakCtaTitle').textContent =
      monitor.status === 'REMINDER_DUE' ? 'Time to blink 👀 · Start 60s Break' : '60-Second BlinkCare Break';
    document.getElementById('homeTodaySessions').textContent = `${stats.todaySessions}/${settings.dailyGoalSessions}`;
    document.getElementById('homeStreak').textContent = `${stats.currentStreakDays}d`;
    document.getElementById('homeBestStreak').textContent = `best ${stats.bestStreakDays}d`;
    document.getElementById('homeScreenTime').textContent = formatHoursMin(stats.todayScreenOnSeconds);

    // Stats tab
    document.getElementById('statsCurrentStreak').textContent =
      `${stats.currentStreakDays} ${stats.currentStreakDays === 1 ? 'day' : 'days'}`;
    document.getElementById('statsBestStreak').textContent =
      `${stats.bestStreakDays} ${stats.bestStreakDays === 1 ? 'day' : 'days'}`;
    document.getElementById('statsTodaySessions').textContent = `${stats.todaySessions}/${settings.dailyGoalSessions}`;
    document.getElementById('statsTodayBlinks').textContent = String(stats.todayBlinks);
    document.getElementById('statsTodayScreen').textContent = formatHoursMin(stats.todayScreenOnSeconds);
    document.getElementById('statsGoalLabel').textContent = `Goal: ${settings.dailyGoalSessions} / day`;

    renderWeeklyChart(stats.last7Days, settings.dailyGoalSessions);
    renderRecentSessions(stats.recentSessions);
    renderSettingsValues(settings);
  }

  function renderWeeklyChart(days, goal) {
    const container = document.getElementById('weeklyChart');
    const maxVal = Math.max(goal, 4, ...days.map((d) => d.sessions));
    const dayNames = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];
    container.innerHTML = '';

    days.forEach((d, idx) => {
      const [y, m, day] = d.dateIso.split('-').map(Number);
      const dayLabel = dayNames[new Date(y, m - 1, day).getDay()] || '';
      const pct = d.sessions > 0 ? Math.max(10, Math.round((d.sessions / maxVal) * 100)) : 0;
      const col = document.createElement('div');
      col.className = 'bar-col';
      col.innerHTML = `
        <div class="bar-track">
          <div class="bar-fill ${idx === days.length - 1 ? 'today' : ''}" style="height:${pct}%;"></div>
        </div>
        <div class="bar-count">${d.sessions}</div>
        <div class="bar-day">${dayLabel}</div>
      `;
      container.appendChild(col);
    });
  }

  function renderRecentSessions(records) {
    const container = document.getElementById('recentSessionsList');
    if (!records || records.length === 0) {
      container.innerHTML =
        '<div class="subtitle">No blink breaks completed yet. Complete your first 60-second break to start your streak!</div>';
      return;
    }
    container.innerHTML = '';
    records.slice(0, 8).forEach((rec) => {
      const dt = new Date(rec.timestampMillis);
      const when = dt.toLocaleString(undefined, {
        month: 'short',
        day: 'numeric',
        hour: 'numeric',
        minute: '2-digit'
      });
      const row = document.createElement('div');
      row.className = 'session-item';
      row.innerHTML = `
        <div><strong>${rec.blinksCompleted} blinks</strong> · <span style="color:var(--muted);">${rec.source}</span></div>
        <div style="color:var(--muted);font-size:12px;">${when}</div>
      `;
      container.appendChild(row);
    });
  }

  function renderSettingsValues(s) {
    document.getElementById('intervalSlider').value = s.intervalMinutes;
    document.getElementById('intervalValLabel').textContent = `${s.intervalMinutes} min`;
    document.querySelectorAll('#intervalChips .chip').forEach((c) => {
      c.classList.toggle('selected', Number(c.dataset.interval) === s.intervalMinutes);
    });

    document.getElementById('distEnabledToggle').checked = Boolean(s.distanceMonitorEnabled);
    document.getElementById('minDistSlider').value = s.minDistanceInches;
    document.getElementById('minDistLabel').textContent = `${s.minDistanceInches}"`;
    document.querySelectorAll('#minDistChips .chip').forEach((c) => {
      c.classList.toggle('selected', Number(c.dataset.dist) === s.minDistanceInches);
    });
    document.querySelectorAll('#distFreqChips .chip').forEach((c) => {
      c.classList.toggle('selected', Number(c.dataset.freq) === s.distanceCheckIntervalSeconds);
    });
    document.getElementById('calibOffsetSlider').value = s.distanceCalibrationOffsetInches;
    document.getElementById('calibOffsetLabel').textContent =
      s.distanceCalibrationOffsetInches > 0
        ? `+${s.distanceCalibrationOffsetInches}"`
        : `${s.distanceCalibrationOffsetInches}"`;
    document.getElementById('releaseCamToggle').checked = Boolean(s.releaseWebcamBetweenChecks);

    document.getElementById('autoOpenToggle').checked = Boolean(s.autoOpenOnReminder);
    document.getElementById('soundToggle').checked = Boolean(s.soundEnabled);

    document.getElementById('dailyGoalSlider').value = s.dailyGoalSessions;
    document.getElementById('dailyGoalLabel').textContent = `${s.dailyGoalSessions} / day`;

    document.getElementById('resetIdleToggle').checked = Boolean(s.resetOnLongIdle);
    document.getElementById('idleResetSub').textContent = `Resets after ${s.longIdleResetMinutes}+ min away from your PC`;
    document.querySelectorAll('#idleResetChips .chip').forEach((c) => {
      c.classList.toggle('selected', Number(c.dataset.idle) === s.longIdleResetMinutes);
    });

    document.getElementById('autoStartToggle').checked = Boolean(s.autoStartOnLogin);
    document.getElementById('darkModeToggle').checked = s.theme !== 'light';
  }

  // Prompt Overlay Animation
  let promptRaf = null;
  function openPromptOverlay(intervalMinutes, playChime) {
    if (!document.getElementById('exerciseOverlay').classList.contains('hidden')) return;
    document.getElementById('promptSub').textContent =
      `You've used your computer for ${intervalMinutes} minutes. Take a quick 60-second BlinkCare break to refresh your eyes.`;
    document.getElementById('promptOverlay').classList.remove('hidden');
    if (playChime) playGentleChime('break');

    const canvas = document.getElementById('promptEyeCanvas');
    const startMs = performance.now();
    cancelAnimationFrame(promptRaf);
    function loop(now) {
      if (document.getElementById('promptOverlay').classList.contains('hidden')) return;
      const t = ((now - startMs) % 2600) / 2600;
      let openness = 1;
      if (t > 0.72 && t < 0.84) openness = 1 - (t - 0.72) / 0.12;
      else if (t >= 0.84 && t < 0.90) openness = 0;
      else if (t >= 0.90) openness = (t - 0.90) / 0.10;
      window.drawBlinkEye(canvas, { openness });
      promptRaf = requestAnimationFrame(loop);
    }
    promptRaf = requestAnimationFrame(loop);
  }

  function closePromptOverlay() {
    document.getElementById('promptOverlay').classList.add('hidden');
    cancelAnimationFrame(promptRaf);
  }

  // 60-Second 4-Stage Guided Break Controller
  let exState = {
    active: false,
    paused: false,
    done: false,
    stageIndex: 0,
    stageElapsedMs: 0,
    lastFrameMs: 0,
    rafId: null
  };

  function startGuidedBreak() {
    closePromptOverlay();
    window.blinkCare.exerciseStarted();
    exState = {
      active: true,
      paused: false,
      done: false,
      stageIndex: 0,
      stageElapsedMs: 0,
      lastFrameMs: performance.now(),
      rafId: null
    };
    document.getElementById('exerciseOverlay').classList.remove('hidden');
    document.getElementById('exerciseActiveBody').classList.remove('hidden');
    document.getElementById('exerciseActiveControls').classList.remove('hidden');
    document.getElementById('exerciseDoneBody').classList.add('hidden');
    document.getElementById('exerciseDoneBtn').classList.add('hidden');
    document.getElementById('exercisePauseBtn').textContent = 'Pause';
    renderStagePills();
    cancelAnimationFrame(exState.rafId);
    exState.rafId = requestAnimationFrame(exerciseLoop);
  }

  function renderStagePills() {
    const container = document.getElementById('stagePills');
    container.innerHTML = '';
    STAGES.forEach((s, idx) => {
      const div = document.createElement('div');
      div.className = 'stage-pill';
      if (idx === exState.stageIndex && !exState.done) div.classList.add('current');
      else if (idx < exState.stageIndex || exState.done) div.classList.add('done');
      div.innerHTML = `${s.stepNumber}. ${s.shortLabel}<div style="font-size:10px;opacity:0.8;">${s.durationSeconds}s</div>`;
      container.appendChild(div);
    });
  }

  function completeGuidedBreak() {
    if (exState.done) return;
    exState.done = true;
    cancelAnimationFrame(exState.rafId);
    renderStagePills();
    document.getElementById('exerciseActiveBody').classList.add('hidden');
    document.getElementById('exerciseActiveControls').classList.add('hidden');
    document.getElementById('exerciseDoneBody').classList.remove('hidden');
    document.getElementById('exerciseDoneBtn').classList.remove('hidden');
    document.getElementById('exerciseTotalLeft').textContent = 'Completed';
    if (appState?.settings?.soundEnabled) playGentleChime('break');
    window.blinkCare.exerciseFinished(true, 9);
  }

  function closeGuidedBreak() {
    cancelAnimationFrame(exState.rafId);
    const wasDone = exState.done;
    exState.active = false;
    document.getElementById('exerciseOverlay').classList.add('hidden');
    if (!wasDone) {
      window.blinkCare.exerciseFinished(false, 0);
    }
  }

  function exerciseLoop(now) {
    if (!exState.active || exState.done) return;
    const dt = exState.paused ? 0 : Math.min(100, now - exState.lastFrameMs);
    exState.lastFrameMs = now;
    exState.stageElapsedMs += dt;

    const stage = STAGES[exState.stageIndex];
    const stageDurMs = stage.durationSeconds * 1000;

    if (exState.stageElapsedMs >= stageDurMs) {
      if (exState.stageIndex < STAGES.length - 1) {
        exState.stageIndex++;
        exState.stageElapsedMs = 0;
        renderStagePills();
      } else {
        completeGuidedBreak();
        return;
      }
    }

    const curStage = STAGES[exState.stageIndex];
    const priorSec = STAGES.slice(0, exState.stageIndex).reduce((a, s) => a + s.durationSeconds, 0);
    const stageSec = exState.stageElapsedMs / 1000;
    const totalElapsed = Math.min(TOTAL_BREAK_SECONDS, priorSec + stageSec);
    const totalLeft = Math.max(0, Math.ceil(TOTAL_BREAK_SECONDS - totalElapsed));
    const stageLeft = Math.max(0, Math.ceil(curStage.durationSeconds - stageSec));

    document.getElementById('exerciseTotalLeft').textContent = `${totalLeft}s remaining`;
    document.getElementById('stageTitle').textContent = `${curStage.stepNumber}. ${curStage.title}`;
    document.getElementById('stageInstructionCard').textContent = curStage.instruction;
    document.getElementById('exerciseProgressFill').style.width = `${(totalElapsed / TOTAL_BREAK_SECONDS) * 100}%`;
    document.getElementById('exerciseNextBtn').textContent =
      exState.stageIndex < STAGES.length - 1 ? 'Next Step' : 'Finish';

    const drawOpts = { openness: 1, squeezeAmount: 0, gazeX: 0, gazeY: 0, showOrbitGuide: false, showHorizonRings: false, horizonPulse: 0 };
    let cue = '';
    let repBadge = '';

    if (curStage.type === 'SLOW_BLINKS') {
      // 5 reps * 3.0s each: close 0.45s, hold closed 2.0s, open 0.55s
      const repIdx = Math.min(5, Math.floor(stageSec / 3.0) + 1);
      const t = stageSec % 3.0;
      repBadge = `Rep ${repIdx} of 5 · ${stageLeft}s`;
      if (t < 0.45) {
        drawOpts.openness = 1 - t / 0.45;
        cue = 'Close your eyes gently...';
      } else if (t < 2.45) {
        drawOpts.openness = 0;
        cue = t < 1.45 ? 'Pause closed · 2 seconds' : 'Pause closed · 1 second';
      } else {
        drawOpts.openness = (t - 2.45) / 0.55;
        cue = 'Open slowly & relax';
      }
    } else if (curStage.type === 'SQUEEZE_BLINKS') {
      // 4 reps * 3.75s each: close 0.45s, light squeeze 2.0s, relax & open 1.3s
      const repIdx = Math.min(4, Math.floor(stageSec / 3.75) + 1);
      const t = stageSec % 3.75;
      repBadge = `Rep ${repIdx} of 4 · ${stageLeft}s`;
      if (t < 0.45) {
        drawOpts.openness = 1 - t / 0.45;
        cue = 'Close your eyelids...';
      } else if (t < 2.45) {
        drawOpts.openness = 0;
        drawOpts.squeezeAmount = Math.min(1, (t - 0.45) / 0.35);
        cue = 'Lightly squeeze lids · 2s (gentle!)';
      } else if (t < 3.1) {
        drawOpts.openness = (t - 2.45) / 0.65;
        drawOpts.squeezeAmount = Math.max(0, 1 - (t - 2.45) / 0.3);
        cue = 'Relax & open softly';
      } else {
        drawOpts.openness = 1;
        cue = 'Relax & open softly';
      }
    } else if (curStage.type === 'FAR_FOCUS') {
      repBadge = `${stageLeft}s left`;
      cue = 'Look ~20 feet (6 m) away & blink naturally';
      drawOpts.showHorizonRings = true;
      drawOpts.horizonPulse = (stageSec % 2.6) / 2.6;
      const blinkT = stageSec % 4.0;
      if (blinkT > 3.6 && blinkT < 3.8) drawOpts.openness = 1 - ((blinkT - 3.6) / 0.2) * 0.85;
      else if (blinkT >= 3.8) drawOpts.openness = 0.15 + ((blinkT - 3.8) / 0.2) * 0.85;
    } else if (curStage.type === 'EYE_CIRCLES') {
      drawOpts.showOrbitGuide = true;
      if (stageSec < 5.0) {
        const angle = -Math.PI / 2 + (stageSec / 5.0) * Math.PI * 2;
        drawOpts.gazeX = Math.cos(angle);
        drawOpts.gazeY = Math.sin(angle);
        repBadge = `Clockwise · ${stageLeft}s`;
        cue = 'Keep head still · Circle eyes clockwise';
      } else {
        const angle = -Math.PI / 2 - ((stageSec - 5.0) / 5.0) * Math.PI * 2;
        drawOpts.gazeX = Math.cos(angle);
        drawOpts.gazeY = Math.sin(angle);
        repBadge = `Counter-clockwise · ${stageLeft}s`;
        cue = 'Keep head still · Circle counter-clockwise';
      }
    }

    document.getElementById('stageRepBadge').textContent = repBadge;
    document.getElementById('stageCue').textContent = exState.paused ? 'Paused · click Resume when ready' : cue;
    window.drawBlinkEye(document.getElementById('exerciseEyeCanvas'), drawOpts);

    exState.rafId = requestAnimationFrame(exerciseLoop);
  }

  // Event listeners
  document.getElementById('togglePauseBtn').addEventListener('click', () => window.blinkCare.togglePause());
  document.getElementById('resumeBannerBtn').addEventListener('click', () => window.blinkCare.resumeTracking());
  document.getElementById('resetTimerBtn').addEventListener('click', () => window.blinkCare.resetTimer());
  document.getElementById('startBreakCard').addEventListener('click', startGuidedBreak);
  document.getElementById('checkDistBtn').addEventListener('click', () => {
    webcamMonitor.sampleOnce();
    showToast('Checking viewing distance...');
  });

  async function runCalibration() {
    showToast('Hold still at 20 inches (~50 cm)...');
    const focalPx = await webcamMonitor.calibrateAt20Inches();
    if (focalPx) {
      await window.blinkCare.updateSettings({
        customFocalLengthPx: focalPx,
        distanceCalibrationOffsetInches: 0
      });
      showToast('Calibrated to 20 inches ✓');
    } else {
      showToast('Could not detect face — look at webcam and try again');
    }
  }
  document.getElementById('calibrate20Btn').addEventListener('click', runCalibration);
  document.getElementById('settingsCalibrateBtn').addEventListener('click', runCalibration);
  document.getElementById('resetCalibBtn').addEventListener('click', async () => {
    await window.blinkCare.updateSettings({ customFocalLengthPx: null, distanceCalibrationOffsetInches: 0 });
    showToast('Webcam calibration reset');
  });

  // Quick Pause Modes modal
  document.querySelectorAll('.pause-mode-chip').forEach((chip) => {
    chip.addEventListener('click', () => {
      const reason = chip.dataset.reason;
      if (appState?.monitor?.status === 'PAUSED_MANUAL' && appState?.monitor?.pauseReason === reason) {
        window.blinkCare.resumeTracking();
        return;
      }
      pendingPauseReason = reason;
      const titles = { MEETING: 'Meeting', GAMING: 'Gaming', PRESENTATION: 'Presentation' };
      document.getElementById('pauseModalTitle').textContent = `Pause for ${titles[reason] || 'Break'}`;
      document.getElementById('pauseModal').classList.remove('hidden');
    });
  });

  document.querySelectorAll('.pause-dur-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      const sec = Number(btn.dataset.sec);
      window.blinkCare.pauseForMode(pendingPauseReason || 'MANUAL', sec > 0 ? sec : null);
      document.getElementById('pauseModal').classList.add('hidden');
    });
  });
  document.getElementById('pauseModalCancel').addEventListener('click', () => {
    document.getElementById('pauseModal').classList.add('hidden');
  });

  // Prompt & Exercise overlay buttons
  document.getElementById('promptStartBtn').addEventListener('click', startGuidedBreak);
  document.getElementById('promptSnoozeBtn').addEventListener('click', () => {
    closePromptOverlay();
    window.blinkCare.snoozeReminder();
  });
  document.getElementById('promptSkipBtn').addEventListener('click', () => {
    closePromptOverlay();
    window.blinkCare.skipReminder();
  });
  document.getElementById('exerciseCloseBtn').addEventListener('click', closeGuidedBreak);
  document.getElementById('exerciseDoneBtn').addEventListener('click', closeGuidedBreak);
  document.getElementById('exercisePauseBtn').addEventListener('click', () => {
    exState.paused = !exState.paused;
    exState.lastFrameMs = performance.now();
    document.getElementById('exercisePauseBtn').textContent = exState.paused ? 'Resume' : 'Pause';
  });
  document.getElementById('exerciseNextBtn').addEventListener('click', () => {
    if (exState.stageIndex < STAGES.length - 1) {
      exState.stageIndex++;
      exState.stageElapsedMs = 0;
      renderStagePills();
    } else {
      completeGuidedBreak();
    }
  });

  // Settings listeners
  document.getElementById('intervalSlider').addEventListener('input', (e) => {
    window.blinkCare.updateSettings({ intervalMinutes: Number(e.target.value) });
  });
  document.querySelectorAll('#intervalChips .chip').forEach((c) => {
    c.addEventListener('click', () => window.blinkCare.updateSettings({ intervalMinutes: Number(c.dataset.interval) }));
  });
  document.getElementById('distEnabledToggle').addEventListener('change', (e) => {
    window.blinkCare.updateSettings({ distanceMonitorEnabled: e.target.checked });
  });
  document.getElementById('minDistSlider').addEventListener('input', (e) => {
    window.blinkCare.updateSettings({ minDistanceInches: Number(e.target.value) });
  });
  document.querySelectorAll('#minDistChips .chip').forEach((c) => {
    c.addEventListener('click', () => window.blinkCare.updateSettings({ minDistanceInches: Number(c.dataset.dist) }));
  });
  document.querySelectorAll('#distFreqChips .chip').forEach((c) => {
    c.addEventListener('click', () =>
      window.blinkCare.updateSettings({ distanceCheckIntervalSeconds: Number(c.dataset.freq) })
    );
  });
  document.getElementById('calibOffsetSlider').addEventListener('input', (e) => {
    window.blinkCare.updateSettings({ distanceCalibrationOffsetInches: Number(e.target.value) });
  });
  document.getElementById('releaseCamToggle').addEventListener('change', (e) => {
    window.blinkCare.updateSettings({ releaseWebcamBetweenChecks: e.target.checked });
  });
  document.getElementById('autoOpenToggle').addEventListener('change', (e) => {
    window.blinkCare.updateSettings({ autoOpenOnReminder: e.target.checked });
  });
  document.getElementById('soundToggle').addEventListener('change', (e) => {
    window.blinkCare.updateSettings({ soundEnabled: e.target.checked });
  });
  document.getElementById('testAutoOpen5sBtn').addEventListener('click', () => {
    window.blinkCare.testAutoOpen5s();
  });
  document.getElementById('testPromptNowBtn').addEventListener('click', () => {
    window.blinkCare.testReminderNow();
  });
  document.getElementById('dailyGoalSlider').addEventListener('input', (e) => {
    window.blinkCare.updateSettings({ dailyGoalSessions: Number(e.target.value) });
  });
  document.getElementById('resetIdleToggle').addEventListener('change', (e) => {
    window.blinkCare.updateSettings({ resetOnLongIdle: e.target.checked });
  });
  document.querySelectorAll('#idleResetChips .chip').forEach((c) => {
    c.addEventListener('click', () => window.blinkCare.updateSettings({ longIdleResetMinutes: Number(c.dataset.idle) }));
  });
  document.getElementById('autoStartToggle').addEventListener('change', (e) => {
    window.blinkCare.updateSettings({ autoStartOnLogin: e.target.checked });
  });
  document.getElementById('darkModeToggle').addEventListener('change', (e) => {
    window.blinkCare.updateSettings({ theme: e.target.checked ? 'dark' : 'light' });
  });

  // Main process IPC subscriptions
  window.blinkCare.onStateUpdate(renderState);
  window.blinkCare.onOpenPrompt(({ intervalMinutes, playChime }) => {
    openPromptOverlay(intervalMinutes, playChime);
  });
  window.blinkCare.onOpenExercise(startGuidedBreak);
  window.blinkCare.onPlayDistanceChime(() => playGentleChime('distance'));

  // Initial load
  window.blinkCare.getState().then(renderState);
})();
