function formatDateIso(date) {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

function addDays(dateIso, deltaDays) {
  const [y, m, d] = dateIso.split('-').map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d + deltaDays));
  return `${dt.getUTCFullYear()}-${String(dt.getUTCMonth() + 1).padStart(2, '0')}-${String(
    dt.getUTCDate()
  ).padStart(2, '0')}`;
}

function calculateStreaks(summariesByDate, todayIso, storedBestStreak = 0) {
  const activeDates = new Set(
    Object.entries(summariesByDate || {})
      .filter(([, s]) => s && s.sessions > 0)
      .map(([d]) => d)
  );

  if (activeDates.size === 0) {
    return { currentStreakDays: 0, bestStreakDays: storedBestStreak };
  }

  const yesterdayIso = addDays(todayIso, -1);
  let startDate = null;
  if (activeDates.has(todayIso)) {
    startDate = todayIso;
  } else if (activeDates.has(yesterdayIso)) {
    startDate = yesterdayIso;
  }

  let currentStreak = 0;
  if (startDate) {
    let cursor = startDate;
    while (activeDates.has(cursor)) {
      currentStreak++;
      cursor = addDays(cursor, -1);
    }
  }

  const sorted = Array.from(activeDates).sort();
  let longestRun = 0;
  let run = 0;
  let prev = null;
  for (const dateIso of sorted) {
    if (prev == null || dateIso === addDays(prev, 1)) {
      run++;
    } else {
      run = 1;
    }
    if (run > longestRun) longestRun = run;
    prev = dateIso;
  }

  return {
    currentStreakDays: currentStreak,
    bestStreakDays: Math.max(storedBestStreak, longestRun, currentStreak)
  };
}

function buildLast7Days(summariesByDate, todayIso) {
  const days = [];
  for (let offset = -6; offset <= 0; offset++) {
    const dateIso = addDays(todayIso, offset);
    const existing = summariesByDate && summariesByDate[dateIso];
    days.push(
      existing || {
        dateIso,
        sessions: 0,
        totalBlinks: 0,
        screenOnSeconds: 0
      }
    );
  }
  return days;
}

module.exports = {
  formatDateIso,
  addDays,
  calculateStreaks,
  buildLast7Days
};
