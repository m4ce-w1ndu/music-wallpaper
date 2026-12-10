// Fumo su tutto lo sfondo: nuvole morbide (disegnate a bassa risoluzione e
// ingrandite sfumate, così costa poco) che nascono dalla sigaretta (e un po' dal fondo dello
// schermo), salgono, si allargano e si disperdono. Pulsano con il battito.
// Disattivabile con ?smoke=0, intensità con ?smoke=0.5 / ?smoke=2.

const DIV = 4;                 // risoluzione interna: 1/4 dello schermo

export function createSmoke(canvas, { getEmber, beat, isPlaying, amount = 1 }) {
  if (!(amount > 0)) { canvas.remove(); return { frame() {} }; }
  const ctx = canvas.getContext("2d");
  let w = 0, h = 0;
  const parts = [];
  let lastT = 0, emit = 0, ambient = 0, lastBeat = 0, boost = 0, beatsSeen = 0;

  // filo di fumo sottile dalla brace, a piena risoluzione e senza sfocatura
  const wc = document.createElement("canvas");
  wc.id = "wisp";
  canvas.after(wc);
  const wctx = wc.getContext("2d");
  const trail = [];
  let wispAcc = 0;

  function resize() {
    w = Math.ceil(innerWidth / DIV); h = Math.ceil(innerHeight / DIV);
    canvas.width = w; canvas.height = h;
    const dpr = Math.min(devicePixelRatio || 1, 2);
    wc.width = innerWidth * dpr; wc.height = innerHeight * dpr;
    wctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  }

  function drawWisp(dt, e, playing) {
    wispAcc += dt;
    if (e && wispAcc > 1 / 30) {
      wispAcc = 0;
      trail.push({ x: e[0], y: e[1] - 2, age: 0, ph: performance.now() / 1000 });
    }
    wctx.clearRect(0, 0, innerWidth, innerHeight);
    const life = 5.5;
    for (let i = trail.length - 1; i >= 0; i--) {
      const q = trail[i];
      q.age += dt;
      if (q.age > life) { trail.splice(i, 1); continue; }
      const up = playing ? 34 : 26;
      q.y -= up * dt * (1 - q.age / (life * 1.6));
      // ondeggia sempre di più salendo, come il fumo in aria ferma
      q.x += (Math.sin(q.ph * 1.3 + q.age * 1.8) * (6 + q.age * 9) - 4) * dt;
    }
    for (let i = 1; i < trail.length; i++) {
      const a0 = trail[i - 1], a1 = trail[i];
      const k = a1.age / life;
      const alpha = (0.42 * (1 - k) * (1 - k) * Math.min(a1.age * 4, 1)) * (1 + boost * 0.7) * Math.min(amount, 1.5);
      wctx.strokeStyle = `rgba(215,222,235,${alpha.toFixed(3)})`;
      wctx.lineWidth = 1.2 + k * 7;
      wctx.lineCap = "round";
      wctx.beginPath(); wctx.moveTo(a0.x, a0.y); wctx.lineTo(a1.x, a1.y); wctx.stroke();
    }
  }
  addEventListener("resize", resize);
  resize();

  function spawn(x, y, big) {
    parts.push({
      x, y,
      vx: (Math.random() - 0.5) * 1.5 - 1.2,            // tende a salire verso sinistra
      vy: -(3 + Math.random() * 2.5) * (big ? 1.2 : 1),
      r: big ? 5 + Math.random() * 4 : 2.5 + Math.random() * 2,
      grow: 1.8 + Math.random() * 2.2,
      a: (big ? 0.09 : 0.04) * amount * (0.7 + Math.random() * 0.6),
      life: 0, dur: 22 + Math.random() * 16, seed: Math.random() * 100,
    });
  }

  return {
    frame(t) {
      const dt = Math.min((t - (lastT || t)) / 1000, 0.1);
      lastT = t;
      const playing = isPlaying();

      // battito: più fumo e un lampo di luminosità; ogni 4 battute un pennacchio
      if (beat && beat.last !== lastBeat) {
        lastBeat = beat.last;
        if (beat.real && playing) {
          boost = 1;
          const e = getEmber();
          if (e && ++beatsSeen % 16 === 0) for (let i = 0; i < 5; i++) spawn(e[0] / DIV, e[1] / DIV, true);
        }
      }
      boost *= Math.exp(-dt * 5);

      // sorgente principale: la brace
      emit -= dt;
      const e = getEmber();
      if (e && emit <= 0) {
        spawn(e[0] / DIV + (Math.random() - 0.5), e[1] / DIV - 1, false);
        emit = playing ? 0.22 - 0.1 * boost : 0.35;
      }
      // fumo "ambiente" che sale dal fondo, per riempire tutto lo schermo
      ambient -= dt;
      if (ambient <= 0) {
        spawn(Math.random() * w, h + 4, true);
        ambient = (playing ? 0.9 : 1.6) / amount;
      }

      drawWisp(dt, e, playing);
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
        p.r += p.grow * dt;
        const a = p.a * Math.min(k * 6, 1) * (1 - k) * (1 + boost * 0.6);
        const gr = ctx.createRadialGradient(p.x, p.y, 0, p.x, p.y, p.r);
        gr.addColorStop(0, `rgba(205,212,225,${a.toFixed(4)})`);
        gr.addColorStop(1, "rgba(205,212,225,0)");
        ctx.fillStyle = gr;
        ctx.fillRect(p.x - p.r, p.y - p.r, p.r * 2, p.r * 2);
      }
    },
  };
}
