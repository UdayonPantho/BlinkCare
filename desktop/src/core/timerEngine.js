const PAUSE_REASONS = {
  NONE: '',
  MANUAL: 'Paused',
  MEETING: 'Meeting',
  GAMING: 'Gaming',
  PRESENTATION: 'Presentation'
};

/**
 * Deterministic active computer-use timer engine.
 * Tracks only active screen time, auto-pauses when idle or screen-locked,
 * auto-resets after a configured away break, and supports timed pause modes
 * (Meeting, Gaming, Presentation), Snooze 5 min, and Skip.
 */
class DesktopTimerEngine {
  constructor(initialNowMs = 0) {
    this.isActiveUser = true;
    this.isScreenLocked = false;
    this.isManuallyPaused = false;
    this.pauseReason = 'NONE';
    this.isExerciseActive = false;
    this.reminderDue = false;
    this.elapsedActiveMillis = 0;

    this.lastTickMs = initialNowMs;
    this.awaySinceMs = null;
    this.snoozeUntilMs = null;
    this.pauseUntilMs = null;
  }

  get elapsedActiveSeconds() {
    return Math.floor(this.elapsedActiveMillis / 1000);
  }

  setAwayState({ isIdle, isLocked }, nowMs, resetOnLongAway, longAwayThresholdMs) {
    const wasAway = !this.isActiveUser || this.isScreenLocked;
    const delta = this._accumulateElapsed(nowMs);

    this.isActiveUser = !isIdle;
    this.isScreenLocked = Boolean(isLocked);
    const isNowAway = !this.isActiveUser || this.isScreenLocked;

    let wasAutoReset = false;
    if (!wasAway && isNowAway) {
      this.awaySinceMs = nowMs;
    } else if (wasAway && !isNowAway) {
      const awayDuration = this.awaySinceMs != null ? Math.max(0, nowMs - this.awaySinceMs) : 0;
      this.awaySinceMs = null;
      this._expirePauseIfElapsed(nowMs);
      if (resetOnLongAway && awayDuration >= longAwayThresholdMs && this.elapsedActiveMillis > 0) {
        this.elapsedActiveMillis = 0;
        this.reminderDue = false;
        this.snoozeUntilMs = null;
        wasAutoReset = true;
      }
    }

    this.lastTickMs = nowMs;
    return { deltaActiveSeconds: delta, wasAutoReset };
  }

  setManualPause(paused, nowMs, reason = 'MANUAL', durationSeconds = null) {
    const delta = this._accumulateElapsed(nowMs);
    if (paused) {
      this.isManuallyPaused = true;
      this.pauseReason = reason === 'NONE' ? 'MANUAL' : reason;
      this.pauseUntilMs = durationSeconds && durationSeconds > 0 ? nowMs + durationSeconds * 1000 : null;
      this.reminderDue = false;
      this.snoozeUntilMs = null;
    } else {
      this.isManuallyPaused = false;
      this.pauseReason = 'NONE';
      this.pauseUntilMs = null;
    }
    this.lastTickMs = nowMs;
    return delta;
  }

  setExerciseActive(active, nowMs) {
    const delta = this._accumulateElapsed(nowMs);
    this.isExerciseActive = Boolean(active);
    if (this.isExerciseActive) {
      this.reminderDue = false;
      this.snoozeUntilMs = null;
    }
    this.lastTickMs = nowMs;
    return delta;
  }

  snooze(nowMs, snoozeDurationSeconds = 300) {
    this.reminderDue = false;
    this.snoozeUntilMs = nowMs + snoozeDurationSeconds * 1000;
    this.lastTickMs = nowMs;
  }

  skipReminder(nowMs) {
    this.resetTimer(nowMs);
  }

  resetTimer(nowMs) {
    this.elapsedActiveMillis = 0;
    this.reminderDue = false;
    this.snoozeUntilMs = null;
    this.lastTickMs = nowMs;
  }

  snoozeRemainingSeconds(nowMs) {
    if (this.snoozeUntilMs == null) return 0;
    const remMs = Math.max(0, this.snoozeUntilMs - nowMs);
    return Math.ceil(remMs / 1000);
  }

  pauseRemainingSeconds(nowMs) {
    if (!this.isManuallyPaused || this.pauseUntilMs == null) return 0;
    const remMs = Math.max(0, this.pauseUntilMs - nowMs);
    return Math.ceil(remMs / 1000);
  }

  currentStatus(isRunning = true) {
    if (!isRunning) return 'STOPPED';
    if (this.isExerciseActive) return 'EXERCISE_IN_PROGRESS';
    if (this.reminderDue) return 'REMINDER_DUE';
    if (this.isManuallyPaused) return 'PAUSED_MANUAL';
    if (this.isScreenLocked || !this.isActiveUser) return 'PAUSED_IDLE';
    return 'ACTIVE';
  }

  tick(nowMs, targetIntervalSeconds) {
    const targetMillis = Math.max(1, targetIntervalSeconds) * 1000;
    this._expirePauseIfElapsed(nowMs);
    const deltaSeconds = this._accumulateElapsed(nowMs);

    if (!this._isCountingActive()) {
      return { deltaActiveSeconds: deltaSeconds, reminderTriggered: false };
    }

    if (this.snoozeUntilMs != null) {
      if (nowMs >= this.snoozeUntilMs) {
        this.snoozeUntilMs = null;
        this.reminderDue = true;
        return { deltaActiveSeconds: deltaSeconds, reminderTriggered: true };
      }
      return { deltaActiveSeconds: deltaSeconds, reminderTriggered: false };
    }

    if (!this.reminderDue && this.elapsedActiveMillis >= targetMillis) {
      this.reminderDue = true;
      return { deltaActiveSeconds: deltaSeconds, reminderTriggered: true };
    }

    return { deltaActiveSeconds: deltaSeconds, reminderTriggered: false };
  }

  _expirePauseIfElapsed(nowMs) {
    if (this.isManuallyPaused && this.pauseUntilMs != null && nowMs >= this.pauseUntilMs) {
      this.isManuallyPaused = false;
      this.pauseReason = 'NONE';
      this.pauseUntilMs = null;
      this.lastTickMs = nowMs;
    }
  }

  _isCountingActive() {
    return this.isActiveUser && !this.isScreenLocked && !this.isManuallyPaused && !this.isExerciseActive;
  }

  _accumulateElapsed(nowMs) {
    const prevWhole = Math.floor(this.elapsedActiveMillis / 1000);
    if (this._isCountingActive() && !this.reminderDue && this.snoozeUntilMs == null) {
      const deltaMs = Math.max(0, nowMs - this.lastTickMs);
      this.elapsedActiveMillis += deltaMs;
    }
    this.lastTickMs = nowMs;
    const nextWhole = Math.floor(this.elapsedActiveMillis / 1000);
    return Math.max(0, nextWhole - prevWhole);
  }
}

module.exports = {
  PAUSE_REASONS,
  DesktopTimerEngine
};
