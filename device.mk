LOCAL_PATH := device/huawei/dby_w09

# Shipping / VNDK API levels (stock first_api_level=29, vendor=30, system=31)
PRODUCT_SHIPPING_API_LEVEL := 29
PRODUCT_EXTRA_VNDK_VERSIONS := 30

# Dynamic partitions
PRODUCT_USE_DYNAMIC_PARTITIONS := true

# Tablet / Display
PRODUCT_CHARACTERISTICS := tablet,nosdcard
PRODUCT_AAPT_CONFIG := normal
PRODUCT_AAPT_PREF_CONFIG := xhdpi
TARGET_SCREEN_HEIGHT := 2560
TARGET_SCREEN_WIDTH := 1600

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

# System properties (ro.adb.secure=0 is temporary for Phase A first-boot bring-up)
PRODUCT_PROPERTY_OVERRIDES += \
    ro.sf.lcd_density=400 \
    ro.adb.secure=0 \
    ro.debuggable=1 \
    persist.sys.usb.config=adb

# Inherit vendor blobs when extracted (Phase 2)
$(call inherit-product-if-exists, vendor/huawei/dby_w09/dby_w09-vendor.mk)
