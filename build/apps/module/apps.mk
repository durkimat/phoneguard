# Included from vendor/phoneguard/ims/ims.mk (which patch 0006 pulls in from device/phh/treble/base.mk).
PRODUCT_PACKAGES += TT9

# Boot timing probe (see pg-timing.rc)
PRODUCT_COPY_FILES += vendor/phoneguard/apps/pg-timing.rc:system/etc/init/pg-timing.rc

# Phone Guard as a privileged app (the APK is staged by build.sh when present; without it the image simply has no Phone Guard).
ifneq ($(wildcard vendor/phoneguard/apps/phoneguard.apk),)
PRODUCT_PACKAGES += PhoneGuard
PRODUCT_COPY_FILES += vendor/phoneguard/apps/privapp-permissions-phoneguard.xml:system/etc/permissions/privapp-permissions-phoneguard.xml \
    vendor/phoneguard/apps/default-permissions-phoneguard.xml:system/etc/default-permissions/default-permissions-phoneguard.xml \
    vendor/phoneguard/apps/pg-hidden-api.xml:system/etc/sysconfig/pg-hidden-api.xml
endif

# System updates: restart a phone that never finishes starting (docs/system-updates.md)
PRODUCT_COPY_FILES += vendor/phoneguard/apps/pg-bootwatch.rc:system/system_ext/etc/init/pg-bootwatch.rc \
    vendor/phoneguard/apps/pg-bootwatch.sh:system/system_ext/bin/pg-bootwatch.sh

# First-boot device-owner provisioning (script + init service; sepolicy in build/sepolicy/pg_provision.te).
PRODUCT_COPY_FILES += \
    vendor/phoneguard/apps/pg-provision.sh:system/system_ext/bin/pg-provision.sh \
    vendor/phoneguard/apps/pg-provision.rc:system/system_ext/etc/init/pg-provision.rc

# FM radio: Lineage ships MediaTek-derived FMRadio (packages/apps/FMRadio, platform-signed with our key, with its own libfmjni and allowlist).
# (The stock Qin FMRadio.apk + libfmjni are kept as a fallback in /archive/phone-backups/own-build-inputs/fmradio-stock-20261114, see docs/fm-radio.md.)
# PRODUCT_PACKAGES += FMRadio   # parked 2026-11-14: no station could be received (BACKLOG: FM radio parked)
# $(call inherit-product-if-exists, vendor/phoneguard/fm/fm.mk)   # libfmcust: parked with the FM app

# Faster SurfaceFlinger start (boot animation earlier): see pg-sf.rc.
PRODUCT_COPY_FILES += vendor/phoneguard/apps/pg-sf.rc:system/etc/init/pg-sf.rc

# TrebleDroid app: unused screens and its command service switched off.
PRODUCT_COPY_FILES += vendor/phoneguard/apps/pg-component-overrides.xml:system/etc/sysconfig/pg-component-overrides.xml

# microG (network location): only when its APK has been staged (build.sh), so an image can still be built without it.
ifneq ($(wildcard vendor/phoneguard/apps/microg/gmscore.apk),)
PRODUCT_PACKAGES += GmsCoreFile
PRODUCT_COPY_FILES += \
    vendor/phoneguard/apps/microg/lib/arm64/libc++_shared.so:system/priv-app/GmsCore/lib/arm64/libc++_shared.so \
    vendor/phoneguard/apps/microg/lib/arm64/libconscrypt_gmscore_jni.so:system/priv-app/GmsCore/lib/arm64/libconscrypt_gmscore_jni.so \
    vendor/phoneguard/apps/microg/lib/arm64/libcronet.102.0.5005.125.so:system/priv-app/GmsCore/lib/arm64/libcronet.102.0.5005.125.so \
    vendor/phoneguard/apps/privapp-permissions-microg.xml:system/etc/permissions/privapp-permissions-microg.xml \
    vendor/phoneguard/apps/microg-sysconfig.xml:system/etc/sysconfig/microg-sysconfig.xml \
    vendor/phoneguard/apps/default-permissions-microg.xml:system/etc/default-permissions/default-permissions-microg.xml
endif

