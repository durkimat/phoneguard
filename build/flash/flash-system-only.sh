#!/bin/bash
# Re-flash ONLY system_<slot> (the A/B slot the phone is running from; resized to the image's own size if it grew). Keeps userdata, metadata and everything else (product too, unless FREE_PRODUCT=yes: see below).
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
ask "This REPLACES one system partition (system_a or system_b, the one the phone runs from) only. Userdata is kept. Continue?"

say "Entering fastbootd"
fb reboot fastboot
sleep 8
[ "$(fastboot getvar is-userspace 2>&1 | grep -o 'is-userspace: *[a-z]*' | awk '{print $2}')" = yes ] || { echo "not in fastbootd, stopping"; exit 1; }
SLOT=$(fastboot getvar current-slot 2>&1 | sed -n 's/^current-slot: *//p' | tr -d '_\r')
case "$SLOT" in a|b) ;; *) echo "could not read the current slot (got '$SLOT'), stopping, nothing written"; exit 1 ;; esac
UPD=$(fastboot getvar snapshot-update-status 2>&1 | sed -n 's/^snapshot-update-status: *//p' | tr -d '\r')
if [ -n "$UPD" ] && [ "$UPD" != none ]; then echo "a system update is part-way through ($UPD): start the phone normally, let it finish, then try again. Nothing written."; exit 1; fi
say "The phone is running from slot $SLOT, so system_$SLOT is written"
# Optional (FREE_PRODUCT=yes ./flash-system-only.sh): when the image no longer fits beside the stock product partition, delete that partition. It is not
# mounted on our builds (everything is in system_<slot>). A copy of the stock product image is in the restore kit; restore it with restore-quick.sh if needed.
if [ "${FREE_PRODUCT:-}" = yes ]; then
  ask "This also DELETES product_$SLOT, the unused stock product partition (a copy is in the restore kit). Continue?"
  fb delete-logical-partition "product_$SLOT"
fi
fb resize-logical-partition "system_$SLOT" "$SYS_BYTES" || { echo "The resize failed: probably no room in super. Nothing was written to system_$SLOT. Re-run with FREE_PRODUCT=yes after the owner has agreed to delete product_$SLOT."; exit 1; }
fb flash "system_$SLOT" "$SYS"
fb reboot
echo "Done. Do not wrap this script in 'timeout': the write takes several minutes."
