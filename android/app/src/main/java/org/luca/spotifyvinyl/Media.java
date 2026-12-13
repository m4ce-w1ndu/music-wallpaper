package org.luca.spotifyvinyl;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Segue la sessione multimediale di Spotify (o, se manca, quella del lettore che
 * sta suonando): brano, copertina, posizione, prossimo brano dalla coda, ultimi
 * ascoltati. Lo stato è pubblicato come oggetti immutabili letti dal thread grafico.
 */
public final class Media {
    static final String TAG = "SpotifyVinyl";
    static final String SPOTIFY = "com.spotify.music";

    public static final class Track {
        public final String title, artist, album;
        public final Bitmap art;          // può essere null
        public final String id;           // es. spotify:track:..., può essere null
        /** Solo cronologia: playlist/album (titolo della coda) in cui suonava, in questa sessione; null = sconosciuto. */
        final String ctx;
        Track(String t, String a, String al, Bitmap art) { this(t, a, al, art, null, null); }
        Track(String t, String a, String al, Bitmap art, String id) { this(t, a, al, art, id, null); }
        Track(String t, String a, String al, Bitmap art, String id, String ctx) {
            title = t == null ? "" : t; artist = a == null ? "" : a; album = al == null ? "" : al; this.art = art; this.id = id; this.ctx = ctx;
        }
        public boolean same(Track o) { return o != null && title.equals(o.title) && artist.equals(o.artist); }
    }

    public static final class State {
        public final Track track;         // null = niente in riproduzione
        public final boolean playing;
        public final double length;       // secondi
        final long posMs, atElapsed; final float speed;
        State(Track t, boolean playing, double length, long posMs, long atElapsed, float speed) {
            track = t; this.playing = playing; this.length = length;
            this.posMs = posMs; this.atElapsed = atElapsed; this.speed = speed;
        }
        public double position() {
            if (!playing) return posMs / 1000.0;
            return (posMs + (SystemClock.elapsedRealtime() - atElapsed) * speed) / 1000.0;
        }
        public boolean active() { return track != null && !track.title.isEmpty(); }
    }

    public volatile State state = new State(null, false, 0, 0, 0, 1);
    public volatile Track upnext;
    public volatile List<Track> history = new ArrayList<>();
    public volatile boolean permitted = false;

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Lyrics lyrics;
    private MediaSessionManager msm;
    private MediaController ctrl;
    private Track lastTrack;
    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener = this::pick;

    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState s) { update(); updateQueue(); }
        @Override public void onMetadataChanged(MediaMetadata m) { update(); }
        @Override public void onQueueChanged(List<MediaSession.QueueItem> q) { updateQueue(); }
        @Override public void onSessionDestroyed() { main.post(() -> pick(null)); }
    };

    public Media(Context c, Lyrics lyrics) {
        ctx = c.getApplicationContext(); this.lyrics = lyrics;
        io.execute(this::loadHistory);
    }

    // ultimi ascoltati salvati su disco (titolo, artista, id + miniatura), così restano dopo un riavvio
    private java.io.File histDir() { return new java.io.File(ctx.getFilesDir(), "history"); }

    private void loadHistory() {
        try {
            java.io.File f = new java.io.File(histDir(), "list.json");
            if (!f.exists()) return;
            org.json.JSONArray a = new org.json.JSONArray(new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8"));
            List<Track> h = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) {
                org.json.JSONObject o = a.getJSONObject(i);
                java.io.File img = new java.io.File(histDir(), o.optString("img", "-"));
                Bitmap b = img.exists() ? BitmapFactory.decodeFile(img.getPath()) : null;
                h.add(new Track(o.optString("title"), o.optString("artist"), "", b, o.has("id") ? o.getString("id") : null));
            }
            main.post(() -> { if (history.isEmpty()) history = h; });
        } catch (Exception e) { Log.w(TAG, "cronologia: " + e); }
    }

    private void saveHistory(List<Track> h) {
        io.execute(() -> {
            try {
                java.io.File d = histDir(); d.mkdirs();
                org.json.JSONArray a = new org.json.JSONArray();
                java.util.Set<String> keep = new java.util.HashSet<>();
                for (Track t : h) {
                    org.json.JSONObject o = new org.json.JSONObject().put("title", t.title).put("artist", t.artist);
                    if (t.id != null) o.put("id", t.id);
                    if (t.art != null) {
                        String name = Integer.toHexString((t.artist + "|" + t.title).hashCode()) + ".png";
                        java.io.File img = new java.io.File(d, name);
                        if (!img.exists()) try (java.io.FileOutputStream out = new java.io.FileOutputStream(img)) {
                            t.art.compress(Bitmap.CompressFormat.PNG, 100, out);
                        }
                        o.put("img", name); keep.add(name);
                    }
                    a.put(o);
                }
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(d, "list.json"))) {
                    out.write(a.toString().getBytes("UTF-8"));
                }
                java.io.File[] all = d.listFiles();
                if (all != null) for (java.io.File f : all) if (f.getName().endsWith(".png") && !keep.contains(f.getName())) f.delete();
            } catch (Exception e) { Log.w(TAG, "cronologia: " + e); }
        });
    }

    private boolean listening;

    public void start() {
        if (listening) return;
        msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
        ComponentName cn = new ComponentName(ctx, MediaListener.class);
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, cn, main);
            permitted = true;
            listening = true;
            pick(msm.getActiveSessions(cn));
        } catch (SecurityException e) {
            permitted = false;           // manca "accesso alle notifiche"
            Log.w(TAG, "niente accesso alle sessioni multimediali");
        }
    }

    public void stop() {
        if (msm != null) try { msm.removeOnActiveSessionsChangedListener(sessionsListener); } catch (Exception ignored) {}
        listening = false;
        setCtrl(null);
    }

    /** Sceglie la sessione: Spotify che suona > altro che suona > Spotify > prima. */
    private void pick(List<MediaController> list) {
        if (list == null) {
            try { list = msm.getActiveSessions(new ComponentName(ctx, MediaListener.class)); }
            catch (Exception e) { list = new ArrayList<>(); }
        }
        MediaController best = null; int bestScore = -1;
        for (MediaController c : list) {
            PlaybackState ps = c.getPlaybackState();
            boolean playing = ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
            boolean spotify = SPOTIFY.equals(c.getPackageName());
            int score = (playing ? 2 : 0) + (spotify ? 1 : 0);
            if (score > bestScore) { bestScore = score; best = c; }
        }
        // se un altro lettore parte mentre Spotify è in pausa, lo segue; altrimenti resta su quello attuale
        if (ctrl != null && best != null && !best.getSessionToken().equals(ctrl.getSessionToken())) {
            boolean curAlive = false;
            for (MediaController c : list) if (c.getSessionToken().equals(ctrl.getSessionToken())) curAlive = true;
            PlaybackState ps = ctrl.getPlaybackState();
            boolean curPlaying = ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
            if (curAlive && curPlaying) best = ctrl;
        }
        setCtrl(best);
    }

    private void setCtrl(MediaController c) {
        if (ctrl != null && c != null && ctrl.getSessionToken().equals(c.getSessionToken())) { update(); return; }
        if (ctrl != null) ctrl.unregisterCallback(cb);
        ctrl = c;
        if (c != null) c.registerCallback(cb, main);
        update();
        updateQueue();
    }

    private void update() {
        MediaController c = ctrl;
        if (c == null) { state = new State(null, false, 0, 0, 0, 1); upnext = null; return; }
        MediaMetadata m = c.getMetadata();
        PlaybackState ps = c.getPlaybackState();
        Track t = null; double len = 0;
        if (m != null) {
            Bitmap art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
            String artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
            if (artist == null) artist = m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
            t = new Track(m.getString(MediaMetadata.METADATA_KEY_TITLE), artist,
                    m.getString(MediaMetadata.METADATA_KEY_ALBUM), art, m.getString(MediaMetadata.METADATA_KEY_MEDIA_ID));
            len = Math.max(0, m.getLong(MediaMetadata.METADATA_KEY_DURATION)) / 1000.0;
            if (art == null) loadArtUri(t, m);
        }
        boolean playing = ps != null && (ps.getState() == PlaybackState.STATE_PLAYING
                || ps.getState() == PlaybackState.STATE_BUFFERING);
        long pos = ps != null ? ps.getPosition() : 0;
        long at = ps != null && ps.getLastPositionUpdateTime() > 0 ? ps.getLastPositionUpdateTime() : SystemClock.elapsedRealtime();
        float speed = ps != null && ps.getPlaybackSpeed() > 0 ? ps.getPlaybackSpeed() : 1f;
        State prev = state;
        // stessa canzone: tiene la copertina già caricata se i nuovi metadati non ce l'hanno ancora
        if (t != null && t.art == null && prev.track != null && prev.track.same(t) && prev.track.art != null)
            t = new Track(t.title, t.artist, t.album, prev.track.art, t.id);
        state = new State(t, playing, len, pos, at, speed);

        if (t != null && !t.title.isEmpty() && (lastTrack == null || !lastTrack.same(t))) {
            if (lastTrack != null && !lastTrack.title.isEmpty()) pushHistory(lastTrack, lastCtx);
            lyrics.request(t.title, t.artist, t.album, len);
            upnext = null;                    // quello di prima non vale più
            updateQueue();
            main.postDelayed(this::updateQueue, 800);    // Spotify aggiorna la coda con calma
            main.postDelayed(this::updateQueue, 2500);
        }
        if (t != null && lastTrack != null && lastTrack.same(t) && len > 0 && lyrics.needsLength()) {
            lyrics.request(t.title, t.artist, t.album, len);
        }
        if (t != null && !t.title.isEmpty()) { lastTrack = t; lastCtx = curCtx(); }
    }

    private String lastCtx;

    /** Playlist/album in corso, dal titolo della coda ("" se Spotify non lo dice). */
    private String curCtx() {
        MediaController c = ctrl;
        CharSequence q = c != null ? c.getQueueTitle() : null;
        return q == null ? "" : q.toString();
    }

    private void pushHistory(Track t, String ctx) {
        List<Track> h = new ArrayList<>();
        Bitmap small = t.art != null ? Bitmap.createScaledBitmap(t.art, 96, 96, true) : null;
        h.add(new Track(t.title, t.artist, t.album, small, t.id, ctx));
        for (Track x : history) if (!x.same(t) && h.size() < 5) h.add(x);
        history = h;
        saveHistory(h);
    }

    /**
     * Prossimo brano dalla coda della sessione. Spotify aggiorna l'elemento attivo
     * (activeQueueItemId) in ritardo rispetto ai metadati: subito dopo un salto punta
     * ancora al brano di prima, e "quello dopo" risultava sfasato (spesso il brano appena
     * lasciato). Quindi si cerca nella coda il brano che suona davvero e si prende quello
     * dopo; l'elemento attivo serve solo a scegliere tra doppioni. Se il brano attuale
     * non è nella coda, niente PROSSIMO (meglio vuoto che sbagliato).
     */
    private void updateQueue() {
        MediaController c = ctrl;
        Track next = null;
        List<MediaSession.QueueItem> q = c != null ? c.getQueue() : null;
        int i = currentIndex(q);
        if (i >= 0) {
            android.media.MediaDescription d = q.get(i + 1).getDescription();
            next = new Track(str(d.getTitle()), str(d.getSubtitle()), "", d.getIconBitmap(), d.getMediaId());
            Track old = upnext;
            if (next.same(old) && next.art == null && old.art != null) next = old;    // già caricata
            else if (next.art == null && d.getIconUri() != null) loadQueueArt(next, d.getIconUri());
        }
        upnext = next;
    }

    /** Posizione nella coda del brano che suona (con almeno un brano dopo), -1 se non c'è. */
    private int currentIndex(List<MediaSession.QueueItem> q) {
        MediaController c = ctrl;
        Track cur = state.track;
        if (c == null || q == null || q.size() < 2 || cur == null || cur.title.isEmpty()) return -1;
        PlaybackState ps = c.getPlaybackState();
        long active = ps != null ? ps.getActiveQueueItemId() : MediaSession.QueueItem.UNKNOWN_ID;
        int activeIdx = -1;
        for (int i = 0; i < q.size(); i++) if (q.get(i).getQueueId() == active) { activeIdx = i; break; }
        int best = -1, bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < q.size() - 1; i++) {
            if (!matches(q.get(i).getDescription(), cur)) continue;
            int dist = activeIdx < 0 ? i : Math.abs(i - activeIdx);
            if (dist < bestDist) { bestDist = dist; best = i; }
        }
        return best;
    }

    /** Quanti brani dopo quello attuale c'è t nella coda (1 = il prossimo), -1 se non c'è. */
    private int aheadInQueue(Track t) {
        List<MediaSession.QueueItem> q = ctrl != null ? ctrl.getQueue() : null;
        int i = currentIndex(q);
        if (i < 0) return -1;
        for (int j = i + 1; j < q.size(); j++) if (matches(q.get(j).getDescription(), t)) return j - i;
        return -1;
    }

    /** L'elemento della coda è il brano indicato? (id se c'è, altrimenti titolo + artista) */
    private static boolean matches(android.media.MediaDescription d, Track t) {
        if (t.id != null && d.getMediaId() != null && t.id.equals(d.getMediaId())) return true;
        if (!t.title.equals(str(d.getTitle()))) return false;
        String a = str(d.getSubtitle());
        return a.isEmpty() || t.artist.isEmpty() || t.artist.equals(a) || t.artist.startsWith(a) || a.startsWith(t.artist);
    }

    private static String str(CharSequence s) { return s == null ? "" : s.toString(); }

    private void loadArtUri(Track t, MediaMetadata m) {
        String u = m.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI);
        if (u == null) u = m.getString(MediaMetadata.METADATA_KEY_ART_URI);
        if (u == null) return;
        final String uri = u;
        io.execute(() -> {
            Bitmap b = loadBitmap(Uri.parse(uri));
            if (b == null) return;
            main.post(() -> {
                State s = state;
                if (s.track != null && s.track.same(t) && s.track.art == null)
                    state = new State(new Track(t.title, t.artist, t.album, b, t.id), s.playing, s.length, s.posMs, s.atElapsed, s.speed);
            });
        });
    }

    private void loadQueueArt(Track t, Uri uri) {
        io.execute(() -> {
            Bitmap b = loadBitmap(uri);
            if (b != null) main.post(() -> { if (upnext == t) upnext = new Track(t.title, t.artist, "", b, t.id); });
        });
    }

    private Bitmap loadBitmap(Uri uri) {
        try {
            InputStream in;
            String s = uri.getScheme();
            if ("http".equals(s) || "https".equals(s)) {
                HttpURLConnection c = (HttpURLConnection) new URL(uri.toString()).openConnection();
                c.setConnectTimeout(8000); c.setReadTimeout(8000);
                in = c.getInputStream();
            } else {
                in = ctx.getContentResolver().openInputStream(uri);
            }
            try (InputStream i = in) {
                Bitmap b = BitmapFactory.decodeStream(i);
                if (b != null && b.getWidth() > 640) b = Bitmap.createScaledBitmap(b, 640, 640 * b.getHeight() / b.getWidth(), true);
                return b;
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** Play/pausa sul lettore seguito (tocco sul vinile). */
    public void togglePlay() {
        main.post(() -> {
            Log.i(TAG, "tocco sul vinile");
            MediaController c = ctrl;
            if (c == null) return;
            if (state.playing) c.getTransportControls().pause(); else c.getTransportControls().play();
        });
    }

    /** Brano successivo (tocco su PROSSIMO). */
    public void next() {
        main.post(() -> { MediaController c = ctrl; if (c != null) c.getTransportControls().skipToNext(); });
    }

    /**
     * Rimette un brano già ascoltato. Provato sul telefono: Spotify ignora "riproduci da
     * URI" (playFromUri) dalle app non autorizzate, e "precedente" segue la playlist di
     * Spotify, non la nostra cronologia (dopo un salto o un cambio di playlist non ci
     * arriva, e intanto si sentono i brani di mezzo). Quindi: se è il prossimo nella coda
     * basta "successivo"; altrimenti si apre il link del brano nell'app Spotify, che lo
     * fa partire subito, e si torna alla Home. `steps` non serve più.
     */
    public void play(Track t, int steps) {
        main.post(() -> {
            MediaController c = ctrl;
            if (c == null || t == null || (state.track != null && state.track.same(t))) return;
            long now = SystemClock.elapsedRealtime();
            if (now - lastJump < 2500) return;          // tocchi ripetuti mentre parte
            lastJump = now;
            int ahead = aheadInQueue(t);
            Log.i(TAG, "tocco su " + t.title + " id=" + t.id + " avanti=" + ahead);
            if (ahead == 1) { c.getTransportControls().skipToNext(); return; }
            // prova: "riproduci da ricerca" (quello dell'Assistente), poi da id
            Bundle ex = new Bundle();
            ex.putString(android.provider.MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/audio");
            ex.putString(android.provider.MediaStore.EXTRA_MEDIA_TITLE, t.title);
            ex.putString(android.provider.MediaStore.EXTRA_MEDIA_ARTIST, t.artist.split(",")[0]);
            String q = t.title + " " + t.artist.split(",")[0];
            c.getTransportControls().playFromSearch(q, ex);
            Log.i(TAG, "prova ricerca: " + q);
            main.postDelayed(() -> {
                if (state.track != null && state.track.same(t)) { Log.i(TAG, "OK ricerca"); return; }
                Log.i(TAG, "ricerca ignorata, ora: " + (state.track != null ? state.track.title : "-"));
                if (t.id != null && ctrl != null) {
                    ctrl.getTransportControls().playFromMediaId(t.id, null);
                    main.postDelayed(() -> Log.i(TAG, state.track != null && state.track.same(t) ? "OK mediaId" : "mediaId ignorato"), 2500);
                }
            }, 3000);
        });
    }

    private long lastJump;

    /**
     * Apre il brano nell'app Spotify (link spotify:track:..., che lo fa partire; senza id
     * una ricerca), poi torna alla Home. Il tocco sullo sfondo è un'azione dell'utente.
     */
    private void openInSpotify(Track t) {
        String uri = t.id != null && t.id.startsWith("spotify:track:") ? t.id
                : "spotify:search:" + Uri.encode(t.title + " " + t.artist.split(",")[0]);
        try {
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(uri))
                    .setPackage(SPOTIFY)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            if (t.id != null)       // link al brano: parte da solo, poi si torna alla Home
                ctx.startActivity(new android.content.Intent(ctx, JumpActivity.class).setData(Uri.parse(uri))
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION));
            else ctx.startActivity(i);                         // ricerca: si resta in Spotify a scegliere
            Log.i(TAG, "aperto in Spotify: " + uri);
        } catch (Exception e) { Log.w(TAG, "apertura in Spotify: " + e); }
    }
}
