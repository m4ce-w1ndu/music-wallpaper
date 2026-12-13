import * as THREE from "./lib/three.module.min.js";
import { createBeat } from "./beat.js";
import { createSmoke } from "./smoke.js";

// ------------------------------------------------------------------ options --
// Override via URL query, e.g. http://127.0.0.1:8765/?sat=0.6&fps=30&bottom=48
const Q = new URLSearchParams(location.search);
const OPT = {
  fps: parseInt(Q.get("fps") ?? "30", 10),       // limite frame al secondo (in pausa: la metà)
  spin: parseFloat(Q.get("spin") ?? "1"),        // velocità rotazione stelle
  meteors: parseFloat(Q.get("meteors") ?? "1"),  // frequenza stelle cadenti (0 = spente)
  bottom: Q.get("bottom"),                       // spazio per il pannello KDE (px)
  demo: Q.has("demo"),                           // dati finti per l'anteprima
  lead: parseFloat(Q.get("lead") ?? "0.35"),     // anticipo testi in secondi (negativo = ritardo)
};
if (OPT.bottom) document.documentElement.style.setProperty("--bottom", OPT.bottom + "px");

window.addEventListener("error", (e) =>
  fetch("/log", { method: "POST", headers: { "X-SEW": "1" }, body: `JS error: ${e.message} @${e.lineno}` }).catch(() => {}));
const $ = (s) => document.querySelector(s);
const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const cssUrl = (u) => (u ? `url("${String(u).replace(/["\\\n]/g, "")}")` : "");

// --------------------------------------------------------------- live state --
const S = {
  state: { status: "Stopped", title: "", artist: "", art: "", length: 0, position: 0, ts: 0 },
  recvAt: 0,
  lyrics: null,            // {title, artist, lines:[[t,text],...]}
  history: [],
  upnext: null,            // {title, artist, art} dalla coda di Spotify (Web API, solo con Spotify)
  spec: new Float32Array(64),
  specTarget: new Float32Array(64),
  lastSpecAt: 0,
};

function position() {
  const st = S.state;
  if (st.status !== "Playing") return st.position;
  return st.position + (performance.now() - S.recvAt) / 1000;
}

// ------------------------------------------------------------- star field --
const canvas = $("#earth");
const renderer = new THREE.WebGLRenderer({ canvas, antialias: true, powerPreference: "high-performance" });
renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.5));
const scene = new THREE.Scene();
const camera = new THREE.PerspectiveCamera(45, 16 / 9, 0.1, 200);
camera.position.set(0, 0, 3.2);

// stars
const starMat = new THREE.PointsMaterial({ size: 0.16, vertexColors: true, depthWrite: false });
let stars;
{
  const n = 3500, pos = new Float32Array(n * 3), col = new Float32Array(n * 3);
  for (let i = 0; i < n; i++) {
    const u = Math.random() * 2 - 1, th = Math.random() * Math.PI * 2, r = 60 + Math.random() * 40;
    const s = Math.sqrt(1 - u * u);
    pos.set([r * s * Math.cos(th), r * s * Math.sin(th), r * u], i * 3);
    const b = 0.35 + Math.pow(Math.random(), 3) * 0.65;
    col.set([b * 0.92, b * 0.96, b], i * 3);
  }
  const g = new THREE.BufferGeometry();
  g.setAttribute("position", new THREE.BufferAttribute(pos, 3));
  g.setAttribute("color", new THREE.BufferAttribute(col, 3));
  stars = new THREE.Points(g, starMat);
  scene.add(stars);
}

function resize() {
  const w = window.innerWidth, h = window.innerHeight;
  renderer.setSize(w, h, false);
  camera.aspect = w / h;
  camera.updateProjectionMatrix();
  sizeViz();
  sizeMeteors();
}
window.addEventListener("resize", resize);

// ------------------------------------------------------------ stelle cadenti --
const mc = $("#meteors"), mctx = mc.getContext("2d");
const meteors = [];
let meteorsDirty = false;
let nextMeteor = performance.now() + 4000;
function sizeMeteors() {
  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  mc.width = innerWidth * dpr; mc.height = innerHeight * dpr;
  mctx.setTransform(dpr, 0, 0, dpr, 0, 0);
}
function spawnMeteor() {
  const W = innerWidth, H = innerHeight;
  const dir = Math.random() < 0.5 ? -1 : 1;                 // verso sinistra o destra
  const ang = (20 + Math.random() * 25) * Math.PI / 180;    // inclinazione verso il basso
  const speed = 900 + Math.random() * 700;                  // px/s
  meteors.push({
    x: W * (dir > 0 ? Math.random() * 0.6 : 0.4 + Math.random() * 0.6),
    y: H * Math.random() * 0.45,
    vx: Math.cos(ang) * speed * dir, vy: Math.sin(ang) * speed,
    len: 140 + Math.random() * 180, life: 0, dur: 0.9 + Math.random() * 0.8,
    w: 1.2 + Math.random() * 1.3,
  });
}
function drawMeteors(t, dt) {
  if (OPT.meteors > 0 && t > nextMeteor) {
    spawnMeteor();
    if (Math.random() < 0.15) setTimeout(spawnMeteor, 250 + Math.random() * 500); // ogni tanto in coppia
    nextMeteor = t + (5000 + Math.random() * 14000) / OPT.meteors;
  }
  if (!meteors.length && !meteorsDirty) return;
  mctx.clearRect(0, 0, innerWidth, innerHeight);
  meteorsDirty = meteors.length > 0;
  for (let i = meteors.length - 1; i >= 0; i--) {
    const m = meteors[i];
    m.life += dt; m.x += m.vx * dt; m.y += m.vy * dt;
    const k = m.life / m.dur;
    if (k >= 1) { meteors.splice(i, 1); continue; }
    const a = Math.sin(Math.PI * k);                          // entra e svanisce
    const sp = Math.hypot(m.vx, m.vy), ux = m.vx / sp, uy = m.vy / sp;
    const tx = m.x - ux * m.len * (0.4 + 0.6 * a), ty = m.y - uy * m.len * (0.4 + 0.6 * a);
    const g = mctx.createLinearGradient(m.x, m.y, tx, ty);
    g.addColorStop(0, `rgba(255,255,255,${0.95 * a})`);
    g.addColorStop(0.25, `rgba(200,225,255,${0.45 * a})`);
    g.addColorStop(1, "rgba(200,225,255,0)");
    mctx.strokeStyle = g; mctx.lineWidth = m.w; mctx.lineCap = "round";
    mctx.beginPath(); mctx.moveTo(m.x, m.y); mctx.lineTo(tx, ty); mctx.stroke();
    mctx.fillStyle = `rgba(255,255,255,${a})`;                // testa luminosa
    mctx.shadowColor = "rgba(200,225,255,0.9)"; mctx.shadowBlur = 8;
    mctx.beginPath(); mctx.arc(m.x, m.y, m.w * 0.9, 0, Math.PI * 2); mctx.fill();
    mctx.shadowBlur = 0;
  }
}

// ---------------------------------------------------------------- visualizer --
const vizc = $("#vizc");
const vctx = vizc.getContext("2d");
let vizSize = 480;
function sizeViz() {
  const r = vizc.getBoundingClientRect();
  vizSize = r.width || 480;
  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  vizc.width = vizSize * dpr;
  vizc.height = vizSize * dpr;
  vctx.setTransform(dpr, 0, 0, dpr, 0, 0);
}

let bass = 0;
let lastPulse = "";
function drawViz(t, dt) {
  const sp = S.spec, tg = S.specTarget, n = sp.length;
  const stale = performance.now() - S.lastSpecAt > 400;
  const f = dt * 60;                                   // stessa morbidezza a qualunque fps
  const up = 1 - Math.pow(0.4, f), down = Math.pow(0.88, f);
  for (let i = 0; i < n; i++) {
    const target = stale ? 0 : tg[i];
    sp[i] = target > sp[i] ? sp[i] + (target - sp[i]) * up : sp[i] * down + target * (1 - down);
  }
  bass = (sp[0] + sp[1] + sp[2] + sp[3]) / 4;

  const c = vizSize / 2, r0 = 98, maxLen = 128;
  vctx.clearRect(0, 0, vizSize, vizSize);
  vctx.save();
  vctx.translate(c, c);
  vctx.lineCap = "round";
  vctx.beginPath();
  const total = n * 2;
  for (let k = 0; k < total; k++) {
    // mirror: bass at the top, highs meet at the bottom, symmetric left/right
    const i = k < n ? k : total - 1 - k;
    const idle = 0.02 + 0.015 * Math.sin(t * 0.0015 + k * 0.4);
    const v = Math.max(sp[i], idle);
    const len = 3 + Math.pow(v, 0.85) * maxLen;
    const a = (k / total) * Math.PI * 2 - Math.PI / 2;
    const ca = Math.cos(a), sa = Math.sin(a);
    vctx.moveTo(ca * r0, sa * r0);
    vctx.lineTo(ca * (r0 + len), sa * (r0 + len));
  }
  // alone finto (due tratti larghi e trasparenti) al posto di shadowBlur, molto più leggero
  const [ar, ag, ab] = stepAccent(dt);
  const core = [ar, ag, ab].map((v) => Math.round(v * 0.15 + 245 * 0.85)).join(",");
  vctx.strokeStyle = `rgba(${ar},${ag},${ab},0.14)`; vctx.lineWidth = 9; vctx.stroke();
  vctx.strokeStyle = `rgba(${ar},${ag},${ab},0.28)`; vctx.lineWidth = 5; vctx.stroke();
  vctx.strokeStyle = `rgba(${core},0.95)`; vctx.lineWidth = 2.4; vctx.stroke();
  vctx.restore();

  const pulse = (1 + bass * 0.06).toFixed(3);
  if (pulse !== lastPulse) { lastPulse = pulse; document.documentElement.style.setProperty("--pulse", pulse); }
}

// -------------------------------------------------------------------- lyrics --
const lyricsEl = $("#lyrics");
let curLine = -2, curLineEl = null;
const SMALL = new Set(["a", "an", "the", "in", "on", "of", "to", "my", "i", "is", "it", "and", "or", "at", "by", "for",
  "il", "lo", "la", "le", "gli", "un", "una", "di", "da", "e", "che", "con", "per", "su", "mi", "ti", "si", "ci", "ma", "non", "io", "tu"]);

function buildLine(text) {
  const el = document.createElement("div");
  el.className = "line";
  const words = text.split(/\s+/).filter(Boolean);
  words.forEach((w, i) => {
    const s = document.createElement("span");
    const bare = w.toLowerCase().replace(/[^\p{L}']/gu, "");
    s.className = "w" + (SMALL.has(bare) && words.length > 1 ? " small" : "") ;
    s.textContent = w;
    el.appendChild(s);
  });
  lyricsEl.appendChild(el);
  fitLine(el);
  return el;
}

// Righe lunghe: rimpicciolisce il testo finché non sta sopra pulsanti e vinile
// (mai tagliato). Le parole partono traslate, ma l'altezza del blocco non cambia.
function fitLine(el) {
  const top = lyricsEl.getBoundingClientRect().top;
  const obstacles = [$("#controls"), $("#moonwrap")].map((x) => x.getBoundingClientRect().top);
  const avail = Math.min(...obstacles) - 28 - top;
  if (avail <= 0) return;
  let size = parseFloat(getComputedStyle(el).fontSize);
  for (let i = 0; i < 30 && el.offsetHeight > avail && size > 14; i++) {
    size *= 0.93;
    el.style.fontSize = size.toFixed(1) + "px";
  }
}

// Brani senza testo: titolo / artista / album a rotazione per tutta la durata.
let fallbackKey = "", fallbackLines = null;
function fallbackFor(st, kind) {
  const key = `${st.title}|${st.artist}|${st.length}|${kind}`;
  if (key !== fallbackKey) {
    const seq = [st.title, st.artist.split(",")[0], kind === "instrumental" ? "♪ strumentale ♪" : st.album]
      .filter((x, i, a) => x && a.indexOf(x) === i);
    const len = st.length || 600, out = [];
    for (let t = 0.5, i = 0; t < len - 2; t += 9, i++) out.push([t, seq[i % seq.length]]);
    fallbackKey = key; fallbackLines = out;
  }
  return fallbackLines;
}

function currentLines() {
  const L = S.lyrics, st = S.state;
  if (!st.title || !L || L.title !== st.title || L.kind === "loading") return null;
  if (L.lines && L.lines.length) return L.lines;
  return fallbackFor(st, L.kind);
}

function updateLyrics() {
  const lines = currentLines();
  let idx = -1;
  const pos = position() + OPT.lead;
  if (lines) {
    for (let i = 0; i < lines.length; i++) { if (lines[i][0] <= pos) idx = i; else break; }
  }
  if (idx !== curLine) {
    if (curLineEl) {
      const old = curLineEl;
      old.classList.add("out");
      setTimeout(() => old.remove(), 800);
    }
    curLineEl = idx >= 0 && lines[idx][1] ? buildLine(lines[idx][1]) : null;
    curLine = idx;
  }
  if (curLineEl && lines) {
    const [t0] = lines[idx];
    const t1 = idx + 1 < lines.length ? lines[idx + 1][0] : t0 + 4;
    const words = curLineEl.children;
    const span = Math.min((t1 - t0) * 0.6, words.length * 0.28);
    const p = (pos - t0) / Math.max(span, 0.01);
    for (let i = 0; i < words.length; i++) {
      words[i].classList.toggle("on", p >= i / words.length);
    }
  }
}

// ------------------------------------------------------ colore dalla copertina --
// Il colore più "vivo" della copertina tinge l'alone del visualizzatore, della
// copertina al centro e i lampi nella nebbia. Cambia con una dissolvenza.
const NEUTRAL = [200, 225, 255];
const accent = { cur: [...NEUTRAL], target: [...NEUTRAL], url: "" };
function coverColor(url) {
  if (!url || url === accent.url) return;
  accent.url = url;
  const img = new Image();
  img.crossOrigin = "anonymous";
  img.onload = () => {
    try {
      const c = document.createElement("canvas"); c.width = c.height = 24;
      const g = c.getContext("2d", { willReadFrequently: true });
      g.drawImage(img, 0, 0, 24, 24);
      const d = g.getImageData(0, 0, 24, 24).data;
      let best = 0, sum = [0, 0, 0], wsum = 0;
      for (let i = 0; i < d.length; i += 4) {
        const r = d[i], gg = d[i + 1], b = d[i + 2];
        const mx = Math.max(r, gg, b), mn = Math.min(r, gg, b);
        const sat = mx ? (mx - mn) / mx : 0, val = mx / 255;
        const w = Math.pow(sat, 2) * val * (val > 0.2 ? 1 : 0);  // colori saturi e non troppo scuri
        if (w > 0) { sum[0] += r * w; sum[1] += gg * w; sum[2] += b * w; wsum += w; best = Math.max(best, sat); }
      }
      if (wsum < 3 || best < 0.25) { accent.target = [...NEUTRAL]; return; }   // copertina in bianco e nero
      let col = sum.map((v) => v / wsum);
      // stessa luminosità per tutti: luminoso ma non bianco
      const mx = Math.max(...col);
      col = col.map((v) => (v / mx) * 255);
      accent.target = col.map((v) => Math.round(v * 0.75 + 255 * 0.25));
    } catch { accent.target = [...NEUTRAL]; }
  };
  img.onerror = () => { accent.target = [...NEUTRAL]; };
  img.src = url;
}
let accentShown = "";
function stepAccent(dt) {
  const k = 1 - Math.exp(-dt * 2.5);
  for (let i = 0; i < 3; i++) accent.cur[i] += (accent.target[i] - accent.cur[i]) * k;
  const [r, g, b] = accent.cur.map(Math.round);
  const css = `${r},${g},${b}`;
  if (css !== accentShown) {
    accentShown = css;
    document.documentElement.style.setProperty("--glow", `rgba(${css},0.55)`);
    smokeFx.setAccent?.(accent.cur);
  }
  return [r, g, b];
}

// -------------------------------------------------------------- vinyl + list --
const moonwrap = $("#moonwrap");
const progress = $("#progress circle");
const PROG_LEN = 2 * Math.PI * 48;

function placeOnArc(el, angleDeg, gap = 26, rotate = 0.55) {
  const R = moonwrap.offsetWidth / 2;
  const a = (angleDeg * Math.PI) / 180;
  const x = R + Math.cos(a) * (R + gap), y = R + Math.sin(a) * (R + gap);
  el.style.transform = `translate(${x}px, ${y}px) translateY(-50%) rotate(${angleDeg * rotate}deg)`;
}

let offTimer = 0;
function renderNow() {
  const st = S.state, playing = st.status === "Playing", active = !!st.title && st.status !== "Stopped";
  // nessun player musicale: dopo qualche secondo restano solo stelle, nebbia e orologio
  // (la pagina parte già spenta: all'avvio senza musica il vinile non compare mai)
  clearTimeout(offTimer);
  if (active) document.body.classList.remove("off");
  else if (!document.body.classList.contains("off"))
    offTimer = setTimeout(() => document.body.classList.add("off"), 4000);
  coverColor(st.art);
  document.body.classList.toggle("playing", playing);
  document.body.classList.toggle("idle", !playing);
  $("#now .title").textContent = active ? st.title : "Musica";
  $("#now .artist").textContent = active ? st.artist : "non in riproduzione";
  $("#now .label").textContent = playing ? "NOW PLAYING" : active ? "IN PAUSA" : "IN ATTESA";
  $("#now .thumb").style.backgroundImage = cssUrl(st.art);
  $("#now .thumb").style.display = st.art ? "" : "none";
  $("#moon .label").style.backgroundImage = cssUrl(st.art);
  const img = $("#art .img");
  img.style.backgroundImage = st.art ? cssUrl(st.art) : "";
  renderHistory();
}

function renderUpnext() {
  const el = $("#upnext"), n = S.upnext;
  el.classList.toggle("on", !!n);
  if (n) {
    el.innerHTML = `<div class="thumb" style='background-image:${esc(cssUrl(n.art))}'></div>
      <div><div class="label">PROSSIMO</div><div class="title">${esc(n.title)}</div><div class="artist">${esc(n.artist)}</div></div>`;
    placeOnArc(el, -32, 24, 0.45);
  }
  // con il prossimo brano: PROSSIMO sopra, NOW PLAYING sotto
  placeOnArc($("#now"), n ? -9 : -30, 26, 0.45);
  renderHistory();
}

function renderHistory() {
  const box = $("#history");
  const cur = S.state.title;
  const start = S.upnext ? 16 : -6;
  const items = S.history.filter((h) => h.title !== cur).slice(0, S.upnext ? 2 : 3);
  box.innerHTML = items.map((h) => `
    <div class="item hist">
      <div class="thumb" style='background-image:${esc(cssUrl(h.art))}'></div>
      <div><div class="title">${esc(h.title)}</div><div class="artist">${esc(h.artist)}</div></div>
    </div>`).join("");
  [...box.children].forEach((el, i) => {
    placeOnArc(el, start + i * 18, 22 + i * 3);
    el.style.opacity = String((S.upnext ? 0.8 : 0.95) - i * 0.18);
  });
}

function layoutMoon() {
  placeOnArc($("#controls"), -64, 40, 0.35);
  placeOnArc($("#now"), -30, 26, 0.45);
  renderHistory();
}

function updateProgress() {
  const st = S.state;
  const f = st.length > 0 ? Math.min(position() / st.length, 1) : 0;
  progress.style.strokeDasharray = `${(f * PROG_LEN).toFixed(2)} ${PROG_LEN.toFixed(2)}`;
}

const lastCmd = {};
function sendCmd(cmd) {
  const now = performance.now();
  if (now - (lastCmd[cmd] || 0) < 350) return; // evita doppio invio (clic nativo + inoltrato)
  lastCmd[cmd] = now;
  fetch(`/control/${cmd}`, { method: "POST", headers: { "X-SEW": "1" } }).catch(() => {});
  if (cmd === "play-pause") document.body.classList.toggle("playing"); // feedback immediato
}
document.querySelectorAll("#controls button").forEach((b) =>
  b.addEventListener("click", () => sendCmd(b.dataset.cmd)));

window.sewLog = (msg) =>
  fetch("/log", { method: "POST", headers: { "X-SEW": "1" }, body: String(msg) }).catch(() => {});

// Plasma non passa i clic allo sfondo: main.qml mette aree cliccabili sopra i
// pulsanti (posizioni da sewRects) e ci inoltra clic e hover.
const ctrlButtons = [...document.querySelectorAll("#controls button")];
window.sewRects = () => ctrlButtons.map((b) => {
  const r = b.getBoundingClientRect();
  const off = document.body.classList.contains("off");   // niente musica: pulsanti nascosti, niente clic
  return { cmd: b.dataset.cmd, x: r.left, y: r.top, w: off ? 0 : r.width, h: off ? 0 : r.height };
});
window.sewCmd = (cmd) => {
  const b = ctrlButtons.find((x) => x.dataset.cmd === cmd);
  if (b) { b.classList.add("press"); setTimeout(() => b.classList.remove("press"), 150); }
  sendCmd(cmd);
};
window.sewHoverCmd = (cmd) => ctrlButtons.forEach((b) => b.classList.toggle("hover", b.dataset.cmd === cmd));

// ----------------------------------------------------------- clock + weather --
const fmtTime = new Intl.DateTimeFormat("it-IT", { hour: "2-digit", minute: "2-digit" });
const fmtDate = new Intl.DateTimeFormat("it-IT", { weekday: "long", day: "numeric", month: "long" });
function tickClock() {
  const d = new Date();
  $("#clock .time").textContent = fmtTime.format(d);
  $("#clock .date").textContent = fmtDate.format(d);
}

const ICONS = {
  clear_day: '<circle cx="12" cy="12" r="4.5" fill="#f5d76e"/><g stroke="#f5d76e" stroke-width="1.6" stroke-linecap="round"><path d="M12 2v2.5M12 19.5V22M2 12h2.5M19.5 12H22M4.9 4.9l1.8 1.8M17.3 17.3l1.8 1.8M4.9 19.1l1.8-1.8M17.3 6.7l1.8-1.8"/></g>',
  clear_night: '<path d="M15.5 3.5a8.5 8.5 0 1 0 5 15A7 7 0 0 1 15.5 3.5z" fill="#f5c451"/>',
  cloud: '<path d="M7 18h10a4 4 0 0 0 .4-8A5.5 5.5 0 0 0 6.8 11 3.5 3.5 0 0 0 7 18z" fill="#cfd6e0"/>',
  rain: '<path d="M7 14h10a4 4 0 0 0 .4-8A5.5 5.5 0 0 0 6.8 7 3.5 3.5 0 0 0 7 14z" fill="#cfd6e0"/><g stroke="#8fb8ff" stroke-width="1.6" stroke-linecap="round"><path d="M8 17l-1 3M12 17l-1 3M16 17l-1 3"/></g>',
  snow: '<path d="M7 14h10a4 4 0 0 0 .4-8A5.5 5.5 0 0 0 6.8 7 3.5 3.5 0 0 0 7 14z" fill="#cfd6e0"/><g fill="#fff"><circle cx="8" cy="18" r="1.1"/><circle cx="12" cy="20" r="1.1"/><circle cx="16" cy="18" r="1.1"/></g>',
  storm: '<path d="M7 14h10a4 4 0 0 0 .4-8A5.5 5.5 0 0 0 6.8 7 3.5 3.5 0 0 0 7 14z" fill="#aab3c0"/><path d="M12.5 14 9.5 19h3l-1 3.5 4-5.5h-3l1.5-3z" fill="#f5d76e"/>',
  fog: '<g stroke="#cfd6e0" stroke-width="1.8" stroke-linecap="round"><path d="M4 9h16M6 13h12M4 17h16"/></g>',
};
function renderWeather(w) {
  const el = $("#weather");
  if (!w) { el.classList.remove("on"); return; }
  const key = w.kind === "clear" ? (w.day ? "clear_day" : "clear_night")
    : w.kind === "partly" ? (w.day ? "clear_day" : "clear_night")
    : ICONS[w.kind] ? w.kind : "cloud";
  el.innerHTML = `<svg viewBox="0 0 24 24">${ICONS[key]}</svg>
    <span class="t">${esc(w.temp)}${esc(w.unit)}</span>
    <span>${esc(w.label)}${w.city ? ` <span class="sep">·</span> ${esc(w.city)}` : ""}</span>`;
  el.classList.add("on");
}

// ------------------------------------------------------------------ events --
// Quando lo sfondo è coperto il QML congela la pagina: chiudiamo prima la
// connessione, altrimenti al ritorno ci sarebbero minuti di eventi arretrati
// (soprattutto lo spettro a 30/s) da smaltire prima di vedere qualcosa.
let es = null;
window.sewPause = (on) => {
  if (on) { if (es) { es.close(); es = null; } }
  else if (!es) connect();
};
function connect() {
  es = new EventSource("/events");
  es.addEventListener("version", (e) => {
    const v = JSON.parse(e.data);
    if (S.version && S.version !== v) location.reload();   // file della pagina aggiornati
    S.version = v;
  });
  es.addEventListener("state", (e) => {
    const prev = S.state.title;
    S.state = JSON.parse(e.data);
    S.recvAt = performance.now() - Math.max(0, Date.now() / 1000 - S.state.ts) * 1000;
    if (S.state.title !== prev) curLine = -2;
    renderNow();
  });
  es.addEventListener("lyrics", (e) => { S.lyrics = JSON.parse(e.data); curLine = -2; });
  es.addEventListener("history", (e) => { S.history = JSON.parse(e.data) || []; renderHistory(); });
  es.addEventListener("upnext", (e) => { S.upnext = JSON.parse(e.data); renderUpnext(); });
  es.addEventListener("weather", (e) => renderWeather(JSON.parse(e.data)));
  es.addEventListener("spectrum", (e) => {
    const v = JSON.parse(e.data);
    for (let i = 0; i < v.length && i < S.specTarget.length; i++) S.specTarget[i] = v[i] / 1000;
    S.lastSpecAt = performance.now();
  });
}

// -------------------------------------------------------------------- loop --
let last = 0, lastFrame = 0;
const minFrame = 1000 / Math.max(OPT.fps, 1) - 1;
function frame(t) {
  requestAnimationFrame(frame);
  const paused = S.state.status !== "Playing";
  if (document.hidden || t - lastFrame < (paused ? minFrame * 2 : minFrame)) return;
  const dt = Math.min((t - (last || t)) / 1000, 0.2);
  last = lastFrame = t;

  stars.rotation.y += dt * 0.006 * OPT.spin;
  stars.rotation.x += dt * 0.002 * OPT.spin;
  starMat.size += (0.16 * (1 + Math.min(bass, 1) * 0.6) - starMat.size) * Math.min(dt * 12, 1);
  camera.position.x = Math.sin(t * 0.00004) * 0.06;
  camera.position.y = Math.cos(t * 0.00003) * 0.03;
  camera.lookAt(0, 0, 0);
  smokeFx.frame(t);
  renderer.render(scene, camera);
  smokeFx.render(t);

  drawViz(t, dt);
  beatFx.update(t);
  updateLyrics();
  updateProgress();
}

const beatFx = createBeat(() => bass, () => S.state.status === "Playing");
const smokeFx = createSmoke(renderer, {
  beat: beatFx, getBass: () => bass,
  isPlaying: () => S.state.status === "Playing", amount: parseFloat(Q.get("smoke") ?? "1") });

resize();
layoutMoon();
renderNow();
tickClock();
setInterval(tickClock, 1000);
if (OPT.demo) demo(); else connect();
requestAnimationFrame(frame);


// Stelle cadenti: ciclo separato a piena frequenza (60 fps), sono veloci e a
// 30 fps scatterebbero. Quando non ce ne sono non disegna niente.
let lastMeteorT = 0;
function meteorFrame(t) {
  requestAnimationFrame(meteorFrame);
  const dt = Math.min((t - (lastMeteorT || t)) / 1000, 0.1);
  lastMeteorT = t;
  if (!document.hidden) drawMeteors(t, dt);
}
requestAnimationFrame(meteorFrame);

// -------------------------------------------------------------------- demo --
// Anteprima senza player: testo segnaposto + spettro sintetico.
function demo() {
  const words = ["I want the world in my hands", "and all I am is a man", "under a sky full of stars",
    "spinning slow in the dark", "we are the light in the night"];
  S.state = { status: "Playing", title: "Demo Track", artist: "Music Wallpaper", art: "", length: 60, position: 0, ts: 0 };
  S.recvAt = performance.now();
  S.lyrics = { title: "Demo Track", artist: "Music Wallpaper", kind: "synced", lines: words.map((w, i) => [1 + i * 4, w]) };
  S.history = [["Candy Paint", "Post Malone"], ["E85", "Don Toliver"], ["Starboy", "The Weeknd"], ["Midnight City", "M83"]]
    .map(([title, artist]) => ({ title, artist, art: "" }));
  S.upnext = { title: "Blinding Lights", artist: "The Weeknd", art: "" };
  renderNow();
  renderUpnext();
  renderWeather({ temp: 7, unit: "°C", label: "Sereno", kind: "clear", day: false });
  setInterval(() => {
    const t = performance.now() / 1000;
    const kick = Math.pow(Math.max(Math.sin(t * Math.PI * 2 * 2), 0), 6);
    for (let i = 0; i < 64; i++) {
      const f = 1 - i / 64;
      S.specTarget[i] = Math.min(1, (kick * f * f * 0.9 + Math.random() * 0.35 * (0.3 + f)) * (0.6 + 0.4 * Math.sin(t + i * 0.2)));
    }
    S.lastSpecAt = performance.now();
    if (position() > 21) { S.recvAt = performance.now(); S.state.position = 0; curLine = -2; }
  }, 33);
}
