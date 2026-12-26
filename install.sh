#!/usr/bin/env bash
# Installs Foyer on your Google TV from a computer. Everything else is set up on the TV.
#
#   ./install.sh 192.168.1.42:37xxx
#
# The address is on the TV under Developer options > Wireless debugging. Running this again with a newer
# foyer.apk updates the app and keeps your sign-in.
# Plain ASCII only: the bash that comes with macOS (3.2) trips over anything else next to a variable.
set -euo pipefail

TARGET="${1:-}"
[[ -n "$TARGET" ]] || { echo "usage: ./install.sh <tv-ip:port>"; exit 1; }
[[ "$TARGET" == *:* || "$TARGET" == emulator-* ]] || TARGET="$TARGET:5555"
APK="${FOYER_APK:-$(cd "$(dirname "$0")" && pwd)/foyer.apk}"
[[ -f "$APK" ]] || { echo "Can't find $APK. Keep foyer.apk next to this script."; exit 1; }
command -v adb >/dev/null || { echo "This needs adb. Install it with: brew install android-platform-tools"; exit 1; }

echo "> Connecting to $TARGET... (accept 'Allow debugging?' on the TV if it asks)"
[[ "$TARGET" == emulator-* ]] || adb connect "$TARGET" >/dev/null 2>&1 || true
for _ in $(seq 1 30); do
  [[ "$(adb -s "$TARGET" get-state 2>/dev/null)" == "device" ]] && break
  sleep 2
done
[[ "$(adb -s "$TARGET" get-state 2>/dev/null)" == "device" ]] || {
  echo "Couldn't connect. Check that Wireless debugging is on, that you're on the same Wi-Fi, and that the"
  echo "address is the one on its main screen now, because the port changes."
  echo "If this computer has never connected to the TV, pair it first: on the TV choose 'Pair device with"
  echo "pairing code', then run: adb pair <ip:port> <code>"
  exit 1
}

echo "> Installing Foyer..."
adb -s "$TARGET" install -r "$APK" >/dev/null
adb -s "$TARGET" shell am start -n com.hayatayubi.doorbell/com.hayatayubi.foyer.MainActivity >/dev/null
echo "Done. Foyer is open on the TV."
