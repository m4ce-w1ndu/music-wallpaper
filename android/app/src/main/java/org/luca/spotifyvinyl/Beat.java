package org.luca.spotifyvinyl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Rilevatore di battito (porting di helper/web/beat.js). Tempi in ms. */
public final class Beat {
    public long last; public boolean real; public double period = 0.5;
    private double avg = 0.15, prev = 0; private long lastReal = -1_000_000_000L;
    private final List<Double> intervals = new ArrayList<>();

    private static double fold(double p) { while (p < 0.33) p *= 2; while (p > 0.85) p /= 2; return p; }

    public void update(long t, double bass, boolean playing) {
        avg += (bass - avg) * 0.04;
        boolean rising = bass - prev > 0.025;
        prev = bass;
        double gap = (t - last) / 1000.0;
        if (playing && rising && bass > 0.3 && bass > avg * 1.25 + 0.05 && gap > Math.max(0.25, period * 0.6)) {
            if (t - lastReal < 2000) {
                intervals.add(fold((t - lastReal) / 1000.0));
                if (intervals.size() > 12) intervals.remove(0);
                List<Double> s = new ArrayList<>(intervals);
                Collections.sort(s);
                period = s.get(s.size() >> 1);
            }
            lastReal = t;
            last = t; real = true;
            return;
        }
        double p = playing && t - lastReal < 6000 ? period : 0.75;
        if (gap > p * 1.08) { last = last != 0 ? Math.min(t, last + (long) (p * 1000)) : t; real = false; }
    }
}
