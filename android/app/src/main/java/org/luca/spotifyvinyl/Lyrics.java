package org.luca.spotifyvinyl;

import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Testi da lrclib.net (stessa logica di helper/server.py), con cache su disco. */
public final class Lyrics {
    public static final class Result {
        public final String title, artist, kind;  // kind: loading|synced|plain|instrumental|none
        public final double[] times; public final String[] lines;
        Result(String t, String a, String k, double[] times, String[] lines) {
            title = t; artist = a; kind = k; this.times = times; this.lines = lines;
        }
    }

    static final long RETRY_MS = 3L * 86400 * 1000;   // brani senza testo sincronizzato: riprova dopo 3 giorni
    static final Pattern LRC = Pattern.compile("\\[(\\d+):(\\d+(?:\\.\\d+)?)\\](.*)");

    public volatile Result current;
    private final File dir;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private volatile String reqKey = "";
    private volatile double reqLen = -1;

    public Lyrics(Context c) { dir = new File(c.getCacheDir(), "lyrics-v2"); }

    public boolean needsLength() { return reqLen == 0; }

    public void request(String title, String artist, String album, double length) {
        String key = (artist + "__" + title).replaceAll("[^\\w-]+", "_");
        if (key.length() > 150) key = key.substring(0, 150);
        if (key.equals(reqKey) && !(reqLen == 0 && length > 0)) return;
        reqKey = key; reqLen = length;
        final String k = key;
        current = new Result(title, artist, "loading", null, null);
        io.execute(() -> {
            Result r = load(k, title, artist, album, length);
            if (k.equals(reqKey)) current = r;
        });
    }

    private Result load(String key, String title, String artist, String album, double length) {
        File f = new File(dir, key + ".json");
        try {
            if (f.exists()) {
                JSONObject o = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                if ("synced".equals(o.getString("kind")) || System.currentTimeMillis() - o.optLong("at") < RETRY_MS)
                    return fromJson(title, artist, o);
            }
        } catch (Exception ignored) {}
        try {
            JSONObject o = fetch(title, artist, album, length);
            o.put("at", System.currentTimeMillis());
            dir.mkdirs();
            try (FileOutputStream out = new FileOutputStream(f)) { out.write(o.toString().getBytes(StandardCharsets.UTF_8)); }
            return fromJson(title, artist, o);
        } catch (Exception e) {
            return new Result(title, artist, "none", null, null);   // rete assente: titolo/artista a rotazione
        }
    }

    private static Result fromJson(String title, String artist, JSONObject o) throws Exception {
        JSONArray a = o.getJSONArray("lines");
        double[] t = new double[a.length()]; String[] l = new String[a.length()];
        for (int i = 0; i < a.length(); i++) { JSONArray x = a.getJSONArray(i); t[i] = x.getDouble(0); l[i] = x.getString(1); }
        return new Result(title, artist, o.getString("kind"), t, l);
    }

    private static String norm(String s) { return s == null ? "" : s.toLowerCase().replaceAll("[^\\p{L}\\p{N}_]+", ""); }

    private JSONObject fetch(String title, String artistFull, String album, double length) throws Exception {
        String artist = artistFull.split(",")[0].trim();
        List<JSONObject> hits = new ArrayList<>();
        String q = "track_name=" + Uri.encode(title) + "&artist_name=" + Uri.encode(artist)
                + "&album_name=" + Uri.encode(album) + "&duration=" + Math.round(length);
        String got = http("https://lrclib.net/api/get?" + q);
        if (got != null) hits.add(new JSONObject(got));
        if (hits.isEmpty() || hits.get(0).optString("syncedLyrics", "").isEmpty()) {
            String s = http("https://lrclib.net/api/search?track_name=" + Uri.encode(title) + "&artist_name=" + Uri.encode(artist));
            JSONArray arr = s != null ? new JSONArray(s) : new JSONArray();
            List<JSONObject> found = new ArrayList<>(), same = new ArrayList<>();
            String a = norm(artist);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject h = arr.getJSONObject(i);
                found.add(h);
                if (a.isEmpty() || norm(h.optString("artistName")).contains(a)) same.add(h);
            }
            if (!same.isEmpty()) found = same;
            if (length > 0) {
                List<JSONObject> near = new ArrayList<>();
                for (JSONObject h : found) if (Math.abs(h.optDouble("duration", 0) - length) < 5) near.add(h);
                near.sort((x, y) -> Double.compare(Math.abs(x.optDouble("duration", 0) - length), Math.abs(y.optDouble("duration", 0) - length)));
                found = near;
            }
            hits.addAll(found);
        }
        JSONObject out = new JSONObject();
        for (JSONObject h : hits) {
            JSONArray l = parseLrc(h.optString("syncedLyrics", ""));
            if (l.length() > 0) return out.put("kind", "synced").put("lines", l);
        }
        for (JSONObject h : hits) {
            JSONArray l = plainTimed(h.optString("plainLyrics", ""), length);
            if (l.length() > 0) return out.put("kind", "plain").put("lines", l);
        }
        for (JSONObject h : hits) if (h.optBoolean("instrumental")) return out.put("kind", "instrumental").put("lines", new JSONArray());
        return out.put("kind", "none").put("lines", new JSONArray());
    }

    static JSONArray parseLrc(String text) throws Exception {
        List<double[]> idx = new ArrayList<>(); List<String> txt = new ArrayList<>();
        for (String raw : text.split("\n")) {
            Matcher m = LRC.matcher(raw.trim());
            if (m.matches()) {
                idx.add(new double[]{Integer.parseInt(m.group(1)) * 60 + Double.parseDouble(m.group(2)), txt.size()});
                txt.add(m.group(3).trim());
            }
        }
        idx.sort((a, b) -> Double.compare(a[0], b[0]));
        JSONArray out = new JSONArray();
        for (double[] p : idx) out.put(new JSONArray().put(Math.round(p[0] * 100) / 100.0).put(txt.get((int) p[1])));
        return out;
    }

    /** Testo non sincronizzato: righe distribuite sul brano, pesate per numero di parole. */
    static JSONArray plainTimed(String text, double length) throws Exception {
        List<String> rows = new ArrayList<>();
        for (String r : text.split("\n")) rows.add(r.trim());
        while (!rows.isEmpty() && rows.get(0).isEmpty()) rows.remove(0);
        JSONArray out = new JSONArray();
        if (rows.isEmpty() || length <= 0) return out;
        double sum = 0; double[] w = new double[rows.size()];
        for (int i = 0; i < w.length; i++) { String r = rows.get(i); w[i] = r.isEmpty() ? 3 : r.split("\\s+").length + 2; sum += w[i]; }
        double t0 = Math.min(length * 0.08, 15), t1 = length - Math.min(length * 0.06, 10);
        double unit = (t1 - t0) / Math.max(sum, 1), t = t0;
        for (int i = 0; i < w.length; i++) {
            if (!rows.get(i).isEmpty()) out.put(new JSONArray().put(Math.round(t * 100) / 100.0).put(rows.get(i)));
            t += w[i] * unit;
        }
        return out;
    }

    private static String http(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000); c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "SpotifyVinyl-Android/1.0");
        int code = c.getResponseCode();
        if (code == 404) return null;
        if (code != 200) throw new Exception("HTTP " + code);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toString("UTF-8");
        }
    }
}
