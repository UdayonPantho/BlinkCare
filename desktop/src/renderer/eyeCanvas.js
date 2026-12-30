/**
 * Renders the animated BlinkCare eye on an HTML5 Canvas supporting all 4 break stages:
 * - Slow blinks (openness 1 -> 0 -> 1)
 * - Squeeze blinks (squeezeAmount 0 -> 1 adds soft corner tension arcs)
 * - Far focus (showHorizonRings + horizonPulse expanding 20 ft focal rings)
 * - Eye circles (showOrbitGuide + gazeX/gazeY moving iris and orbital guide dot)
 */
window.drawBlinkEye = function drawBlinkEye(canvas, opts = {}) {
  if (!canvas) return;
  const ctx = canvas.getContext('2d');
  const dpr = window.devicePixelRatio || 1;
  const cssW = canvas.clientWidth || canvas.width || 220;
  const cssH = canvas.clientHeight || canvas.height || 220;

  if (canvas.width !== Math.round(cssW * dpr) || canvas.height !== Math.round(cssH * dpr)) {
    canvas.width = Math.round(cssW * dpr);
    canvas.height = Math.round(cssH * dpr);
  }

  ctx.save();
  ctx.scale(dpr, dpr);
  ctx.clearRect(0, 0, cssW, cssH);

  const style = getComputedStyle(document.documentElement);
  const primary = style.getPropertyValue('--primary').trim() || '#5eead4';
  const surface = style.getPropertyValue('--surface').trim() || '#132020';
  const text = style.getPropertyValue('--text').trim() || '#ecfdfb';

  const openness = Math.max(0, Math.min(1, opts.openness ?? 1));
  const squeeze = Math.max(0, Math.min(1, opts.squeezeAmount ?? 0));
  const gazeX = Math.max(-1, Math.min(1, opts.gazeX ?? 0));
  const gazeY = Math.max(-1, Math.min(1, opts.gazeY ?? 0));
  const showOrbit = Boolean(opts.showOrbitGuide);
  const showHorizon = Boolean(opts.showHorizonRings);
  const horizonPulse = opts.horizonPulse ?? 0;

  const cx = cssW / 2;
  const cy = cssH / 2;
  const minDim = Math.min(cssW, cssH);
  const eyeHalfW = cssW * 0.38;
  const maxHalfH = cssH * 0.25;

  // Ambient halo or 20 ft horizon rings
  if (showHorizon) {
    const baseR = minDim * 0.25;
    for (let i = 0; i < 3; i++) {
      const p = (horizonPulse + i * 0.33) % 1;
      const r = baseR + p * (minDim * 0.22);
      ctx.beginPath();
      ctx.arc(cx, cy, r, 0, Math.PI * 2);
      ctx.strokeStyle = primary;
      ctx.globalAlpha = (1 - p) * 0.35;
      ctx.lineWidth = minDim * 0.012;
      ctx.stroke();
    }
    ctx.globalAlpha = 1;
  } else {
    const haloR = minDim * (0.42 + (1 - openness) * 0.04);
    ctx.beginPath();
    ctx.arc(cx, cy, haloR, 0, Math.PI * 2);
    ctx.fillStyle = primary;
    ctx.globalAlpha = 0.09 + (1 - openness) * 0.06;
    ctx.fill();

    ctx.beginPath();
    ctx.arc(cx, cy, haloR * 0.78, 0, Math.PI * 2);
    ctx.globalAlpha = 0.14;
    ctx.fill();
    ctx.globalAlpha = 1;
  }

  // Eye circles orbital track & guide dot
  if (showOrbit) {
    const orbitR = minDim * 0.43;
    ctx.beginPath();
    ctx.arc(cx, cy, orbitR, 0, Math.PI * 2);
    ctx.strokeStyle = primary;
    ctx.globalAlpha = 0.25;
    ctx.lineWidth = minDim * 0.014;
    ctx.stroke();
    ctx.globalAlpha = 1;

    const dotX = cx + gazeX * orbitR;
    const dotY = cy + gazeY * orbitR;
    ctx.beginPath();
    ctx.arc(dotX, dotY, minDim * 0.055, 0, Math.PI * 2);
    ctx.fillStyle = primary;
    ctx.globalAlpha = 0.25;
    ctx.fill();
    ctx.globalAlpha = 1;

    ctx.beginPath();
    ctx.arc(dotX, dotY, minDim * 0.032, 0, Math.PI * 2);
    ctx.fillStyle = primary;
    ctx.fill();
  }

  const leftX = cx - eyeHalfW;
  const rightX = cx + eyeHalfW;
  const closedDrop = maxHalfH * (0.34 + squeeze * 0.18);
  const upperY = cy - maxHalfH * 1.45 * openness + (1 - openness) * closedDrop;
  const lowerY = cy + maxHalfH * 1.45 * openness + (1 - openness) * closedDrop;

  if (openness > 0.04) {
    ctx.save();
    ctx.beginPath();
    ctx.moveTo(leftX, cy);
    ctx.quadraticCurveTo(cx, upperY, rightX, cy);
    ctx.quadraticCurveTo(cx, lowerY, leftX, cy);
    ctx.closePath();
    ctx.fillStyle = surface;
    ctx.fill();
    ctx.clip();

    const irisR = maxHalfH * 0.7;
    const ix = cx + gazeX * eyeHalfW * 0.34;
    const iy = cy + gazeY * maxHalfH * 0.32;

    ctx.beginPath();
    ctx.arc(ix, iy, irisR, 0, Math.PI * 2);
    ctx.fillStyle = primary;
    ctx.fill();

    ctx.beginPath();
    ctx.arc(ix, iy, irisR * 0.42, 0, Math.PI * 2);
    ctx.fillStyle = '#072221';
    ctx.fill();

    ctx.beginPath();
    ctx.arc(ix + irisR * 0.28, iy - irisR * 0.26, irisR * 0.18, 0, Math.PI * 2);
    ctx.fillStyle = 'rgba(255,255,255,0.92)';
    ctx.fill();
    ctx.restore();
  }

  // Upper eyelid stroke
  ctx.beginPath();
  ctx.moveTo(leftX, cy);
  ctx.quadraticCurveTo(cx, upperY, rightX, cy);
  ctx.strokeStyle = text;
  ctx.lineWidth = minDim * (0.026 + squeeze * 0.012);
  ctx.lineCap = 'round';
  ctx.stroke();

  // Lower eyelid stroke
  ctx.beginPath();
  ctx.moveTo(leftX, cy);
  ctx.quadraticCurveTo(cx, lowerY, rightX, cy);
  ctx.strokeStyle = text;
  ctx.globalAlpha = 0.45 + 0.55 * openness;
  ctx.lineWidth = minDim * 0.018;
  ctx.stroke();
  ctx.globalAlpha = 1;

  // Squeeze blink soft corner arcs
  if (squeeze > 0.05) {
    const cornerOff = minDim * 0.055;
    const lineLen = minDim * 0.05;
    ctx.strokeStyle = primary;
    ctx.globalAlpha = squeeze * 0.7;
    ctx.lineWidth = minDim * 0.016;
    ctx.lineCap = 'round';
    for (const side of [-1, 1]) {
      const bx = side < 0 ? leftX - cornerOff * 0.4 : rightX + cornerOff * 0.4;
      ctx.beginPath();
      ctx.moveTo(bx, cy - lineLen * 0.55);
      ctx.lineTo(bx + side * lineLen, cy - lineLen * 1.05);
      ctx.moveTo(bx, cy + lineLen * 0.55);
      ctx.lineTo(bx + side * lineLen, cy + lineLen * 1.05);
      ctx.stroke();
    }
    ctx.globalAlpha = 1;
  }

  ctx.restore();
};
