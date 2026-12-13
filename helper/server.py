#!/usr/bin/env python3
"""Music wallpaper helper.

Serves the wallpaper web page on http://127.0.0.1:8765/ and pushes live data
to it over Server-Sent Events (/events):

  * state of any MPRIS player via playerctl (music only, videos are ignored)
  * audio spectrum via cava, fed with the active player's own audio stream
  * synced lyrics from lrclib.net (cached on disk)
  * recently played tracks (persisted)
  * weather from open-meteo.com (optional, see config.json)

Only the Python standard library is used.
"""

import base64
import hashlib
import html
import json
import mimetypes
import os
import queue
import re
import secrets
import signal
import subprocess
import tempfile
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

HOST = "127.0.0.1"
PORT = int(os.environ.get("SEW_PORT", "8765"))
WEB_DIR = Path(__file__).resolve().parent / "web"
CACHE_DIR = Path(os.environ.get("XDG_CACHE_HOME", Path.home() / ".cache")) / "spotify-earth-wallpaper"
CONFIG_DIR = Path(os.environ.get("XDG_CONFIG_HOME", Path.home() / ".config")) / "spotify-earth-wallpaper"
CONFIG_FILE = CONFIG_DIR / "config.json"
USER_AGENT = "spotify-earth-wallpaper/1.0 (local desktop wallpaper)"
BARS = 64
HISTORY_LEN = 8

# Non sono player locali (es. telefono via KDE Connect): ignorati di default.
DEFAULT_IGNORED = ["kdeconnect"]

DEFAULT_CONFIG = {
    # Città per il meteo (es. "Milano"). Vuoto = meteo disattivato.
    "city": "",
    # In alternativa alla città: coordinate esplicite.
    "latitude": None,
    "longitude": None,
    "temperature_unit": "celsius",
    "language": "it",
    # Player da ignorare / da usare in esclusiva (nomi MPRIS, es. "spotify", "firefox").
    "ignore_players": DEFAULT_IGNORED,
    "players": [],
    # Player extra da considerare sempre musicali.
    "music_players": [],
    # "auto" = solo musica (i video sono ignorati), "all" = qualsiasi cosa.
    "music_detection": "auto",
    # Se lo stream audio del player non si trova, usa l'audio di sistema.
    "audio_fallback_system": True,
    # Client ID di un'app su developer.spotify.com (per il "prossimo brano").
    # Redirect URI da registrare: http://127.0.0.1:8765/callback
    "spotify_client_id": "",
}


def log(*args):
    print(time.strftime("%H:%M:%S"), *args, flush=True)


def load_config():
    CONFIG_DIR.mkdir(parents=True, exist_ok=True)
    if not CONFIG_FILE.exists():
        CONFIG_FILE.write_text(json.dumps(DEFAULT_CONFIG, indent=2) + "\n")
    try:
        cfg = dict(DEFAULT_CONFIG)
        cfg.update(json.loads(CONFIG_FILE.read_text()))
        return cfg
    except Exception as e:  # noqa: BLE001
        log("config error:", e)
        return dict(DEFAULT_CONFIG)


def http_json(url, timeout=10):
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.loads(r.read().decode("utf-8"))


# ---------------------------------------------------------------- broadcast --

class Hub:
    """Fan-out of events to every connected SSE client."""

    def __init__(self):
        self.lock = threading.Lock()
        self.clients = set()
        self.snapshot = {}  # last payload per event name (except spectrum)

    def add(self):
        q = queue.Queue(maxsize=256)
        with self.lock:
            self.clients.add(q)
            snap = dict(self.snapshot)
        for name, data in snap.items():
            q.put((name, data))
        return q

    def remove(self, q):
        with self.lock:
            self.clients.discard(q)

    def has_clients(self):
        with self.lock:
            return bool(self.clients)

    def emit(self, name, data, keep=True):
        with self.lock:
            if keep:
                self.snapshot[name] = data
            clients = list(self.clients)
        for q in clients:
            try:
                q.put_nowait((name, data))
            except queue.Full:
                pass  # slow client: drop frames rather than block


hub = Hub()


# ------------------------------------------------------------------ players --
# Qualsiasi player MPRIS (Spotify, Strawberry, Elisa, mpv, browser…), ma solo
# se sta riproducendo musica: i video vengono ignorati (vedi classify()).

FMT = "\t".join([
    "{{playerInstance}}", "{{status}}", "{{mpris:trackid}}", "{{xesam:title}}", "{{artist}}",
    "{{xesam:album}}", "{{mpris:artUrl}}", "{{mpris:length}}", "{{xesam:url}}",
])

# Lettori nati per la musica: tutto quello che riproducono conta come musica.
MUSIC_PLAYERS = {
    "spotify", "spotube", "ncspot", "spotify-qt", "psst", "strawberry", "clementine", "elisa",
    "rhythmbox", "lollypop", "audacious", "deadbeef", "amarok", "cantata", "quodlibet",
    "tauon", "cider", "tidal-hifi", "youtube-music", "ytmdesktop", "feishin", "sonixd",
    "sublime-music", "supersonic", "amberol", "g4music", "gapless", "euphonica", "musikcube",
    "cmus", "mpd", "mpdris2", "mopidy", "moc", "termusic", "kew", "harmonoid", "nuclear",
    "fooyin", "guayadeque", "exaile", "gmusicbrowser", "pragha", "museeks", "tauonmb",
    "plexamp", "deezer", "deezer-enhanced", "qobuz", "apple-music", "high-tide", "shortwave",
}
VIDEO_EXT = {".mp4", ".mkv", ".webm", ".avi", ".mov", ".m4v", ".wmv", ".flv", ".mpg", ".mpeg",
             ".ts", ".m2ts", ".3gp", ".ogv", ".vob"}
AUDIO_EXT = {".mp3", ".flac", ".ogg", ".oga", ".opus", ".m4a", ".aac", ".wav", ".wv", ".ape",
             ".alac", ".aiff", ".aif", ".dsf", ".dff", ".mka", ".mpc", ".wma", ".tta"}
MUSIC_HOSTS = ("music.youtube.com", "soundcloud.com", "bandcamp.com", "open.spotify.com",
               "deezer.com", "tidal.com", "listen.tidal.com", "music.apple.com", "mixcloud.com",
               "music.amazon", "qobuz.com", "jamendo.com", "last.fm", "audiomack.com")
VIDEO_HOSTS = ("youtube.com", "youtu.be", "twitch.tv", "netflix.com", "vimeo.com",
               "primevideo.com", "disneyplus.com", "dailymotion.com", "tiktok.com",
               "raiplay.it", "mediasetinfinity", "crunchyroll.com", "max.com", "hbomax.com")
MAX_SONG_LEN = 20 * 60  # oltre i 20 minuti non è (quasi mai) una canzone


def _base(instance):
    """'firefox.instance_1_42' -> 'firefox', 'kdeconnect.mpris_ab' -> 'kdeconnect'."""
    return instance.split(".")[0].lower()


def _matches(instance, names):
    inst, base = instance.lower(), _base(instance)
    return any(n and (base == n or inst.startswith(n)) for n in names)


def _url_verdict(url):
    """True = musica, False = video, None = non si capisce dall'URL."""
    try:
        u = urllib.parse.urlparse(url)
    except ValueError:
        return None
    if u.scheme in ("file", ""):
        ext = os.path.splitext(urllib.parse.unquote(u.path))[1].lower()
        return True if ext in AUDIO_EXT else False if ext in VIDEO_EXT else None
    host = (u.hostname or "").lower()
    if any(host == h or host.endswith("." + h) or h in host for h in MUSIC_HOSTS):
        return True
    if any(host == h or host.endswith("." + h) for h in VIDEO_HOSTS):
        return False
    return None


def classify(p, cfg):
    """True = musica, False = no, None = dubbio (lo decide LRCLIB)."""
    lower = lambda xs: [str(x).lower() for x in xs or []]  # noqa: E731
    if not p["title"]:
        return False
    if _matches(p["player"], lower(cfg.get("ignore_players", DEFAULT_IGNORED))):
        return False
    allow = lower(cfg.get("players"))
    if allow:
        return _matches(p["player"], allow)
    if cfg.get("music_detection") == "all":
        return True
    if _matches(p["player"], MUSIC_PLAYERS | set(lower(cfg.get("music_players")))):
        return True
    if p["url"]:
        v = _url_verdict(p["url"])
        if v is not None:
            return v
    if p["length"] > MAX_SONG_LEN:
        return False
    if p["album"] and p["artist"]:
        return True  # file taggato o servizio musicale (YouTube Music, Spotify web…)
    return None


def _parse_line(line):
    parts = line.rstrip("\n").split("\t")
    if len(parts) < 9 or not parts[0]:
        return None
    inst, status, trackid, title, artist, album, art, length, url = parts[:9]
    try:
        length_s = int(length) / 1e6
    except ValueError:
        length_s = 0
    return {"player": inst, "status": status or "Stopped", "trackid": trackid,
            "title": title.strip(), "artist": artist.strip(), "album": album.strip(),
            "art": art, "length": length_s, "url": url}


def _art_url(art):
    """Le copertine locali (file://) passano dall'helper: la pagina non può aprirle."""
    if art.startswith("file://"):
        return "/art?f=" + urllib.parse.quote(urllib.parse.unquote(urllib.parse.urlparse(art).path))
    if art.startswith("/"):
        return "/art?f=" + urllib.parse.quote(art)
    return art


class Players:
    def __init__(self):
        self.state = {"status": "Stopped", "title": "", "artist": "", "album": "",
                      "art": "", "length": 0, "position": 0, "trackid": "", "player": "",
                      "ts": time.time()}
        self.history = self._load_history()
        self.lock = threading.Lock()
        self.table = {}          # instance -> ultimo stato letto
        self.playing_since = {}  # instance -> quando è passato a Playing
        self.verdicts = {}       # (player, artist, title) -> True/False/None (in verifica)
        self.active = None
        self.last_track = None
        self._sig = None
        self.changed = threading.Event()  # sveglia il router audio

    # -- history
    def _load_history(self):
        try:
            return json.loads((CACHE_DIR / "history.json").read_text())[:HISTORY_LEN]
        except Exception:  # noqa: BLE001
            return []

    def _save_history(self):
        CACHE_DIR.mkdir(parents=True, exist_ok=True)
        (CACHE_DIR / "history.json").write_text(json.dumps(self.history))

    def _push_history(self, st):
        if not st["title"]:
            return
        entry = {"title": st["title"], "artist": st["artist"], "art": st["art"]}
        self.history = [h for h in self.history
                        if (h["title"], h["artist"]) != (entry["title"], entry["artist"])]
        self.history.insert(0, entry)
        self.history = self.history[:HISTORY_LEN]
        self._save_history()
        hub.emit("history", self.history)

    # -- playerctl
    @staticmethod
    def run(args, player=None, timeout=3):
        cmd = ["playerctl"] + (["-p", player] if player else []) + list(args)
        try:
            r = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
            return r.stdout if r.returncode == 0 else None
        except Exception:  # noqa: BLE001
            return None

    def ctl(self, *args):
        with self.lock:
            player = self.active
        if player:
            self.run(args, player)

    def _position(self, player):
        p = self.run(["position"], player)
        try:
            return float(p)
        except (TypeError, ValueError):
            return None

    # -- music detection
    def _is_music(self, p):
        key = (p["player"], p["artist"], p["title"])
        if key in self.verdicts:
            return self.verdicts[key]
        v = classify(p, load_config())
        if v is None:
            self.verdicts[key] = None  # in verifica: per ora non conta
            threading.Thread(target=self._check_lrclib, args=(key, dict(p)), daemon=True).start()
        else:
            self.verdicts[key] = v
        if len(self.verdicts) > 500:
            self.verdicts = dict(list(self.verdicts.items())[-200:])
        return self.verdicts[key]

    def _check_lrclib(self, key, p):
        try:
            ok = lrclib_knows(p)
        except Exception as e:  # noqa: BLE001
            log("lrclib check error:", e)
            ok = False
        log(f"{p['player']}: '{p['artist']} - {p['title']}' → {'musica' if ok else 'non musica'} (LRCLIB)")
        with self.lock:
            self.verdicts[key] = ok
        self._recompute()

    # -- state
    def update(self, rows, full=False):
        now = time.time()
        with self.lock:
            if full:
                for gone in set(self.table) - {r["player"] for r in rows}:
                    self.table.pop(gone, None)
                    self.playing_since.pop(gone, None)
            for r in rows:
                old = self.table.get(r["player"])
                if r["status"] == "Playing" and (not old or old["status"] != "Playing"
                                                 or old["title"] != r["title"]):
                    self.playing_since[r["player"]] = now
                self.table[r["player"]] = r
        self._recompute()

    def _pick(self):
        music = {k: p for k, p in self.table.items() if self._is_music(p)}
        playing = [k for k, p in music.items() if p["status"] == "Playing"]
        if playing:
            return max(playing, key=lambda k: self.playing_since.get(k, 0))
        if self.active in music and music[self.active]["status"] == "Paused":
            return self.active
        paused = [k for k, p in music.items() if p["status"] == "Paused"]
        return max(paused, key=lambda k: self.playing_since.get(k, 0)) if paused else None

    def _recompute(self):
        with self.lock:
            player = self._pick()
            p = self.table.get(player) if player else None
            sig = (player, p and p["status"], p and p["trackid"], p and p["title"],
                   p and p["artist"], p and p["art"], p and p["length"])
            if sig == self._sig:
                return
            self._sig = sig
            switched = player != self.active
            self.active = player
            new_track = bool(p) and (p["title"], p["artist"]) != self.last_track
            if not p:
                self.state.update(status="Stopped", title="", artist="", album="", art="",
                                  length=0, trackid="", player="")
            else:
                self.last_track = (p["title"], p["artist"])
                self.state.update(status=p["status"], trackid=p["trackid"], title=p["title"],
                                  artist=p["artist"], album=p["album"], art=_art_url(p["art"]),
                                  length=p["length"], player=player)
        if p:
            pos = self._position(player)
            if pos is not None:
                with self.lock:
                    self.state["position"] = pos
        self._emit_state()
        self.changed.set()
        if switched:
            log(f"player attivo: {player or '-'}")
        if new_track:
            with self.lock:
                st = dict(self.state)
            self._push_history(st)
            threading.Thread(target=lyrics_for, args=(st,), daemon=True).start()
        if switched or new_track:
            queue_wake.set()

    def _emit_state(self):
        with self.lock:
            self.state["ts"] = time.time()
            hub.emit("state", dict(self.state))

    def follow(self):
        """Eventi in tempo reale da tutti i player."""
        hub.emit("history", self.history)
        while True:
            try:
                proc = subprocess.Popen(
                    ["playerctl", "--all-players", "metadata", "--follow", "--format", FMT],
                    stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, bufsize=1)
                for line in proc.stdout:
                    row = _parse_line(line)
                    if row:
                        self.update([row])
                proc.wait()
            except FileNotFoundError:
                log("playerctl non trovato: installa 'playerctl'")
                time.sleep(30)
            except Exception as e:  # noqa: BLE001
                log("playerctl error:", e)
            time.sleep(2)

    def poll(self):
        """Ogni 2 s: elenco completo dei player (nuovi/chiusi) e posizione (salti nel brano)."""
        n = 0
        while True:
            time.sleep(1)
            n += 1
            if n % 2 == 0:
                out = self.run(["--all-players", "metadata", "--format", FMT], timeout=5) or ""
                self.update([r for r in map(_parse_line, out.splitlines()) if r], full=True)
                continue
            with self.lock:
                player = self.active
                playing = self.state["status"] == "Playing"
                expected = self.state["position"] + (time.time() - self.state["ts"])
            if not playing:
                continue
            pos = self._position(player)
            if pos is not None and abs(pos - expected) > 0.25:
                with self.lock:
                    self.state["position"] = pos
                self._emit_state()


players = Players()


# ------------------------------------------------------------------- lyrics --

LRC_LINE = re.compile(r"\[(\d+):(\d+(?:\.\d+)?)\](.*)")


def parse_lrc(text):
    out = []
    for raw in (text or "").splitlines():
        m = LRC_LINE.match(raw.strip())
        if m:
            t = int(m.group(1)) * 60 + float(m.group(2))
            out.append([round(t, 2), m.group(3).strip()])
    out.sort(key=lambda x: x[0])
    return out


def plain_timed(text, length):
    """Unsynced lyrics: spread the lines over the track, weighted by word count."""
    rows = [r.strip() for r in (text or "").splitlines()]
    while rows and not rows[0]:
        rows.pop(0)
    if not rows or length <= 0:
        return []
    weights = [len(r.split()) + 2 if r else 3 for r in rows]
    t0 = min(length * 0.08, 15.0)
    t1 = length - min(length * 0.06, 10.0)
    unit = (t1 - t0) / max(sum(weights), 1)
    out, t = [], t0
    for r, w in zip(rows, weights):
        if r:
            out.append([round(t, 2), r])
        t += w * unit
    return out


def _norm(s):
    return re.sub(r"[^\w]+", "", (s or "").lower())


JUNK = re.compile(
    r"\s*[\(\[][^)\]]*\b(official|video|audio|lyrics?|visuali[sz]er|remaster(ed)?|hd|hq|4k|"
    r"m/?v|live|explicit|clean|testo)\b[^)\]]*[\)\]]", re.I)


def clean_track(st):
    """(titolo, artista) ripuliti per la ricerca: gestisce i titoli dei browser
    tipo 'Artista - Titolo (Official Video)' e i canali 'Artista - Topic'."""
    title, artist = st["title"], st["artist"]
    artist = re.sub(r"\s*-\s*Topic$|VEVO$", "", artist).strip()
    title = JUNK.sub("", title).strip()
    if " - " in title:
        left, right = (x.strip() for x in title.split(" - ", 1))
        if not artist or _norm(artist) in _norm(left) or _norm(left) in _norm(artist):
            artist, title = left, right
    title = re.sub(r"\s*[\(\[]?\b(feat|ft)\.?\s.*$", "", title, flags=re.I).strip() or title
    return title, artist.split(",")[0].strip()


def lrclib_search(st):
    """Risultati LRCLIB dello stesso artista e (se nota) della stessa durata."""
    title, artist = clean_track(st)
    if not title:
        return []
    q = {"track_name": title}
    if artist:
        q["artist_name"] = artist
    found = http_json(f"https://lrclib.net/api/search?{urllib.parse.urlencode(q)}") or []
    a, length = _norm(artist), st["length"]
    found = [h for h in found if not a or a in _norm(h.get("artistName"))
             or _norm(h.get("artistName")) in a]
    if length:
        found = [h for h in found if abs((h.get("duration") or 0) - length) < 5]
        found.sort(key=lambda h: abs((h.get("duration") or 0) - length))
    return found


def lrclib_knows(st):
    """Per i casi dubbi (es. browser): è musica se LRCLIB conosce il brano con
    la stessa durata (±3 s). Un video musicale con intro non passa."""
    if not st["length"]:
        return False
    return any(abs((h.get("duration") or 0) - st["length"]) <= 3 for h in lrclib_search(st))


def fetch_lyrics(st):
    """Returns {"kind": synced|plain|instrumental|none, "lines": [[t, text], ...]}."""
    artist = st["artist"].split(",")[0].strip()
    length = st["length"]
    hits = []
    if artist and st["album"] and length:
        q = urllib.parse.urlencode({"track_name": st["title"], "artist_name": artist,
                                    "album_name": st["album"], "duration": int(round(length))})
        try:
            hits.append(http_json(f"https://lrclib.net/api/get?{q}"))
        except urllib.error.HTTPError as e:
            if e.code not in (400, 404):
                raise
    if not (hits and hits[0].get("syncedLyrics")):
        hits += lrclib_search(st)
    for h in hits:
        lines = parse_lrc(h.get("syncedLyrics"))
        if lines:
            return {"kind": "synced", "lines": lines}
    for h in hits:
        lines = plain_timed(h.get("plainLyrics"), length)
        if lines:
            return {"kind": "plain", "lines": lines}
    if any(h.get("instrumental") for h in hits):
        return {"kind": "instrumental", "lines": []}
    return {"kind": "none", "lines": []}


LYRICS_RETRY = 3 * 86400  # brani senza testo sincronizzato: riprova dopo 3 giorni


def lyrics_for(st):
    key = re.sub(r"[^\w-]+", "_", f"{st['artist']}__{st['title']}")[:150]
    cache = CACHE_DIR / "lyrics-v2" / f"{key}.json"
    ident = {"title": st["title"], "artist": st["artist"]}
    if cache.exists():
        try:
            data = json.loads(cache.read_text())
            if data["kind"] == "synced" or time.time() - data.get("at", 0) < LYRICS_RETRY:
                hub.emit("lyrics", {**ident, **data})
                return
        except Exception:  # noqa: BLE001
            pass
    hub.emit("lyrics", {**ident, "kind": "loading", "lines": None})
    try:
        data = fetch_lyrics(st)
        cache.parent.mkdir(parents=True, exist_ok=True)
        cache.write_text(json.dumps({**data, "at": time.time()}))
    except Exception as e:  # noqa: BLE001
        log("lyrics error:", e)  # network down: don't cache, retry next time
        data = {"kind": "none", "lines": []}
    hub.emit("lyrics", {**ident, **data})


# ------------------------------------------------------- Spotify Web API --
# Solo per leggere la coda ("prossimo brano"): MPRIS non la espone.

REDIRECT_URI = f"http://127.0.0.1:{PORT}/callback"
SCOPES = "user-read-playback-state user-read-currently-playing"
TOKEN_FILE = CACHE_DIR / "spotify-token.json"
queue_wake = threading.Event()
_pkce = {}  # state -> verifier


def _client_id():
    return (load_config().get("spotify_client_id") or "").strip()


def login_url():
    verifier = secrets.token_urlsafe(64)
    challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()
    state = secrets.token_urlsafe(16)
    _pkce.clear()
    _pkce[state] = verifier
    return "https://accounts.spotify.com/authorize?" + urllib.parse.urlencode({
        "client_id": _client_id(), "response_type": "code", "redirect_uri": REDIRECT_URI,
        "scope": SCOPES, "state": state, "code_challenge_method": "S256",
        "code_challenge": challenge})


def _token_request(fields):
    body = urllib.parse.urlencode({**fields, "client_id": _client_id()}).encode()
    req = urllib.request.Request("https://accounts.spotify.com/api/token", data=body, headers={
        "Content-Type": "application/x-www-form-urlencoded", "User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=10) as r:
        tok = json.loads(r.read().decode())
    old = _load_token() or {}
    tok.setdefault("refresh_token", old.get("refresh_token"))
    tok["expires_at"] = time.time() + tok.get("expires_in", 3600) - 60
    CACHE_DIR.mkdir(parents=True, exist_ok=True)
    TOKEN_FILE.write_text(json.dumps(tok))
    os.chmod(TOKEN_FILE, 0o600)
    return tok


def _load_token():
    try:
        return json.loads(TOKEN_FILE.read_text())
    except Exception:  # noqa: BLE001
        return None


def finish_login(code, state):
    verifier = _pkce.pop(state, None)
    if not verifier:
        raise ValueError("state non valido: riapri /spotify/login")
    _token_request({"grant_type": "authorization_code", "code": code,
                    "redirect_uri": REDIRECT_URI, "code_verifier": verifier})
    queue_wake.set()


def _access_token():
    tok = _load_token()
    if not tok or not _client_id():
        return None
    if time.time() >= tok.get("expires_at", 0):
        if not tok.get("refresh_token"):
            return None
        tok = _token_request({"grant_type": "refresh_token", "refresh_token": tok["refresh_token"]})
    return tok["access_token"]


def _item_info(it):
    if not it:
        return None
    if it.get("type") == "episode":
        imgs, artist = it.get("images") or [], (it.get("show") or {}).get("name", "")
    else:
        imgs = (it.get("album") or {}).get("images") or []
        artist = ", ".join(a["name"] for a in it.get("artists") or [])
    art = min(imgs, key=lambda i: abs((i.get("width") or 300) - 300))["url"] if imgs else ""
    return {"title": it.get("name", ""), "artist": artist, "art": art}


def queue_loop():
    last = object()
    while True:
        woke = queue_wake.wait(20)
        queue_wake.clear()
        if woke:
            time.sleep(1.5)  # lascia a Spotify il tempo di aggiornare la coda
        if players.state["status"] != "Playing" and not woke:
            continue
        nxt = None
        if _base(players.state["player"] or "x") != "spotify":
            if last is not None:
                last = None
                hub.emit("upnext", None)
            continue
        try:
            token = _access_token()
            if token:
                req = urllib.request.Request("https://api.spotify.com/v1/me/player/queue", headers={
                    "Authorization": f"Bearer {token}", "User-Agent": USER_AGENT})
                with urllib.request.urlopen(req, timeout=10) as r:
                    data = json.loads(r.read().decode() or "{}")
                nxt = _item_info((data.get("queue") or [None])[0])
        except urllib.error.HTTPError as e:
            if e.code == 429:
                time.sleep(int(e.headers.get("Retry-After", "30")))
            elif e.code == 401:
                tok = _load_token() or {}
                tok["expires_at"] = 0  # forza il refresh al prossimo giro
                TOKEN_FILE.write_text(json.dumps(tok))
            log("queue error:", e)
            continue
        except Exception as e:  # noqa: BLE001
            log("queue error:", e)
            continue
        if nxt != last:
            last = nxt
            hub.emit("upnext", nxt)


# ----------------------------------------------------------------- spectrum --
# cava legge da una fifo che riempiamo noi con l'audio del solo player attivo
# (parec --monitor-stream sullo stream di quel processo): suoni di sistema,
# video e altre app non entrano nel visualizzatore. Se lo stream del player non
# si trova (es. Flatpak) si ripiega sul monitor di sistema, ma solo mentre la
# musica è in riproduzione.

RATE, CH = 44100, 2
SILENCE = b"\0" * int(RATE * 0.05) * CH * 2  # 50 ms

CAVA_CONF = f"""
[general]
bars = {BARS}
framerate = 30
autosens = 1
lower_cutoff_freq = 40
higher_cutoff_freq = 12000

[input]
method = fifo
source = {{fifo}}
sample_rate = {RATE}
sample_bits = 16

[output]
method = raw
raw_target = /dev/stdout
data_format = ascii
ascii_max_range = 1000
bar_delimiter = 59
frame_delimiter = 10
channels = mono

[smoothing]
noise_reduction = 55
"""

RUN_DIR = Path(tempfile.mkdtemp(prefix="sew-"))
# cava e parec avviati da noi: allo spegnimento vanno chiusi a mano, perché cava
# bloccato sulla fifo ignora il SIGTERM e systemd aspetterebbe il timeout.
CHILDREN = set()
FIFO = RUN_DIR / "audio.fifo"


def _bus_pid(instance):
    """PID del processo che espone org.mpris.MediaPlayer2.<instance>."""
    try:
        r = subprocess.run(["busctl", "--user", "call", "org.freedesktop.DBus", "/org/freedesktop/DBus",
                            "org.freedesktop.DBus", "GetConnectionUnixProcessID", "s",
                            f"org.mpris.MediaPlayer2.{instance}"],
                           capture_output=True, text=True, timeout=2)
        return int(r.stdout.split()[1]) if r.returncode == 0 else None
    except Exception:  # noqa: BLE001
        return None


def _ancestors(pid):
    out = set()
    for _ in range(64):
        try:
            stat = Path(f"/proc/{pid}/stat").read_text()
            pid = int(stat.rsplit(")", 1)[1].split()[1])  # ppid
        except Exception:  # noqa: BLE001
            break
        if pid <= 1 or pid in out:
            break
        out.add(pid)
    return out


def _comm(pid):
    try:
        return Path(f"/proc/{pid}/comm").read_text().strip().lower()
    except Exception:  # noqa: BLE001
        return ""


def find_stream(instance):
    """Indice del sink-input (stream audio) che appartiene al player, o None."""
    try:
        r = subprocess.run(["pactl", "-f", "json", "list", "sink-inputs"],
                           capture_output=True, text=True, timeout=3)
        inputs = json.loads(r.stdout or "[]")
    except Exception:  # noqa: BLE001
        return None
    pid = _bus_pid(instance)
    base = _base(instance)
    names = {base, _comm(pid)} - {""} if pid else {base}
    best = []
    for si in inputs:
        props = si.get("properties", {})
        score = 0
        try:
            spid = int(props.get("application.process.id") or 0)
        except ValueError:
            spid = 0
        if pid and spid and (spid == pid or pid in _ancestors(spid)):
            score = 2  # stesso processo o un suo figlio (browser, Spotify…)
        elif names & {str(props.get(k, "")).lower() for k in
                      ("application.process.binary", "application.name", "application.id")}:
            score = 1  # stesso programma (es. Flatpak, PID non confrontabili)
        if score:
            best.append((score, not si.get("corked"), si["index"]))
    return max(best)[2] if best else None


def audio_router():
    """Tiene la fifo di cava piena: audio del player attivo, altrimenti silenzio."""
    import select
    src, proc, fd = None, None, None
    last_check = 0

    def stop():
        nonlocal proc
        if proc:
            proc.kill()
            proc.wait()
            CHILDREN.discard(proc)
            proc = None

    while True:
        if fd is None:
            try:
                fd = os.open(FIFO, os.O_WRONLY)  # aspetta che cava apra la fifo
            except OSError:
                time.sleep(1)
                continue
        now = time.time()
        if players.changed.is_set() or now - last_check > 2:
            players.changed.clear()
            last_check = now
            with players.lock:
                player = players.active if players.state["status"] == "Playing" else None
            want = None
            if player:
                idx = find_stream(player)
                if idx is not None:
                    want = ("stream", idx)
                elif load_config().get("audio_fallback_system", True):
                    want = ("system", None)
            if want != src or (proc and proc.poll() is not None):
                stop()
                src = want
                if src:
                    target = [f"--monitor-stream={src[1]}"] if src[0] == "stream" else ["-d", "@DEFAULT_MONITOR@"]
                    try:
                        proc = subprocess.Popen(
                            ["parec", *target, "--raw", "--format=s16le", f"--rate={RATE}",
                             f"--channels={CH}", "--latency-msec=20", "--client-name=music-wallpaper"],
                            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
                        CHILDREN.add(proc)
                        log(f"audio: {player} → " + (f"stream {src[1]}" if src[0] == "stream" else "monitor di sistema"))
                    except FileNotFoundError:
                        log("parec non trovato: installa 'libpulse'")
                        src = None
        data = b""
        if proc:
            ready, _, _ = select.select([proc.stdout], [], [], 0.05)
            if ready:
                data = os.read(proc.stdout.fileno(), 16384)
                if not data:  # stream chiuso (cambio brano, pausa): ricontrolla
                    stop()
                    src = None
                    players.changed.set()
        else:
            time.sleep(0.05)
        try:
            os.write(fd, data or SILENCE)
        except OSError:  # cava riavviato: riapri la fifo
            os.close(fd)
            fd = None


def run_cava():
    if not FIFO.exists():
        os.mkfifo(FIFO)
    conf = RUN_DIR / "cava.conf"
    conf.write_text(CAVA_CONF.replace("{fifo}", str(FIFO)))
    while True:
        try:
            proc = subprocess.Popen(["cava", "-p", str(conf)], stdout=subprocess.PIPE,
                                    stderr=subprocess.DEVNULL, text=True, bufsize=1)
            CHILDREN.add(proc)
            silent = 0
            for line in proc.stdout:
                vals = [int(v) for v in line.strip().rstrip(";").split(";") if v]
                if len(vals) != BARS:
                    continue
                if not any(vals):
                    silent += 1
                    if silent > 3:  # stop sending zeros once the page has settled
                        continue
                else:
                    silent = 0
                if hub.has_clients():
                    hub.emit("spectrum", vals, keep=False)
            proc.wait()
            CHILDREN.discard(proc)
        except FileNotFoundError:
            log("cava non trovato: installa 'cava'")
            time.sleep(30)
            continue
        except Exception as e:  # noqa: BLE001
            log("cava error:", e)
        time.sleep(2)


# ------------------------------------------------------------------ weather --

WMO = {
    0: ("Sereno", "clear"), 1: ("Poco nuvoloso", "partly"), 2: ("Parz. nuvoloso", "partly"),
    3: ("Coperto", "cloudy"), 45: ("Nebbia", "fog"), 48: ("Nebbia", "fog"),
    51: ("Pioviggine", "rain"), 53: ("Pioviggine", "rain"), 55: ("Pioviggine", "rain"),
    61: ("Pioggia", "rain"), 63: ("Pioggia", "rain"), 65: ("Pioggia forte", "rain"),
    66: ("Pioggia gelata", "rain"), 67: ("Pioggia gelata", "rain"),
    71: ("Neve", "snow"), 73: ("Neve", "snow"), 75: ("Neve forte", "snow"), 77: ("Neve", "snow"),
    80: ("Rovesci", "rain"), 81: ("Rovesci", "rain"), 82: ("Rovesci forti", "rain"),
    85: ("Rovesci di neve", "snow"), 86: ("Rovesci di neve", "snow"),
    95: ("Temporale", "storm"), 96: ("Temporale", "storm"), 99: ("Temporale", "storm"),
}


def weather_loop():
    coords = None
    city_cached = None
    while True:
        cfg = load_config()
        try:
            if cfg.get("latitude") is not None and cfg.get("longitude") is not None:
                coords = (cfg["latitude"], cfg["longitude"], cfg.get("city") or "")
            elif cfg.get("city"):
                if city_cached != cfg["city"] or coords is None:
                    q = urllib.parse.urlencode({"name": cfg["city"], "count": 1,
                                                "language": cfg.get("language", "it")})
                    res = (http_json(f"https://geocoding-api.open-meteo.com/v1/search?{q}")
                           .get("results") or [])
                    coords = (res[0]["latitude"], res[0]["longitude"], res[0]["name"]) if res else None
                    city_cached = cfg["city"]
            else:
                coords = None
            if coords:
                q = urllib.parse.urlencode({
                    "latitude": coords[0], "longitude": coords[1],
                    "current": "temperature_2m,weather_code,is_day",
                    "temperature_unit": cfg.get("temperature_unit", "celsius")})
                cur = http_json(f"https://api.open-meteo.com/v1/forecast?{q}")["current"]
                label, kind = WMO.get(int(cur["weather_code"]), ("", "cloudy"))
                hub.emit("weather", {
                    "temp": round(cur["temperature_2m"]),
                    "unit": "°F" if cfg.get("temperature_unit") == "fahrenheit" else "°C",
                    "label": label, "kind": kind, "day": bool(cur.get("is_day", 1)),
                    "city": coords[2]})
            else:
                hub.emit("weather", None)
        except Exception as e:  # noqa: BLE001
            log("weather error:", e)
            time.sleep(120)
            continue
        time.sleep(900)


# ----------------------------------------------------------- auto-reload --
# Quando un file della pagina cambia, la pagina riceve una nuova "version" e si
# ricarica da sola (niente più ricarica manuale dello sfondo dopo un update).

def web_version():
    try:
        return str(max(int(f.stat().st_mtime) for f in WEB_DIR.rglob("*") if f.is_file()))
    except ValueError:
        return "0"


def version_loop():
    last = None
    while True:
        v = web_version()
        if v != last:
            last = v
            hub.emit("version", v)
        time.sleep(2)


# --------------------------------------------------------------------- HTTP --

CONTROLS = {"play-pause": ["play-pause"], "next": ["next"], "previous": ["previous"],
            "vol-up": ["volume", "0.05+"], "vol-down": ["volume", "0.05-"]}


class Handler(BaseHTTPRequestHandler):
    server_version = "SEW/1.0"
    protocol_version = "HTTP/1.1"

    def log_message(self, *args):
        pass

    def _send(self, code, body=b"", ctype="text/plain; charset=utf-8", extra=None):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-cache")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def do_GET(self):  # noqa: N802
        path = urllib.parse.urlparse(self.path).path
        if path == "/events":
            return self._events()
        if path == "/spotify/login":
            if not _client_id():
                return self._send(400, "Manca spotify_client_id in ~/.config/spotify-earth-wallpaper/config.json".encode())
            return self._send(302, b"", extra={"Location": login_url()})
        if path == "/callback":
            qs = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
            try:
                if "error" in qs:
                    raise ValueError(qs["error"][0])
                finish_login(qs["code"][0], qs.get("state", [""])[0])
                msg = "Spotify collegato. Puoi chiudere questa scheda."
            except Exception as e:  # noqa: BLE001
                msg = html.escape(f"Errore: {e}")
            return self._send(200, f"<meta charset=utf-8><p style='font:18px sans-serif'>{msg}</p>".encode(),
                              "text/html; charset=utf-8")
        if path == "/art":
            return self._art()
        if path == "/":
            path = "/index.html"
        target = (WEB_DIR / path.lstrip("/")).resolve()
        if WEB_DIR not in target.parents or not target.is_file():
            return self._send(404, b"not found")
        ctype = mimetypes.guess_type(target.name)[0] or "application/octet-stream"
        if target.suffix == ".js":
            ctype = "text/javascript; charset=utf-8"
        self._send(200, target.read_bytes(), ctype)

    do_HEAD = do_GET

    def _art(self):
        """Copertine locali dei player (file://). Solo immagini vere, riconosciute
        dai primi byte, così non si può leggere altro dal disco."""
        qs = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
        f = Path(qs.get("f", [""])[0])
        try:
            if not f.is_absolute() or not f.is_file() or f.stat().st_size > 10_000_000:
                raise OSError
            data = f.read_bytes()
        except OSError:
            return self._send(404, b"not found")
        for magic, ctype in ((b"\x89PNG", "image/png"), (b"\xff\xd8\xff", "image/jpeg"),
                             (b"GIF8", "image/gif"), (b"BM", "image/bmp")):
            if data.startswith(magic):
                return self._send(200, data, ctype)
        if data[:4] == b"RIFF" and data[8:12] == b"WEBP":
            return self._send(200, data, "image/webp")
        self._send(404, b"not found")

    def do_POST(self):  # noqa: N802
        # Custom header => browsers must preflight cross-origin requests, which
        # we never approve, so other web pages can't drive the player (CSRF).
        if self.headers.get("X-SEW") != "1":
            return self._send(403, b"forbidden")
        if self.path == "/log":
            n = min(int(self.headers.get("Content-Length") or 0), 2000)
            log("page:", self.rfile.read(n).decode("utf-8", "replace"))
            return self._send(204)
        m = re.fullmatch(r"/control/([\w-]+)", self.path)
        if not m or m.group(1) not in CONTROLS:
            return self._send(404, b"unknown")
        threading.Thread(target=players.ctl, args=CONTROLS[m.group(1)], daemon=True).start()
        self._send(204)

    def _events(self):
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Cache-Control", "no-cache")
        self.send_header("Connection", "keep-alive")
        self.end_headers()
        q = hub.add()
        try:
            self.wfile.write(b"retry: 2000\n\n")
            while True:
                try:
                    name, data = q.get(timeout=15)
                    msg = f"event: {name}\ndata: {json.dumps(data, separators=(',', ':'))}\n\n"
                except queue.Empty:
                    msg = ": ping\n\n"
                self.wfile.write(msg.encode("utf-8"))
                self.wfile.flush()
        except (BrokenPipeError, ConnectionResetError, OSError):
            pass
        finally:
            hub.remove(q)
            self.close_connection = True


def shutdown(*_):
    for p in list(CHILDREN):
        try:
            p.kill()
        except Exception:  # noqa: BLE001
            pass
    os._exit(0)


def main():
    signal.signal(signal.SIGTERM, shutdown)
    signal.signal(signal.SIGINT, shutdown)
    load_config()
    for target in (players.follow, players.poll, run_cava, audio_router, weather_loop, queue_loop,
                   version_loop):
        threading.Thread(target=target, daemon=True).start()
    srv = ThreadingHTTPServer((HOST, PORT), Handler)
    srv.daemon_threads = True
    log(f"Music wallpaper helper su http://{HOST}:{PORT}/")
    srv.serve_forever()


if __name__ == "__main__":
    main()
