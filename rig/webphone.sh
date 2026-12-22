#!/usr/bin/env bash
# The virtual phone in a web browser (docs/emulator.md).   ./webphone.sh [start|stop|address]
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; port="${WEBPHONE_PORT:-8600}"; dir="$HOME/.config/pg-webphone"; pid="$dir/server.pid"
adb="${ANDROID_HOME:-$HOME/Android/Sdk}/platform-tools/adb"
running() { [ -f "$pid" ] && grep -qa webphone/server.py "/proc/$(cat "$pid")/cmdline" 2>/dev/null; }
address() { echo "http://localhost:$port/?t=$(cat "$dir/token")"; }
case "${1:-start}" in
start)
  [ "$("$adb" -s emulator-5554 shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] || "$here/emulator.sh" start
  mkdir -p "$dir"
  if ! running; then nohup python3 "$here/webphone/server.py" >"$dir/server.log" 2>&1 & echo $! > "$pid"; sleep 1; fi
  running || { cat "$dir/server.log"; exit 1; }
  address ;;
stop) if running; then kill "$(cat "$pid")"; fi; rm -f "$pid" ;;
address) address ;;
*) sed -n 2p "$0" ;;
esac
