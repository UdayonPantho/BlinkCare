const BREAK_STAGES = [
  {
    type: 'SLOW_BLINKS',
    stepNumber: 1,
    title: 'Slow Blinks',
    shortLabel: 'Slow',
    durationSeconds: 15,
    reps: 5,
    instruction:
      'Close your eyes gently, pause for 2 seconds, then open. Repeat 5 times.'
  },
  {
    type: 'SQUEEZE_BLINKS',
    stepNumber: 2,
    title: 'Squeeze Blinks',
    shortLabel: 'Squeeze',
    durationSeconds: 15,
    reps: 4,
    instruction:
      'Close, lightly squeeze your lids for 2 seconds, then relax and open. Repeat 3–5 times without pressing hard.'
  },
  {
    type: 'FAR_FOCUS',
    stepNumber: 3,
    title: 'Far Focus',
    shortLabel: '20 ft',
    durationSeconds: 20,
    reps: 1,
    instruction:
      'Look at something about 20 feet (6 m) away and blink naturally.'
  },
  {
    type: 'EYE_CIRCLES',
    stepNumber: 4,
    title: 'Eye Circles',
    shortLabel: 'Circles',
    durationSeconds: 10,
    reps: 2,
    instruction:
      'With your head still, slowly circle your eyes once clockwise, then once counter-clockwise.'
  }
];

const TOTAL_BREAK_SECONDS = BREAK_STAGES.reduce((sum, s) => sum + s.durationSeconds, 0);
const TOTAL_BLINKS_LOGGED = 9;

module.exports = {
  BREAK_STAGES,
  TOTAL_BREAK_SECONDS,
  TOTAL_BLINKS_LOGGED
};
