// ----------------------------------------------------------------- ritmo --
// Rileva i colpi di cassa dai bassi, stima il tempo (BPM) e continua a contare
// i battiti anche nei passaggi senza cassa. In pausa usa un battito lento finto.
export function createBeat(getBass, isPlaying) {
  const B = { count: 0, last: 0, period: 0.5, real: false, onBeat: null };
  let avg = 0.15, prev = 0, lastReal = -1e9;
  const intervals = [];
  const fold = (p) => { while (p < 0.33) p *= 2; while (p > 0.85) p /= 2; return p; };
  function beat(t, real) {
    B.count++; B.last = t; B.real = real;
    B.onBeat && B.onBeat(t, real);
  }
  B.update = (t) => {
    const bass = getBass(), playing = isPlaying();
    avg += (bass - avg) * 0.04;
    const rising = bass - prev > 0.025;
    prev = bass;
    const gap = (t - B.last) / 1000;
    if (playing && rising && bass > 0.3 && bass > avg * 1.25 + 0.05 && gap > Math.max(0.25, B.period * 0.6)) {
      if (t - lastReal < 2000) {
        intervals.push(fold((t - lastReal) / 1000));
        if (intervals.length > 12) intervals.shift();
        const sorted = [...intervals].sort((x, y) => x - y);
        B.period = sorted[sorted.length >> 1];
      }
      lastReal = t;
      beat(t, true);
      return;
    }
    // niente cassa: battito previsto (se la musica va) o lento (in pausa)
    const p = playing && t - lastReal < 6000 ? B.period : 0.75;
    if (gap > p * 1.08) beat(B.last ? Math.min(t, B.last + p * 1000) : t, false);
  };
  return B;
}
