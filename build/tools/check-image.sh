#!/bin/bash
# Checks a finished build before anything is flashed. Run on the build container after `build.sh build`:
#   bash /src/phoneguard-build/tools/check-image.sh [PATCH_LEVEL]
# Exits non-zero if any check fails. It looks at the built files, not at the sources (a source change is not proof of what went in).
O=${OUT_DIR:-/out}; P=$(ls -d "$O"/target/product/*/ | head -1); S=$P/system; SRC=/src/lineage-21
AAPT=$SRC/prebuilts/sdk/tools/linux/bin/aapt2
want_level=${1:-}
fail=0
ok()  { echo "ok    $*"; }
bad() { echo "FAIL  $*"; fail=$((fail+1)); }
has()    { [ -e "$S/$1" ] && ok "present: $1" || bad "missing: $1"; }
absent() { local hit; hit=$(find "$S" -name "$1" 2>/dev/null); [ -z "$hit" ] && ok "absent: $1" || bad "still there: $(echo $hit | sed "s|$S/||g")"; }

[ -f "$P/system.img" ] && ok "system.img $(stat -c %s "$P/system.img") bytes, $(date -ur "$P/system.img" '+%F %R UTC')" || bad "no system.img"
level=$(sed -n 's/^ro.build.version.security_patch=//p' "$S/build.prop" | head -1)
if [ -n "$want_level" ]; then [ "$level" = "$want_level" ] && ok "security level $level" || bad "security level $level, wanted $want_level"; else echo "note  security level $level"; fi
echo "note  $(grep -m1 '^ro.build.display.id=' "$S/build.prop")"
echo "note  WebView $($AAPT dump badging "$S/product/app/webview/webview.apk" 2>/dev/null | grep -m1 -o "versionName='[^']*'")"

echo "-- removed: remote support, system updater, SSH"
for f in dbclient 'phh-remotectl*' 'phh-ota*' ota.sh ssh sshd sshd_config ssh-keygen scp sftp start-ssh 'init.openssh*'; do absent "$f"; done
grep -rqsE 'persist\.sys\.phh\.remote|persist\.adb\.tcp\.port 5555' "$S"/etc/init "$S"/system_ext/etc/init "$S"/product/etc/init && bad "an init file still reacts to the remote support switch" || ok "nothing reacts to the remote support switch"

echo "-- TrebleDroid app: kept, with its unused parts switched off"
has priv-app/TrebleApp/TrebleApp.apk
X=$S/etc/sysconfig/pg-component-overrides.xml
if [ -f "$X" ]; then
  manifest=$($AAPT dump xmltree --file AndroidManifest.xml "$S/priv-app/TrebleApp/TrebleApp.apk")
  for c in $(grep -o 'class="[^"]*" enabled="false"' "$X" | cut -d'"' -f2); do
    echo "$manifest" | grep -qF "\"$c\"" && ok "switched off: ${c##*.}" || bad "override names a class the app does not declare: $c"
  done
  for c in Starter EntryService; do grep -qF "class=\"me.phh.treble.app.$c\" enabled=\"false\"" "$X" && ok "startup is off: $c" || bad "TrebleDroid startup is not switched off: $c"; done
else bad "missing: etc/sysconfig/pg-component-overrides.xml"; fi

echo "-- location indicator"
ov=$(find "$S" -name 'SimpleDeviceConfig__*rro*.apk' | head -1)
if [ -n "$ov" ]; then
  dump=$($AAPT dump resources "$ov")
  echo "$dump" | grep -q 'privacy/location_indicators_enabled=false' && ! echo "$dump" | grep -q 'privacy/location_indicators_enabled=true' && ok "indicator flag is false" || bad "indicator flag is not false in $(basename "$ov")"
else bad "no SimpleDeviceConfig overlay found"; fi

echo "-- USB debugging, app version, boot animation"
grep -qx 'ro.adb.secure=1' "$S/build.prop" && ok "USB debugging needs authorisation (ro.adb.secure=1)" || bad "ro.adb.secure is not 1 in build.prop"
grep -rqsE '^(ro\.adb\.secure=0|persist\.sys\.usb\.config=adb)' "$S/build.prop" "$S/system_ext/etc/build.prop" "$S/product/etc/build.prop" "$S/default.prop" 2>/dev/null && bad "adb is still on by default or unauthenticated" || ok "adb is not on by default"
if [ -n "${PG_APP_VERSION:-}" ]; then
  got=$($AAPT dump badging "$S/priv-app/PhoneGuard/PhoneGuard.apk" 2>/dev/null | grep -m1 -o "versionName='[^']*'" | cut -d"'" -f2)
  [ "$got" = "$PG_APP_VERSION" ] && ok "Phone Guard app $got" || bad "Phone Guard app is $got, wanted $PG_APP_VERSION"
else echo "note  Phone Guard app $($AAPT dump badging "$S/priv-app/PhoneGuard/PhoneGuard.apk" 2>/dev/null | grep -m1 -o "versionName='[^']*'")"; fi
ba=$(find "$S" -name bootanimation.zip | head -1)
if [ -n "$ba" ] && [ -f /src/phoneguard-build/branding/bootanimation.zip ]; then cmp -s "$ba" /src/phoneguard-build/branding/bootanimation.zip && ok "boot animation is ours" || bad "boot animation differs from branding/bootanimation.zip"; else bad "no bootanimation.zip in the image"; fi

echo "-- over-the-air updates"
grep -rqs '^ro.product.ab_ota_partitions=system,vendor,product' "$S/product/etc/build.prop" "$S/build.prop" && ok "update_engine is told the A/B partitions" || bad "ro.product.ab_ota_partitions is missing"
cmp -s "$S/etc/security/otacerts.zip" /dev/null && bad "otacerts.zip is empty" || ok "otacerts.zip present"

grep -qxF '(typepermissive kernel)' "$S"/system_ext/etc/selinux/system_ext_sepolicy.cil && ok "kernel domain is permissive: an updated slot can boot" || bad "kernel domain is not permissive: an updated slot would not boot"
# TrebleDroid already ships these four permissive (found 2026-12-07); anything else new is a mistake.
perm=$(grep -o '(typepermissive [a-z_0-9]*)' "$S"/system_ext/etc/selinux/system_ext_sepolicy.cil | awk '{print $2}' | tr -d ')' | sort | tr '\n' ' ')
[ "$perm" = "backuptool kernel phhsu_daemon tkcore ueventd " ] && ok "permissive domains are the expected ones: $perm" || bad "unexpected permissive domains: $perm"

for f in system_ext/etc/init/pg-bootwatch.rc system_ext/bin/pg-bootwatch.sh etc/sysconfig/pg-hidden-api.xml; do has "$f"; done
grep -q 'ACCESS_CACHE_FILESYSTEM' "$S/etc/permissions/privapp-permissions-phoneguard.xml" && ok "the app may use the update folder" || bad "ACCESS_CACHE_FILESYSTEM is not granted"
grep -qE '\(allow priv_app[^ ]* update_engine_service' "$S"/system_ext/etc/selinux/system_ext_sepolicy.cil && ok "the app may reach update_engine" || bad "no priv_app -> update_engine rule"

echo "-- calls and Phone Guard"
for f in priv-app/ImsService/ImsService.apk priv-app/MtkCapCtrl/MtkCapCtrl.apk priv-app/MtkGbaService/MtkGbaService.apk priv-app/MtkTelephonyAssist/MtkTelephonyAssist.apk \
         system_ext/priv-app/MtkCarrierConfig/MtkCarrierConfig.apk system_ext/priv-app/SimpleDeviceConfig/SimpleDeviceConfig.apk lib64/libccci_util_sys.so \
         priv-app/PhoneGuard/PhoneGuard.apk app/TT9/TT9.apk etc/permissions/privapp-permissions-phoneguard.xml system_ext/bin/pg-provision.sh; do has "$f"; done
# by package name, not file name: TrebleApp switches this one on by that name
found=$(for a in "$S"/product/overlay/treble-overlay*mtk*.apk; do $AAPT dump packagename "$a" 2>/dev/null; done)
for want in me.phh.treble.overlay.mtkims me.phh.treble.overlay.mtkims_telephony; do echo "$found" | grep -qx "$want" && ok "calling overlay: $want" || bad "calling overlay missing: $want"; done

echo "-- signing: platform apps carry our key, not AOSP's public test key"
if [ -d /src/keys-pg ]; then
  signer=$(ls $SRC/prebuilts/sdk/tools/linux/lib/apksigner.jar 2>/dev/null | head -1); java=$(ls $SRC/prebuilts/jdk/jdk17/linux-x86/bin/java 2>/dev/null)
  fp() { openssl x509 -in "$1" -noout -fingerprint -sha256 | sed 's/.*=//;s/://g' | tr A-F a-f; }
  cert() { "$java" -jar "$signer" verify --min-sdk-version 34 --print-certs "$1" 2>/dev/null | sed -n 's/.*certificate SHA-256 digest: //p' | head -1; }
  if [ -n "$signer" ] && [ -n "$java" ]; then
    for pair in framework/framework-res.apk:platform priv-app/TrebleApp/TrebleApp.apk:platform product/app/webview/webview.apk:releasekey; do
      a=${pair%:*}; k=${pair#*:}; [ "$(cert "$S/$a")" = "$(fp /src/keys-pg/$k.x509.pem)" ] && ok "$a signed with our $k" || bad "$a is not signed with our $k"
    done
  else echo "note  apksigner not found here: check signatures from another machine"; fi
else bad "no /src/keys-pg: the image would carry public test keys"; fi

if [ -f /src/phoneguard-build/apps/microg/gmscore.apk ]; then
  echo "-- microG (network location)"
  G=$S/priv-app/GmsCore/GmsCore.apk
  has priv-app/GmsCore/GmsCore.apk
  if [ -f "$G" ]; then
    [ "$(sha256sum "$G" | cut -d' ' -f1)" = "$(cat /src/phoneguard-build/apps/microg/sha256)" ] && ok "microG is the release file, unchanged (sha256 checked)" || bad "microG differs from the release page's checksum"
    sg=$(cert "$G"); case "$sg" in 9bd06727e62796c0*) ok "microG signer starts 9bd06727 (the project's official key)";; *) bad "microG signer is not the expected one: ${sg:0:16}";; esac
    found=$(ls "$S"/priv-app/GmsCore/lib/arm64/ 2>/dev/null | wc -l); [ "$found" -ge 3 ] && ok "arm64 libraries beside it: $found" || bad "microG libraries missing ($found)"
  fi
  PX=$S/etc/permissions/privapp-permissions-microg.xml
  if [ -f "$PX" ]; then
    [ "$(grep -c '<permission name' "$PX")" = 1 ] && grep -q 'name="android.permission.INSTALL_LOCATION_PROVIDER"' "$PX" && ok "microG allowed exactly one privileged permission (INSTALL_LOCATION_PROVIDER)" || bad "microG privileged allow list is wrong"
    grep -q 'deny-permission name="android.permission.FAKE_PACKAGE_SIGNATURE"' "$PX" && ok "microG refused FAKE_PACKAGE_SIGNATURE" || bad "microG may be given FAKE_PACKAGE_SIGNATURE"
  else bad "missing: etc/permissions/privapp-permissions-microg.xml"; fi
  has etc/sysconfig/microg-sysconfig.xml; has etc/default-permissions/default-permissions-microg.xml
  # the older any-signature routine must be gone from the source that built this image
  [ "$(grep -A4 'private PackageInfo mayFakeSignature' $SRC/frameworks/base/services/core/java/com/android/server/pm/ComputerEngine.java | grep -c 'return pi;')" -ge 1 ] && ! grep -q 'permissions.contains("android.permission.FAKE_PACKAGE_SIGNATURE")' $SRC/frameworks/base/services/core/java/com/android/server/pm/ComputerEngine.java && ok "any-signature spoofing removed in the source" || bad "any-signature spoofing is still in the source"
fi
limit=$((2352*1048576)); size=$(stat -c %s "$P/system.img"); echo "note  system.img $((size/1048576)) MiB; room in super while the stock product partition stays: $(( (limit-size)/1048576 )) MiB (negative: free space first)"

echo "== $fail failed"; exit $([ $fail = 0 ] && echo 0 || echo 1)
