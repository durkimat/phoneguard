#!/bin/bash
# Builds a signed Virtual A/B update from the system.img of a finished build (boot and other firmware are never touched).
# Runs on the build container. Needs the host tools: `bash /src/build-otatools.sh` (make otatools-package) and unzipped to $TOOLS.
#   bash make-ota.sh [OUT_ZIP]            default /artifacts/ota-work/ota-$(date).zip
# update_engine drops the whole partition group of the target slot and rebuilds it from the payload, so EVERY partition in super must be in it:
# our system, vendor and the empty product image. VENDOR_IMG (from a backup of this phone model) is only read to describe the copy. Nothing here touches a phone.
set -euo pipefail
P=$(ls -d /out/target/product/*/ | head -1); W=${W:-/artifacts/ota-work}; TOOLS=${TOOLS:-$W/otatools}
OUT=${1:-$W/ota-$(date -u +%Y%m%d-%H%M).zip}
GROUP_SIZE=${GROUP_SIZE:-5366611968}   # main_a / main_b maximum on the J36 (lpdump)
VENDOR_IMG=${VENDOR_IMG:-$W/vendor.img}; PRODUCT_IMG=${PRODUCT_IMG:-/out/product_empty.img}
for f in "$VENDOR_IMG" "$PRODUCT_IMG"; do [ -f "$f" ] || { echo "missing $f" >&2; exit 1; }; done
# The host tools: `make installclean` in a system build removes otatools.zip, so build and unpack them again when missing.
if [ ! -x "$TOOLS/bin/delta_generator" ]; then
  [ -f "$P/otatools.zip" ] || bash /src/build-otatools.sh
  rm -rf "$TOOLS"; mkdir -p "$TOOLS"; (cd "$TOOLS" && unzip -q "$P/otatools.zip")
fi
export PATH=/src/lineage-21/prebuilts/jdk/jdk17/linux-x86/bin:$TOOLS/bin:$PATH
T=$W/tf; rm -rf "$T" "$W/tf.zip"; mkdir -p "$T"/{META,IMAGES,SYSTEM,SYSTEM_EXT/etc,VENDOR,PRODUCT/etc}
ln -s "$VENDOR_IMG" "$T/IMAGES/vendor.img"; ln -s "$PRODUCT_IMG" "$T/IMAGES/product.img"
debugfs -R "cat /build.prop" "$VENDOR_IMG" > "$T/VENDOR/build.prop" 2>/dev/null; grep -q ro.vendor.build.date.utc "$T/VENDOR/build.prop"
cp "$P/system/product/etc/build.prop" "$T/PRODUCT/etc/build.prop"
ln -s "$P/system.img" "$T/IMAGES/system.img"
cp "$P/system/build.prop" "$T/SYSTEM/build.prop"; cp "$P/system/system_ext/etc/build.prop" "$T/SYSTEM_EXT/etc/build.prop" 2>/dev/null || true
printf 'product\nsystem\nvendor\n' > "$T/META/ab_partitions.txt"
printf 'PAYLOAD_MAJOR_VERSION=2\nPAYLOAD_MINOR_VERSION=8\n' > "$T/META/update_engine_config.txt"
cat > "$T/META/misc_info.txt" <<EOT
recovery_api_version=3
fstab_version=2
build_type=userdebug
ab_update=true
use_dynamic_partitions=true
virtual_ab=true
virtual_ab_compression=true
virtual_ab_compression_method=gz
default_system_dev_certificate=/src/keys-pg/releasekey
system_size=$(stat -L -c %s "$P/system.img")
extfs_sparse_flag=-s
EOT
cat > "$T/META/dynamic_partitions_info.txt" <<EOT
super_partition_groups=main
super_main_group_size=$GROUP_SIZE
super_main_partition_list=system vendor product
virtual_ab=true
virtual_ab_compression=true
virtual_ab_compression_method=gz
EOT
(cd "$T" && zip -q -0 -r "$W/tf.zip" META SYSTEM SYSTEM_EXT VENDOR PRODUCT IMAGES)   # no -y: the image link is followed
# The stock vendor is NOT shipped: it is "copied" from the phone's own current slot (a delta of vendor against the identical vendor, so the payload
# holds copy instructions and a hash only; a phone with any other vendor refuses the update). The "old build" given to the tool therefore contains
# the vendor image and no other: a partition with no old image is sent whole, so the update does not depend on the phone's system or product.
rm -f "$W/tf-source.zip"; cp "$W/tf.zip" "$W/tf-source.zip"; zip -q -d "$W/tf-source.zip" IMAGES/system.img IMAGES/product.img
ota_from_target_files --partial "system vendor product" -i "$W/tf-source.zip" -k /src/keys-pg/releasekey --max_threads 8 "$W/tf.zip" "$OUT"
rm -f "$W/tf-source.zip"
# Proof that nothing of the vendor partition is in the file: every vendor operation must be a copy from the phone (no data bytes).
rm -rf "$W/xcheck"; unzip -q "$OUT" payload.bin -d "$W/xcheck"
PYTHONPATH=/src/lineage-21/system/update_engine/scripts python3 - "$W/xcheck/payload.bin" <<'PY'
import sys
from update_payload import Payload
p = Payload(open(sys.argv[1], "rb")); p.Init()
for q in p.manifest.partitions:
    data = sum(o.data_length for o in q.operations)
    types = sorted({int(o.type) for o in q.operations})
    print(q.partition_name, "bytes shipped:", data, "operation types:", types, "needs source:", q.HasField("old_partition_info"))
    if q.partition_name == "vendor" and (data or not q.HasField("old_partition_info")):
        sys.exit("vendor data is in the payload: do not publish this file")
    if q.partition_name != "vendor" and q.HasField("old_partition_info"):
        sys.exit(q.partition_name + " depends on what is on the phone: it should be sent whole")
PY
rm -rf "$W/xcheck"
(cd "$(dirname "$OUT")" && sha256sum "$(basename "$OUT")" | tee "$OUT.sha256")
# What the companion reads to offer this file (docs/system-updates.md). TAG is the GitHub release it will be attached to.
TAG=${TAG:-image-$(date -u +%Y%m%d)}
python3 - "$OUT" "$TAG" "$P/system/build.prop" "$T/VENDOR/build.prop" <<'PY'
import sys, json, zipfile, hashlib, time
out, tag, sysprop, venprop = sys.argv[1:]
def prop(f, k): return next(l.split("=", 1)[1].strip() for l in open(f) if l.startswith(k + "="))
z = zipfile.ZipFile(out)
meta = dict(l.split("=", 1) for l in z.read("META-INF/com/android/metadata").decode().split("\n") if "=" in l)
files = {e.split(":")[0]: [int(x) for x in e.split(":")[1:]] for e in meta["ota-streaming-property-files"].strip().split(",")}
h = hashlib.sha256()
with open(out, "rb") as f:
    for block in iter(lambda: f.read(1 << 20), b""): h.update(block)
build = int(prop(sysprop, "ro.build.date.utc"))
d = {"format": 1, "build": build, "label": time.strftime("%-d %B %Y", time.gmtime(build)), "securityPatch": prop(sysprop, "ro.build.version.security_patch"),
     "device": meta["pre-device"].strip(), "vendor": prop(venprop, "ro.vendor.build.fingerprint"),
     "url": f"https://github.com/durkimat/phoneguard/releases/download/{tag}/phoneguard-update.zip",
     "size": __import__("os").path.getsize(out), "sha256": h.hexdigest(), "payloadOffset": files["payload.bin"][0], "payloadSize": files["payload.bin"][1],
     "headers": [l for l in z.read("payload_properties.txt").decode().split("\n") if l]}
path = out.rsplit("/", 1)[0] + "/system-update.json"
json.dump(d, open(path, "w"), indent=1); print("wrote", path)
PY
