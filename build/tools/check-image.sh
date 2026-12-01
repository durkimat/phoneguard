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
else bad "missing: etc/sysconfig/pg-component-overrides.xml"; fi

echo "-- location indicator"
ov=$(find "$S" -name 'SimpleDeviceConfig__*rro*.apk' | head -1)
if [ -n "$ov" ]; then
  dump=$($AAPT dump resources "$ov")
  echo "$dump" | grep -q 'privacy/location_indicators_enabled=false' && ! echo "$dump" | grep -q 'privacy/location_indicators_enabled=true' && ok "indicator flag is false" || bad "indicator flag is not false in $(basename "$ov")"
else bad "no SimpleDeviceConfig overlay found"; fi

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

echo "== $fail failed"; exit $([ $fail = 0 ] && echo 0 || echo 1)
