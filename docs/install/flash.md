# Flash the image and first start (steps 4 and 5)

> **This erases the phone.** Keep it charged (above 50%) and do not unplug it or let the computer sleep during the flash.

> **Spotify downloads:** if this phone has downloaded Spotify playlists for offline listening, turn offline listening off on it first (in Spotify, remove the downloads, or in Phone Guard press `#` on each downloaded playlist). Spotify gives an account only a few "offline device" slots and has no central page to free them, so an erased phone keeps its slot used. If you are told "You're out of offline devices", free a slot on a device you still have.

## The easy way: the installer script

The `installer/` folder has a script that checks your computer and phone, makes a backup, verifies the image and runs the commands below for you, stopping at the first problem:

```bash
node pg-install.mjs all      # in the folder from step 1, where the image was downloaded; add --dry-run first to see the plan
```

Status: tested against simulated phones, and its read-only parts on a real J36. The image has been flashed over an earlier test image, but has never been installed from scratch on a phone, and the installer's flash from a stock phone has not been run on a real phone. Keep these manual steps to hand. See [installer/README.md](../../installer/README.md).

## The manual way


Do these in a terminal in the folder that holds `system.img`. The same commands work on Windows, Linux and macOS. If `fastboot` is not found, the installer saved it in the `platform-tools` folder next to it: type `./platform-tools/fastboot` (Windows: `platform-tools\fastboot`).

1. Check the image ([step 3](get-the-image.md)) and that the phone is unlocked:

```bash
fastboot getvar unlocked                       # unlocked: yes
```

2. Put the phone in fastboot mode and then into "fastbootd", where the system partition can be written:

```bash
adb reboot bootloader
fastboot reboot fastboot
fastboot getvar is-userspace                   # is-userspace: yes
```

3. A phone still carrying its original apps needs its `product` partition emptied first, or there is no room for the image. Check the size, and if it is more than 128 MiB, empty it with the same commands the installer uses (`product_empty.img` is in the image folder). Use `_b` in place of `_a` if `fastboot getvar current-slot` says `b`. This has been tested only against a simulated phone:

```bash
fastboot getvar partition-size:product_a       # if this is more than 134217728 (128 MiB), continue here
fastboot resize-logical-partition product_a 67108864
fastboot flash product_a product_empty.img
```

4. Make room for the image and write it. This takes several minutes; do not unplug. Use `_b` in place of `_a` if `fastboot getvar current-slot` says `b` (the installer does this for you):

```bash
SIZE=$(stat -c %s system.img)                  # macOS: stat -f %z system.img; Windows: use the file size in bytes
fastboot resize-logical-partition system_a $SIZE
fastboot flash system_a system.img
```

5. Erase the user data so the new system starts clean, then restart:

```bash
fastboot erase userdata
fastboot erase md_udc                          # this is the /metadata partition on this phone
fastboot reboot
```

With the phone's own `product` partition kept, the image no longer fits (it is a few MiB too big), which is why step 3 empties it.

**Updating later without losing the phone's data:** skip step 5. Run steps 2 and 4, then `fastboot reboot`. The installer does the same with `--keep-data` (`node pg-install.mjs flash --kit <folder> --keep-data`). For later updates of the whole system, use the parent page instead: see [system updates](../system-updates.md). The script `build/flash/flash-system-only.sh` in the repository also keeps the user data, but it is not in the published image, and its `FREE_PRODUCT` option deletes the `product` partition, which the installer does not do. The script `build/flash/flash-baseline.sh` is outdated: do not use it.

**Never write any other partition**, in particular not `preloader`, `lk`, `tee`, `md1img`, `nvram`, `nvdata`, `nvcfg`, `protect1`, `protect2`, `proinfo`, `sec1`, `seccfg` or `otp`. Writing the wrong one can lose the phone's IMEI and radio calibration for good. You do not need to write `vbmeta` either: an unlocked phone starts a modified system without it. For an extra safety net, read-only identity backups are described in the [recovery guide](../recovery-guide.md) (section 4).

## First start

The first start takes several minutes; be patient and do not interrupt it. You know it worked when the phone shows its first-run screen, where you choose **Open phone** or **Family phone** ([step 12 of the Windows, macOS or Linux guide](windows.md#12-choose-how-to-use-the-phone)). The first start runs a one-off setup script that makes Phone Guard the device owner (the app in charge of the phone). USB debugging is switched off after the first start. To use the computer with the phone again, turn it on (Settings, System, Developer options) and tap **Allow** when the phone asks about the computer.

If it does not start, or stops at a menu, see [troubleshooting](troubleshooting.md). Flashing again is safe: repeat from step 2 above.

Next: [run the setup wizard](../family-setup.md).
