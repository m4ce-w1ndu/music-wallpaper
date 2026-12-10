#!/usr/bin/env bash
# Crea lo zip del progetto con la versione nel nome (stesso contenuto delle
# release su GitHub: solo i file tracciati da git, all'ultimo commit):
#   ../music-wallpaper-releases/music-wallpaper-v<VERSION>.zip
# Uso: ./make-zip.sh          (usa la versione in VERSION)
#      ./make-zip.sh --bump   (incrementa la versione minore prima, es. 1.3 -> 1.4;
#                              aggiorna VERSION e package/metadata.json, da committare)
set -euo pipefail
D="$(cd "$(dirname "$0")" && pwd)"
V="$(tr -d '[:space:]' < "$D/VERSION")"
if [[ "${1:-}" == "--bump" ]]; then
  V="${V%.*}.$(( ${V##*.} + 1 ))"
  echo "$V" > "$D/VERSION"
  sed -i "s/\"Version\": \"[^\"]*\"/\"Version\": \"$V\"/" "$D/package/metadata.json"
  echo "Versione $V: committa VERSION e package/metadata.json"
fi
if [[ -n "$(git -C "$D" status --porcelain --untracked-files=no)" ]]; then
  echo "Attenzione: ci sono modifiche non committate, lo zip contiene solo l'ultimo commit." >&2
fi
OUT="$(dirname "$D")/music-wallpaper-releases"
mkdir -p "$OUT"
ZIP="$OUT/music-wallpaper-v$V.zip"
git -C "$D" archive --format=zip --prefix=music-wallpaper/ -o "$ZIP" HEAD
echo "$ZIP"
