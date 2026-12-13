package org.luca.spotifyvinyl;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static android.opengl.GLES30.*;

/**
 * Nebbia + temporali (porting di helper/web/smoke.js): le particelle sommano la
 * loro densità in un buffer half float, poi uno shader a tutto schermo la colora,
 * aggiunge i lampi e il dithering e la fonde sopra le stelle.
 */
final class Smoke {
    static final int RES = 2, MAXP = 400, MAXB = 24;
    static final int[][] COLORS = {{200, 215, 255}, {200, 215, 255}, {185, 160, 255}, {255, 185, 140}};

    static final class P { float x, y, vx, vy, r, grow, a, life, dur, seed; }
    static final class Bolt { float x, y, r, power; double t0; int[] c; boolean flicker; }

    final Random rnd = new Random();
    final List<P> parts = new ArrayList<>();
    List<Bolt> bolts = new ArrayList<>();
    float w = 1, h = 1, amount = 1;
    double lastT = 0, nextStorm;
    float ambient = 0, boost = 0;
    long lastBeat = 0;
    int skip = 0;
    float[] accent;   // colore della copertina (0..255) o null

    private Gl.Prog pProg, fProg;
    private int quadBuf, instBuf, fbo, tex, fsBuf;
    private int texW, texH;
    private final FloatBuffer inst = Gl.floats(MAXP * 4);
    private final float[] boltPos = new float[MAXB * 3], boltCol = new float[MAXB * 4];
    private float seed = 0;

    Smoke(double now) { nextStorm = now + 5000 + rnd.nextFloat() * 6000; }

    float r() { return rnd.nextFloat(); }

    void init() {
        pProg = Gl.prog(
            "#version 300 es\n" +
            "layout(location=0) in vec2 aCorner; layout(location=1) in vec4 aP;\n" +
            "uniform vec2 uSize; out vec2 vUv; out float vA;\n" +
            "void main(){ vUv=aCorner; vA=aP.w; vec2 p=aP.xy+aCorner*aP.z;\n" +
            "  gl_Position=vec4(p.x/uSize.x*2.0-1.0, 1.0-p.y/uSize.y*2.0, 0.0, 1.0); }",
            "#version 300 es\nprecision highp float;\n" +
            "in vec2 vUv; in float vA; out vec4 o;\n" +
            "void main(){ float d=length(vUv); if(d>=1.0) discard; o=vec4(vA*(1.0-d),0.0,0.0,1.0); }");
        fProg = Gl.prog(
            "#version 300 es\nlayout(location=0) in vec2 aCorner; out vec2 vUv;\n" +
            "void main(){ vUv=aCorner*0.5+0.5; gl_Position=vec4(aCorner,0.0,1.0); }",
            "#version 300 es\nprecision highp float;\n" +
            "in vec2 vUv; out vec4 o;\n" +
            "uniform sampler2D uDens; uniform vec2 uSize; uniform float uBoost; uniform int uCount;\n" +
            "uniform vec3 uBoltPos[" + MAXB + "]; uniform vec4 uBoltCol[" + MAXB + "]; uniform float uSeed;\n" +
            "float hash(vec2 p){ return fract(sin(dot(p, vec2(12.9898,78.233))+uSeed)*43758.5453); }\n" +
            "void main(){\n" +
            "  float dens=texture(uDens,vUv).r*0.85*(1.0+0.6*uBoost);\n" +
            "  vec2 p=vec2(vUv.x,1.0-vUv.y)*uSize;\n" +
            "  vec3 col=vec3(212.0,214.0,218.0)/255.0;\n" +
            "  float gain=0.0; vec3 tint=vec3(0.0); float tintW=0.0; vec3 glow=vec3(0.0);\n" +
            "  for(int i=0;i<" + MAXB + ";i++){ if(i>=uCount) break;\n" +
            "    float f=uBoltCol[i].a; float d=length(p-uBoltPos[i].xy)/uBoltPos[i].z;\n" +
            "    gain=max(gain, f*max(0.0,1.0-d/1.4));\n" +
            "    float t=0.6*f*max(0.0,1.0-d/1.3); tint+=uBoltCol[i].rgb*t; tintW+=t;\n" +
            "    glow+=uBoltCol[i].rgb*0.12*f*max(0.0,1.0-d); }\n" +
            "  dens*=1.0+2.5*gain;\n" +
            "  if(tintW>0.0) col=mix(col,tint/tintW,min(tintW,1.0));\n" +
            "  float a=1.0-exp(-dens);\n" +
            "  vec3 rgb=col*a+glow*min(1.0,dens*6.0);\n" +
            "  vec2 fc=gl_FragCoord.xy; float n=hash(fc)+hash(fc+17.31)-1.0;\n" +
            "  rgb+=n/255.0;\n" +
            "  o=vec4(max(rgb,0.0),a); }");
        quadBuf = Gl.buffer();
        FloatBuffer q = Gl.floats(8);
        q.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).position(0);
        glBindBuffer(GL_ARRAY_BUFFER, quadBuf);
        glBufferData(GL_ARRAY_BUFFER, 32, q, GL_STATIC_DRAW);
        instBuf = Gl.buffer();
        glBindBuffer(GL_ARRAY_BUFFER, instBuf);
        glBufferData(GL_ARRAY_BUFFER, MAXP * 16, null, GL_DYNAMIC_DRAW);
        int[] t = new int[2];
        glGenFramebuffers(1, t, 0); fbo = t[0];
        glGenTextures(1, t, 1); tex = t[1];
    }

    /** w,h: dimensioni della simulazione (circa 1/6 dei pixel dello schermo). */
    void resize(float sw, float sh) {
        boolean first = w <= 1;
        w = sw; h = sh;
        texW = Math.max(1, (int) Math.ceil(w * RES)); texH = Math.max(1, (int) Math.ceil(h * RES));
        boolean half = Gl.hasExt("color_buffer_half_float") || Gl.hasExt("color_buffer_float");
        glBindTexture(GL_TEXTURE_2D, tex);
        if (half) glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, texW, texH, 0, GL_RGBA, GL_HALF_FLOAT, null);
        else glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, texW, texH, 0, GL_RGBA, GL_UNSIGNED_BYTE, null);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        if (first) {
            parts.clear();
            for (int i = 0; i < 72; i++) {           // all'avvio lo schermo parte già un po' nebbioso
                spawn(r() * w, h * (0.25f + r() * 0.8f));
                P p = parts.get(parts.size() - 1);
                p.life = r() * p.dur * 0.5f; p.r += p.grow * p.life;
            }
        }
    }

    private float sparseX() {
        final int COLS = 10;
        float[] dens = new float[COLS];
        for (P p : parts) {
            int c = (int) Math.floor(p.x / w * COLS);
            if (c >= 0 && c < COLS) dens[c] += p.a * p.r * (1 - p.life / p.dur);
        }
        int best = 0;
        for (int c = 1; c < COLS; c++) if (dens[c] < dens[best]) best = c;
        return (best + r()) * (w / COLS);
    }

    private void spawn(float x, float y) {
        if (parts.size() >= MAXP) return;
        P p = new P();
        p.x = x; p.y = y;
        p.vx = (r() - 0.5f) * 1.5f;
        p.vy = -(3 + r() * 2.5f) * 1.2f;
        p.r = 10 + r() * 10;
        p.grow = 2.5f + r() * 3.5f;
        p.a = 0.02f * amount * (0.7f + r() * 0.6f);
        p.dur = 22 + r() * 16; p.seed = r() * 100;
        parts.add(p);
    }

    private P cloudNear(float x, float y) {
        P best = null; float bd = Float.MAX_VALUE;
        for (P p : parts) {
            if (p.r < 18 || p.life < 2 || p.y < h * 0.08f || p.y > h * 0.95f) continue;
            float d = (p.x - x) * (p.x - x) + (p.y - y) * (p.y - y);
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    void startStorm(double t) {
        int[] c0;
        if (accent != null && r() < 0.75f) c0 = new int[]{Math.round(accent[0]), Math.round(accent[1]), Math.round(accent[2])};
        else c0 = COLORS[rnd.nextInt(COLORS.length)];
        P s = cloudNear(r() * w, h * (0.25f + r() * 0.5f));
        float sx = s != null ? s.x : r() * w, sy = s != null ? s.y : h * (0.3f + r() * 0.5f);
        int n = 4 + rnd.nextInt(5);
        List<float[]> heads = new ArrayList<>();   // x, y, dir, delay, power
        heads.add(new float[]{sx, sy, r() < 0.5f ? -1 : 1, 0, 1});
        for (int i = 0; i < n && !heads.isEmpty(); i++) {
            List<float[]> next = new ArrayList<>();
            for (float[] hd : heads) {
                Bolt b = new Bolt();
                b.x = hd[0]; b.y = hd[1]; b.t0 = t + hd[3]; b.r = 38 + r() * 34;
                b.power = hd[4]; b.c = c0; b.flicker = r() < 0.35f;
                bolts.add(b);
                int branches = r() < 0.22f ? 2 : 1;
                for (int k = 0; k < branches; k++) {
                    float dir = k > 0 ? -hd[2] : hd[2];
                    double ang = (r() - 0.5) * 1.3 + (dir < 0 ? Math.PI : 0);
                    float step = 45 + r() * 45;
                    float tx = hd[0] + (float) Math.cos(ang) * step, ty = hd[1] + (float) Math.sin(ang) * step * 0.6f;
                    P near = cloudNear(tx, ty);
                    float px = tx, py = ty;
                    if (near != null && Math.hypot(near.x - tx, near.y - ty) < step * 0.8f) { px = near.x; py = near.y; }
                    if (px < -20 || px > w + 20 || py < 0 || py > h) continue;
                    next.add(new float[]{px, py, dir, hd[3] + 70 + r() * 150, hd[4] * (0.72f + r() * 0.2f)});
                }
            }
            heads = next.size() > 2 ? next.subList(0, 2) : next;
        }
    }

    private static float level(Bolt b, double t) {
        double e = (t - b.t0) / 1000;
        if (e < 0) return 0;
        double f = e < 0.06 ? e / 0.06 : Math.exp(-(e - 0.06) * 2.6);
        if (b.flicker) f = Math.max(f, 0.75 * Math.exp(-Math.pow((e - 0.22) / 0.05, 2)));
        return (float) (f * b.power);
    }

    private int step(double t, Beat beat, float bass, boolean playing) {
        float dt = (float) Math.min((t - (lastT == 0 ? t : lastT)) / 1000, 0.25);
        lastT = t;
        if (beat.last != lastBeat) {
            lastBeat = beat.last;
            if (beat.real && playing) {
                boost = 1;
                if (bolts.isEmpty() && t > nextStorm && bass > 0.6f) {   // temporale su un colpo forte
                    startStorm(t);
                    nextStorm = t + 7000 + r() * 13000;
                }
            }
        }
        boost *= Math.exp(-dt * 5);
        if (bolts.isEmpty() && t > nextStorm + (playing ? 8000 : 0)) {
            startStorm(t);
            nextStorm = t + 9000 + r() * 14000;
        }
        ambient -= dt;
        if (ambient <= 0) {
            spawn(sparseX(), h * (0.6f + r() * 0.45f));
            ambient = (playing ? 0.2f : 0.28f) / amount;
        }
        inst.position(0);
        int n = 0;
        for (int i = parts.size() - 1; i >= 0; i--) {
            P p = parts.get(i);
            p.life += dt;
            float k = p.life / p.dur;
            if (k >= 1 || p.y < -p.r * 2) { parts.remove(i); continue; }
            p.vx += Math.sin(p.life * 0.7 + p.seed + p.y * 0.05) * 0.9 * dt;
            p.vy *= 1 - 0.04f * dt;
            p.x += p.vx * dt; p.y += p.vy * dt;
            if (p.x < -p.r) p.x += w + 2 * p.r; else if (p.x > w + p.r) p.x -= w + 2 * p.r;
            p.r += p.grow * dt;
            inst.put(p.x).put(p.y).put(p.r).put(p.a * Math.min(k * 6, 1) * (1 - k));
            n++;
        }
        inst.position(0);
        return n;
    }

    /** Aggiorna la simulazione e il buffer di densità (a frame alterni se non ci sono lampi). */
    void frame(double t, Beat beat, float bass, boolean playing) {
        if (bolts.isEmpty() && (skip++ & 1) != 0) return;
        int n = step(t, beat, bass, playing);
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glViewport(0, 0, texW, texH);
        glClearColor(0, 0, 0, 0);
        glClear(GL_COLOR_BUFFER_BIT);
        if (n > 0) {
            pProg.use();
            glUniform2f(pProg.u("uSize"), w, h);
            glEnable(GL_BLEND); glBlendEquation(GL_FUNC_ADD); glBlendFunc(GL_ONE, GL_ONE);
            glBindBuffer(GL_ARRAY_BUFFER, quadBuf);
            glEnableVertexAttribArray(0);
            glVertexAttribPointer(0, 2, GL_FLOAT, false, 8, 0);
            glVertexAttribDivisor(0, 0);
            glBindBuffer(GL_ARRAY_BUFFER, instBuf);
            glBufferSubData(GL_ARRAY_BUFFER, 0, n * 16, inst);
            glEnableVertexAttribArray(1);
            glVertexAttribPointer(1, 4, GL_FLOAT, false, 16, 0);
            glVertexAttribDivisor(1, 1);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, n);
            glVertexAttribDivisor(1, 0);
            glDisableVertexAttribArray(1);
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
    }

    /** Disegna la nebbia sopra le stelle. */
    void render(double t, int screenW, int screenH) {
        glViewport(0, 0, screenW, screenH);
        List<Bolt> keep = new ArrayList<>();
        for (Bolt b : bolts) if (t - b.t0 < 2600) keep.add(b);
        bolts = keep;
        int c = 0;
        for (Bolt b : bolts) {
            float f = level(b, t);
            if (f <= 0.01f || c >= MAXB) continue;
            boltPos[c * 3] = b.x; boltPos[c * 3 + 1] = b.y; boltPos[c * 3 + 2] = b.r;
            boltCol[c * 4] = b.c[0] / 255f; boltCol[c * 4 + 1] = b.c[1] / 255f; boltCol[c * 4 + 2] = b.c[2] / 255f; boltCol[c * 4 + 3] = f;
            c++;
        }
        fProg.use();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, tex);
        glUniform1i(fProg.u("uDens"), 0);
        glUniform2f(fProg.u("uSize"), w, h);
        glUniform1f(fProg.u("uBoost"), boost);
        glUniform1i(fProg.u("uCount"), c);
        glUniform1f(fProg.u("uSeed"), seed);
        if (c > 0) {
            glUniform3fv(fProg.u("uBoltPos"), c, boltPos, 0);
            glUniform4fv(fProg.u("uBoltCol"), c, boltCol, 0);
        }
        Gl.blendPremul();
        glBindBuffer(GL_ARRAY_BUFFER, quadBuf);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 8, 0);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    }

    boolean busy() { return !bolts.isEmpty(); }
}
