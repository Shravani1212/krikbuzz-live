export type MomentSoundKind = 'FOUR' | 'SIX' | 'WICKET';

const SFX_STORAGE_KEY = 'krikbuzz_sfx_enabled_v1';

let sharedCtx: AudioContext | null = null;
let unlockBound = false;

function getAudioContext(): AudioContext | null {
  if (typeof window === 'undefined') return null;
  const Ctx =
    window.AudioContext ||
    (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
  if (!Ctx) return null;
  if (!sharedCtx) {
    try {
      sharedCtx = new Ctx();
    } catch {
      return null;
    }
  }
  return sharedCtx;
}

export function bindAudioUnlock(): void {
  if (typeof window === 'undefined' || unlockBound) return;
  unlockBound = true;
  const unlock = () => {
    const ctx = getAudioContext();
    if (ctx && ctx.state === 'suspended') {
      ctx.resume().catch(() => {});
    }
    window.removeEventListener('pointerdown', unlock);
    window.removeEventListener('keydown', unlock);
  };
  window.addEventListener('pointerdown', unlock, { passive: true });
  window.addEventListener('keydown', unlock, { passive: true });
}

export function loadSfxEnabled(): boolean {
  try {
    const saved = localStorage.getItem(SFX_STORAGE_KEY);
    return saved === null ? true : saved === 'true';
  } catch {
    return true;
  }
}

export function saveSfxEnabled(enabled: boolean): void {
  try {
    localStorage.setItem(SFX_STORAGE_KEY, String(enabled));
  } catch {
    // Ignore storage errors
  }
}

function playNoiseBurst(
  ctx: AudioContext,
  startAt: number,
  duration: number,
  filterType: BiquadFilterType,
  freqStart: number,
  freqEnd: number,
  gainPeak: number,
  q = 1.2
) {
  const sampleCount = Math.max(1, Math.floor(ctx.sampleRate * duration));
  const buffer = ctx.createBuffer(1, sampleCount, ctx.sampleRate);
  const data = buffer.getChannelData(0);
  for (let i = 0; i < sampleCount; i++) {
    data[i] = Math.random() * 2 - 1;
  }
  const src = ctx.createBufferSource();
  src.buffer = buffer;

  const filter = ctx.createBiquadFilter();
  filter.type = filterType;
  filter.Q.setValueAtTime(q, startAt);
  filter.frequency.setValueAtTime(freqStart, startAt);
  filter.frequency.exponentialRampToValueAtTime(Math.max(40, freqEnd), startAt + duration);

  const gain = ctx.createGain();
  gain.gain.setValueAtTime(0.0001, startAt);
  gain.gain.linearRampToValueAtTime(gainPeak, startAt + Math.min(0.025, duration * 0.25));
  gain.gain.exponentialRampToValueAtTime(0.0001, startAt + duration);

  src.connect(filter);
  filter.connect(gain);
  gain.connect(ctx.destination);
  src.start(startAt);
  src.stop(startAt + duration + 0.02);
}

function playTone(
  ctx: AudioContext,
  type: OscillatorType,
  freq: number,
  startAt: number,
  duration: number,
  gainPeak: number,
  freqEnd?: number
) {
  const osc = ctx.createOscillator();
  osc.type = type;
  osc.frequency.setValueAtTime(freq, startAt);
  if (freqEnd !== undefined) {
    osc.frequency.exponentialRampToValueAtTime(Math.max(40, freqEnd), startAt + duration);
  }

  const gain = ctx.createGain();
  gain.gain.setValueAtTime(0.0001, startAt);
  gain.gain.linearRampToValueAtTime(gainPeak, startAt + 0.015);
  gain.gain.exponentialRampToValueAtTime(0.0001, startAt + duration);

  osc.connect(gain);
  gain.connect(ctx.destination);
  osc.start(startAt);
  osc.stop(startAt + duration + 0.02);
}

/**
 * Plays a short synthesized stadium cue for FOUR, SIX, or WICKET using Web Audio API.
 * Silently no-ops if muted, unsupported, or blocked by browser autoplay policy.
 */
export function playMomentSound(kind: MomentSoundKind, enabled: boolean): void {
  if (!enabled) return;
  const ctx = getAudioContext();
  if (!ctx) return;
  if (ctx.state === 'suspended') {
    ctx.resume().catch(() => {});
  }
  if (ctx.state !== 'running') return;

  const now = ctx.currentTime + 0.01;

  if (kind === 'FOUR') {
    // Crisp bat knock
    playNoiseBurst(ctx, now, 0.055, 'bandpass', 1700, 600, 0.22, 1.8);
    playTone(ctx, 'triangle', 260, now, 0.07, 0.14, 120);
    // Uplifting two-note boundary chime
    playTone(ctx, 'triangle', 523.25, now + 0.07, 0.22, 0.16);
    playTone(ctx, 'triangle', 783.99, now + 0.19, 0.36, 0.18);
    // Soft crowd cheer swell
    playNoiseBurst(ctx, now + 0.1, 0.62, 'bandpass', 950, 1450, 0.07, 0.7);
    return;
  }

  if (kind === 'SIX') {
    // Punchy bat crack
    playNoiseBurst(ctx, now, 0.065, 'bandpass', 2200, 750, 0.28, 2.0);
    playTone(ctx, 'triangle', 320, now, 0.08, 0.18, 130);
    // Soaring maximum fanfare arpeggio
    playTone(ctx, 'triangle', 523.25, now + 0.06, 0.2, 0.16);
    playTone(ctx, 'triangle', 659.25, now + 0.15, 0.22, 0.17);
    playTone(ctx, 'triangle', 783.99, now + 0.24, 0.28, 0.18);
    playTone(ctx, 'sine', 1046.5, now + 0.33, 0.48, 0.18);
    // Fuller stadium roar swell
    playNoiseBurst(ctx, now + 0.08, 0.85, 'bandpass', 850, 1750, 0.1, 0.65);
    return;
  }

  // WICKET: timber clatter + dramatic sting
  playNoiseBurst(ctx, now, 0.06, 'bandpass', 1400, 420, 0.25, 2.2);
  playTone(ctx, 'triangle', 420, now, 0.06, 0.16, 170);
  playNoiseBurst(ctx, now + 0.055, 0.05, 'bandpass', 1900, 520, 0.22, 2.5);
  playTone(ctx, 'triangle', 360, now + 0.06, 0.07, 0.14, 140);
  playNoiseBurst(ctx, now + 0.11, 0.055, 'bandpass', 1650, 450, 0.18, 2.2);
  // Dramatic descending sting
  playTone(ctx, 'sawtooth', 329.63, now + 0.12, 0.18, 0.07, 311);
  playTone(ctx, 'triangle', 261.63, now + 0.26, 0.2, 0.13);
  playTone(ctx, 'triangle', 196.0, now + 0.4, 0.42, 0.15, 164.8);
  // Brief crowd gasp swell
  playNoiseBurst(ctx, now + 0.1, 0.65, 'lowpass', 1200, 420, 0.09, 0.9);
}
