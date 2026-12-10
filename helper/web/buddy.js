// Omino in pixel art che ogni tanto compare sotto il meteo, fuma e muove la
// testa a tempo. Tutto disegnato a mano su una griglia piccola e ingrandito.
// Sempre presente di default; ?buddy=0 lo spegne, ?buddy=random lo fa
// comparire solo ogni tanto (circa ogni 30 s).

const W = 40, H = 68;          // griglia di lavoro (pixel "logici")
const OX = 8, OY = 14;         // dove inizia il corpo nella griglia
const SCALE = 3;

const PAL = {
  H: "#16110f", h: "#2e231e",                 // capelli
  S: "#d9a27e", s: "#b47a5a", E: "#241814", M: "#8e5444", B: "#3a2a22", // pelle, occhi, bocca, barba
  T: "#4a4e55", t: "#34373c",                 // maglietta
  w: "#e3e6ea", b: "#5b7cff", p: "#a066ff", y: "#d9d24c", g: "#9aa0a8", // graffiti
  K: "#111113", k: "#23242a",                 // pantaloni
  O: "#0c0c0c", Z: "#f2f2f2", R: "#b83232",   // scarpe
  C: "#f1f1ee", F: "#cf8a3e",                 // sigaretta, filtro
};

// Testa (colonne 0..23 relative a OX). '.' = trasparente
const HEAD = [
  "........HHHHHHH.........",
  "......HHHHHHhHHHH.......",
  ".....HHHHhHHHHHHHH......",
  ".....HHHHHHHHHhHHH......",
  ".....HHSSSSSSSSHHH......",
  ".....HSSSSSSSSSSSH......",
  ".....SSHHHSSSHHHSS......",
  ".....SSSESSSSSESSs......",
  "....sSSSSSSsSSSSSSs.....",
  ".....SSSSSSsSSSSSs......",
  ".....SBSSMMMMSSSBs......",
  "......SBBSSSSSBBs.......",
  ".......sBBBBBBBs........",
  ".........sSSSs..........",
];

// pseudo-random deterministico per i graffiti della maglietta
let seed = 7;
const rnd = () => ((seed = (seed * 16807) % 2147483647) / 2147483647);
const TEE = [];
for (let y = 0; y < 17; y++) {
  const row = [];
  for (let x = 0; x < 14; x++) {
    const r = rnd();
    // scritte bianche a "tratti" orizzontali, pochi colori, molto fondo scuro
    const prev = row[x - 1];
    row.push(prev === "w" && r < 0.55 ? "w" : r < 0.1 ? "w" : r < 0.15 ? "g" : r < 0.175 ? "b" : r < 0.195 ? "p" : r < 0.205 ? "y" : r < 0.42 ? "t" : "T");
  }
  TEE.push(row);
}

const cv = document.createElement("canvas");
cv.width = W; cv.height = H;
const g = cv.getContext("2d");
const px = (x, y, c, w = 1, h = 1) => { g.fillStyle = PAL[c] || c; g.fillRect(OX + x, OY + y, w, h); };

function drawBody(bob, armUp, ember) {
  // gambe + scarpe
  px(7, 31, "K", 10, 5);
  px(7, 36, "K", 4, 11); px(13, 36, "K", 4, 11);
  px(8, 32, "k", 1, 14); px(14, 37, "k", 1, 10);
  px(5, 47, "O", 6, 2); px(13, 47, "O", 6, 2);
  px(5, 49, "Z", 6, 1); px(13, 49, "Z", 6, 1);
  px(7, 47, "Z", 2, 1); px(15, 47, "Z", 2, 1); px(10, 48, "R", 1, 1); px(18, 48, "R", 1, 1);
  // busto
  for (let y = 0; y < 17; y++)
    for (let x = 0; x < 14; x++) px(5 + x, 14 + y, TEE[y][x]);
  px(10, 14, "S", 4, 1);                        // collo a V
  // braccio sinistro (dello schermo): giù
  for (let y = 0; y < 6; y++) px(2, 15 + y, TEE[y][0], 3, 1);
  px(2, 21, "S", 3, 11); px(2, 21, "s", 1, 11); px(2, 32, "s", 3, 2);
  // testa (si muove a tempo)
  HEAD.forEach((row, y) => {
    for (let x = 0; x < row.length; x++) if (row[x] !== ".") px(x, y + bob - (y === 13 ? bob : 0), row[x]);
  });
  // braccio destro: manica
  for (let y = 0; y < 5; y++) px(19, 15 + y, TEE[y][13], 3, 1);
  let tip;                                       // punta della sigaretta (brace)
  if (armUp) {
    // avambraccio piegato verso la bocca
    px(18, 20, "S", 3, 2); px(18, 17, "S", 3, 3); px(17, 14, "S", 3, 3);
    px(16, 12 + bob, "S", 3, 2); px(16, 12 + bob, "s", 1, 2);  // mano alla bocca
    px(13, 11 + bob, "F", 3, 1);                                 // filtro tra le labbra
    px(16, 11 + bob, "C", 3, 1);                                 // sigaretta tra le dita
    tip = [19, 11 + bob];
  } else {
    px(19, 20, "S", 3, 11); px(21, 20, "s", 1, 11); px(19, 31, "s", 3, 2);
    px(22, 31, "C", 3, 1); px(22, 31, "F", 1, 1);
    tip = [25, 31];
  }
  px(tip[0], tip[1], ember);
  return tip;
}

// ------------------------------------------------------------- posacenere --
// Posacenere di vetro scuro con una sigaretta appoggiata sul bordo.
const TRAY = {
  r: "#6b727b", R: "#9aa3ad", i: "#25282d", d: "#17191c", o: "#3c4148", // vetro
  f: "#cf8a3e", F: "#a86a2a", c: "#f1f1ee", a: "#8d8d8a", A: "#5f5f5c",   // filtro, carta, cenere
};
const TRAY_ART = [
  //         1111111111222222222233333333334
  //1234567890123456789012345678901234567890
  "........................................",
  ".........rRRRRRRRRRRRRRRRRRRRRr.........",
  ".......rRiiiiiiiiiiiiiiiiiiiiiiRr.......",
  "......rRiiddiiAiiiiiiiiiddiiiiiiRr......",
  "......riiFfffciiiiidddddiiiiiiiiir......",
  "......rRiiiiiiiiiiiiiiiiiiiiiiiiRr......",
  ".......rooiiiiiiiiiiiiiiiiiiiiioor......",
  "........roooooooooooooooooooooooor......",
  ".........rrrrrrrrrrrrrrrrrrrrrrrr.......",
];
const TRAY_Y = 58;                               // riga in cui inizia il posacenere
function drawTray(ember) {
  TRAY_ART.forEach((row, y) => {
    for (let x = 0; x < row.length; x++)
      if (row[x] !== ".") { g.fillStyle = TRAY[row[x]]; g.fillRect(x, TRAY_Y + y, 1, 1); }
  });
  // sigaretta appoggiata sulla tacca del bordo, punta verso destra
  const y = TRAY_Y + 1;
  g.fillStyle = TRAY.f; g.fillRect(17, y, 4, 1);
  g.fillStyle = TRAY.F; g.fillRect(17, y + 1, 4, 1);
  g.fillStyle = TRAY.c; g.fillRect(21, y, 9, 1);
  g.fillStyle = "#d6d6d2"; g.fillRect(21, y + 1, 9, 1);
  g.fillStyle = TRAY.a; g.fillRect(30, y, 2, 2);
  g.fillStyle = TRAY.A; g.fillRect(30, y + 1, 1, 1);
  g.fillStyle = ember; g.fillRect(32, y, 1, 2);
  return [32, y];                                // brace
}

// ------------------------------------------------- posacenere (non pixel) --
// Disegnato in vettoriale, in coordinate CSS (canvas 120x204).
const CIG = { cx: 74, cy: 175, ang: -0.07 };     // centro e inclinazione della sigaretta
const EMBER_AT = (() => {                          // punta accesa, in coordinate del canvas
  const d = 30.5;
  return [CIG.cx + d * Math.cos(CIG.ang), CIG.cy + d * Math.sin(CIG.ang)];
})();

function ellipse(c, x, y, rx, ry) { c.beginPath(); c.ellipse(x, y, rx, ry, 0, 0, Math.PI * 2); }

function drawTraySmooth(c, glow) {
  const X = 52, TOP = 178, BOT = 190;
  // ombra
  c.save();
  c.filter = "blur(5px)";
  ellipse(c, X, BOT + 7, 46, 7); c.fillStyle = "rgba(0,0,0,0.75)"; c.fill();
  c.restore();
  // corpo di vetro
  c.beginPath();
  c.ellipse(X, TOP, 48, 13, 0, 0, Math.PI);
  c.lineTo(X - 42, BOT);
  c.ellipse(X, BOT, 42, 9, 0, Math.PI, 0, true);
  c.closePath();
  let gr = c.createLinearGradient(X - 48, 0, X + 48, 0);
  gr.addColorStop(0, "#1a1d22"); gr.addColorStop(0.35, "#3a4048"); gr.addColorStop(0.6, "#262a30"); gr.addColorStop(1, "#121418");
  c.fillStyle = gr; c.fill();
  // bordo superiore
  ellipse(c, X, TOP, 48, 13);
  gr = c.createLinearGradient(0, TOP - 13, 0, TOP + 13);
  gr.addColorStop(0, "#4a515b"); gr.addColorStop(1, "#2a2e34");
  c.fillStyle = gr; c.fill();
  // conca interna con cenere
  ellipse(c, X, TOP + 1, 38, 9);
  gr = c.createRadialGradient(X - 6, TOP - 2, 2, X, TOP + 1, 40);
  gr.addColorStop(0, "#1c1e21"); gr.addColorStop(1, "#08090a");
  c.fillStyle = gr; c.fill();
  c.save();
  ellipse(c, X, TOP + 1, 38, 9); c.clip();
  c.filter = "blur(1.5px)";
  [[X - 14, TOP + 3, 10, 3.5], [X + 8, TOP + 4, 8, 2.5], [X - 2, TOP - 2, 6, 2]].forEach(([x, y, rx, ry]) => {
    ellipse(c, x, y, rx, ry); c.fillStyle = "rgba(140,140,136,0.55)"; c.fill();
  });
  c.filter = "none";
  // mozzicone spento dentro
  c.translate(X - 18, TOP + 2); c.rotate(0.35);
  c.fillStyle = "#c98a45"; c.fillRect(-7, -2, 9, 4);
  c.fillStyle = "#e8e6df"; c.fillRect(2, -2, 3, 4);
  c.fillStyle = "#4a4643"; c.fillRect(5, -2, 1.5, 4);
  c.restore();
  // riflessi sul vetro
  c.lineWidth = 1.4; c.strokeStyle = "rgba(255,255,255,0.35)";
  c.beginPath(); c.ellipse(X, TOP, 47, 12.4, 0, Math.PI * 1.05, Math.PI * 1.45); c.stroke();
  c.strokeStyle = "rgba(255,255,255,0.12)";
  c.beginPath(); c.ellipse(X, TOP, 47, 12.4, 0, Math.PI * 0.15, Math.PI * 0.55); c.stroke();
  c.lineWidth = 1; c.strokeStyle = "rgba(255,255,255,0.18)";
  c.beginPath(); c.moveTo(X - 34, TOP + 12); c.lineTo(X - 31, BOT + 5); c.stroke();

  // sigaretta appoggiata sul bordo
  c.save();
  c.translate(CIG.cx, CIG.cy); c.rotate(CIG.ang);
  const r = 2.9;                                   // raggio
  const cyl = (x0, x1, top, mid, bot) => {
    const gg = c.createLinearGradient(0, -r, 0, r);
    gg.addColorStop(0, top); gg.addColorStop(0.45, mid); gg.addColorStop(1, bot);
    c.fillStyle = gg; c.fillRect(x0, -r, x1 - x0, r * 2);
  };
  c.save(); c.filter = "blur(2px)"; c.fillStyle = "rgba(0,0,0,0.5)"; c.fillRect(-32, r - 0.5, 60, 2.5); c.restore();
  cyl(-32, -13, "#f0b56a", "#d48c3f", "#9a5c24");  // filtro
  c.fillStyle = "rgba(120,70,25,0.35)";            // puntinatura del filtro
  for (let i = 0; i < 14; i++) c.fillRect(-31 + ((i * 7.3) % 17), -2 + ((i * 3.7) % 4), 0.9, 0.9);
  c.fillStyle = "#e9c48a"; c.fillRect(-13.6, -r, 0.8, r * 2);  // anello dorato
  cyl(-12.8, 23, "#ffffff", "#ecebe6", "#b9b8b2"); // carta
  cyl(23, 29.5, "#b9b7b1", "#8f8d88", "#5d5b57");  // cenere
  c.fillStyle = "rgba(60,58,55,0.6)";
  for (let i = 0; i < 4; i++) c.fillRect(23.6 + i * 1.6, -r, 0.6, r * 2);
  // brace
  const core = `rgb(255,${Math.round(70 + 85 * glow)},${Math.round(25 + 35 * glow)})`;
  c.shadowColor = `rgba(255,${Math.round(90 + 60 * glow)},30,${(0.5 + 0.5 * glow).toFixed(2)})`;
  c.shadowBlur = 6 + 12 * glow;
  c.fillStyle = core;
  c.beginPath(); c.ellipse(29.8, 0, 1.6, r, 0, 0, Math.PI * 2); c.fill();
  c.shadowBlur = 0;
  c.restore();
}

// ------------------------------------------------------------- animazione --
const smoke = [];
function puff(x, y, n, vy, spread, vx0 = 0.6, dur = 2) {
  for (let i = 0; i < n; i++)
    smoke.push({ x: x + (Math.random() - 0.5) * spread, y, vx: (Math.random() - 0.5) * 2.2 + vx0 * (0.6 + Math.random() * 0.8),
                 vy: vy * (0.7 + Math.random() * 0.6), life: 0, dur: dur + Math.random() * 1.5,
                 s: Math.random() < 0.3 ? 2 : 1 });
}

function drawSmoke(dt, curl) {
  for (let i = smoke.length - 1; i >= 0; i--) {
    const p = smoke[i];
    p.life += dt; p.x += p.vx * dt; p.y += p.vy * dt;
    // curl: il filo ondeggia salendo, come il fumo di una sigaretta posata
    p.vx += (curl ? Math.sin(p.life * 2.2 + p.y * 0.15) * 4 - p.vx * 0.8 : Math.sin(p.life * 3 + i)) * dt;
    const k = p.life / p.dur;
    if (k >= 1 || p.y < 0) { smoke.splice(i, 1); continue; }
    g.fillStyle = `rgba(210,215,225,${(0.55 * (1 - k)).toFixed(3)})`;
    g.fillRect(Math.round(p.x), Math.round(p.y), p.s, p.s);
  }
}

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

// Fumo (personaggio): un tiro dura una battuta (4 battiti, 8 se il pezzo è veloce), lo
// sbuffo esce su un battito mezza battuta dopo, poi pausa di ~10 s a battute intere.
const SHOW = 10;   // solo modalità "random": durata di un'apparizione (s)

export function createBuddy(container, { getBass, isPlaying, mode, scene = "tray" }) {
  if (mode === "0") return { frame() {}, beat: null, ember: () => null };
  const out = document.createElement("canvas");
  out.id = "buddy";
  out.width = W * SCALE; out.height = H * SCALE;
  container.appendChild(out);
  const o = out.getContext("2d");
  o.imageSmoothingEnabled = false;

  const always = mode !== "random";
  let start = -1, next = performance.now() + (always ? 0 : 12000 + Math.random() * 15000);
  let lastT = 0, wisp = 0, shown = false;

  const beat = createBeat(getBass, isPlaying);
  const sm = { phase: "idle", dragAt: 6, dragEnd: 0, exhaleAt: -1 };
  const barsFor = (secs) => 4 * Math.max(1, Math.round(secs / (4 * beat.period)));
  beat.onBeat = (t, real) => {
    const n = beat.count;
    if (scene === "tray") {
      // ogni battito un soffio, ogni 4 battute un pennacchio più grosso
      return;   // il fumo lo disegna smoke.js, a tutto schermo
    }
    if (sm.phase === "idle" && n >= sm.dragAt) {
      sm.phase = "drag";
      sm.dragEnd = n + (beat.period < 0.42 ? 8 : 4);
    } else if (sm.phase === "drag" && n >= sm.dragEnd) {
      sm.phase = "idle";
      sm.exhaleAt = n + 2;
      sm.dragAt = n + barsFor(9 + Math.random() * 5);
    }
    if (n === sm.exhaleAt) puff(OX + 17, OY + 10, 12, -5, 2, 7);
  };

  return {
    beat,
    // posizione della brace sullo schermo (px), per il fumo a tutto schermo
    ember() {
      if (scene !== "tray" || out.style.opacity === "0") return null;
      const r = out.getBoundingClientRect();
      return [r.left + EMBER_AT[0], r.top + EMBER_AT[1]];
    },
    frame(t) {
      const dt = Math.min((t - (lastT || t)) / 1000, 0.1);
      lastT = t;
      beat.update(t);
      if (start < 0) {
        if (t < next) return;
        start = t; smoke.length = 0;
      }
      const e = (t - start) / 1000;
      if (always) {
        if (!shown) { out.style.opacity = "1"; shown = true; }
      } else {
        if (e > SHOW + 1.5) {                   // finito: programma la prossima (circa ogni 30 s)
          start = -1; out.style.opacity = "0";
          next = t + 12000 + Math.random() * 14000;
          return;
        }
        out.style.opacity = Math.min(e / 0.7, 1, Math.max((SHOW - e) / 0.8, 0)).toFixed(3);
      }

      // testa e brace pulsano sul battito
      const since = t - beat.last;
      if (scene === "tray") {
        const pulse = Math.exp(-(t - beat.last) / 200);
        const glow = beat.real && isPlaying() ? 0.35 + 0.6 * pulse : 0.3 + 0.15 * pulse;
        const dpr = Math.min(devicePixelRatio || 1, 2);
        if (out.width !== Math.round(W * SCALE * dpr)) {
          out.width = W * SCALE * dpr; out.height = H * SCALE * dpr;
          out.style.width = W * SCALE + "px"; out.style.height = H * SCALE + "px";
          out.style.imageRendering = "auto";
        }
        o.setTransform(dpr, 0, 0, dpr, 0, 0);
        o.clearRect(0, 0, W * SCALE, H * SCALE);
        drawTraySmooth(o, glow);
        return;
      }
      const bob = beat.real && isPlaying() && since < Math.min(150, beat.period * 400) ? 1 : 0;
      const drag = sm.phase === "drag";
      const pulse = Math.exp(-since / 180);
      const glow = drag ? 0.65 + 0.35 * pulse : 0.3 + 0.25 * pulse;
      const ember = `rgb(255,${Math.round(90 + 110 * glow)},${Math.round(40 * glow)})`;

      g.clearRect(0, 0, W, H);
      const tip = drawBody(bob, drag, ember);

      // filo di fumo dalla brace
      wisp -= dt;
      if (!drag && wisp <= 0) { puff(OX + tip[0], OY + tip[1] - 1, 1, -5, 0.6); wisp = 0.35; }
      drawSmoke(dt, false);

      o.clearRect(0, 0, out.width, out.height);
      o.drawImage(cv, 0, 0, out.width, out.height);
    },
  };
}
