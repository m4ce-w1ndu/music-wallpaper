#!/usr/bin/env bash
# Installa (o aggiorna) il plugin di sfondo e il servizio helper.
set -euo pipefail
D="$(cd "$(dirname "$0")" && pwd)"
ID=org.luca.spotifyearth

for p in cava playerctl pactl parec busctl; do
  command -v "$p" >/dev/null || { echo "Manca '$p': sudo pacman -S cava playerctl libpulse"; exit 1; }
done

if kpackagetool6 -t Plasma/Wallpaper -l | grep -qx "$ID"; then
  kpackagetool6 -t Plasma/Wallpaper -u "$D/package"
else
  kpackagetool6 -t Plasma/Wallpaper -i "$D/package"
fi

mkdir -p ~/.config/systemd/user
sed "s|@PROJECT_DIR@|$D|g" "$D/systemd/spotify-earth-wallpaper.service" \
  > ~/.config/systemd/user/spotify-earth-wallpaper.service
systemctl --user daemon-reload
systemctl --user reset-failed spotify-earth-wallpaper.service 2>/dev/null || true
systemctl --user enable spotify-earth-wallpaper.service
systemctl --user restart spotify-earth-wallpaper.service

if [[ "${1:-}" == "--apply" ]]; then
  qdbus6 org.kde.plasmashell /PlasmaShell org.kde.PlasmaShell.evaluateScript "
    for (const d of desktops()) { d.wallpaperPlugin = '$ID'; }"
fi
# il QML dello sfondo viene ricaricato solo riavviando plasmashell
if [[ "${1:-}" == "--apply" || "${1:-}" == "--restart-plasma" ]]; then
  systemctl --user restart plasma-plasmashell 2>/dev/null || true
fi
echo "Fatto. Impostazioni sfondo → tipo 'Music Vinyl' (oppure: ./install.sh --apply)"
