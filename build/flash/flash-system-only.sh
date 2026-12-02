#!/bin/bash
# Re-flash ONLY system_a (resized to the image's own size if it grew). Keeps userdata, metadata and everything else (product too, unless FREE_PRODUCT=yes: see below).
# Run on the PC the phone is plugged into. Stops at the first failure. Asks before the write.
set -euo pipefail
cd "$(dirname "$0")"
SYS=system.img; SYS_BYTES=$(stat -c %s system.img)
say(){ printf '\n== %s\n' "$*"; }
ask(){ read -r -p "$1 [type yes to continue] " a; [ "$a" = yes ] || { echo "stopped, nothing written"; exit 1; }; }
fb(){ echo "+ fastboot $*"; fastboot "$@"; }

say "Checking files"
sha256sum -c SHA256SUMS
echo "system.img is $SYS_BYTES bytes"

say "Phone state (read-only)"
fastboot devices
[ "$(fastboot getvar unlocked 2>&1 | grep -o 'unlocked: *[a-z]*' | awk '{print $2}')" = yes ] || { echo "bootloader not unlocked, stopping"; exit 1; }
ask "This REPLACES system_a only (userdata is kept). Continue?"

say "Entering fastbootd"
fb reboot fastboot
sleep 8
[ "$(fastboot getvar is-userspace 2>&1 | grep -o 'is-userspace: *[a-z]*' | awk '{print $2}')" = yes ] || { echo "not in fastbootd, stopping"; exit 1; }
# Optional (FREE_PRODUCT=yes ./flash-system-only.sh): when the image no longer fits beside the stock product partition, delete that partition. It is not
# mounted on our builds (everything is in system_a). A copy of the stock product image is in the restore kit; restore it with restore-quick.sh if needed.
if [ "${FREE_PRODUCT:-}" = yes ]; then
  ask "This also DELETES product_a, the unused stock product partition (a copy is in the restore kit). Continue?"
  fb delete-logical-partition product_a
fi
fb resize-logical-partition system_a "$SYS_BYTES" || { echo "The resize failed: probably no room in super. Nothing was written to system_a. Re-run with FREE_PRODUCT=yes after the owner has agreed to delete product_a."; exit 1; }
fb flash system_a "$SYS"
fb reboot
echo "Done. Do not wrap this script in 'timeout': the write takes several minutes."
