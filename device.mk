LOCAL_PATH := device/huawei/dby_w09

# Shipping / VNDK API levels (stock first_api_level=29, vendor=30, system=31)
PRODUCT_SHIPPING_API_LEVEL := 29
PRODUCT_EXTRA_VNDK_VERSIONS := 30

# Dynamic partitions
PRODUCT_USE_DYNAMIC_PARTITIONS := true

# Device overlay (120Hz Smooth Display, auto-brightness)
DEVICE_PACKAGE_OVERLAYS += $(LOCAL_PATH)/overlay

# Tablet / Display
PRODUCT_CHARACTERISTICS := tablet,nosdcard
PRODUCT_AAPT_CONFIG := normal
PRODUCT_AAPT_PREF_CONFIG := xhdpi
TARGET_SCREEN_HEIGHT := 2560
TARGET_SCREEN_WIDTH := 1600

# Runtime init script, Lineage Health Phase A service & stock 32-section libcamera_metadata.so
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/rootdir/etc/dby_w09.rc:$(TARGET_COPY_OUT_SYSTEM)/etc/init/dby_w09.rc \
    $(LOCAL_PATH)/DbyAccPair/privapp-permissions-dby-accpair.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/privapp-permissions-dby-accpair.xml

PRODUCT_PACKAGES += \
    vendor.lineage.health-service.dby \
    dby_acc_pair \
    DbyAccPair \
    native_packages.xml \
    sched_config_cust.xml

ifneq ($(wildcard $(LOCAL_PATH)/prebuilt/libcamera_metadata_v30_ho4.so),)
PRODUCT_PACKAGES += libcamera_metadata_v30_ho4
endif

# Recovery / Fastbootd
PRODUCT_PACKAGES += \
    android.hardware.fastboot@1.0-impl-mock \
    fastbootd

# Recovery fstab, init rc, touch helper, and optional local adb_keys
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/recovery.fstab:$(TARGET_COPY_OUT_RECOVERY)/root/system/etc/recovery.fstab \
    $(LOCAL_PATH)/recovery/root/init.recovery.qcom.rc:$(TARGET_COPY_OUT_RECOVERY)/root/init.recovery.qcom.rc \
    $(LOCAL_PATH)/recovery/root/system/bin/dby_rec_touch.sh:$(TARGET_COPY_OUT_RECOVERY)/root/system/bin/dby_rec_touch.sh

ifneq ($(wildcard $(LOCAL_PATH)/recovery/root/adb_keys),)
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/recovery/root/adb_keys:$(TARGET_COPY_OUT_RECOVERY)/root/adb_keys
endif

# System properties (must use PRODUCT_SYSTEM_PROPERTIES so they land in system/build.prop
# when BOARD_VENDORIMAGE_FILE_SYSTEM_TYPE is set!)
# ro.vendor.qti.va_odm.support=1 makes vendor/lib/libqti_vndfwk_detect.so return ODM-only (1)
# so Audio HAL selects the real 4x TFA9874 path instead of absent Cirrus speaker protection (which crashes ADSP).
PRODUCT_SYSTEM_PROPERTIES += \
    ro.sf.lcd_density=392 \
    ro.radio.noril=yes \
    ro.vendor.qti.va_odm.support=1 \
    ro.vendor.qti.va_aosp.support=0

# Inherit vendor blobs when extracted (Phase 2)
$(call inherit-product-if-exists, vendor/huawei/dby_w09/dby_w09-vendor.mk)
