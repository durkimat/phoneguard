# Updating the apps that come inside the phone's software

Some apps are built into the phone's image but can be updated like ordinary apps, without flashing: the web view, the location services (microG) and
the keyboard (TT9). From app 0.6.15 and companion 0.14.0 a parent can update them from the phone's page, under **Updates and removals**.

## How it is kept safe
- The phone updates only those three packages, only to a higher version of one already installed, over https, with a checksum.
- Android refuses an update that is not signed by the same key as the installed copy.
- The companion offers only what the newest release lists, and only to a phone whose copy has the listed signer. The page cannot send an address of its own.
- The switch "Allow updating Phone Guard from here" covers these too. The phone waits for Wi-Fi, battery and space, as for its own updates.

## Listing a new version (maintainer)
1. Download the new APK from its authors. For the web view, build it and sign it with the same key as the image's.
2. Check its signer (`apksigner verify --print-certs`) and read its version code (`aapt2 dump badging`).
3. Add or change its entry in `companion/image-apps.json` (`pkg, versionName, versionCode, size, url, sha256, signer`). Addresses must be this
   project's releases or the app's own GitHub releases; the web view only from this project's.
4. Try it on a test phone, then publish a release as usual (`docs/releasing.md`).

A web view entry only fits phones whose image was signed with the same key: people who build their own image sign their own.

## Not covered
The Android system itself is still updated by flashing.
