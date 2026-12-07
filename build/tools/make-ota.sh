#!/bin/bash
# Builds a signed Virtual A/B update from the system.img of a finished build (boot and other firmware are never touched).
# Runs on the build container. Needs the host tools: `bash /src/build-otatools.sh` (make otatools-package) and unzipped to $TOOLS.
#   bash make-ota.sh [OUT_ZIP]            default /artifacts/ota-work/ota-$(date).zip
# update_engine drops the whole partition group of the target slot and rebuilds it from the payload, so EVERY partition in super must be in it:
# our system, the phone's own stock vendor (VENDOR_IMG, from a backup of this phone model) and the empty product image. Nothing here touches a phone.
set -euo pipefail
P=$(ls -d /out/target/product/*/ | head -1); W=${W:-/artifacts/ota-work}; TOOLS=${TOOLS:-$W/otatools}
OUT=${1:-$W/ota-$(date -u +%Y%m%d-%H%M).zip}
GROUP_SIZE=${GROUP_SIZE:-5366611968}   # main_a / main_b maximum on the J36 (lpdump)
VENDOR_IMG=${VENDOR_IMG:-$W/vendor.img}; PRODUCT_IMG=${PRODUCT_IMG:-/out/product_empty.img}
for f in "$VENDOR_IMG" "$PRODUCT_IMG"; do [ -f "$f" ] || { echo "missing $f" >&2; exit 1; }; done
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
ota_from_target_files --partial "system vendor product" -k /src/keys-pg/releasekey --max_threads 8 "$W/tf.zip" "$OUT"
(cd "$(dirname "$OUT")" && sha256sum "$(basename "$OUT")" | tee "$OUT.sha256")
