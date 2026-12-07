# System updates (over the air)

The parent page can update the phone's whole system image, without a computer. Needs a phone installed with an image from December 2026 or later
(it carries the permission and security rules this uses).

## What a parent sees
Under **Updates and removals**: the system's date and security level, and **Install system update** when a newer one is published. The phone then
downloads about 1 GB over Wi-Fi, installs in the background and restarts by itself when it is not being used. Nothing on the phone is erased.

## How it works
1. An `image-YYYYMMDD` GitHub release carries `phoneguard-update.zip` and `system-update.json` (written by `build/tools/make-ota.sh`).
2. The companion offers it only if it is newer than the phone's system and made for the same device and maker's (`vendor`) software.
3. The phone checks Wi-Fi, battery (50%, or 25% while charging) and space, downloads into `/data/ota_package`, checks the checksum, and hands it to
   Android's `update_engine`. That only installs files signed with the project's key and refuses older builds.
4. It is written to the spare slot; the running system is untouched until the new one has started.
5. After the restart the phone reports whether it is on the new system or went back.

## If something goes wrong
- The new system fails early: it restarts a few times and goes back to the old one by itself (tested on the J36 with a deliberately broken update).
- It never finishes starting: restarted after 15 minutes, which counts as a failed try (not yet tested on a phone).
- It starts but misbehaves: **not covered**. Once started, the old system is gone; publish a fixed update.
- Failures in the maker's earliest boot code cannot be covered. Updates do not touch it.

## What is in the file
Our system image, whole; an empty `product`; and for the maker's `vendor` partition only the instruction to copy the phone's own (checked by hash).
`make-ota.sh` refuses to produce a file that contains vendor data. The system image still contains the few maker's files listed in
[licensing](licensing.md).

## Making one
On the build container after `build.sh build`: `bash build/tools/make-ota.sh /artifacts/ota-work/phoneguard-update.zip`. The first run needs
`build/tools/build-otatools.sh` (it runs it) and a `vendor.img` from a backup of this phone model.
