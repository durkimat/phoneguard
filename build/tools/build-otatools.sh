#!/bin/bash
# Host-side OTA tools only (delta_generator, ota_from_target_files, signapk...). Does not rebuild or change the system image.
cd /src/lineage-21; export OUT_DIR=/out
set +u; source build/envsetup.sh; source vendor/lineage/vars/aosp_target_release
lunch treble_arm64_bvN-${aosp_target_release}-userdebug
export LINEAGE_BUILD=treble_arm64_bvN
DISABLE_STUB_VALIDATION=true WITH_LINEAGE_CHARGER=false make -j$(nproc) otatools-package
echo OTATOOLS_EXIT=$?
