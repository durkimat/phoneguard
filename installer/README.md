# Phone Guard installer

One script that checks your computer and phone, backs up what it can, verifies the image and flashes it, stopping at the first problem. It works on Windows, Linux and macOS with Node 20 or newer, and uses Google's `adb` and `fastboot`.

```bash
node pg-install.mjs              # everything, asking before it writes
node pg-install.mjs check        # only check the computer and phone (changes nothing)
node pg-install.mjs unlock       # unlock the bootloader (erases the phone; asks before doing it)
node pg-install.mjs backup       # only the backup (reads from the phone)
node pg-install.mjs download --kit <folder>     # fetch the newest published image, unpack and check it (no phone needed)
node pg-install.mjs all --download --kit <folder>   # download if needed, then everything below
node pg-install.mjs verify --kit <folder>
node pg-install.mjs flash --kit <folder> [--keep-data]
node pg-install.mjs all --dry-run --kit <folder>      # show what it would do, change nothing
```

Run it from, or point `--kit` at, the folder that holds `system.img` and `SHA256SUMS`. If a `platform-tools` folder is next to the kit it uses that; otherwise it uses `adb` and `fastboot` from your PATH. If it finds neither it offers to download Google's platform-tools into `<kit>/platform-tools` (from `dl.google.com`, size and SHA-1 checked against Google's package list; nothing else on the computer is changed).

On Windows, if no phone is seen it asks Windows what it can see (USB ID `0E8D:201C`) and says whether the cable, the port or the driver is the problem. For a missing driver it can download Google's USB driver and writes `phoneguard_j36.inf`, a copy of Google's list with the J36's USB ID added (Google's own list only has Google phones). This is untested on real Windows; see `docs/install/windows-usb.md`.

## What it does

1. **Checks:** adb and fastboot present (fetched from Google if missing, after asking); exactly one phone connected; it is a Qin J36; battery at least 50%; the bootloader unlocked (in fastboot mode).
2. **Backup** (reads only; the phone is restarted into fastboot and back): `getprop`, the package list, battery state and `fastboot getvar all` into a dated folder with a checksum list. If the kit has a `proprietary-manifest.json`, it also copies those stock files off the phone. It reminds you about the deeper IMEI and radio backup with mtkclient (docs/recovery-guide.md section 4), which stays a guided, optional step because it needs a special phone mode.
3. **Gets and verifies the image:** with `--download` it finds the newest GitHub release whose tag starts with `image-`, downloads `system.img.gz` and `SHA256SUMS` (and `product_empty.img` when the release has it), unpacks it (checking free disk space first) and verifies `system.img` against `SHA256SUMS`. A wrong checksum stops everything. It does not download `phoneguard-update.zip` or `system-update.json`, which are only for system updates from the parent page.
4. **Flashes**: restarts into fastbootd, makes room, writes `system_<slot>` (the slot the phone is running from, normally `a`), erases `userdata` and `md_udc`, restarts. On a stock phone whose `product_<slot>` partition is larger than 128 MiB, it first empties that partition with `product_empty.img`, after the backup has saved the original apps. `--keep-data` skips the two erases (an update). It asks `yes` before writing, checks each step, and stops before any erase if the image write fails.
5. Leaves `install.log` and the backup in `~/phoneguard-install/<date>/` (or `--backup-dir`).

## Safety rules it keeps

- It writes only `system_<slot>`, `product_<slot>` (only when emptying a stock phone's apps partition), `userdata` and `md_udc`. Never the bootloader, radio, identity or security partitions. A test checks this on every run.
- Real `adb`/`fastboot` calls have time limits, so it cannot hang waiting for a phone that is in the wrong mode.
- It never continues when a check fails. `--yes` skips the questions but not the checks.

## Status

Tested: 29 checks against fake `adb` and `fastboot` programs (every stage, every stop condition, the exact commands and the allowed partitions), and the read-only parts (checks, backup, dry run) on a real J36. The image has been flashed over an earlier test image, but **not yet installed from scratch**, and the `product` emptying step has only been run against the fake phone. Treat the first real flash from a stock phone with care and keep the manual commands in docs/install/flash.md to hand.
