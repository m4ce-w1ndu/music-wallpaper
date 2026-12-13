#!/usr/bin/env bash
# Compila l'APK per Android (sfondo animato) e opzionalmente lo manda al telefono.
#   ./build.sh                 -> android/SpotifyVinyl-v<VERSION>.apk
#   ./build.sh --send          -> e lo invia al telefono con KDE Connect
#   ./build.sh --install       -> e lo installa via adb (debug USB/wireless attivo)
# Strumenti attesi in ~/Android (JDK 17, SDK, Gradle 8.9): vedi README.
set -euo pipefail
D="$(cd "$(dirname "$0")" && pwd)"
export JAVA_HOME="${JAVA_HOME:-$HOME/Android/jdk17}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
GRADLE="${GRADLE:-$HOME/Android/gradle/bin/gradle}"
echo "sdk.dir=$ANDROID_HOME" > "$D/local.properties"
KEYS="${SPOTIFY_VINYL_KEYS:-$HOME/.config/spotify-vinyl/keystore.properties}"
[[ -f "$KEYS" ]] || echo "ATTENZIONE: chiave di firma non trovata ($KEYS): firmo con la chiave di debug" >&2
cd "$D"
"$GRADLE" -q --console=plain assembleRelease
V="$(cat "$D/../VERSION")"
APK="$D/SpotifyVinyl-v$V.apk"
cp app/build/outputs/apk/release/app-release.apk "$APK"
echo "$APK"
case "${1:-}" in
  --send)
    DEV="${KDE_DEVICE:-$(kdeconnect-cli -a --name-only | grep -m1 -i pixel)}"
    kdeconnect-cli -n "$DEV" --share "$APK" ;;
  --install)
    "$ANDROID_HOME/platform-tools/adb" ${ADB_SERIAL:+-s "$ADB_SERIAL"} install -r "$APK" ;;
esac
