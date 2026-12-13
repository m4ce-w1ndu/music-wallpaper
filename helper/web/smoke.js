// Nebbia su tutto lo sfondo, disegnata in WebGL insieme alle stelle.
//
// Le nuvole salgono dal fondo dello schermo, si allargano e si disperdono;
// pulsano con il battito e ogni tanto si illuminano dall'interno come in un
// temporale (il lampo parte da un punto e si propaga a catena alle zone vicine).
//
// Perché WebGL: la nebbia è scurissima e trasparente, e con i normali 8 bit per
// colore le sfumature vengono "a gradini". Qui la densità si accumula in un
// buffer a 16 bit (half float) e il colore finale viene calcolato in uno shader
// che aggiunge il dithering PRIMA dell'arrotondamento a 8 bit: sfumature lisce.
//
// Disattivabile con ?smoke=0, intensità con ?smoke=0.5 / ?smoke=2.

import * as THREE from "./lib/three.module.min.js";

const DIV = 4;                 // unità della simulazione: 1/4 di pixel dello schermo
const RES = 2;                 // il buffer della nebbia è a 1/2 della risoluzione
const MAXP = 400;              // particelle massime
const MAXB = 24;               // lampi contemporanei massimi
const COLORS = [[200, 215, 255], [200, 215, 255], [185, 160, 255], [255, 185, 140]];

export function createSmoke(renderer, { beat, getBass = () => 0, isPlaying, amount = 1 }) {
  if (!(amount > 0)) return { frame() {}, render() {} };

  let w = 0, h = 0;
  const parts = [];
  let lastT = 0, ambient = 0, lastBeat = 0, boost = 0, skip = 0;
  let bolts = [];
  let accentRGB = null;
  let nextStorm = performance.now() + 5000 + Math.random() * 6000;

  // ------------------------------------------------------------- GPU setup --
  // 1) le particelle (quadrati con sfumatura radiale) sommano la loro densità
  //    in un buffer half-float;  2) un quadrato a tutto schermo la trasforma in
  //    colore + lampi + dithering e la fonde sopra le stelle.
  const rt = new THREE.WebGLRenderTarget(1, 1, {
    type: THREE.HalfFloatType, format: THREE.RGBAFormat,
    minFilter: THREE.LinearFilter, magFilter: THREE.LinearFilter, depthBuffer: false,
  });
  const pCam = new THREE.OrthographicCamera(0, 1, 0, 1, -1, 1);   // coordinate = unità della simulazione

  const quad = new THREE.PlaneGeometry(2, 2);
  const pGeo = new THREE.InstancedBufferGeometry();
  pGeo.index = quad.index;
  pGeo.setAttribute("position", quad.getAttribute("position"));
  const aPos = new THREE.InstancedBufferAttribute(new Float32Array(MAXP * 2), 2);
  const aRA = new THREE.InstancedBufferAttribute(new Float32Array(MAXP * 2), 2);   // raggio, densità
  aPos.setUsage(THREE.DynamicDrawUsage); aRA.setUsage(THREE.DynamicDrawUsage);
  pGeo.setAttribute("aPos", aPos);
  pGeo.setAttribute("aRA", aRA);
  const pMat = new THREE.RawShaderMaterial({
    vertexShader: `
      precision highp float;
      attribute vec3 position; attribute vec2 aPos; attribute vec2 aRA;
      uniform mat4 projectionMatrix;
      varying vec2 vUv; varying float vA;
      void main() {
        vUv = position.xy; vA = aRA.y;
        gl_Position = projectionMatrix * vec4(aPos + position.xy * aRA.x, 0.0, 1.0);
      }`,
    fragmentShader: `
      precision highp float;
      varying vec2 vUv; varying float vA;
      void main() {
        float d = length(vUv);
        if (d >= 1.0) discard;
        gl_FragColor = vec4(vA * (1.0 - d), 0.0, 0.0, 1.0);   // stessa sfumatura lineare di prima
      }`,
    blending: THREE.CustomBlending, blendEquation: THREE.AddEquation,
    blendSrc: THREE.OneFactor, blendDst: THREE.OneFactor,
    depthTest: false, depthWrite: false, transparent: true,
    side: THREE.DoubleSide,              // la y verso il basso inverte il verso dei triangoli
  });
  const pMesh = new THREE.Mesh(pGeo, pMat);
  pMesh.frustumCulled = false;
  const pScene = new THREE.Scene();
  pScene.add(pMesh);

  const boltPos = Array.from({ length: MAXB }, () => new THREE.Vector3());   // x, y, raggio
  const boltCol = Array.from({ length: MAXB }, () => new THREE.Vector4());   // r, g, b, intensità
  const fMat = new THREE.RawShaderMaterial({
    uniforms: {
      uDens: { value: rt.texture }, uSize: { value: new THREE.Vector2(1, 1) },
      uBoost: { value: 0 }, uCount: { value: 0 },
      uBoltPos: { value: boltPos }, uBoltCol: { value: boltCol },
      uSeed: { value: 0 },
    },
    vertexShader: `
      precision highp float;
      attribute vec3 position; varying vec2 vUv;
      void main() { vUv = position.xy * 0.5 + 0.5; gl_Position = vec4(position.xy, 0.0, 1.0); }`,
    fragmentShader: `
      precision highp float;
      varying vec2 vUv;
      uniform sampler2D uDens; uniform vec2 uSize; uniform float uBoost; uniform int uCount;
      uniform vec3 uBoltPos[${MAXB}]; uniform vec4 uBoltCol[${MAXB}]; uniform float uSeed;
      // rumore per pixel (hash) per il dithering
      float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233)) + uSeed) * 43758.5453); }
      void main() {
        float dens = texture2D(uDens, vUv).r * 0.85 * (1.0 + 0.6 * uBoost);
        vec2 p = vec2(vUv.x, 1.0 - vUv.y) * uSize;        // coordinate della simulazione
        vec3 col = vec3(212.0, 214.0, 218.0) / 255.0;
        float gain = 0.0; vec3 tint = vec3(0.0); float tintW = 0.0; vec3 glow = vec3(0.0);
        for (int i = 0; i < ${MAXB}; i++) {
          if (i >= uCount) break;
          float f = uBoltCol[i].a;
          float d = length(p - uBoltPos[i].xy) / uBoltPos[i].z;
          gain = max(gain, f * max(0.0, 1.0 - d / 1.4));                  // la nube si addensa
          float t = 0.6 * f * max(0.0, 1.0 - d / 1.3);                     // e si colora
          tint += uBoltCol[i].rgb * t; tintW += t;
          glow += uBoltCol[i].rgb * 0.12 * f * max(0.0, 1.0 - d);          // bagliore morbido
        }
        dens *= 1.0 + 2.5 * gain;
        if (tintW > 0.0) col = mix(col, tint / tintW, min(tintW, 1.0));
        float a = 1.0 - exp(-dens);                                       // copertura
        vec3 rgb = col * a + glow * min(1.0, dens * 6.0);
        // dithering triangolare di ±1 livello, aggiunto prima dell'arrotondamento a 8 bit
        vec2 fc = gl_FragCoord.xy;
        float n = hash(fc) + hash(fc + 17.31) - 1.0;
        rgb += n / 255.0;
        gl_FragColor = vec4(max(rgb, 0.0), a);                            // premoltiplicato
      }`,
    blending: THREE.CustomBlending, blendEquation: THREE.AddEquation,
    blendSrc: THREE.OneFactor, blendDst: THREE.OneMinusSrcAlphaFactor,
    depthTest: false, depthWrite: false, transparent: true,
  });
  const fMesh = new THREE.Mesh(new THREE.PlaneGeometry(2, 2), fMat);
  fMesh.frustumCulled = false;
  const fScene = new THREE.Scene();
  fScene.add(fMesh);
  const fCam = new THREE.Camera();

  function resize() {
    w = Math.ceil(innerWidth / DIV); h = Math.ceil(innerHeight / DIV);
    rt.setSize(w * RES, h * RES);
    pCam.right = w; pCam.bottom = h; pCam.updateProjectionMatrix();
    fMat.uniforms.uSize.value.set(w, h);
  }
  addEventListener("resize", resize);
  resize();

  // ------------------------------------------------------------ simulazione --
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
    if (parts.length >= MAXP) return;
    parts.push({
      x, y,
      vx: (Math.random() - 0.5) * 1.5,
      vy: -(3 + Math.random() * 2.5) * 1.2,
      r: 10 + Math.random() * 10,
      grow: 2.5 + Math.random() * 3.5,
      a: 0.02 * amount * (0.7 + Math.random() * 0.6),
      life: 0, dur: 22 + Math.random() * 16, seed: Math.random() * 100,
    });
  }

  for (let i = 0; i < 72; i++) {           // all'avvio lo schermo parte già un po' nebbioso
    spawn(Math.random() * w, h * (0.25 + Math.random() * 0.8));
    const p = parts[parts.length - 1];
    p.life = Math.random() * p.dur * 0.5; p.r += p.grow * p.life;
  }

  function cloudNear(x, y) {
    let best = null, bd = Infinity;
    for (const p of parts) {
      if (p.r < 18 || p.life < 2 || p.y < h * 0.08 || p.y > h * 0.95) continue;
      const d = (p.x - x) ** 2 + (p.y - y) ** 2;
      if (d < bd) { bd = d; best = p; }
    }
    return best;
  }

  // Temporale: catena di 4-8 lampi, ognuno parte poco dopo il precedente da una
  // zona di nube vicina; ogni tanto la catena si divide in due rami.
  function startStorm(t) {
    // di solito il colore della copertina, ogni tanto uno dei colori "classici"
    const c0 = accentRGB && Math.random() < 0.75 ? accentRGB.map(Math.round) : COLORS[(Math.random() * COLORS.length) | 0];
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

  function level(b, t) {
    const e = (t - b.t0) / 1000;
    if (e < 0) return 0;
    let f = e < 0.06 ? e / 0.06 : Math.exp(-(e - 0.06) * 2.6);
    if (b.flicker) f = Math.max(f, 0.75 * Math.exp(-(((e - 0.22) / 0.05) ** 2)));
    return f * b.power;
  }

  function step(t) {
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
    if (!bolts.length && t > nextStorm + (playing ? 8000 : 0)) {
      startStorm(t);
      nextStorm = t + 9000 + Math.random() * 14000;
    }
    ambient -= dt;
    if (ambient <= 0) {
      spawn(sparseX(), h * (0.6 + Math.random() * 0.45));
      ambient = (playing ? 0.2 : 0.28) / amount;
    }
    let n = 0;
    for (let i = parts.length - 1; i >= 0; i--) {
      const p = parts[i];
      p.life += dt;
      const k = p.life / p.dur;
      if (k >= 1 || p.y < -p.r * 2) { parts.splice(i, 1); continue; }
      p.vx += Math.sin(p.life * 0.7 + p.seed + p.y * 0.05) * 0.9 * dt;
      p.vy *= 1 - 0.04 * dt;
      p.x += p.vx * dt; p.y += p.vy * dt;
      if (p.x < -p.r) p.x += w + 2 * p.r; else if (p.x > w + p.r) p.x -= w + 2 * p.r;
      p.r += p.grow * dt;
      aPos.array[n * 2] = p.x; aPos.array[n * 2 + 1] = p.y;
      aRA.array[n * 2] = p.r; aRA.array[n * 2 + 1] = p.a * Math.min(k * 6, 1) * (1 - k);
      n++;
    }
    pGeo.instanceCount = n;
    aPos.needsUpdate = aRA.needsUpdate = true;
    return n;
  }

  return {
    flashNow: (t = performance.now()) => startStorm(t),
    setAccent: (rgb) => { accentRGB = rgb ? [...rgb] : null; },
    // aggiorna la simulazione e il buffer di densità (a frame alterni se non ci sono lampi)
    frame(t) {
      if (!bolts.length && (skip++ & 1)) return;
      step(t);
      const prev = renderer.getRenderTarget();
      renderer.setRenderTarget(rt);
      renderer.setClearColor(0x000000, 0);
      renderer.clear();
      renderer.render(pScene, pCam);
      renderer.setRenderTarget(prev);
      renderer.setClearColor(0x000000, 1);
    },
    // disegna la nebbia sopra le stelle (va chiamato dopo il render delle stelle)
    render(t) {
      bolts = bolts.filter((b) => t - b.t0 < 2600);
      let c = 0;
      for (const b of bolts) {
        const f = level(b, t);
        if (f <= 0.01 || c >= MAXB) continue;
        boltPos[c].set(b.x, b.y, b.r);
        boltCol[c].set(b.c[0] / 255, b.c[1] / 255, b.c[2] / 255, f);
        c++;
      }
      fMat.uniforms.uCount.value = c;
      fMat.uniforms.uBoost.value = boost;
      const ac = renderer.autoClear;
      renderer.autoClear = false;
      renderer.render(fScene, fCam);
      renderer.autoClear = ac;
    },
  };
}
