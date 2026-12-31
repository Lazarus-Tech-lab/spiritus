// #635: короткие звуки отправки/получения через WebAudio (без аудиофайлов).
// Браузер запрещает звук до первого взаимодействия — до этого playSound молча ничего не делает.
let ctx = null;
let unlocked = false;

export function initSounds() {
  if (typeof window === 'undefined' || unlocked) return;
  const unlock = () => { unlocked = true; };
  window.addEventListener('pointerdown', unlock, { once: true });
  window.addEventListener('keydown', unlock, { once: true });
}

export function soundEnabled(notifySound) {
  return notifySound !== false;
}

export function playSound(kind, notifySound = true) {
  if (!unlocked || !soundEnabled(notifySound) || typeof window === 'undefined') return;
  const AudioCtx = window.AudioContext || window.webkitAudioContext;
  if (!AudioCtx) return;
  try {
    ctx = ctx || new AudioCtx();
    if (ctx.state === 'suspended') ctx.resume();
    const t = ctx.currentTime;
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = 'sine';
    const [from, to] = kind === 'send' ? [620, 880] : [500, 720];
    osc.frequency.setValueAtTime(from, t);
    osc.frequency.exponentialRampToValueAtTime(to, t + 0.08);
    gain.gain.setValueAtTime(0.0001, t);
    gain.gain.exponentialRampToValueAtTime(0.05, t + 0.012);
    gain.gain.exponentialRampToValueAtTime(0.0001, t + 0.13);
    osc.connect(gain).connect(ctx.destination);
    osc.start(t);
    osc.stop(t + 0.14);
  } catch {
    // Звук — необязательная часть UI: при ошибке просто молчим.
  }
}
