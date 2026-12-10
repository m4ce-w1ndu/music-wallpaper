# Music Wallpaper — sfondo animato per KDE Plasma 6 collegato a Spotify

Sfondo animato per **KDE Plasma 6** (Wayland/X11) che reagisce alla musica in riproduzione su Spotify:
cielo stellato in WebGL, visualizzatore audio circolare con la copertina al centro, testi sincronizzati
parola per parola, vinile che gira con la copertina come etichetta, comandi di riproduzione, ora e meteo.

> Il plugin si chiama **"Spotify Vinyl"** nelle impostazioni dello sfondo di Plasma.

---

## Indice

- [Funzionalità](#funzionalità)
- [Architettura](#architettura)
- [Requisiti](#requisiti)
- [Installazione](#installazione)
- [Configurazione](#configurazione)
- [Opzioni via URL](#opzioni-via-url)
- [Sviluppo](#sviluppo)
- [Struttura del progetto](#struttura-del-progetto)
- [Limitazioni note](#limitazioni-note)
- [Disinstallazione](#disinstallazione)
- [Licenza e crediti](#licenza-e-crediti)

---

## Funzionalità

| Area | Cosa mostra |
|---|---|
| **Sfondo** | ~3500 stelle (three.js/WebGL) che ruotano lentamente e pulsano con i bassi, stelle cadenti, fumo animato |
| **Centro** | Visualizzatore circolare a 128 barre speculari (64 bande da `cava`) con la copertina in un cerchio luminoso che pulsa e gira |
| **Sinistra** | Testi sincronizzati (da lrclib.net) che compaiono parola per parola in maiuscolo; le parole corte sono più piccole |
| **Basso a sinistra** | Vinile con solchi e copertina come etichetta, arco di avanzamento, pulsanti precedente / play-pausa / successivo, "Now playing", prossimo brano e ultimi brani ascoltati |
| **Alto a destra** | Ora, data e meteo (open-meteo.com) |
| **Extra** | Personaggio in pixel art che fuma e muove la testa a tempo (disattivabile) |

## Architettura

```
Spotify ──MPRIS──► playerctl ─┐
PipeWire audio ──► cava ──────┤
lrclib.net (testi) ───────────┼─► helper/server.py ──HTTP + SSE──► pagina web
open-meteo.com (meteo) ───────┤   127.0.0.1:8765                  (helper/web/)
Spotify Web API (coda) ───────┘                                      ▲
                                  plugin Plasma (WebEngineView) ─────┘
```

- **`helper/server.py`** — servizio utente systemd scritto con la sola libreria standard Python:
  - serve la pagina su `http://127.0.0.1:8765/` (solo localhost);
  - `GET /events`: stream Server-Sent Events con `state`, `lyrics`, `history`, `weather`, `spectrum` (~60 fps);
  - `POST /control/{play-pause,next,previous,vol-up,vol-down}`: richiede l'header `X-SEW: 1`
    (protezione CSRF: altri siti non possono comandare il player);
  - legge Spotify con `playerctl --follow` e risincronizza la posizione ogni 2 s;
  - avvia `cava` in modalità raw (PipeWire, con PulseAudio come ripiego);
  - testi da lrclib.net con cache su disco; cronologia brani persistente;
  - opzionale: OAuth PKCE verso la Spotify Web API per mostrare il prossimo brano in coda.
- **`package/`** — plugin di sfondo Plasma (`org.luca.spotifyearth`): una `WebEngineView` a schermo intero
  che carica la pagina e riprova ogni 3 s se il servizio non è ancora attivo. Poiché Plasma non passa i clic
  agli sfondi, `main.qml` crea aree cliccabili invisibili sopra i pulsanti (posizioni lette dalla pagina)
  e inoltra clic e hover.
- **`systemd/spotify-earth-wallpaper.service`** — avvia l'helper con la sessione grafica e lo riavvia
  automaticamente.

## Requisiti

- KDE Plasma 6 con Qt WebEngine (`qt6-webengine`)
- Python 3
- [`playerctl`](https://github.com/altdesktop/playerctl) e [`cava`](https://github.com/karlstav/cava)
- App desktop di Spotify (o qualsiasi player MPRIS, vedi `SEW_PLAYER`)

Su Arch / CachyOS:

```bash
sudo pacman -S playerctl cava qt6-webengine
```

## Installazione

```bash
git clone https://github.com/m4ce-w1ndu/music-wallpaper.git
cd music-wallpaper
./install.sh            # installa/aggiorna plugin + servizio utente
./install.sh --apply    # ...e lo imposta come sfondo su tutti i desktop
```

In alternativa: *Impostazioni sfondo → Tipo di sfondo → "Spotify Vinyl"*.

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
  "spotify_client_id": ""
}
```

### Meteo

Imposta `"city"` (oppure `latitude`/`longitude`). Si aggiorna ogni 15 minuti; per vederlo subito
riavvia il servizio. Con città vuota il meteo è disattivato.

### Prossimo brano (Spotify Web API, opzionale)

MPRIS non espone la coda, quindi serve un'app Spotify gratuita:

1. Su <https://developer.spotify.com/dashboard> → *Create app*, Redirect URI
   `http://127.0.0.1:8765/callback`, API: *Web API*.
2. Copia il *Client ID* in `"spotify_client_id"` e riavvia il servizio.
3. Apri <http://127.0.0.1:8765/spotify/login> nel browser e autorizza.

Il token viene salvato in `~/.cache/spotify-earth-wallpaper/spotify-token.json`.

### Variabili d'ambiente

| Variabile | Default | Effetto |
|---|---|---|
| `SEW_PORT` | `8765` | Porta dell'helper (aggiorna anche `pageUrl` in `main.qml`) |
| `SEW_PLAYER` | `spotify` | Nome del player MPRIS passato a `playerctl -p` |

## Opzioni via URL

Modifica `pageUrl` in `package/contents/ui/main.qml` e rilancia `./install.sh`.

| Parametro | Effetto | Default |
|---|---|---|
| `fps=30` | Limita i frame al secondo (meno GPU) | `60` |
| `bottom=48` | Spazio riservato al pannello KDE, in px | `56` |
| `spin=0` | Velocità di rotazione delle stelle (0 = ferme) | `1` |
| `meteors=0` | Frequenza delle stelle cadenti (0 = spente) | `1` |
| `smoke=0` / `smoke=2` | Intensità del fumo (0 = spento) | `1` |
| `buddy=0` / `buddy=random` | Personaggio pixel art: spento / solo ogni tanto | sempre |
| `lead=0.35` | Anticipo dei testi in secondi (negativo = ritardo) | `0.35` |
| `demo` | Dati finti, senza Spotify | spento |

## Sviluppo

```bash
systemctl --user restart spotify-earth-wallpaper   # dopo modifiche a helper/server.py
journalctl --user -u spotify-earth-wallpaper -f    # log in diretta
systemctl --user restart plasma-plasmashell        # ricarica lo sfondo
```

- **Grafica (`helper/web/`)**: non serve reinstallare, basta ricaricare lo sfondo.
- **Plugin (`package/`)**: rilancia `./install.sh` e riavvia plasmashell.
- **Anteprima nel browser**: <http://127.0.0.1:8765/?demo=1>

## Struttura del progetto

```
music-wallpaper/
├── install.sh                         # installa/aggiorna (--apply lo imposta come sfondo)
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
        ├── buddy.js                   # personaggio pixel art
        ├── smoke.js                   # fumo animato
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

## Limitazioni note

- I clic sui pulsanti passano tramite aree invisibili sopra il desktop: se un widget o un'icona
  si trova nello stesso punto, può intercettarli.
- Lo spettro audio dipende da `cava` e cattura l'uscita audio di sistema, non solo Spotify.
- La coda dei brani richiede la Spotify Web API (vedi sopra); senza, viene mostrata solo la cronologia.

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

Progetto non affiliato a Spotify.
