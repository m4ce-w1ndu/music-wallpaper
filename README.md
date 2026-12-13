# Music Wallpaper — sfondo animato per KDE Plasma 6 che segue la tua musica

Sfondo animato per **KDE Plasma 6** (Wayland/X11) che reagisce alla musica in riproduzione su **qualsiasi player MPRIS** (Spotify, Strawberry, Elisa,
mpv, YouTube Music o Spotify nel browser…). Si attiva solo con la musica: i video vengono ignorati.
Mostra
un cielo stellato in WebGL, visualizzatore audio circolare con la copertina al centro, testi sincronizzati
parola per parola, vinile che gira con la copertina come etichetta, comandi di riproduzione, ora e meteo.

> Il plugin si chiama **"Music Vinyl"** nelle impostazioni dello sfondo di Plasma.

---

## Indice

- [Funzionalità](#funzionalità)
- [Player supportati e filtro "solo musica"](#player-supportati-e-filtro-solo-musica)
- [Architettura](#architettura)
- [Requisiti](#requisiti)
- [Installazione](#installazione)
- [Configurazione](#configurazione)
- [Opzioni via URL](#opzioni-via-url)
- [Sviluppo](#sviluppo)
- [Struttura del progetto](#struttura-del-progetto)
- [Android](#android)
- [Limitazioni note](#limitazioni-note)
- [Disinstallazione](#disinstallazione)
- [Licenza e crediti](#licenza-e-crediti)

---

## Funzionalità

| Area | Cosa mostra |
|---|---|
| **Sfondo** | ~3500 stelle (three.js/WebGL) che ruotano lentamente e pulsano con i bassi, stelle cadenti, nebbia che pulsa a tempo e si illumina con lampi come in un temporale, di solito nel colore della copertina |
| **Centro** | Visualizzatore circolare a 128 barre speculari (64 bande da `cava`, solo audio del player attivo) con la copertina in un cerchio luminoso che pulsa; l'alone prende il colore più vivo della copertina |
| **Sinistra** | Testi sincronizzati da [LRCLIB](https://lrclib.net) per qualsiasi player che compaiono parola per parola in maiuscolo; le parole corte sono più piccole |
| **Basso a sinistra** | Vinile con solchi e copertina come etichetta, arco di avanzamento, pulsanti precedente / play-pausa / successivo, "Now playing", prossimo brano (solo Spotify) e ultimi brani ascoltati |
| **Alto a destra** | Ora, data e meteo (open-meteo.com) |
| **Senza musica** | Dopo 4 s senza un player musicale attivo restano solo stelle, nebbia, ora e meteo |
| **Pausa** | Con una finestra massimizzata o a schermo intero lo sfondo si nasconde e si congela (niente CPU/GPU) e riparte appena torni al desktop |

## Player supportati e filtro "solo musica"

L'helper segue **tutti** i player MPRIS e mostra quello musicale che ha iniziato a suonare per ultimo
(se è in pausa, resta quello finché un altro non parte). Per decidere se un player sta riproducendo
musica applica queste regole, in ordine:

1. `ignore_players` → ignorato (di default `kdeconnect`, che rispecchia il telefono).
2. `players` non vuoto → si usano **solo** quei player.
3. Lettori musicali noti (Spotify, Strawberry, Elisa, Rhythmbox, Lollypop, Audacious, DeaDBeeF, Amarok,
   Cantata, Quod Libet, Tauon, Cider, mpd, cmus, ncspot… o quelli in `music_players`) → musica.
4. URL del file o della pagina: estensione audio (`.flac`, `.mp3`…) → musica, video (`.mkv`, `.mp4`…) → no;
   `music.youtube.com`, SoundCloud, Bandcamp, Spotify web, Deezer, Tidal… → musica; YouTube, Twitch,
   Netflix, Vimeo… → no.
5. Più di 20 minuti → no.
6. Titolo con artista **e** album (file taggati, YouTube Music, Spotify web…) → musica.
7. Casi dubbi (es. un browser senza album): è musica solo se **LRCLIB** conosce quel brano con la stessa
   durata (±3 s). Un video musicale con intro o un vlog non passa.

Con `"music_detection": "all"` il filtro viene disattivato.

### Audio del visualizzatore

Il visualizzatore non ascolta tutto l'audio di sistema: l'helper trova lo stream PipeWire/PulseAudio del
player attivo (PID del servizio MPRIS confrontato con quello dello stream, oppure nome del programma) e
lo cattura da solo con `parec --monitor-stream`, passandolo a `cava` tramite una fifo. Suoni di sistema,
video e altre app restano fuori. Se lo stream non si trova (es. alcuni Flatpak) usa il monitor di sistema,
ma solo mentre la musica suona (disattivabile con `"audio_fallback_system": false`).

### Testi

I testi arrivano da LRCLIB per qualsiasi player. Prima dei titoli presi dai browser si ripuliscono:
`Artista - Titolo (Official Video)`, i canali `Artista - Topic` / `…VEVO` e i `feat.`. Se ci sono solo
testi non sincronizzati, le righe vengono distribuite lungo il brano. I risultati sono salvati in cache.

## Architettura

```
player MPRIS ─────► playerctl ─┐
stream del player ► parec ► cava ┤
lrclib.net (testi) ───────────┼─► helper/server.py ──HTTP + SSE──► pagina web
open-meteo.com (meteo) ───────┤   127.0.0.1:8765                  (helper/web/)
Spotify Web API (coda) ───────┘                                      ▲
                                  plugin Plasma (WebEngineView) ─────┘
```

- **`helper/server.py`** — servizio utente systemd scritto con la sola libreria standard Python:
  - serve la pagina su `http://127.0.0.1:8765/` (solo localhost);
  - `GET /events`: stream Server-Sent Events con `state`, `lyrics`, `history`, `weather`, `spectrum` (~30 fps), `version` (la pagina si ricarica quando i suoi file cambiano);
  - `POST /control/{play-pause,next,previous,vol-up,vol-down}`: richiede l'header `X-SEW: 1`
    (protezione CSRF: altri siti non possono comandare il player);
  - segue tutti i player con `playerctl --all-players --follow` e filtra la musica (vedi sopra);
  - cattura l'audio del solo player attivo con `parec --monitor-stream` e lo passa a `cava` tramite una fifo;
  - serve le copertine locali (`file://`) su `/art`, accettando solo file che siano davvero immagini;
  - testi da lrclib.net con cache su disco; cronologia brani persistente;
  - opzionale: OAuth PKCE verso la Spotify Web API per mostrare il prossimo brano in coda.
- **`package/`** — plugin di sfondo Plasma (`org.luca.spotifyearth`): una `WebEngineView` a schermo intero
  che carica la pagina e riprova ogni 3 s se il servizio non è ancora attivo. Tramite il task manager di
  Plasma si accorge delle finestre massimizzate o a schermo intero e mette in pausa la pagina, chiudendo
  prima la connessione agli eventi per non accumulare arretrato. Poiché Plasma non passa i clic
  agli sfondi, `main.qml` crea aree cliccabili invisibili sopra i pulsanti (posizioni lette dalla pagina)
  e inoltra clic e hover.
- **`systemd/spotify-earth-wallpaper.service`** — avvia l'helper con la sessione grafica e lo riavvia
  automaticamente.

## Requisiti

- KDE Plasma 6 con Qt WebEngine (`qt6-webengine`)
- Python 3
- [`playerctl`](https://github.com/altdesktop/playerctl), [`cava`](https://github.com/karlstav/cava)
- `pactl` / `parec` (pacchetto `libpulse`, funziona anche con PipeWire tramite `pipewire-pulse`)
- Un qualsiasi player con supporto MPRIS

Su Arch / CachyOS:

```bash
sudo pacman -S playerctl cava libpulse qt6-webengine
```

## Installazione

```bash
git clone https://github.com/m4ce-w1ndu/music-wallpaper.git
cd music-wallpaper
./install.sh            # installa/aggiorna plugin + servizio utente
./install.sh --apply    # ...lo imposta come sfondo su tutti i desktop e riavvia Plasma
./install.sh --restart-plasma  # aggiorna e riavvia Plasma (serve dopo modifiche a package/)
```

Senza git: scarica `music-wallpaper-vX.Y.N.zip` (versione da `VERSION` + numero progressivo) dall'ultima
[release](https://github.com/m4ce-w1ndu/music-wallpaper/releases/latest), estrailo dove vuoi
tenerlo e lancia `./install.sh` dalla cartella `music-wallpaper/`. Una release nuova viene
pubblicata automaticamente a ogni modifica su `main`.

In alternativa: *Impostazioni sfondo → Tipo di sfondo → "Music Vinyl"*.

> Il servizio esegue `helper/server.py` direttamente dalla cartella clonata: non spostarla dopo
> l'installazione (o rilancia `./install.sh`).

## Configurazione

Al primo avvio viene creato `~/.config/spotify-earth-wallpaper/config.json`:

```json
{
  "city": "Milano",
  "latitude": null,
  "longitude": null,
  "temperature_unit": "celsius",
  "language": "it",
  "ignore_players": ["kdeconnect"],
  "players": [],
  "music_players": [],
  "music_detection": "auto",
  "audio_fallback_system": true,
  "spotify_client_id": ""
}
```

| Chiave | Effetto |
|---|---|
| `ignore_players` | Player da ignorare (nome MPRIS o prefisso, es. `"firefox"`, `"vlc"`) |
| `players` | Se non vuoto, usa solo questi player |
| `music_players` | Player extra da considerare sempre musicali |
| `music_detection` | `"auto"` = solo musica, `"all"` = qualsiasi contenuto |
| `audio_fallback_system` | Usa l'audio di sistema se lo stream del player non si trova |

I nomi dei player attivi si vedono con `playerctl -l`. Dopo una modifica, riavvia il servizio.

### Meteo

Imposta `"city"` (oppure `latitude`/`longitude`). Si aggiorna ogni 15 minuti; per vederlo subito
riavvia il servizio. Con città vuota il meteo è disattivato.

### Prossimo brano (solo Spotify, opzionale)

MPRIS non espone la coda, quindi per Spotify serve un'app gratuita sulla Web API (con gli altri player
si vede solo la cronologia):

1. Su <https://developer.spotify.com/dashboard> → *Create app*, Redirect URI
   `http://127.0.0.1:8765/callback`, API: *Web API*.
2. Copia il *Client ID* in `"spotify_client_id"` e riavvia il servizio.
3. Apri <http://127.0.0.1:8765/spotify/login> nel browser e autorizza.

Il token viene salvato in `~/.cache/spotify-earth-wallpaper/spotify-token.json`.

### Variabili d'ambiente

| Variabile | Default | Effetto |
|---|---|---|
| `SEW_PORT` | `8765` | Porta dell'helper (aggiorna anche `pageUrl` in `main.qml`) |

## Opzioni via URL

Modifica `pageUrl` in `package/contents/ui/main.qml` e rilancia `./install.sh`.

| Parametro | Effetto | Default |
|---|---|---|
| `fps=60` | Frame al secondo (più fluido, più GPU); in pausa si dimezzano. Le stelle cadenti vanno sempre a 60 | `30` |
| `bottom=48` | Spazio riservato al pannello KDE, in px | `56` |
| `spin=0` | Velocità di rotazione delle stelle (0 = ferme) | `1` |
| `meteors=0` | Frequenza delle stelle cadenti (0 = spente) | `1` |
| `smoke=0` / `smoke=2` | Intensità della nebbia (0 = spenta) | `1` |
| `lead=0.35` | Anticipo dei testi in secondi (negativo = ritardo) | `0.35` |
| `demo` | Dati finti, senza Spotify | spento |

## Sviluppo

```bash
systemctl --user restart spotify-earth-wallpaper   # dopo modifiche a helper/server.py
journalctl --user -u spotify-earth-wallpaper -f    # log in diretta
systemctl --user restart plasma-plasmashell        # ricarica lo sfondo
```

- **Grafica (`helper/web/`)**: non serve fare niente: l'helper si accorge dei file cambiati e la
  pagina si ricarica da sola entro un paio di secondi.
- **Plugin (`package/`)**: `./install.sh --restart-plasma` (il QML si ricarica solo riavviando Plasma).
- **Anteprima nel browser**: <http://127.0.0.1:8765/?demo=1>
- **Zip locale**: `./make-zip.sh` crea `../music-wallpaper-releases/music-wallpaper-v<VERSION>.zip`
  (stesso contenuto delle release); `./make-zip.sh --bump` incrementa prima la versione.

## Struttura del progetto

```
music-wallpaper/
├── install.sh                         # installa/aggiorna (--apply lo imposta come sfondo)
├── make-zip.sh                        # zip locale della versione corrente
├── VERSION                            # versione del progetto
├── android/                           # sfondo animato per Android (OpenGL ES 3)
├── package/                           # plugin di sfondo Plasma
│   ├── metadata.json
│   └── contents/ui/main.qml
├── systemd/
│   └── spotify-earth-wallpaper.service
└── helper/
    ├── server.py                      # servizio Python (HTTP + SSE)
    └── web/
        ├── index.html
        ├── style.css                  # layout, vinile, testi, colori
        ├── app.js                     # stelle, visualizzatore, testi, lista, meteo, demo
        ├── beat.js                    # rilevamento dei battiti e del BPM
        ├── smoke.js                   # nebbia e lampi (WebGL, buffer a 16 bit + dithering)
        ├── lib/three.module.min.js    # three.js r160
        └── fonts/                     # Archivo Black, Inter
```

File creati fuori dal progetto:

| Percorso | Contenuto |
|---|---|
| `~/.local/share/plasma/wallpapers/org.luca.spotifyearth/` | plugin installato |
| `~/.config/systemd/user/spotify-earth-wallpaper.service` | servizio utente |
| `~/.config/spotify-earth-wallpaper/config.json` | configurazione |
| `~/.cache/spotify-earth-wallpaper/` | cache testi, cronologia, token Spotify |

## Android

`android/` contiene la versione per telefono (testata su Pixel 9 Pro): uno sfondo animato nativo in
OpenGL ES 3 con la stessa scena del desktop (stelle, nebbia con lo stesso shader, temporali, stelle
cadenti), testi parola per parola da LRCLIB, visualizzatore con la copertina e vinile con prossimo
brano e ultimi ascoltati. Niente ora e meteo (li mostra già il telefono) e niente pulsanti.

Dalla schermata Home: **tocca il vinile** per play/pausa, **PROSSIMO** per passare al brano
successivo, un brano **già ascoltato** per rimetterlo (apre il link del brano in Spotify, che lo fa
partire, e torna subito alla Home: è l'unico modo affidabile, perché Spotify ignora "riproduci questo
brano" dalle app non autorizzate e "precedente" segue la sua playlist, non la cronologia).

- **Player**: legge la sessione multimediale di Android, preferendo Spotify e ripiegando sul lettore
  che sta suonando. Serve l'accesso alle notifiche; con un APK installato a mano:
  Info app → ⋮ → "Consenti impostazioni limitate".
- **Spettro**: `android.media.audiofx.Visualizer` sull'uscita audio. Serve il permesso microfono,
  ma non registra niente.
- **Schermata di blocco**: restano stelle, nebbia, lampi e un vinile più piccolo (orologio, scheda del
  player e notifiche li mette già Android); il resto compare sulla Home.
- **Consumi**: 30 fps mentre suona, 15 in pausa, fermo quando lo sfondo non si vede.

```bash
android/build.sh            # -> android/SpotifyVinyl-v<VERSION>.apk
android/build.sh --send     # ...e lo manda al telefono con KDE Connect
android/build.sh --install  # ...o lo installa via adb (debug USB o wireless)
```

Servono JDK 17, Android SDK e Gradle 8.9 in `~/Android` (percorsi modificabili con `JAVA_HOME`,
`ANDROID_HOME`, `GRADLE`). La chiave di firma resta fuori dal progetto, in
`~/.config/spotify-vinyl/keystore.properties` (o dove indica `SPOTIFY_VINYL_KEYS`); senza, l'APK viene
firmato con la chiave di debug. Gli APK e i file di build non finiscono in git.

## Limitazioni note

- I clic sui pulsanti passano tramite aree invisibili sopra il desktop: se un widget o un'icona
  si trova nello stesso punto, può intercettarli.
- Se un browser riproduce musica e un video in due schede, l'audio può finire nello stesso processo:
  viene catturato lo stream attivo del browser, che può includere entrambi.
- Per i casi dubbi serve la rete (verifica su LRCLIB): finché non arriva la risposta il brano non viene mostrato.
- La coda dei brani esiste solo con Spotify e la Web API (vedi sopra); negli altri casi si vede la cronologia.

## Disinstallazione

```bash
systemctl --user disable --now spotify-earth-wallpaper
rm ~/.config/systemd/user/spotify-earth-wallpaper.service
kpackagetool6 -t Plasma/Wallpaper -r org.luca.spotifyearth
rm -rf ~/.cache/spotify-earth-wallpaper ~/.config/spotify-earth-wallpaper
```

Poi scegli un altro sfondo dalle impostazioni di Plasma.

## Licenza e crediti

- Codice: [GPL-2.0-or-later](LICENSE).
- [three.js](https://threejs.org/) — licenza MIT.
- Font [Archivo Black](https://fonts.google.com/specimen/Archivo+Black) e
  [Inter](https://rsms.me/inter/) — SIL Open Font License 1.1.
- Testi: [lrclib.net](https://lrclib.net) · Meteo: [Open-Meteo](https://open-meteo.com).

Progetto non affiliato a Spotify né ad altri servizi citati.
