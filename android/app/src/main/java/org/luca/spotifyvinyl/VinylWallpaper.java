package org.luca.spotifyvinyl;

import android.Manifest;
import android.content.pm.PackageManager;
import android.app.KeyguardManager;
import android.app.WallpaperManager;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.wallpaper.WallpaperService;
import android.util.Log;
import android.view.SurfaceHolder;

/** Lo sfondo animato: un thread OpenGL ES 3 per ogni schermata (Home, blocco, anteprima). */
public class VinylWallpaper extends WallpaperService {
    Media media; Lyrics lyrics;
    private int users = 0;

    @Override public void onCreate() {
        super.onCreate();
        lyrics = new Lyrics(this);
        media = new Media(this, lyrics);
    }

    @Override public Engine onCreateEngine() { return new VinylEngine(); }

    void acquire() { if (users++ == 0) media.start(); }
    void release() { if (--users == 0) media.stop(); }

    class VinylEngine extends Engine {
        private Renderer renderer;
        private boolean visible;

        @Override public void onCreate(SurfaceHolder h) {
            super.onCreate(h);
            setTouchEventsEnabled(false);
            setOffsetNotificationsEnabled(false);
        }

        @Override public void onSurfaceCreated(SurfaceHolder h) {
            super.onSurfaceCreated(h);
            renderer = new Renderer(h, isPreview());
            renderer.start();
        }

        @Override public void onSurfaceChanged(SurfaceHolder h, int format, int w, int hh) {
            super.onSurfaceChanged(h, format, w, hh);
            if (renderer != null) renderer.resize(w, hh);
        }

        @Override public void onSurfaceDestroyed(SurfaceHolder h) {
            if (renderer != null) { renderer.quit(); renderer = null; }
            super.onSurfaceDestroyed(h);
        }

        @Override public void onVisibilityChanged(boolean v) {
            if (v == visible) return;
            visible = v;
            if (v) acquire(); else release();
            if (renderer != null) renderer.setVisible(v);
        }

        @Override public void onDestroy() {
            if (visible) { visible = false; release(); }
            if (renderer != null) { renderer.quit(); renderer = null; }
            super.onDestroy();
        }

        @Override public Bundle onCommand(String action, int x, int y, int z, Bundle extras, boolean resultRequested) {
            if (WallpaperManager.COMMAND_TAP.equals(action) && renderer != null) renderer.tap(x, y);
            return null;
        }
    }

    /** Thread di disegno con il suo contesto EGL. */
    class Renderer extends Thread {
        private final SurfaceHolder holder;
        private final boolean preview;
        private volatile boolean running = true, visible = false;
        private volatile int w, h; private volatile boolean sizeChanged;
        private float tapX = -1, tapY = -1;
        private final Object lock = new Object();
        private final Audio audio = new Audio();

        Renderer(SurfaceHolder holder, boolean preview) {
            super("vinyl-gl"); this.holder = holder; this.preview = preview;
            android.graphics.Rect r = holder.getSurfaceFrame();
            w = r.width(); h = r.height(); sizeChanged = true;
        }

        void resize(int w, int h) { synchronized (lock) { this.w = w; this.h = h; sizeChanged = true; lock.notifyAll(); } }
        void setVisible(boolean v) { synchronized (lock) { visible = v; lock.notifyAll(); } }
        void tap(float x, float y) { synchronized (lock) { tapX = x; tapY = y; } }
        void quit() {
            synchronized (lock) { running = false; lock.notifyAll(); }
            try { join(2000); } catch (InterruptedException ignored) {}
        }

        private boolean micOk() {
            return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        }

        @Override public void run() {
            EGLDisplay dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] ver = new int[2];
            EGL14.eglInitialize(dpy, ver, 0, ver, 1);
            int[] attrs = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_STENCIL_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL14.EGL_NONE};
            EGLConfig[] cfg = new EGLConfig[1]; int[] n = new int[1];
            EGL14.eglChooseConfig(dpy, attrs, 0, cfg, 0, 1, n, 0);
            EGLContext ctx = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT,
                    new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
            EGLSurface surf = EGL14.eglCreateWindowSurface(dpy, cfg[0], holder.getSurface(), new int[]{EGL14.EGL_NONE}, 0);
            if (surf == null || surf == EGL14.EGL_NO_SURFACE) { Log.e(Media.TAG, "EGL surface"); return; }
            EGL14.eglMakeCurrent(dpy, surf, surf, ctx);
            EGL14.eglSwapInterval(dpy, 1);

            Scene scene = new Scene(VinylWallpaper.this, media, lyrics, audio);
            try {
                scene.init(SystemClock.uptimeMillis());
                long lastFrame = 0, lastLockCheck = 0;
                KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
                while (running) {
                    synchronized (lock) {
                        while (running && (!visible || w == 0)) {
                            audio.release();
                            try { lock.wait(); } catch (InterruptedException e) { return; }
                        }
                        if (!running) break;
                        if (sizeChanged) { sizeChanged = false; scene.resize(w, h); }
                    }
                    if (!audio.ok && micOk()) audio.start();
                    long now = SystemClock.uptimeMillis();
                    scene.demo = preview && !media.state.active();
                    if (now - lastLockCheck > 200) { lastLockCheck = now; scene.locked = !preview && km.isKeyguardLocked(); }
                    float tx, ty;
                    synchronized (lock) { tx = tapX; ty = tapY; tapX = tapY = -1; }
                    if (tx >= 0) scene.tap(tx, ty, now);
                    scene.frame(now);
                    if (!EGL14.eglSwapBuffers(dpy, surf)) Log.w(Media.TAG, "swap " + EGL14.eglGetError());
                    // 30 fps mentre suona, 15 in pausa, 60 durante le stelle cadenti
                    long target = scene.wantsFast() ? 16 : media.state.playing || scene.demo ? 33 : 66;
                    long spent = SystemClock.uptimeMillis() - now;
                    lastFrame = now;
                    if (target - spent > 1) {
                        synchronized (lock) { try { lock.wait(target - spent); } catch (InterruptedException e) { break; } }
                    }
                }
            } catch (Throwable e) {
                Log.e(Media.TAG, "render", e);
            } finally {
                audio.release();
                EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                EGL14.eglDestroySurface(dpy, surf);
                EGL14.eglDestroyContext(dpy, ctx);
            }
        }
    }
}
