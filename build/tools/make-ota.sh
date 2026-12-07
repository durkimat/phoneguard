#!/bin/bash
# Builds a signed, system-only Virtual A/B update ("partial update") from the system.img of a finished build.
# Runs on the build container. Needs the host tools: `bash /src/build-otatools.sh` (make otatools-package) and unzipped to $TOOLS.
#   bash make-ota.sh [OUT_ZIP]            default /artifacts/ota-work/ota-$(date).zip
# Stage 1 recipe (docs/ota-updates.md). Nothing here touches a phone.
set -euo pipefail
P=$(ls -d /out/target/product/*/ | head -1); W=${W:-/artifacts/ota-work}; TOOLS=${TOOLS:-$W/otatools}
OUT=${1:-$W/ota-$(date -u +%Y%m%d-%H%M).zip}
GROUP_SIZE=${GROUP_SIZE:-5366611968}   # main_a / main_b maximum on the J36 (lpdump)
export PATH=/src/lineage-21/prebuilts/jdk/jdk17/linux-x86/bin:$TOOLS/bin:$PATH
T=$W/tf; rm -rf "$T" "$W/tf.zip"; mkdir -p "$T"/{META,IMAGES,SYSTEM,SYSTEM_EXT/etc}
ln -s "$P/system.img" "$T/IMAGES/system.img"
cp "$P/system/build.prop" "$T/SYSTEM/build.prop"; cp "$P/system/system_ext/etc/build.prop" "$T/SYSTEM_EXT/etc/build.prop" 2>/dev/null || true
echo system > "$T/META/ab_partitions.txt"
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
super_main_partition_list=system
virtual_ab=true
virtual_ab_compression=true
virtual_ab_compression_method=gz
EOT
(cd "$T" && zip -q -0 -r "$W/tf.zip" META SYSTEM SYSTEM_EXT IMAGES)   # no -y: the image link is followed
ota_from_target_files --partial system -k /src/keys-pg/releasekey --max_threads 8 "$W/tf.zip" "$OUT"
(cd "$(dirname "$OUT")" && sha256sum "$(basename "$OUT")" | tee "$OUT.sha256")
