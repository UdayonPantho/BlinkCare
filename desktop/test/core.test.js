const test = require('node:test');
const assert = require('node:assert/strict');
const { BREAK_STAGES, TOTAL_BREAK_SECONDS } = require('../src/core/breakPlan');
const { DesktopTimerEngine } = require('../src/core/timerEngine');
const {
  estimateFromEyesInches,
  calibrateFocalLengthFromEyes,
  DistanceAlertTracker
} = require('../src/core/distanceMath');
const { calculateStreaks, buildLast7Days } = require('../src/core/streakCalculator');

test('60-second BlinkCare break plan has 4 stages totaling 60s', () => {
  assert.equal(BREAK_STAGES.length, 4);
  assert.equal(TOTAL_BREAK_SECONDS, 60);
  assert.deepEqual(
    BREAK_STAGES.map((s) => s.durationSeconds),
    [15, 15, 20, 10]
  );
});

test('DesktopTimerEngine triggers reminder after 15 minutes of active computer use', () => {
  const engine = new DesktopTimerEngine(0);
  const mid = engine.tick(10 * 60_000, 15 * 60);
  assert.equal(mid.deltaActiveSeconds, 600);
  assert.equal(mid.reminderTriggered, false);

  const due = engine.tick(15 * 60_000, 15 * 60);
  assert.equal(due.deltaActiveSeconds, 300);
  assert.equal(due.reminderTriggered, true);
  assert.equal(engine.currentStatus(true), 'REMINDER_DUE');
});

test('DesktopTimerEngine auto-pauses when idle/locked and auto-resets after long away break', () => {
  const engine = new DesktopTimerEngine(0);
  engine.tick(6 * 60_000, 15 * 60);
  assert.equal(engine.elapsedActiveSeconds, 360);

  engine.setAwayState({ isIdle: false, isLocked: true }, 6 * 60_000, true, 3 * 60_000);
  assert.equal(engine.currentStatus(true), 'PAUSED_IDLE');

  const whileLocked = engine.tick(10 * 60_000, 15 * 60);
  assert.equal(whileLocked.deltaActiveSeconds, 0);

  const ret = engine.setAwayState({ isIdle: false, isLocked: false }, 10 * 60_000, true, 3 * 60_000);
  assert.equal(ret.wasAutoReset, true);
  assert.equal(engine.elapsedActiveSeconds, 0);
});

test('DesktopTimerEngine timed Meeting pause auto-resumes after duration', () => {
  const engine = new DesktopTimerEngine(0);
  engine.tick(120_000, 15 * 60);
  engine.setManualPause(true, 120_000, 'MEETING', 1800);
  assert.equal(engine.pauseReason, 'MEETING');

  const mid = engine.tick(120_000 + 900_000, 15 * 60);
  assert.equal(mid.deltaActiveSeconds, 0);
  assert.equal(engine.isManuallyPaused, true);

  engine.tick(120_000 + 1_800_000, 15 * 60);
  assert.equal(engine.isManuallyPaused, false);
  assert.equal(engine.pauseReason, 'NONE');
});

test('DesktopTimerEngine snooze and skip work accurately', () => {
  const engine = new DesktopTimerEngine(0);
  engine.tick(15 * 60_000, 15 * 60);
  assert.equal(engine.reminderDue, true);

  engine.snooze(15 * 60_000, 300);
  assert.equal(engine.reminderDue, false);
  assert.equal(engine.tick(18 * 60_000, 15 * 60).reminderTriggered, false);
  assert.equal(engine.tick(20 * 60_000, 15 * 60).reminderTriggered, true);

  engine.skipReminder(20 * 60_000);
  assert.equal(engine.reminderDue, false);
  assert.equal(engine.elapsedActiveSeconds, 0);
});

test('Webcam distance estimation and 20-inch calibration work accurately', () => {
  const calibratedFx = calibrateFocalLengthFromEyes({
    leftEyeX: 280,
    leftEyeY: 240,
    rightEyeX: 345,
    rightEyeY: 240,
    knownDistanceInches: 20
  });
  assert.ok(calibratedFx > 400);

  const at20 = estimateFromEyesInches({
    leftEyeX: 280,
    leftEyeY: 240,
    rightEyeX: 345,
    rightEyeY: 240,
    imageWidthPx: 640,
    customFocalLengthPx: calibratedFx
  });
  assert.ok(Math.abs(at20 - 20) < 0.2, `Expected ~20 in, got ${at20}`);

  const closer = estimateFromEyesInches({
    leftEyeX: 260,
    leftEyeY: 240,
    rightEyeX: 370,
    rightEyeY: 240,
    imageWidthPx: 640,
    customFocalLengthPx: calibratedFx
  });
  assert.ok(closer < 14, `Expected < 14 in, got ${closer}`);
});

test('DistanceAlertTracker alerts immediately when clearly close and re-reminds every 12s', () => {
  const tracker = new DistanceAlertTracker();
  const d1 = tracker.recordSample(14, 20, 1000);
  assert.equal(d1.isTooClose, true);
  assert.equal(d1.shouldAlertNow, true);

  const d2 = tracker.recordSample(14, 20, 7000);
  assert.equal(d2.isTooClose, true);
  assert.equal(d2.shouldAlertNow, false);

  const d3 = tracker.recordSample(14, 20, 13000);
  assert.equal(d3.isTooClose, true);
  assert.equal(d3.shouldAlertNow, true);

  tracker.recordSample(24, 20, 16000);
  const cleared = tracker.recordSample(24, 20, 19000);
  assert.equal(cleared.isTooClose, false);
});

test('StreakCalculator preserves yesterday streak and builds 7-day window', () => {
  const summaries = {
    '2026-12-28': { dateIso: '2026-12-28', sessions: 3 },
    '2026-12-29': { dateIso: '2026-12-29', sessions: 5 }
  };
  const streak = calculateStreaks(summaries, '2026-12-30', 1);
  assert.equal(streak.currentStreakDays, 2);
  assert.equal(streak.bestStreakDays, 2);

  const days = buildLast7Days(summaries, '2026-12-30');
  assert.equal(days.length, 7);
  assert.equal(days[0].dateIso, '2026-12-24');
  assert.equal(days[6].dateIso, '2026-12-30');
});
