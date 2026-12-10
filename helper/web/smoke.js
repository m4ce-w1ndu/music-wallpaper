// Nebbia su tutto lo sfondo: nuvole morbide (disegnate a bassa risoluzione e
// ingrandite sfumate, così costa poco) che salgono dal fondo dello schermo, si
// allargano e si disperdono. Pulsano con il battito e ogni tanto si illuminano
// dall'interno come in un temporale: il lampo parte da un punto della nube e si
// propaga a catena alle zone vicine.
// Disattivabile con ?smoke=0, intensità con ?smoke=0.5 / ?smoke=2.

const DIV = 4;                 // unità di lavoro: 1/4 dello schermo...
const RES = 2;                 // ...disegnate a risoluzione doppia (1/2 dello schermo)
// Il fumo è molto trasparente: con alpha così bassi le sfumature a 8 bit vengono
// "a scalini" (righe/quadratini). Lo disegniamo GAIN volte più opaco e poi il
// canvas intero ha opacità 1/GAIN: stessa resa, gradini GAIN volte più fini.
const GAIN = 4;
const COLORS = [[200, 215, 255], [200, 215, 255], [185, 160, 255], [255, 185, 140]];

// Tessera di rumore 256x256 (grigio 50% ± poco) usata come dithering: generata
// una volta sola, poi è un livello statico che non costa niente per frame.
function makeDither() {
  const el = document.getElementById("dither");
  if (!el) return;
  const N = 256, c = document.createElement("canvas");
  c.width = c.height = N;
  const g = c.getContext("2d"), img = g.createImageData(N, N);
  for (let i = 0; i < N * N; i++) {
    // rumore triangolare (somma di due uniformi): grana più uniforme e meno "sale e pepe"
    const v = 128 + Math.round((Math.random() + Math.random() - 1) * 40);
    img.data[i * 4] = img.data[i * 4 + 1] = img.data[i * 4 + 2] = v;
    img.data[i * 4 + 3] = 255;
  }
  g.putImageData(img, 0, 0);
  const dpr = devicePixelRatio || 1;
  el.style.backgroundImage = `url(${c.toDataURL()})`;
  el.style.backgroundSize = `${N / dpr}px ${N / dpr}px`;   // 1 pixel di rumore = 1 pixel dello schermo
}

export function createSmoke(canvas, { beat, getBass = () => 0, isPlaying, amount = 1 }) {
  if (!(amount > 0)) { canvas.remove(); return { frame() {} }; }
  makeDither();
  const ctx = canvas.getContext("2d");
  let w = 0, h = 0;
  const parts = [];
  let lastT = 0, ambient = 0, lastBeat = 0, boost = 0, skip = 0;
  let bolts = [];                                   // anelli della catena di luce
  let nextStorm = performance.now() + 5000 + Math.random() * 6000;

  function resize() {
    w = Math.ceil(innerWidth / DIV); h = Math.ceil(innerHeight / DIV);
    canvas.width = w * RES; canvas.height = h * RES;
    ctx.setTransform(RES, 0, 0, RES, 0, 0);
    canvas.style.opacity = String(1 / GAIN);
  }
  addEventListener("resize", resize);
  resize();

  // x della colonna con meno fumo: la nebbia resta distribuita su tutto lo schermo
  const COLS = 10;
  function sparseX() {
    const dens = new Array(COLS).fill(0);
    for (const p of parts) {
      const c = Math.floor((p.x / w) * COLS);
      if (c >= 0 && c < COLS) dens[c] += p.a * p.r * (1 - p.life / p.dur);
    }
    let best = 0;
    for (let c = 1; c < COLS; c++) if (dens[c] < dens[best]) best = c;
    return (best + Math.random()) * (w / COLS);
  }

  function spawn(x, y) {
    parts.push({
      x, y,
      vx: (Math.random() - 0.5) * 1.5,
      vy: -(3 + Math.random() * 2.5) * 1.2,
      r: 10 + Math.random() * 10,
      grow: 2.5 + Math.random() * 3.5,
      a: 0.02 * GAIN * amount * (0.7 + Math.random() * 0.6),
      life: 0, dur: 22 + Math.random() * 16, seed: Math.random() * 100,
    });
  }

  // all'avvio lo schermo parte già un po' nebbioso
  for (let i = 0; i < 72; i++) {
    spawn(Math.random() * w, h * (0.25 + Math.random() * 0.8));
    const p = parts[parts.length - 1];
    p.life = Math.random() * p.dur * 0.5; p.r += p.grow * p.life;
  }

  // punto di nube (particella grande) più vicino a (x, y), se ce n'è uno
  function cloudNear(x, y) {
    let best = null, bd = Infinity;
    for (const p of parts) {
      if (p.r < 18 || p.life < 2 || p.y < h * 0.08 || p.y > h * 0.95) continue;
      const d = (p.x - x) ** 2 + (p.y - y) ** 2;
      if (d < bd) { bd = d; best = p; }
    }
    return best;
  }

  // Temporale: catena di 4-8 lampi, ognuno parte poco dopo il precedente da
  // una zona di nube vicina; ogni tanto la catena si divide in due rami.
  function startStorm(t) {
    const c0 = COLORS[(Math.random() * COLORS.length) | 0];
    const seed = cloudNear(Math.random() * w, h * (0.25 + Math.random() * 0.5)) ||
                 { x: Math.random() * w, y: h * (0.3 + Math.random() * 0.5) };
    const n = 4 + ((Math.random() * 5) | 0);
    let heads = [{ x: seed.x, y: seed.y, dir: Math.random() < 0.5 ? -1 : 1, delay: 0, power: 1 }];
    for (let i = 0; i < n && heads.length; i++) {
      const next = [];
      for (const hd of heads) {
        bolts.push({ x: hd.x, y: hd.y, t0: t + hd.delay, r: 38 + Math.random() * 34,
                     power: hd.power, c: c0, flicker: Math.random() < 0.35 });
        const branches = Math.random() < 0.22 ? 2 : 1;
        for (let b = 0; b < branches; b++) {
          const dir = b ? -hd.dir : hd.dir;
          const ang = (Math.random() - 0.5) * 1.3 + (dir < 0 ? Math.PI : 0);
          const step = 45 + Math.random() * 45;
          const tx = hd.x + Math.cos(ang) * step, ty = hd.y + Math.sin(ang) * step * 0.6;
          const near = cloudNear(tx, ty);
          const p = near && Math.hypot(near.x - tx, near.y - ty) < step * 0.8 ? near : { x: tx, y: ty };
          if (p.x < -20 || p.x > w + 20 || p.y < 0 || p.y > h) continue;
          next.push({ x: p.x, y: p.y, dir, delay: hd.delay + 70 + Math.random() * 150,
                      power: hd.power * (0.72 + Math.random() * 0.2) });
        }
      }
      heads = next.slice(0, 2);
    }
  }

  // intensità di un anello nel tempo: si accende di colpo e si spegne piano
  function level(b, t) {
    const e = (t - b.t0) / 1000;
    if (e < 0) return 0;
    let f = e < 0.06 ? e / 0.06 : Math.exp(-(e - 0.06) * 2.6);
    if (b.flicker) f = Math.max(f, 0.75 * Math.exp(-(((e - 0.22) / 0.05) ** 2)));
    return f * b.power;
  }

  return {
    flashNow: (t = performance.now()) => startStorm(t),   // utile per provarlo
    frame(t) {
      // la nebbia si muove piano: basta ridisegnarla a frame alterni (non durante i lampi)
      if (!bolts.length && (skip++ & 1)) return;
      const dt = Math.min((t - (lastT || t)) / 1000, 0.25);
      lastT = t;
      const playing = isPlaying();

      if (beat && beat.last !== lastBeat) {
        lastBeat = beat.last;
        if (beat.real && playing) {
          boost = 1;
          if (!bolts.length && t > nextStorm && getBass() > 0.6) {   // temporale su un colpo forte
            startStorm(t);
            nextStorm = t + 7000 + Math.random() * 13000;
          }
        }
      }
      boost *= Math.exp(-dt * 5);
      if (!bolts.length && t > nextStorm + (playing ? 8000 : 0)) {   // niente colpi forti: parte comunque
        startStorm(t);
        nextStorm = t + 9000 + Math.random() * 14000;
      }
      bolts = bolts.filter((b) => t - b.t0 < 2600);
      const lit = bolts.map((b) => [b, level(b, t)]).filter(([, f]) => f > 0.01);

      ambient -= dt;
      if (ambient <= 0) {
        spawn(sparseX(), h * (0.6 + Math.random() * 0.45));
        ambient = (playing ? 0.2 : 0.28) / amount;
      }

      ctx.clearRect(0, 0, w, h);
      for (let i = parts.length - 1; i >= 0; i--) {
        const p = parts[i];
        p.life += dt;
        const k = p.life / p.dur;
        if (k >= 1 || p.y < -p.r * 2) { parts.splice(i, 1); continue; }
        // ondeggia salendo, rallenta e si allarga
        p.vx += Math.sin(p.life * 0.7 + p.seed + p.y * 0.05) * 0.9 * dt;
        p.vy *= 1 - 0.04 * dt;
        p.x += p.vx * dt; p.y += p.vy * dt;
        if (p.x < -p.r) p.x += w + 2 * p.r; else if (p.x > w + p.r) p.x -= w + 2 * p.r;
        p.r += p.grow * dt;
        let a = p.a * Math.min(k * 6, 1) * (1 - k) * (1 + boost * 0.6);
        let gain = 0;                         // la nube vicino ai lampi si fa più densa e chiara
        for (const [b, f] of lit) {
          const d = Math.hypot(p.x - b.x, p.y - b.y) / b.r;
          if (d < 1.4) gain = Math.max(gain, f * (1 - d / 1.4));
        }
        a *= 1 + 2.5 * gain;
        const gr = ctx.createRadialGradient(p.x, p.y, 0, p.x, p.y, p.r);
        gr.addColorStop(0, `rgba(212,214,218,${Math.min(a, 1).toFixed(4)})`);
        gr.addColorStop(1, "rgba(212,214,218,0)");
        ctx.fillStyle = gr;
        ctx.fillRect(p.x - p.r, p.y - p.r, p.r * 2, p.r * 2);
      }
      if (lit.length) {
        // colora solo dove c'è fumo, poi un bagliore morbido che fa "brillare" la nube
        for (const [op, k1, k2] of [["source-atop", 0.6, 1.3], ["lighter", 0.12 * GAIN, 1]]) {
          ctx.globalCompositeOperation = op;
          for (const [b, f] of lit) {
            const [r, g, bl] = b.c;
            const gr = ctx.createRadialGradient(b.x, b.y, 0, b.x, b.y, b.r * k2);
            gr.addColorStop(0, `rgba(${r},${g},${bl},${Math.min(k1 * f, 1).toFixed(3)})`);
            gr.addColorStop(1, `rgba(${r},${g},${bl},0)`);
            ctx.fillStyle = gr;
            ctx.fillRect(b.x - b.r * k2, b.y - b.r * k2, b.r * k2 * 2, b.r * k2 * 2);
          }
        }
        ctx.globalCompositeOperation = "source-over";
      }
    },
  };
}
