package org.luca.spotifyvinyl;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.opengl.Matrix;
import android.text.TextPaint;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

import static android.opengl.GLES30.*;

/**
 * Tutta la scena per il telefono (verticale): stelle 3D, nebbia e lampi, stelle
 * cadenti, testi parola per parola, visualizzatore circolare con la copertina e
 * vinile in basso a sinistra con avanzamento, prossimo e ultimi brani.
 * Coordinate in pixel dello schermo, y verso il basso. Colori premoltiplicati.
 */
final class Scene {
    // ------------------------------------------------------------- shader --
    static final String QUAD_VS = "#version 300 es\n" +
        "layout(location=0) in vec2 aCorner;\n" +
        "uniform vec2 uOrigin, uAx, uAy, uScreen; out vec2 vUv;\n" +
        "void main(){ vUv=aCorner; vec2 p=uOrigin+aCorner.x*uAx+aCorner.y*uAy;\n" +
        "  gl_Position=vec4(p.x/uScreen.x*2.0-1.0, 1.0-p.y/uScreen.y*2.0, 0.0, 1.0); }";

    static final String TEX_FS = "#version 300 es\nprecision mediump float;\n" +
        "in vec2 vUv; out vec4 o; uniform sampler2D uTex, uTexB; uniform vec4 uRect; uniform float uAlpha, uBlur;\n" +
        "void main(){ vec2 uv=uRect.xy+vUv*uRect.zw; vec4 c=texture(uTex,uv);\n" +
        "  if(uBlur>0.0) c=mix(c,texture(uTexB,uv),uBlur); o=c*uAlpha; }";

    // copertina al centro del visualizzatore: immagine rotonda + anello + alone colorato
    static final String ART_FS = "#version 300 es\nprecision highp float;\n" +
        "in vec2 vUv; out vec4 o; uniform sampler2D uTex; uniform float uHas, uR, uHalf, uRing, uSpread, uSigma, uAlpha;\n" +
        "uniform vec3 uGlow;\n" +
        "void main(){ vec2 p=(vUv-0.5)*2.0*uHalf; float d=length(p);\n" +
        "  vec4 c=vec4(0.0);\n" +
        "  float e=d-uR-uSpread; float g=0.55*(e<0.0?1.0:exp(-e*e/(2.0*uSigma*uSigma)));\n" +
        "  c=vec4(uGlow*g,g);\n" +
        "  float ring=clamp(uR+uRing-d+0.5,0.0,1.0)*clamp(d-uR+0.5,0.0,1.0);\n" +
        "  c=vec4(0.5)*ring+c*(1.0-0.5*ring);\n" +
        "  float inside=clamp(uR-d+0.5,0.0,1.0);\n" +
        "  vec3 img;\n" +
        "  if(uHas>0.5){ img=texture(uTex,p/(2.0*uR)+0.5).rgb; float l=dot(img,vec3(0.2126,0.7152,0.0722));\n" +
        "    img=mix(img,vec3(l),0.35); img=(img-0.5)*1.05+0.5; }\n" +
        "  else { float k=length(p/(2.0*uR)+0.5-vec2(0.35,0.30))/0.9; img=mix(vec3(0x3a,0x41,0x50)/255.0,vec3(0x0b,0x0d,0x10)/255.0,clamp(k,0.0,1.0)); }\n" +
        "  c=vec4(clamp(img,0.0,1.0),1.0)*inside+c*(1.0-inside);\n" +
        "  o=c*uAlpha; }";

    // vinile: solchi, anelli, etichetta con la copertina che gira, foro, riflesso, ombra, avanzamento
    static final String VINYL_FS = "#version 300 es\nprecision highp float;\n" +
        "in vec2 vUv; out vec4 o; uniform sampler2D uTex; uniform float uHas, uR, uHalf, uS, uSpin, uProg, uAlpha;\n" +
        "const float PI=3.14159265;\n" +
        "vec4 over(vec4 top, vec4 bot){ return top+bot*(1.0-top.a); }\n" +
        "void main(){ vec2 p=(vUv-0.5)*2.0*uHalf; float d=length(p); float R=uR;\n" +
        "  vec4 c=vec4(0.0);\n" +
        // ombra e alone esterni
        "  float sd=length(p-vec2(0.0,14.0*uS)); float sh=0.85*(1.0-smoothstep(R*0.85,R+40.0*uS,sd));\n" +
        "  float gl=0.10*(1.0-smoothstep(R,R+70.0*uS,d));\n" +
        "  c=over(vec4(vec3(200.0,220.0,255.0)/255.0*gl,gl), vec4(0.0,0.0,0.0,sh));\n" +
        "  float edge=clamp(R+2.0*uS-d+0.5,0.0,1.0); c=over(vec4(vec3(0x1e)/255.0,1.0)*edge,c);\n" +
        "  float inD=clamp(R-d+0.5,0.0,1.0);\n" +
        "  if(inD>0.0){\n" +
        "    float g=mod(d/uS,2.6); vec3 disc=mix(vec3(0x0c,0x0c,0x0d)/255.0,vec3(0x19,0x19,0x1b)/255.0,smoothstep(1.0,1.6,g));\n" +
        "    float rr=d/(R*1.41421);\n" +
        "    float band=0.05*step(0.345,rr)*step(rr,0.352)+0.045*step(0.475,rr)*step(rr,0.482)+0.05*step(0.615,rr)*step(rr,0.622);\n" +
        "    disc=disc*(1.0-band)+band;\n" +
        "    vec4 dc=vec4(disc,1.0);\n" +
        "    float L=R*0.56;\n" +
        "    float ring1=clamp(L+5.0*uS-d+0.5,0.0,1.0);\n" +
        "    dc=over(vec4(vec3(0.06),0.06)*ring1,dc);\n" +
        "    float ring2=clamp(L+3.0*uS-d+0.5,0.0,1.0);\n" +
        "    dc=over(vec4(vec3(0x0a)/255.0,1.0)*ring2,dc);\n" +
        "    float inL=clamp(L-d+0.5,0.0,1.0);\n" +
        "    if(inL>0.0){ float ca=cos(uSpin), sa=sin(uSpin); vec2 q=vec2(ca*p.x+sa*p.y, -sa*p.x+ca*p.y);\n" +
        "      vec3 lab; if(uHas>0.5) lab=texture(uTex,q/(2.0*L)+0.5).rgb;\n" +
        "      else { float k=length(q/(2.0*L)+0.5-vec2(0.35,0.30))/0.9; lab=mix(vec3(0x3a,0x41,0x50)/255.0,vec3(0x12,0x15,0x1b)/255.0,clamp(k,0.0,1.0)); }\n" +
        "      dc=over(vec4(lab,1.0)*inL,dc);\n" +
        "      float hr=L*0.07; float hole=clamp(hr-d+0.5,0.0,1.0); float hring=clamp(hr+1.0*uS-d+0.5,0.0,1.0)*(1.0-hole);\n" +
        "      dc=over(vec4(vec3(0.15),0.15)*hring,dc); dc=over(vec4(vec3(0x05)/255.0,1.0)*hole,dc); }\n" +
        // riflesso fisso: conic-gradient(from 20deg ...), angolo 0 = in alto, senso orario
        "    float ang=mod(degrees(atan(p.x,-p.y))-20.0+360.0,360.0);\n" +
        "    float rf=0.0;\n" +
        "    if(ang<25.0) rf=0.13*ang/25.0; else if(ang<55.0) rf=0.13*(55.0-ang)/30.0;\n" +
        "    else if(ang>=180.0&&ang<205.0) rf=0.10*(ang-180.0)/25.0; else if(ang>=205.0&&ang<235.0) rf=0.10*(235.0-ang)/30.0;\n" +
        "    dc=over(vec4(vec3(rf),rf),dc);\n" +
        "    c=over(dc*inD,c);\n" +
        "  }\n" +
        // arco di avanzamento (parte dall'alto, senso orario)
        "  if(uProg>0.0){ float rp=0.48*(2.0*R+28.0*uS); float sw=0.003*(2.0*R+28.0*uS);\n" +
        "    float a=mod(atan(p.x,-p.y)+2.0*PI,2.0*PI); float len=uProg*2.0*PI;\n" +
        "    float da=d-rp; float on;\n" +
        "    if(a<=len) on=abs(da);\n" +
        "    else { vec2 s=vec2(0.0,-rp); vec2 e=rp*vec2(sin(len),-cos(len)); on=min(length(p-s),length(p-e)); }\n" +
        "    float line=clamp(sw+0.5-on,0.0,1.0)*0.75; float halo=0.35*exp(-max(on-sw,0.0)/(2.0*uS));\n" +
        "    float pa=max(line,halo*0.6); c=over(vec4(vec3(pa),pa),c); }\n" +
        "  o=c*uAlpha; }";

    static final String DOT_FS = "#version 300 es\nprecision mediump float;\n" +
        "in vec2 vUv; out vec4 o; uniform vec4 uCol; uniform float uCore;\n" +
        "void main(){ float d=length(vUv-0.5)*2.0; float core=clamp((uCore-d)/0.08+0.5,0.0,1.0);\n" +
        "  float glow=(1.0-smoothstep(uCore,1.0,d))*0.9*0.6; float a=max(core,glow*(1.0-core));\n" +
        "  vec3 rgb=mix(vec3(200.0,225.0,255.0)/255.0,uCol.rgb,core);\n" +
        "  o=vec4(rgb,1.0)*a*uCol.a; }";

    static final String LINE_VS = "#version 300 es\n" +
        "layout(location=0) in vec2 aPos; layout(location=1) in vec4 aCol; layout(location=2) in vec4 aLoc;\n" +
        "uniform vec2 uScreen; out vec4 vCol; out vec4 vLoc;\n" +
        "void main(){ vCol=aCol; vLoc=aLoc; gl_Position=vec4(aPos.x/uScreen.x*2.0-1.0, 1.0-aPos.y/uScreen.y*2.0, 0.0, 1.0); }";
    // segmento con estremi arrotondati e bordi sfumati; scarta i pixel vuoti (per lo stencil)
    static final String LINE_FS = "#version 300 es\nprecision highp float;\n" +
        "in vec4 vCol; in vec4 vLoc; out vec4 o;\n" +
        "void main(){ float dx=clamp(vLoc.x,0.0,vLoc.z); float d=length(vec2(vLoc.x-dx,vLoc.y));\n" +
        "  float a=clamp(vLoc.w-d+0.5,0.0,1.0); if(a<0.02) discard; o=vCol*a; }";

    static final String STAR_VS = "#version 300 es\n" +
        "layout(location=0) in vec3 aPos; layout(location=1) in vec3 aCol;\n" +
        "uniform mat4 uMV, uP; uniform float uSize, uScale; out vec3 vCol;\n" +
        "void main(){ vec4 mv=uMV*vec4(aPos,1.0); gl_Position=uP*mv; vCol=aCol;\n" +
        "  gl_PointSize=max(uSize*uScale/-mv.z,1.0); }";
    static final String STAR_FS = "#version 300 es\nprecision mediump float;\n" +
        "in vec3 vCol; out vec4 o;\n" +
        "void main(){ float d=length(gl_PointCoord-0.5)*2.0; float a=1.0-smoothstep(0.6,1.0,d); o=vec4(vCol,1.0)*a; }";

    // ------------------------------------------------------------- stato --
    final Context ctx; final Media media; final Lyrics lyrics; final Audio audio;
    final Painter painter;
    final Random rnd = new Random();
    final Beat beat = new Beat();
    Smoke smoke;

    int W = 1, H = 1;
    float u = 1;            // unità: larghezza schermo / 430 (≈ dp)
    float S;                // px CSS del desktop -> px del telefono, per le voci attorno al vinile
    float V;                // idem per il visualizzatore

    private Gl.Prog pTex, pArt, pVinyl, pDot, pLine, pStar;
    private int quadBuf, lineBuf, starBuf;
    private static final int STARS = 7000;
    private final FloatBuffer lineData = Gl.floats(6 * 10 * 400);
    private int lineVerts = 0;

    // stelle
    private float rotX, rotY, starSize = 0.16f;
    private final float[] mP = new float[16], mV = new float[16], mM = new float[16], mMV = new float[16];

    // spettro
    final float[] spec = new float[Audio.BANDS], specTarget = new float[Audio.BANDS];
    double lastSpecAt = -1e9; float bass;
    boolean demo;

    // colore della copertina
    static final float[] NEUTRAL = {200, 225, 255};
    final float[] accent = NEUTRAL.clone(), accentTarget = NEUTRAL.clone();
    private Bitmap artSeen;
    private int artTex; private boolean hasArt;

    // visibilità (spento quando Spotify è chiuso, attenuato in pausa)
    private float offA = 0, idleA = 1; private double inactiveSince = 0;
    private float spin = 0;
    private double pressAt = -1e9;
    // schermata di blocco: Android ci mette orologio, scheda multimediale e notifiche,
    // quindi restano solo cielo e un vinile più piccolo (lockA: 0 = Home, 1 = blocco)
    volatile boolean locked; private float lockA = -1;

    // voci attorno al vinile
    static final class Quad {
        int tex; float bw, bh, padL, padT, w, h; String key = "";
        // per il tocco: angolo in alto a sinistra del contenuto, direzione, e il brano
        float hx, hy, cos, sin; boolean shown; Media.Track track; double pressAt = -1e9;
    }
    private final Quad now = new Quad(), next = new Quad();
    private final Quad[] hist = {new Quad(), new Quad(), new Quad()};
    private final int[] histIndex = new int[3];      // posizione nella cronologia (0 = brano precedente)

    // testi
    static final Set<String> SMALL = new HashSet<>(Arrays.asList("a", "an", "the", "in", "on", "of", "to", "my", "i", "is", "it", "and", "or", "at", "by", "for",
        "il", "lo", "la", "le", "gli", "un", "una", "di", "da", "e", "che", "con", "per", "su", "mi", "ti", "si", "ci", "ma", "non", "io", "tu"));
    static final class Word { float x, y, w, h; float u0, v0, u1, v1; double onAt = -1; }
    static final class Line { int tex, texB; List<Word> words = new ArrayList<>(); double outAt = -1; }
    private final List<Line> lines = new ArrayList<>();
    private Line curLineObj; private int curLine = -2; private String curTitle = "";
    private String fallbackKey = ""; private double[] fbT; private String[] fbL;
    static final double LEAD = 0.35;

    // stelle cadenti
    static final class Meteor { float x, y, vx, vy, len, life, dur, w; }
    private final List<Meteor> meteors = new ArrayList<>();
    private double nextMeteor, pendingMeteor = -1;

    private double lastT = 0;

    Scene(Context c, Media m, Lyrics l, Audio a) {
        ctx = c; media = m; lyrics = l; audio = a; painter = new Painter(c);
    }

    // ------------------------------------------------------------ setup GL --
    void init(double t) {
        pTex = Gl.prog(QUAD_VS, TEX_FS);
        pArt = Gl.prog(QUAD_VS, ART_FS);
        pVinyl = Gl.prog(QUAD_VS, VINYL_FS);
        pDot = Gl.prog(QUAD_VS, DOT_FS);
        pLine = Gl.prog(LINE_VS, LINE_FS);
        pStar = Gl.prog(STAR_VS, STAR_FS);
        quadBuf = Gl.buffer();
        FloatBuffer q = Gl.floats(8);
        q.put(new float[]{0, 0, 1, 0, 0, 1, 1, 1}).position(0);
        glBindBuffer(GL_ARRAY_BUFFER, quadBuf);
        glBufferData(GL_ARRAY_BUFFER, 32, q, GL_STATIC_DRAW);
        lineBuf = Gl.buffer();
        glBindBuffer(GL_ARRAY_BUFFER, lineBuf);
        glBufferData(GL_ARRAY_BUFFER, lineData.capacity() * 4, null, GL_DYNAMIC_DRAW);

        FloatBuffer s = Gl.floats(STARS * 6);
        for (int i = 0; i < STARS; i++) {
            double uu = rnd.nextDouble() * 2 - 1, th = rnd.nextDouble() * Math.PI * 2, r = 60 + rnd.nextDouble() * 40;
            double sq = Math.sqrt(1 - uu * uu);
            float b = (float) (0.35 + Math.pow(rnd.nextDouble(), 3) * 0.65);
            s.put((float) (r * sq * Math.cos(th))).put((float) (r * sq * Math.sin(th))).put((float) (r * uu));
            s.put(b * 0.92f).put(b * 0.96f).put(b);
        }
        s.position(0);
        starBuf = Gl.buffer();
        glBindBuffer(GL_ARRAY_BUFFER, starBuf);
        glBufferData(GL_ARRAY_BUFFER, STARS * 24, s, GL_STATIC_DRAW);

        smoke = new Smoke(t);
        smoke.init();
        nextMeteor = t + 4000;
        // tutte le texture sono state perse con il contesto precedente
        artSeen = null; artTex = 0;
        for (Quad x : all()) { x.tex = 0; x.key = ""; }
        lines.clear(); curLineObj = null; curLine = -2;
    }

    private Quad[] all() { return new Quad[]{now, next, hist[0], hist[1], hist[2]}; }

    void resize(int w, int h) {
        W = w; H = h;
        u = W / 430f;
        S = 0.78f * u;
        V = 0.8f * u;
        float div = 2 * u;                 // unità della nebbia ≈ quelle del desktop (1/4 di px)
        smoke.resize(W / div, H / div);
        Matrix.perspectiveM(mP, 0, W > H ? 45 : 60, (float) W / H, 0.1f, 200f);
        for (Quad x : all()) x.key = "";   // le dimensioni del testo dipendono dallo schermo
        for (Line l : lines) free(l);
        lines.clear(); curLineObj = null; curLine = -2;
    }

    // ------------------------------------------------------------ layout --
    float vizX() { return W / 2f; }
    float vizY() { return H * 0.47f; }
    float moonSize() { return (168 - 32 * lockK()) * u; }
    float moonLeft() { return (22 - 4 * lockK()) * u; }
    private float lockK() { float k = Math.max(lockA, 0); return k * k * (3 - 2 * k); }
    float moonTop() { return H - 128 * u - moonSize(); }
    float lyricsTop() { return H * 0.14f; }
    float lyricsBottom() { return vizY() - 150 * u; }

    /** Come placeOnArc() del desktop: punto sul bordo del vinile + rotazione. */
    float[] arc(float angleDeg, float gapCss, float rotate) {
        float R = moonSize() / 2, a = (float) Math.toRadians(angleDeg);
        float x = moonLeft() + R + (float) Math.cos(a) * (R + gapCss * S);
        float y = moonTop() + R + (float) Math.sin(a) * (R + gapCss * S);
        return new float[]{x, y, (float) Math.toRadians(angleDeg * rotate)};
    }

    // -------------------------------------------------------------- frame --
    boolean wantsFast() { return !meteors.isEmpty(); }

    void frame(double t) {
        float dt = (float) Math.min((t - (lastT == 0 ? t : lastT)) / 1000, 0.2);
        lastT = t;
        Media.State st = media.state;
        if (demo) st = demoState(t);
        boolean playing = st.playing, active = st.active();

        // spettro
        if (demo) demoSpectrum(t);
        else if (playing && audio.poll()) {
            System.arraycopy(audio.bands, 0, specTarget, 0, Audio.BANDS);
            lastSpecAt = t;
        }
        stepSpectrum(t, dt);
        beat.update((long) t, bass, playing);

        // visibilità
        if (active) inactiveSince = 0; else if (inactiveSince == 0) inactiveSince = t;
        boolean off = !active && t - inactiveSince > 4000;
        offA = approach(offA, off ? 0 : 1, dt / 1.5f);
        idleA = approach(idleA, playing ? 1 : 0.35f, dt / 1.5f);
        if (lockA < 0) lockA = locked ? 1 : 0;
        lockA = approach(lockA, locked ? 1 : 0, dt / 0.5f);
        float homeA = 1 - lockK();
        if (playing) spin += dt * (float) (Math.PI * 2 / 7);

        updateArt(st);
        stepAccent(dt);
        smoke.accent = accent;

        // --- stelle
        glViewport(0, 0, W, H);
        glClearColor(0, 0, 0, 1);
        glClearStencil(0);
        glClear(GL_COLOR_BUFFER_BIT | GL_STENCIL_BUFFER_BIT);
        smoke.frame(t, beat, bass, playing);
        glViewport(0, 0, W, H);
        drawStars(t, dt);
        smoke.render(t, W, H);
        drawMeteors(t, dt);

        // --- testi, visualizzatore, vinile
        updateLyrics(t, st);
        drawLyrics(t, offA * idleA * homeA);
        drawViz(t, offA * idleA * homeA);
        drawMoon(t, st, offA, homeA);
    }

    private static float approach(float v, float target, float k) {
        if (v < target) return Math.min(target, v + k);
        return Math.max(target, v - k);
    }

    // ------------------------------------------------------------- stelle --
    private void drawStars(double t, float dt) {
        rotY += dt * 0.006f; rotX += dt * 0.002f;
        starSize += (0.16f * (1 + Math.min(bass, 1) * 0.6f) - starSize) * Math.min(dt * 12, 1);
        float cx = (float) Math.sin(t * 0.00004) * 0.06f, cy = (float) Math.cos(t * 0.00003) * 0.03f;
        Matrix.setLookAtM(mV, 0, cx, cy, 3.2f, 0, 0, 0, 0, 1, 0);
        Matrix.setIdentityM(mM, 0);
        Matrix.rotateM(mM, 0, (float) Math.toDegrees(rotX), 1, 0, 0);
        Matrix.rotateM(mM, 0, (float) Math.toDegrees(rotY), 0, 1, 0);
        Matrix.multiplyMM(mMV, 0, mV, 0, mM, 0);
        pStar.use();
        glUniformMatrix4fv(pStar.u("uMV"), 1, false, mMV, 0);
        glUniformMatrix4fv(pStar.u("uP"), 1, false, mP, 0);
        glUniform1f(pStar.u("uSize"), starSize);
        glUniform1f(pStar.u("uScale"), H / 2f * 1.15f);
        Gl.blendPremul();
        glBindBuffer(GL_ARRAY_BUFFER, starBuf);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 24, 0);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 24, 12);
        glDrawArrays(GL_POINTS, 0, STARS);
        glDisableVertexAttribArray(1);
    }

    // ---------------------------------------------------- stelle cadenti --
    private void spawnMeteor() {
        float m = 0.45f * u;
        float dir = rnd.nextFloat() < 0.5f ? -1 : 1;
        double ang = Math.toRadians(20 + rnd.nextFloat() * 25);
        float speed = (900 + rnd.nextFloat() * 700) * m;
        Meteor me = new Meteor();
        me.x = W * (dir > 0 ? rnd.nextFloat() * 0.6f : 0.4f + rnd.nextFloat() * 0.6f);
        me.y = H * rnd.nextFloat() * 0.45f;
        me.vx = (float) Math.cos(ang) * speed * dir; me.vy = (float) Math.sin(ang) * speed;
        me.len = (140 + rnd.nextFloat() * 180) * m; me.dur = 0.9f + rnd.nextFloat() * 0.8f;
        me.w = (1.2f + rnd.nextFloat() * 1.3f) * u * 0.7f;
        meteors.add(me);
    }

    private void drawMeteors(double t, float dt) {
        if (t > nextMeteor) {
            spawnMeteor();
            if (rnd.nextFloat() < 0.15f) pendingMeteor = t + 250 + rnd.nextFloat() * 500;   // ogni tanto in coppia
            nextMeteor = t + 5000 + rnd.nextFloat() * 14000;
        }
        if (pendingMeteor > 0 && t > pendingMeteor) { spawnMeteor(); pendingMeteor = -1; }
        if (meteors.isEmpty()) return;
        lineBegin();
        List<float[]> heads = new ArrayList<>();
        for (int i = meteors.size() - 1; i >= 0; i--) {
            Meteor m = meteors.get(i);
            m.life += dt; m.x += m.vx * dt; m.y += m.vy * dt;
            float k = m.life / m.dur;
            if (k >= 1) { meteors.remove(i); continue; }
            float a = (float) Math.sin(Math.PI * k);
            float sp = (float) Math.hypot(m.vx, m.vy), ux = m.vx / sp, uy = m.vy / sp;
            float L = m.len * (0.4f + 0.6f * a);
            float mx = m.x - ux * L * 0.25f, my = m.y - uy * L * 0.25f;
            float tx = m.x - ux * L, ty = m.y - uy * L;
            line(m.x, m.y, mx, my, m.w / 2, 1, 1, 1, 0.95f * a, 200 / 255f, 225 / 255f, 1, 0.45f * a);
            line(mx, my, tx, ty, m.w / 2, 200 / 255f, 225 / 255f, 1, 0.45f * a, 200 / 255f, 225 / 255f, 1, 0);
            heads.add(new float[]{m.x, m.y, m.w, a});
        }
        lineFlush(false);
        for (float[] hd : heads) {
            float r = hd[2] * 0.9f, size = r * 2 + 16 * u * 0.45f;
            pDot.use();
            glUniform4f(pDot.u("uCol"), 1, 1, 1, hd[3]);
            glUniform1f(pDot.u("uCore"), r * 2 / size);
            quad(pDot, hd[0] - size / 2, hd[1] - size / 2, size, 0, 0, size);
        }
    }

    // ------------------------------------------------------------ linee --
    private void lineBegin() { lineData.position(0); lineVerts = 0; }

    /** Segmento spesso con colori (non premoltiplicati) agli estremi. */
    private void line(float x0, float y0, float x1, float y1, float hw,
                      float r0, float g0, float b0, float a0, float r1, float g1, float b1, float a1) {
        if (lineVerts + 6 > 2400) return;
        float dx = x1 - x0, dy = y1 - y0, len = (float) Math.hypot(dx, dy);
        float tx = len > 1e-4f ? dx / len : 1, ty = len > 1e-4f ? dy / len : 0, nx = -ty, ny = tx;
        float e = hw + 1;
        float[][] v = {
            {x0 - tx * e + nx * e, y0 - ty * e + ny * e, -e, e, 0},
            {x0 - tx * e - nx * e, y0 - ty * e - ny * e, -e, -e, 0},
            {x1 + tx * e + nx * e, y1 + ty * e + ny * e, len + e, e, 1},
            {x1 + tx * e - nx * e, y1 + ty * e - ny * e, len + e, -e, 1},
        };
        int[] order = {0, 1, 2, 2, 1, 3};
        for (int i : order) {
            float[] p = v[i];
            boolean end = p[4] > 0.5f;
            float r = end ? r1 : r0, g = end ? g1 : g0, b = end ? b1 : b0, a = end ? a1 : a0;
            lineData.put(p[0]).put(p[1]).put(r * a).put(g * a).put(b * a).put(a).put(p[2]).put(p[3]).put(len).put(hw);
            lineVerts++;
        }
    }

    /** Disegna i segmenti accumulati; con `once` ogni pixel viene colorato una sola volta (come un unico tratto). */
    private void lineFlush(boolean once) {
        if (lineVerts == 0) return;
        lineData.position(0);
        pLine.use();
        glUniform2f(pLine.u("uScreen"), W, H);
        Gl.blendPremul();
        if (once) {
            glClear(GL_STENCIL_BUFFER_BIT);
            glEnable(GL_STENCIL_TEST);
            glStencilFunc(GL_EQUAL, 0, 0xff);
            glStencilOp(GL_KEEP, GL_KEEP, GL_INCR);
        }
        glBindBuffer(GL_ARRAY_BUFFER, lineBuf);
        glBufferSubData(GL_ARRAY_BUFFER, 0, lineVerts * 40, lineData);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 40, 0);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 4, GL_FLOAT, false, 40, 8);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 4, GL_FLOAT, false, 40, 24);
        glDrawArrays(GL_TRIANGLES, 0, lineVerts);
        glDisableVertexAttribArray(1);
        glDisableVertexAttribArray(2);
        if (once) glDisable(GL_STENCIL_TEST);
        lineBegin();
    }

    // ------------------------------------------------------------- quad --
    /** Quadrilatero: origine (in alto a sinistra) + assi x e y in pixel. */
    private void quad(Gl.Prog p, float ox, float oy, float axx, float axy, float ayx, float ayy) {
        glUniform2f(p.u("uOrigin"), ox, oy);
        glUniform2f(p.u("uAx"), axx, axy);
        glUniform2f(p.u("uAy"), ayx, ayy);
        glUniform2f(p.u("uScreen"), W, H);
        Gl.blendPremul();
        glBindBuffer(GL_ARRAY_BUFFER, quadBuf);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 8, 0);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    }

    private void texQuad(int tex, int texB, float blur, float alpha, float u0, float v0, float u1, float v1,
                         float ox, float oy, float axx, float axy, float ayx, float ayy) {
        if (alpha <= 0.003f || tex == 0) return;
        pTex.use();
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, tex);
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, texB != 0 ? texB : tex);
        glUniform1i(pTex.u("uTex"), 0); glUniform1i(pTex.u("uTexB"), 1);
        glUniform4f(pTex.u("uRect"), u0, v0, u1 - u0, v1 - v0);
        glUniform1f(pTex.u("uAlpha"), alpha);
        glUniform1f(pTex.u("uBlur"), texB != 0 ? blur : 0);
        quad(pTex, ox, oy, axx, axy, ayx, ayy);
        glActiveTexture(GL_TEXTURE0);
    }

    // ------------------------------------------------------- visualizzatore --
    private void stepSpectrum(double t, float dt) {
        boolean stale = t - lastSpecAt > 400;
        float f = dt * 60;
        float up = 1 - (float) Math.pow(0.4, f), down = (float) Math.pow(0.88, f);
        for (int i = 0; i < Audio.BANDS; i++) {
            float target = stale ? 0 : specTarget[i];
            spec[i] = target > spec[i] ? spec[i] + (target - spec[i]) * up : spec[i] * down + target * (1 - down);
        }
        bass = (spec[0] + spec[1] + spec[2] + spec[3]) / 4;
    }

    private void drawViz(double t, float alpha) {
        if (alpha <= 0.003f) return;
        int n = Audio.BANDS, total = n * 2;
        float cx = vizX(), cy = vizY(), r0 = 98 * V, maxLen = 128 * V;
        float[] xs = new float[total * 4];
        for (int k = 0; k < total; k++) {
            int i = k < n ? k : total - 1 - k;
            double idle = 0.02 + 0.015 * Math.sin(t * 0.0015 + k * 0.4);
            double v = Math.max(spec[i], idle);
            float len = (float) (3 * V + Math.pow(v, 0.85) * maxLen);
            double a = (double) k / total * Math.PI * 2 - Math.PI / 2;
            float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
            xs[k * 4] = cx + ca * r0; xs[k * 4 + 1] = cy + sa * r0;
            xs[k * 4 + 2] = cx + ca * (r0 + len); xs[k * 4 + 3] = cy + sa * (r0 + len);
        }
        float ar = accent[0] / 255f, ag = accent[1] / 255f, ab = accent[2] / 255f;
        float[][] passes = {
            {9, ar, ag, ab, 0.14f},
            {5, ar, ag, ab, 0.28f},
            {2.4f, (accent[0] * 0.15f + 245 * 0.85f) / 255f, (accent[1] * 0.15f + 245 * 0.85f) / 255f, (accent[2] * 0.15f + 245 * 0.85f) / 255f, 0.95f},
        };
        for (float[] ps : passes) {
            lineBegin();
            for (int k = 0; k < total; k++)
                line(xs[k * 4], xs[k * 4 + 1], xs[k * 4 + 2], xs[k * 4 + 3], ps[0] * V / 2,
                     ps[1], ps[2], ps[3], ps[4] * alpha, ps[1], ps[2], ps[3], ps[4] * alpha);
            lineFlush(true);
        }
        // copertina al centro, pulsa con i bassi
        float pulse = 1 + bass * 0.06f;
        float R = 88 * V * pulse, half = R + 16 * V + 90 * V;
        pArt.use();
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, artTex);
        glUniform1i(pArt.u("uTex"), 0);
        glUniform1f(pArt.u("uHas"), hasArt ? 1 : 0);
        glUniform1f(pArt.u("uR"), R);
        glUniform1f(pArt.u("uHalf"), half);
        glUniform1f(pArt.u("uRing"), 2 * V);
        glUniform1f(pArt.u("uSpread"), 16 * V);
        glUniform1f(pArt.u("uSigma"), 30 * V);
        glUniform3f(pArt.u("uGlow"), ar, ag, ab);
        glUniform1f(pArt.u("uAlpha"), alpha);
        quad(pArt, cx - half, cy - half, 2 * half, 0, 0, 2 * half);
    }

    // ------------------------------------------------------------ copertina --
    private void updateArt(Media.State st) {
        Bitmap art = st.track != null ? st.track.art : null;
        if (art == artSeen && (artTex != 0 || art == null)) return;
        artSeen = art;
        Gl.delete(artTex); artTex = 0; hasArt = false;
        if (art == null) { accentTarget[0] = NEUTRAL[0]; accentTarget[1] = NEUTRAL[1]; accentTarget[2] = NEUTRAL[2]; return; }
        int side = Math.min(art.getWidth(), art.getHeight());
        Bitmap sq = Bitmap.createBitmap(art, (art.getWidth() - side) / 2, (art.getHeight() - side) / 2, side, side);
        Bitmap b = Bitmap.createScaledBitmap(sq, 512, 512, true);
        artTex = Gl.texture(b);
        hasArt = true;
        coverColor(art);
    }

    /** Il colore più "vivo" della copertina (stesso calcolo del desktop). */
    private void coverColor(Bitmap art) {
        Bitmap s = Bitmap.createScaledBitmap(art, 24, 24, true);
        int[] px = new int[24 * 24];
        s.getPixels(px, 0, 24, 0, 0, 24, 24);
        double best = 0, wsum = 0; double[] sum = new double[3];
        for (int c : px) {
            int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
            int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
            double sat = mx > 0 ? (double) (mx - mn) / mx : 0, val = mx / 255.0;
            double w = sat * sat * val * (val > 0.2 ? 1 : 0);
            if (w > 0) { sum[0] += r * w; sum[1] += g * w; sum[2] += b * w; wsum += w; best = Math.max(best, sat); }
        }
        if (wsum < 3 || best < 0.25) { System.arraycopy(NEUTRAL, 0, accentTarget, 0, 3); return; }
        double mx = Math.max(sum[0], Math.max(sum[1], sum[2])) / wsum;
        for (int i = 0; i < 3; i++) accentTarget[i] = Math.round((sum[i] / wsum / mx * 255) * 0.75 + 255 * 0.25);
    }

    private void stepAccent(float dt) {
        float k = 1 - (float) Math.exp(-dt * 2.5);
        for (int i = 0; i < 3; i++) accent[i] += (accentTarget[i] - accent[i]) * k;
    }

    // --------------------------------------------------------------- vinile --
    private void drawMoon(double t, Media.State st, float alpha, float homeA) {
        if (alpha <= 0.003f) return;
        float size = moonSize(), R0 = size / 2, cx = moonLeft() + R0, cy = moonTop() + R0;
        double pe = (t - pressAt) / 260;                     // tocco: si abbassa un attimo e torna
        float R = pe >= 0 && pe < 1 ? R0 * (1 - 0.05f * (float) Math.sin(Math.PI * pe)) : R0;
        float half = R0 + 90 * u;
        double prog = st.length > 0 ? Math.min(st.position() / st.length, 1) : 0;
        pVinyl.use();
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, artTex);
        glUniform1i(pVinyl.u("uTex"), 0);
        glUniform1f(pVinyl.u("uHas"), hasArt ? 1 : 0);
        glUniform1f(pVinyl.u("uR"), R);
        glUniform1f(pVinyl.u("uHalf"), half);
        glUniform1f(pVinyl.u("uS"), size / 250f);
        glUniform1f(pVinyl.u("uSpin"), spin);
        glUniform1f(pVinyl.u("uProg"), (float) prog);
        glUniform1f(pVinyl.u("uAlpha"), alpha);
        quad(pVinyl, cx - half, cy - half, 2 * half, 0, 0, 2 * half);

        boolean playing = st.playing, active = st.active();
        alpha *= homeA;                 // voci attorno al vinile: solo sulla Home
        if (alpha <= 0.003f) return;
        Media.Track up = demo ? demoNext : media.upnext;
        List<Media.Track> hl = demo ? demoHist : media.history;
        now.shown = next.shown = false;
        for (Quad h : hist) h.shown = false;

        // prossimo brano e brano attuale
        String label = playing ? "NOW PLAYING" : active ? "IN PAUSA" : "SPOTIFY";
        String title = active ? st.track.title : "Spotify";
        String artist = active ? st.track.artist : (media.permitted || demo ? "non in riproduzione" : "apri l'app per i permessi");
        Bitmap art = active ? st.track.art : null;
        float[] pn = arc(up != null ? -9 : -30, 26, 0.45f);
        placeEntry(now, pn, "now|" + label + "|" + title + "|" + artist + "|" + System.identityHashCode(art),
                () -> painter.entry(art, 54, label, 10, title, 22, artist, 13, maxText(pn, 54, 340), S), alpha, null, t);
        if (up != null) {
            float[] pu = arc(-32, 24, 0.45f);
            Bitmap ua = up.art;
            placeEntry(next, pu, "up|" + up.title + "|" + up.artist + "|" + System.identityHashCode(ua),
                    () -> painter.entry(ua, 40, "PROSSIMO", 9, up.title, 16, up.artist, 12, maxText(pu, 40, 280), S), alpha, up, t);
        }
        // ultimi ascoltati
        int max = up != null ? 2 : 3, start = up != null ? 16 : -6, k = 0;
        String cur = st.track != null ? st.track.title : "";
        int idx = -1;
        for (Media.Track h : hl) {
            idx++;
            if (k >= max) break;
            // niente doppioni: né il brano attuale né quello già mostrato come PROSSIMO
            if (h.title.equals(cur) || (up != null && h.same(up))) continue;
            histIndex[k] = idx;
            float[] ph = arc(start + k * 18, 22 + k * 3, 0.55f);
            Bitmap ha = h.art;
            float op = (up != null ? 0.8f : 0.95f) - k * 0.18f;
            placeEntry(hist[k], ph, "h|" + h.title + "|" + h.artist + "|" + System.identityHashCode(ha),
                    () -> painter.entry(ha, 34, null, 0, h.title, 15, h.artist, 13, maxText(ph, 34, 260), S), alpha * op, h, t);
            k++;
        }
    }

    /** Larghezza massima per i testi: non oltre il bordo destro dello schermo. */
    private float maxText(float[] p, float thumbCss, float maxCss) {
        float room = W - 10 * u - p[0] - (thumbCss + 12) * S;
        return Math.max(60 * u, Math.min(maxCss * S, room));
    }

    interface Build { Painter.Item get(); }

    private void set(Quad q, Painter.Item it, String key) {
        Gl.delete(q.tex);
        q.tex = Gl.texture(it.bmp);
        q.bw = it.bmp.getWidth(); q.bh = it.bmp.getHeight();
        q.padL = it.padL; q.padT = it.padT; q.w = it.w; q.h = it.h; q.key = key;
        it.bmp.recycle();
    }

    private void placeEntry(Quad q, float[] p, String key, Build b, float alpha, Media.Track track, double t) {
        if (!key.equals(q.key)) set(q, b.get(), key);
        float cos = (float) Math.cos(p[2]), sin = (float) Math.sin(p[2]);
        q.hx = p[0] + sin * q.h / 2; q.hy = p[1] - cos * q.h / 2;    // contenuto: (0,0)-(w,h) nel sistema ruotato
        q.cos = cos; q.sin = sin; q.track = track; q.shown = alpha > 0.3f;
        // tocco: si rimpicciolisce un attimo attorno al centro e torna
        double pe = (t - q.pressAt) / 260;
        float sc = pe >= 0 && pe < 1 ? 1 - 0.06f * (float) Math.sin(Math.PI * pe) : 1;
        // origine dell'elemento = (p) con translateY(-50%), poi rotazione attorno a (0, 50%)
        float lx = (-q.padL - q.w / 2) * sc + q.w / 2, ly = (-q.padT - q.h / 2) * sc;
        float ox = p[0] + cos * lx - sin * ly, oy = p[1] + sin * lx + cos * ly;
        texQuad(q.tex, 0, 0, alpha, 0, 0, 1, 1, ox, oy, cos * q.bw * sc, sin * q.bw * sc, -sin * q.bh * sc, cos * q.bh * sc);
    }

    /** Il tocco cade sul contenuto della voce (con un po' di margine)? */
    private boolean hit(Quad q, float x, float y) {
        if (!q.shown || q.track == null) return false;
        float dx = x - q.hx, dy = y - q.hy;
        float lx = dx * q.cos + dy * q.sin, ly = -dx * q.sin + dy * q.cos;
        float m = 8 * u;
        return lx >= -m && lx <= q.w + m && ly >= -m && ly <= q.h + m;
    }

    /** Tocco sullo sfondo (schermata Home): vinile = play/pausa, PROSSIMO = successivo, già ascoltato = lo riproduce. */
    boolean tap(float x, float y, double t) {
        if (offA < 0.5f || demo || locked) return false;
        if (hit(next, x, y)) { next.pressAt = t; media.next(); return true; }
        for (int i = 0; i < hist.length; i++) {
            Quad h = hist[i];
            if (hit(h, x, y)) { h.pressAt = t; media.play(h.track, histIndex[i] + 1); return true; }
        }
        float R = moonSize() / 2, cx = moonLeft() + R, cy = moonTop() + R;
        if (Math.hypot(x - cx, y - cy) > R + 6 * u) return false;
        pressAt = t;
        media.togglePlay();
        return true;
    }

    private void free(Line l) { Gl.delete(l.tex); Gl.delete(l.texB); l.tex = l.texB = 0; }

    // ---------------------------------------------------------------- testi --
    private void fallbackFor(Media.State st, String kind) {
        String key = st.track.title + "|" + st.track.artist + "|" + st.length + "|" + kind;
        if (key.equals(fallbackKey)) return;
        List<String> seq = new ArrayList<>();
        for (String s : new String[]{st.track.title, st.track.artist.split(",")[0],
                "instrumental".equals(kind) ? "♪ strumentale ♪" : st.track.album})
            if (s != null && !s.isEmpty() && !seq.contains(s)) seq.add(s);
        double len = st.length > 0 ? st.length : 600;
        List<Double> ts = new ArrayList<>(); List<String> ls = new ArrayList<>();
        int i = 0;
        for (double tt = 0.5; tt < len - 2 && !seq.isEmpty(); tt += 9, i++) { ts.add(tt); ls.add(seq.get(i % seq.size())); }
        fbT = new double[ts.size()]; fbL = ls.toArray(new String[0]);
        for (int k = 0; k < fbT.length; k++) fbT[k] = ts.get(k);
        fallbackKey = key;
    }

    private void updateLyrics(double t, Media.State st) {
        String title = st.track != null ? st.track.title : "";
        if (!title.equals(curTitle)) { curTitle = title; curLine = -2; }
        double[] times = null; String[] texts = null;
        Lyrics.Result L = demo ? demoLyrics : lyrics.current;
        if (st.active() && L != null && title.equals(L.title) && !"loading".equals(L.kind)) {
            if (L.times != null && L.times.length > 0) { times = L.times; texts = L.lines; }
            else { fallbackFor(st, L.kind); times = fbT; texts = fbL; }
        }
        double pos = st.position() + LEAD;
        int idx = -1;
        if (times != null) for (int i = 0; i < times.length; i++) { if (times[i] <= pos) idx = i; else break; }
        if (idx != curLine) {
            if (curLineObj != null) curLineObj.outAt = t;
            curLineObj = idx >= 0 && texts[idx] != null && !texts[idx].isEmpty() ? buildLine(texts[idx]) : null;
            if (curLineObj != null) lines.add(curLineObj);
            curLine = idx;
        }
        if (curLineObj != null && times != null) {
            double t0 = times[idx], t1 = idx + 1 < times.length ? times[idx + 1] : t0 + 4;
            int n = curLineObj.words.size();
            double span = Math.min((t1 - t0) * 0.6, n * 0.28);
            double p = (pos - t0) / Math.max(span, 0.01);
            for (int i = 0; i < n; i++) {
                Word w = curLineObj.words.get(i);
                boolean on = p >= (double) i / n;
                if (on && w.onAt < 0) w.onAt = t;
                else if (!on) w.onAt = -1;
            }
        }
    }

    private Line buildLine(String text) {
        String[] raw = text.trim().split("\\s+");
        float boxW = W * 0.86f, left = W * 0.07f, top = lyricsTop(), avail = lyricsBottom() - top;
        float fs = 30 * u;
        TextPaint big = painter.text(painter.archivo, fs, Painter.FG);
        TextPaint small = painter.text(painter.inter700, fs * 0.55f, Painter.FG);
        String[] words = new String[raw.length]; boolean[] isSmall = new boolean[raw.length];
        for (int i = 0; i < raw.length; i++) {
            words[i] = raw[i].toUpperCase(Locale.ROOT);
            String bare = raw[i].toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}']", "");
            isSmall[i] = SMALL.contains(bare) && raw.length > 1;
        }
        float[] xs = new float[words.length]; int[] row = new int[words.length];
        int rows = 1;
        for (int iter = 0; iter < 30; iter++) {
            big.setTextSize(fs); small.setTextSize(fs * 0.55f);
            float x = 0, gap = 0.28f * fs; rows = 1;
            for (int i = 0; i < words.length; i++) {
                float ww = (isSmall[i] ? small : big).measureText(words[i]);
                if (x > 0 && x + ww > boxW) { x = 0; rows++; }
                xs[i] = x; row[i] = rows - 1;
                x += ww + gap;
            }
            if (rows * 1.02f * fs <= avail || fs <= 14 * u) break;
            fs *= 0.93f;
        }
        // atlante: ogni parola nella sua cella (sfocata e nitida), con margine per l'ombra
        float pad = 14 * u;
        Paint.FontMetrics fm = big.getFontMetrics();
        float cellH = (fm.descent - fm.ascent) + 2 * pad;
        int atlasW = 2048;
        float cx = 0, cy = 0, shelf = 0;
        float[][] cell = new float[words.length][4];
        for (int i = 0; i < words.length; i++) {
            float ww = (isSmall[i] ? small : big).measureText(words[i]) + 2 * pad;
            ww = Math.min(ww, atlasW);
            if (cx + ww > atlasW) { cx = 0; cy += shelf; shelf = 0; }
            cell[i][0] = cx; cell[i][1] = cy; cell[i][2] = ww; cell[i][3] = cellH;
            cx += ww; shelf = Math.max(shelf, cellH);
        }
        int atlasH = (int) Math.ceil(cy + shelf);
        Bitmap sharp = Bitmap.createBitmap(atlasW, Math.max(1, atlasH), Bitmap.Config.ARGB_8888);
        Bitmap blurred = Bitmap.createBitmap(atlasW, Math.max(1, atlasH), Bitmap.Config.ARGB_8888);
        Canvas cs = new Canvas(sharp), cb = new Canvas(blurred);
        int glow = Color.argb(89, 190, 215, 255), shadow = Color.argb(179, 0, 0, 0);
        for (int i = 0; i < words.length; i++) {
            TextPaint p = new TextPaint(isSmall[i] ? small : big);
            float bx = cell[i][0] + pad, by = cell[i][1] + pad - fm.ascent;
            p.setShadowLayer(6 * u, 0, 2 * u * 0.8f, shadow);
            cs.drawText(words[i], bx, by, p);
            p.setShadowLayer(11 * u, 0, 0, glow);
            cs.drawText(words[i], bx, by, p);
            TextPaint pb = new TextPaint(p);
            pb.setMaskFilter(new BlurMaskFilter(6 * u, BlurMaskFilter.Blur.NORMAL));
            cb.drawText(words[i], bx, by, pb);
        }
        Line l = new Line();
        l.tex = Gl.texture(sharp); l.texB = Gl.texture(blurred);
        sharp.recycle(); blurred.recycle();
        float rowH = 1.02f * fs;
        // tutte le parole sulla stessa linea di base della riga (quelle piccole comprese)
        float base = (rowH - (fm.descent - fm.ascent)) / 2 - fm.ascent;
        for (int i = 0; i < words.length; i++) {
            Word w = new Word();
            w.x = left + xs[i] - pad;
            w.y = top + row[i] * rowH + base + fm.ascent - pad;
            w.w = cell[i][2]; w.h = cell[i][3];
            w.u0 = cell[i][0] / atlasW; w.v0 = cell[i][1] / atlasH;
            w.u1 = (cell[i][0] + cell[i][2]) / atlasW; w.v1 = (cell[i][1] + cell[i][3]) / atlasH;
            l.words.add(w);
        }
        return l;
    }

    private static float ease(float x) {          // ~ CSS "ease"
        x = Math.max(0, Math.min(1, x));
        return x * x * (3 - 2 * x) * 0.6f + (1 - (1 - x) * (1 - x)) * 0.4f;
    }
    private static float easeOut(float x) {       // ~ cubic-bezier(.2,.8,.2,1)
        x = Math.max(0, Math.min(1, x));
        return 1 - (float) Math.pow(1 - x, 4);
    }

    private void drawLyrics(double t, float alpha) {
        for (int li = lines.size() - 1; li >= 0; li--) {
            Line l = lines.get(li);
            float lineA = 1, lineBlur = 0, lineDy = 0;
            if (l.outAt >= 0) {
                float k = ease((float) ((t - l.outAt) / 700));
                if (k >= 1) { free(l); lines.remove(li); continue; }
                lineA = 1 - k; lineBlur = k; lineDy = -18 * u * 0.8f * k;
            }
            if (alpha <= 0.003f) continue;
            for (Word w : l.words) {
                if (w.onAt < 0) continue;
                float e = (float) ((t - w.onAt) / 1000);
                float op = ease(e / 0.35f), mv = easeOut(e / 0.45f), bl = 1 - ease(e / 0.35f);
                float dy = 14 * u * 0.8f * (1 - mv), sc = 0.96f + 0.04f * mv;
                float cx = w.x + w.w / 2, cy = w.y + w.h / 2 + dy + lineDy;
                float ww = w.w * sc, hh = w.h * sc;
                texQuad(l.tex, l.texB, Math.max(bl, lineBlur), alpha * lineA * op, w.u0, w.v0, w.u1, w.v1,
                        cx - ww / 2, cy - hh / 2, ww, 0, 0, hh);
            }
        }
    }

    // ----------------------------------------------------------------- demo --
    // Anteprima senza Spotify (nel selettore degli sfondi o con l'opzione demo).
    private Media.State demoStateCache; private double demoStart = -1;
    private Lyrics.Result demoLyrics;
    private Media.Track demoNext; private List<Media.Track> demoHist;

    private Media.State demoState(double t) {
        if (demoStart < 0) {
            demoStart = t;
            String[] w = {"I want the world in my hands", "and all I am is a man", "under a sky full of stars",
                    "spinning slow in the dark", "we are the light in the night"};
            double[] ts = new double[w.length];
            for (int i = 0; i < w.length; i++) ts[i] = 1 + i * 4;
            demoLyrics = new Lyrics.Result("Demo Track", "Spotify Vinyl", "synced", ts, w);
            demoNext = new Media.Track("Blinding Lights", "The Weeknd", "", null);
            demoHist = new ArrayList<>();
            demoHist.add(new Media.Track("Candy Paint", "Post Malone", "", null));
            demoHist.add(new Media.Track("E85", "Don Toliver", "", null));
            demoHist.add(new Media.Track("Midnight City", "M83", "", null));
            demoStateCache = new Media.State(new Media.Track("Demo Track", "Spotify Vinyl", "Demo", null), true, 60, 0,
                    android.os.SystemClock.elapsedRealtime(), 1);
        }
        if (demoStateCache.position() > 21) {
            demoStateCache = new Media.State(demoStateCache.track, true, 60, 0, android.os.SystemClock.elapsedRealtime(), 1);
            curLine = -2;
        }
        return demoStateCache;
    }

    private void demoSpectrum(double t) {
        double s = t / 1000;
        double kick = Math.pow(Math.max(Math.sin(s * Math.PI * 4), 0), 6);
        for (int i = 0; i < Audio.BANDS; i++) {
            double f = 1 - i / 64.0;
            specTarget[i] = (float) Math.min(1, (kick * f * f * 0.9 + rnd.nextDouble() * 0.35 * (0.3 + f)) * (0.6 + 0.4 * Math.sin(s + i * 0.2)));
        }
        lastSpecAt = t;
    }
}
