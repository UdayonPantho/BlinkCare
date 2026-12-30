const fs = require('fs');
const path = require('path');
const { formatDateIso, calculateStreaks, buildLast7Days } = require('./streakCalculator');

const DEFAULT_SETTINGS = {
  intervalMinutes: 15,
  dailyGoalSessions: 8,
  soundEnabled: true,
  autoOpenOnReminder: true,
  resetOnLongIdle: true,
  longIdleResetMinutes: 3,
  autoStartOnLogin: true,
  distanceMonitorEnabled: true,
  minDistanceInches: 20,
  distanceCheckIntervalSeconds: 3,
  distanceCalibrationOffsetInches: 0,
  customFocalLengthPx: null,
  releaseWebcamBetweenChecks: true,
  theme: 'dark'
};

class BlinkStore {
  constructor(userDataDir) {
    this.filePath = path.join(userDataDir, 'blinkcare-data.json');
    this.data = this._load();
  }

  _load() {
    try {
      if (fs.existsSync(this.filePath)) {
        const parsed = JSON.parse(fs.readFileSync(this.filePath, 'utf8'));
        return {
          settings: { ...DEFAULT_SETTINGS, ...(parsed.settings || {}) },
          dailySummaries: parsed.dailySummaries || {},
          recentSessions: Array.isArray(parsed.recentSessions) ? parsed.recentSessions : [],
          bestStreakDays: parsed.bestStreakDays || 0
        };
      }
    } catch (_) {
      // Fallback to clean defaults if corrupted
    }
    return {
      settings: { ...DEFAULT_SETTINGS },
      dailySummaries: {},
      recentSessions: [],
      bestStreakDays: 0
    };
  }

  _save() {
    try {
      fs.mkdirSync(path.dirname(this.filePath), { recursive: true });
      fs.writeFileSync(this.filePath, JSON.stringify(this.data, null, 2), 'utf8');
    } catch (_) {
      // Non-fatal
    }
  }

  getSettings() {
    return { ...this.data.settings };
  }

  updateSettings(patch) {
    const merged = { ...this.data.settings, ...patch };
    merged.intervalMinutes = Math.min(60, Math.max(1, Math.round(merged.intervalMinutes || 15)));
    merged.dailyGoalSessions = Math.min(24, Math.max(1, Math.round(merged.dailyGoalSessions || 8)));
    merged.longIdleResetMinutes = Math.min(15, Math.max(1, Math.round(merged.longIdleResetMinutes || 3)));
    merged.minDistanceInches = Math.min(30, Math.max(14, Math.round(merged.minDistanceInches || 20)));
    merged.distanceCheckIntervalSeconds = Math.min(10, Math.max(2, Math.round(merged.distanceCheckIntervalSeconds || 3)));
    merged.distanceCalibrationOffsetInches = Math.min(
      6,
      Math.max(-6, Math.round(merged.distanceCalibrationOffsetInches || 0))
    );
    this.data.settings = merged;
    this._save();
    return this.getSettings();
  }

  addActiveScreenSeconds(deltaSeconds) {
    if (!deltaSeconds || deltaSeconds <= 0) return;
    const todayIso = formatDateIso(new Date());
    const cur = this.data.dailySummaries[todayIso] || {
      dateIso: todayIso,
      sessions: 0,
      totalBlinks: 0,
      screenOnSeconds: 0
    };
    cur.screenOnSeconds += deltaSeconds;
    this.data.dailySummaries[todayIso] = cur;
    this._pruneOldSummaries();
    this._save();
  }

  recordBlinkSession(blinksCompleted, source = '60s BlinkCare Break') {
    const todayIso = formatDateIso(new Date());
    const cur = this.data.dailySummaries[todayIso] || {
      dateIso: todayIso,
      sessions: 0,
      totalBlinks: 0,
      screenOnSeconds: 0
    };
    cur.sessions += 1;
    cur.totalBlinks += Math.max(1, blinksCompleted || 9);
    this.data.dailySummaries[todayIso] = cur;

    this.data.recentSessions.unshift({
      timestampMillis: Date.now(),
      blinksCompleted: Math.max(1, blinksCompleted || 9),
      source
    });
    this.data.recentSessions = this.data.recentSessions.slice(0, 30);

    const streaks = calculateStreaks(this.data.dailySummaries, todayIso, this.data.bestStreakDays);
    if (streaks.bestStreakDays > this.data.bestStreakDays) {
      this.data.bestStreakDays = streaks.bestStreakDays;
    }

    this._pruneOldSummaries();
    this._save();
    return this.getStats();
  }

  getStats() {
    const todayIso = formatDateIso(new Date());
    const todaySummary = this.data.dailySummaries[todayIso] || {
      dateIso: todayIso,
      sessions: 0,
      totalBlinks: 0,
      screenOnSeconds: 0
    };
    const streaks = calculateStreaks(this.data.dailySummaries, todayIso, this.data.bestStreakDays);
    if (streaks.bestStreakDays > this.data.bestStreakDays) {
      this.data.bestStreakDays = streaks.bestStreakDays;
      this._save();
    }
    return {
      todaySessions: todaySummary.sessions,
      todayBlinks: todaySummary.totalBlinks,
      todayScreenOnSeconds: todaySummary.screenOnSeconds,
      currentStreakDays: streaks.currentStreakDays,
      bestStreakDays: streaks.bestStreakDays,
      last7Days: buildLast7Days(this.data.dailySummaries, todayIso),
      recentSessions: this.data.recentSessions
    };
  }

  _pruneOldSummaries() {
    const keys = Object.keys(this.data.dailySummaries).sort().reverse();
    if (keys.length > 60) {
      for (const oldKey of keys.slice(60)) {
        delete this.data.dailySummaries[oldKey];
      }
    }
  }
}

module.exports = {
  DEFAULT_SETTINGS,
  BlinkStore
};
