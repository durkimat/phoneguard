#!/bin/bash
# Phone Guard GSI build. Run inside tmux on the build container (ssh -p 2222 builder@192.168.1.138):
#   tmux new -s lineage 'bash /src/build.sh sync 2>&1 | tee -a /out/logs/sync.log'
#   tmux new -s lineage 'bash /src/build.sh build 2>&1 | tee -a /out/logs/build.log'
# Stages: sync (download + patch, ~100+ GB), build (system.img), publish (copy to /artifacts).
set -euo pipefail
SRC=/src/lineage-21; PLAN=/src/phoneguard-build   # PLAN = a copy of phoneguard/build/ (see PLAN.md)
TARGET=${TARGET:-arm64_bvN}                          # arm64, A/B, vanilla (no GApps), no su
mkdir -p /out/logs "$SRC"; cd "$SRC"
export USE_CCACHE=1 CCACHE_EXEC=/usr/bin/ccache CCACHE_DIR=/ccache OUT_DIR=/out LC_ALL=C

case "${1:-}" in
sync)
  [ -d .repo ] || repo init -u https://github.com/LineageOS/android.git -b lineage-21.0 --git-lfs --no-clone-bundle
  mkdir -p .repo/local_manifests; cp "$PLAN"/local_manifests/*.xml .repo/local_manifests/
  repo sync -c --force-sync --no-clone-bundle --no-tags -j8      # gentle on GitHub/Google: 8 jobs
  # Patches (PLAN.md path B): TrebleDroid's official patches-for-developers.zip, applied by their own apply-patches.sh.
  # It skips patches already applied and prints "Failed applying" for rejects; we keep that list for hand fixing.
  TDREL=${TDREL:-android_14.0.0_r17}
  if [ ! -d /src/td-patches/patches ]; then
    mkdir -p /src/td-patches && cd /src/td-patches
    curl -fsSL -o p.zip https://github.com/TrebleDroid/treble_experimentations/releases/download/$TDREL/patches-for-developers.zip
    sha256sum p.zip | tee /out/logs/td-patches.sha256; unzip -q p.zip
    curl -fsSL -o apply-patches.sh https://raw.githubusercontent.com/TrebleDroid/treble_experimentations/master/apply-patches.sh
    cd "$SRC"
  fi
  bash /src/td-patches/apply-patches.sh /src/td-patches 2>&1 | tee /out/logs/patches.log
  grep "Failed applying" /out/logs/patches.log | tee /out/logs/patch-rejects.txt || true
  # patch(1) leaves *.orig backups when a hunk applies with fuzz; aapt2 rejects them inside res/ dirs. Drop untracked ones.
  repo forall -c 'git ls-files --others --exclude-standard | grep -E "\.(orig|rej)$" | xargs -r rm -v' | tee -a /out/logs/patches.log
  ;;
build)
  ccache -M 100G
  repo forall -c 'git ls-files --others --exclude-standard | grep -E "\.(orig|rej)$" | xargs -r rm -v' || true   # see sync step
  # Our own fixups (build/patches/*.patch, path = target repo with / replaced by _ in the file name's prefix is not
  # used; each patch header names its repo in PATCHDIR below). Idempotent: skipped if already applied.
  for pf in /src/phoneguard-build/patches/*.patch; do
    dir=$(sed -n 's/^# repo: //p' "$pf" | head -1)
    (cd "$SRC/$dir" && {
      if git apply -R --check "$pf" 2>/dev/null; then echo "already applied: $pf"
      elif git apply --check "$pf" 2>/dev/null; then git apply "$pf"
      else
        # neither direction works: a LATER patch in the same repo may sit on top of this one (they touch the same lines), so this one is in
        # the tree already; if no later patch is applied either, the patch really does not fit and the build stops.
        later=0
        for lf in /src/phoneguard-build/patches/*.patch; do
          [[ "$lf" > "$pf" ]] || continue
          [ "$(sed -n 's/^# repo: //p' "$lf" | head -1)" = "$dir" ] && git apply -R --check "$lf" 2>/dev/null && later=1
        done
        if [ $later = 1 ]; then echo "already applied (a later patch overlaps it): $pf"; else echo "PATCH DOES NOT APPLY: $pf"; exit 1; fi
      fi
    })
  done
  # MediaTek IMS module (docs/ims-port-plan.md): our Android.bp/ims.mk plus the proprietary inputs, which are not in git.
  chmod -R u+w vendor/phoneguard/ims 2>/dev/null || true; rm -rf vendor/phoneguard/ims; mkdir -p vendor/phoneguard/ims
  cp -r "$PLAN"/ims/module/. vendor/phoneguard/ims/
  cp -r "$PLAN"/proprietary/ims-stock-android13-20261112 vendor/phoneguard/ims/proprietary; chmod -R u+w vendor/phoneguard/ims
  # Third-party apps (docs/apps-in-image.md): module files from git, the APK from /src/phoneguard-build/apps (not in git).
  chmod -R u+w vendor/phoneguard/apps 2>/dev/null || true; rm -rf vendor/phoneguard/apps; mkdir -p vendor/phoneguard/apps
  cp -r "$PLAN"/apps/module/. vendor/phoneguard/apps/; chmod +x vendor/phoneguard/apps/*.sh; cp "$PLAN"/apps/tt9.apk vendor/phoneguard/apps/tt9.apk
  [ -f "$PLAN"/apps/phoneguard.apk ] && cp "$PLAN"/apps/phoneguard.apk vendor/phoneguard/apps/phoneguard.apk || echo "no phoneguard.apk staged: image without Phone Guard"
  # microG (network location): the official APK, checked against the release page when it was staged; not in git. The APK must reach the image byte for
  # byte (it is signed by its authors), so it is copied as a plain file (the build's own app import refuses an app that is both privileged and has compressed code) and its three needed arm64 libraries go beside it.
  # Without it the image has no network location source.
  rm -rf vendor/phoneguard/apps/microg
  if [ -f "$PLAN"/apps/microg/gmscore.apk ]; then
    mkdir -p vendor/phoneguard/apps/microg/lib/arm64
    cp "$PLAN"/apps/microg/gmscore.apk vendor/phoneguard/apps/microg/gmscore.apk
    for so in libc++_shared.so libconscrypt_gmscore_jni.so libcronet.102.0.5005.125.so; do unzip -p "$PLAN"/apps/microg/gmscore.apk lib/arm64-v8a/$so > vendor/phoneguard/apps/microg/lib/arm64/$so; done
    # installed as a plain file (ETC class): the build's app handling would rewrite the package (uncompress it, breaking the signature) or refuse it
    printf '%s\n' 'LOCAL_PATH := $(call my-dir)' 'include $(CLEAR_VARS)' 'LOCAL_MODULE := GmsCoreFile' 'LOCAL_MODULE_CLASS := ETC' 'LOCAL_MODULE_TAGS := optional' 'LOCAL_SRC_FILES := gmscore.apk' 'LOCAL_MODULE_STEM := GmsCore.apk' 'LOCAL_MODULE_PATH := $(TARGET_OUT)/priv-app/GmsCore' 'include $(BUILD_PREBUILT)' > vendor/phoneguard/apps/microg/Android.mk
    echo "microG staged"
  else echo "no microG staged: no network location source"; fi
  # SELinux: MediaTek telephony property labels and rules ported from the stock policy (build/tools/port_mtk_policy.py).
  rm -rf vendor/phoneguard/sepolicy; mkdir -p vendor/phoneguard/sepolicy; cp -r "$PLAN"/sepolicy/. vendor/phoneguard/sepolicy/
  # Resource overlays (first-boot IMS binding): build/overlay -> vendor/phoneguard/overlay, used via PRODUCT_PACKAGE_OVERLAYS in ims.mk.
  rm -rf vendor/phoneguard/overlay; mkdir -p vendor/phoneguard/overlay; cp -r "$PLAN"/overlay/. vendor/phoneguard/overlay/
  # FM customisation library (build/fm): vendor/phoneguard/fm
  rm -rf vendor/phoneguard/fm; mkdir -p vendor/phoneguard/fm; cp -r "$PLAN"/fm/. vendor/phoneguard/fm/
  # Own signing keys (docs/signing-keys.md): copied from /src/keys-pg (not in git). With them present ims.mk sets PRODUCT_DEFAULT_DEV_CERTIFICATE,
  # so every platform/shared/media-signed app is signed with our keys instead of AOSP's public test keys.
  chmod -R u+w vendor/phoneguard/keys 2>/dev/null || true; rm -rf vendor/phoneguard/keys
  if [ -d /src/keys-pg ]; then mkdir -p vendor/phoneguard/keys; cp /src/keys-pg/*.pk8 /src/keys-pg/*.x509.pem vendor/phoneguard/keys/; echo "signing with own keys"; else echo "no own keys: AOSP test keys"; fi
  # Boot animation (docs/boot-animation.md): bootanimation.zip is generated by build/bootanimation/gen.py (not in git, 12 MB).
  rm -rf vendor/phoneguard/branding; mkdir -p vendor/phoneguard/branding
  if [ -f "$PLAN"/branding/bootanimation.zip ]; then cp "$PLAN"/branding/bootanimation.zip vendor/phoneguard/branding/; else echo "no custom boot animation staged: using Lineage's"; fi
  set +u   # Android's envsetup.sh and lunch use unset variables
  source build/envsetup.sh; source vendor/lineage/vars/aosp_target_release
  (cd device/phh/treble && git clean -fdx && bash generate.sh lineage)
  lunch treble_${TARGET}-${aosp_target_release}-${VARIANT:-userdebug}   # VARIANT=user for the release candidate (adb needs on-device authorisation, no root)
  export LINEAGE_BUILD=treble_${TARGET}   # what Lineage's breakfast sets; AOSP product makefiles key off it
  make installclean
  # TrebleDroid adds public API (FAKE_PACKAGE_SIGNATURE) that API lint/checkapi reject; skip those checks, not the build.
  DISABLE_STUB_VALIDATION=true WITH_LINEAGE_CHARGER=false WITH_ADB_INSECURE=$([ "${ADB_INSECURE:-}" = true ] && echo true) make -j$(nproc) systemimage   # all 16 cores; Soong/ninja also size their own parallelism. Drop to -j12/-j8 if the 48 GB cap OOMs
  ;;
publish)
  d=/artifacts/lineage-21-$(date -u +%Y%m%d)-${TARGET}; mkdir -p "$d"
  cp "$OUT_DIR"/target/product/*/system.img "$d/system.img"
  (cd "$d" && sha256sum system.img > system.img.sha256 && ls -l)
  ;;
*) echo "usage: $0 sync|build|publish"; exit 1;;
esac
