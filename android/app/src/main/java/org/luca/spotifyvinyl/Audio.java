package org.luca.spotifyvinyl;

import android.media.audiofx.Visualizer;
import android.util.Log;

/**
 * Spettro dell'audio in uscita (sessione 0 = mix globale, serve RECORD_AUDIO):
 * 64 bande logaritmiche 40 Hz – 12 kHz con sensibilità automatica, come cava.
 */
public final class Audio {
    public static final int BANDS = 64;
    public final float[] bands = new float[BANDS];
    public boolean ok;
    private Visualizer vis;
    private byte[] fft;
    private int[] lo, hi;
    private float[] eq;
    private float sens = 0.5f;
    private final float[] prev = new float[BANDS];

    public boolean start() {
        if (vis != null) return ok;
        try {
            vis = new Visualizer(0);
            vis.setEnabled(false);
            int[] range = Visualizer.getCaptureSizeRange();
            int size = Math.min(2048, range[1]);
            vis.setCaptureSize(size);
            vis.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED);
            vis.setEnabled(true);
            fft = new byte[size];
            setupBands(size, vis.getSamplingRate() / 1000f);
            ok = true;
        } catch (Throwable e) {
            Log.w(Media.TAG, "Visualizer non disponibile: " + e);
            release();
            ok = false;
        }
        return ok;
    }

    private void setupBands(int size, float rate) {
        int bins = size / 2;
        float binHz = rate / size;
        lo = new int[BANDS]; hi = new int[BANDS]; eq = new float[BANDS];
        double f0 = 40, f1 = 12000;
        for (int i = 0; i < BANDS; i++) {
            double a = f0 * Math.pow(f1 / f0, (double) i / BANDS), b = f0 * Math.pow(f1 / f0, (double) (i + 1) / BANDS);
            lo[i] = Math.max(1, (int) Math.floor(a / binHz));
            hi[i] = Math.min(bins - 1, Math.max(lo[i], (int) Math.ceil(b / binHz) - 1));
            eq[i] = (float) Math.pow((a + b) / 2 / f0, 0.25);   // le alte hanno meno energia: le alza un po'
        }
    }

    /** Aggiorna `bands` (0..1); restituisce false se lo spettro non arriva. */
    public boolean poll() {
        if (vis == null || !ok) return false;
        try {
            if (vis.getFft(fft) != Visualizer.SUCCESS) return false;
        } catch (Throwable e) { return false; }
        float peak = 0; boolean silent = true;
        for (int i = 0; i < BANDS; i++) {
            float m = 0;
            for (int k = lo[i]; k <= hi[i]; k++) {
                float re = fft[2 * k], im = fft[2 * k + 1];
                m = Math.max(m, (float) Math.hypot(re, im));
            }
            if (m > 0.5f) silent = false;
            float v = (float) Math.pow(m * eq[i] / 96f, 0.8) * sens;   // lineare (quasi): bassi e alti ben distinti
            v = prev[i] * 0.45f + v * 0.55f;      // come noise_reduction di cava
            prev[i] = v;
            bands[i] = Math.min(v, 1f);
            peak = Math.max(peak, v);
        }
        // sensibilità automatica: scende in fretta se si satura, risale piano
        if (!silent) {
            if (peak > 1f) sens *= 0.97f;
            else if (peak < 0.8f) sens = Math.min(sens * 1.003f, 6f);
        }
        return true;
    }

    public void release() {
        if (vis != null) { try { vis.setEnabled(false); vis.release(); } catch (Throwable ignored) {} }
        vis = null; ok = false;
    }
}
