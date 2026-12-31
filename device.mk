#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

LOCAL_PATH := device/huawei/dby_w09

# Shipping API level (stock first_api_level=29, vendor=30, system=31)
PRODUCT_SHIPPING_API_LEVEL := 29
# Level 7 asks a 4.19 kernel for ANDROID_PARANOID_NETWORK=n, AS_IS_LLVM, LD_IS_LLD and TRACE_GPU_MEM.
# These four are the only differences. The HALs are still checked.
PRODUCT_OTA_ENFORCE_VINTF_KERNEL_REQUIREMENTS := false

# Only these source HALs. Display, media and audio HALs are the stock ones and have the same file names.
PRODUCT_SOONG_NAMESPACES += \
    hardware/qcom-caf/thermal-legacy-um \
    hardware/qcom-caf/wlan

# The stock wcnss_service has the same name
PRODUCT_SOURCE_ROOT_DIRS += -hardware/qcom-caf/wlan/wcnss-service

# The kernel has no thermal netlink events
$(call soong_config_set,qti_thermal,netlink,false)

# The kernel still has the ION interface of 4.19
$(call soong_config_set_bool,libion,legacy_impl,true)

# Dynamic partitions
PRODUCT_USE_DYNAMIC_PARTITIONS := true

# Product-scoped release flags for the display OEM plugin.
PRODUCT_RELEASE_CONFIG_MAPS += $(LOCAL_PATH)/configs/brightness/release/release_config_map.textproto

# Device overlay (120Hz Smooth Display, auto-brightness)
DEVICE_PACKAGE_OVERLAYS += $(LOCAL_PATH)/overlay

# Tablet / Display
PRODUCT_CHARACTERISTICS := tablet,nosdcard
PRODUCT_AAPT_CONFIG := normal
PRODUCT_AAPT_PREF_CONFIG := xhdpi
TARGET_SCREEN_HEIGHT := 2560
TARGET_SCREEN_WIDTH := 1600

# Runtime init scripts and configuration
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/rootdir/etc/dby_w09.rc:$(TARGET_COPY_OUT_SYSTEM)/etc/init/dby_w09.rc \
    $(LOCAL_PATH)/rootdir/etc/dby_camera_provider.rc:$(TARGET_COPY_OUT_VENDOR)/etc/init/dby_camera_provider.rc \
    $(LOCAL_PATH)/rootdir/etc/dby_charging.rc:$(TARGET_COPY_OUT_VENDOR)/etc/init/dby_charging.rc \
    $(LOCAL_PATH)/rootdir/etc/dby_performance.rc:$(TARGET_COPY_OUT_VENDOR)/etc/init/dby_performance.rc \
    $(LOCAL_PATH)/rootdir/etc/dby_recovery_update.rc:$(TARGET_COPY_OUT_VENDOR)/etc/init/zz_dby_recovery_update.rc \
    $(LOCAL_PATH)/rootdir/etc/dby_disabled_services.rc:$(TARGET_COPY_OUT_VENDOR)/etc/init/zz_dby_disabled_services.rc \
    $(LOCAL_PATH)/rootdir/etc/displayconfig/display_port_129.xml:$(TARGET_COPY_OUT_VENDOR)/etc/displayconfig/display_port_129.xml \
    $(LOCAL_PATH)/rootdir/usr/keylayout/input_mt_wrapper.kl:$(TARGET_COPY_OUT_VENDOR)/usr/keylayout/input_mt_wrapper.kl \
    $(LOCAL_PATH)/DbyParts/privapp-permissions-dby-parts.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/privapp-permissions-dby-parts.xml

PRODUCT_PACKAGES += \
    vendor.lineage.health-service.dby \
    dby_acc_pair \
    DbyParts \
    DbyBrightnessPlugin \
    DbyBrightnessSettings \
    DbyWifiOverlay \
    native_packages.xml \
    sched_config_cust.xml

# Histen for the speakers (effect and service in histen/)
PRODUCT_PACKAGES += \
    dby_histen \
    libdbyhisten

# Recovery / Fastbootd
PRODUCT_PACKAGES += \
    android.hardware.fastboot@1.0-impl-mock \
    fastbootd

# Recovery init rc and touch helper (the build installs TARGET_RECOVERY_FSTAB)
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/recovery/root/init.recovery.qcom.rc:$(TARGET_COPY_OUT_RECOVERY)/root/init.recovery.qcom.rc \
    $(LOCAL_PATH)/recovery/root/system/bin/dby_rec_touch.sh:$(TARGET_COPY_OUT_RECOVERY)/root/system/bin/dby_rec_touch.sh

# Development only: a personal key must not end up in a recovery that is given to others. Keep it
# out of recovery/root, the build copies that directory as a whole.
ifeq ($(DBY_RECOVERY_ADB_KEYS),true)
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/recovery/adb_keys:$(TARGET_COPY_OUT_RECOVERY)/root/adb_keys
endif

# "Update recovery" in the Updater: images made by scripts/pack_recovery.py
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/rootdir/bin/dby_update_recovery.sh:$(TARGET_COPY_OUT_VENDOR)/bin/dby_update_recovery.sh

ifneq ($(wildcard $(LOCAL_PATH)/prebuilt/recovery/sha256sums),)
PRODUCT_COPY_FILES += \
    $(foreach f,recovery.img recovery_ramdisk.img sha256sums, \
        $(LOCAL_PATH)/prebuilt/recovery/$(f):$(TARGET_COPY_OUT_VENDOR)/etc/recovery/$(f))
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

# The stock sensor HAL logs every reading of the light sensor as an error, several per second. That pushes
# everything else out of the log buffer within minutes. "F" also hides the real errors of this tag.
PRODUCT_SYSTEM_PROPERTIES += \
    log.tag.sensors-hal=F


# Open-source vendor HALs and libraries (built from LineageOS 24.0 / QCOM-CAF source)
PRODUCT_PACKAGES += \
    android.hardware.atrace@1.0-service \
    android.hardware.audio.common-util \
    android.hardware.audio.common@2.0-util \
    android.hardware.audio.common@4.0-util \
    android.hardware.audio.common@5.0-util \
    android.hardware.audio.common@6.0-util \
    android.hardware.audio.effect@2.0-impl \
    android.hardware.audio.effect@4.0-impl \
    android.hardware.audio.effect@5.0-impl \
    android.hardware.audio.effect@6.0-impl \
    android.hardware.audio.service \
    android.hardware.audio@2.0-impl \
    android.hardware.audio@4.0-impl \
    android.hardware.audio@5.0-impl \
    android.hardware.audio@6.0-impl \
    android.hardware.bluetooth.audio@2.0-impl \
    android.hardware.camera.provider@2.4-external \
    android.hardware.camera.provider@2.4-impl \
    android.hardware.camera.provider@2.4-legacy \
    android.hardware.camera.provider@2.4-service_64 \
    android.hardware.drm@1.0-impl \
    android.hardware.drm@1.0-service \
    android.hardware.health@2.1-service \
    android.hardware.nfc@1.0-impl \
    android.hardware.renderscript@1.0-impl \
    android.hardware.sensors@2.0-ScopedWakelock.vendor \
    android.hardware.soundtrigger@2.1-impl \
    android.hardware.soundtrigger@2.2-impl \
    android.hardware.soundtrigger@2.3-impl \
    android.hardware.thermal-service.qti \
    audio.bluetooth.default \
    audio.r_submix.default \
    audio.usb.default \
    camera.device@1.0-impl \
    camera.device@3.2-impl \
    camera.device@3.3-impl \
    camera.device@3.4-external-impl \
    camera.device@3.4-impl \
    camera.device@3.5-external-impl \
    camera.device@3.5-impl \
    camera.device@3.6-external-impl \
    CneApp.libvndfwk_detect_jni.qti_symlink \
    libalsautils \
    libavservices_minijail.vendor \
    libavservices_minijail_vendor \
    libbluetooth_audio_session \
    libcamera2ndk_vendor \
    libchrome.vendor \
    libcld80211 \
    libcodec2_hidl@1.0.vendor \
    libcodec2_vndk.vendor \
    libdrm.vendor \
    libhidltransport.vendor \
    libhwbinder.vendor \
    libkeystore-engine-wifi-hidl \
    libkeystore-wifi-hidl \
    libnbaio_mono \
    libnetfilter_conntrack \
    libnfnetlink \
    libqti_vndfwk_detect.vendor \
    libsensorndkbridge \
    libstagefright_bufferpool@2.0.1.vendor \
    libstagefright_softomx.vendor \
    libtinycompress \
    libtinyxml \
    libvndfwk_detect_jni.qti.vendor \
    ls_client \
    vendor.display.config@1.0.vendor \
    vendor.display.config@1.1.vendor \
    vendor.display.config@1.10.vendor \
    vendor.display.config@1.11.vendor \
    vendor.display.config@1.12.vendor \
    vendor.display.config@1.13.vendor \
    vendor.display.config@1.14.vendor \
    vendor.display.config@1.15.vendor \
    vendor.display.config@1.2.vendor \
    vendor.display.config@1.3.vendor \
    vendor.display.config@1.4.vendor \
    vendor.display.config@1.5.vendor \
    vendor.display.config@1.6.vendor \
    vendor.display.config@1.7.vendor \
    vendor.display.config@1.8.vendor \
    vendor.display.config@1.9.vendor \
    vendor.display.config@2.0.vendor \
    vendor.qti.hardware.bluetooth_audio@2.0.vendor \
    vendor.qti.hardware.bluetooth_audio@2.1.vendor \
    vendor.qti.hardware.btconfigstore@1.0.vendor \
    vendor.qti.hardware.btconfigstore@2.0.vendor \
    vendor.qti.hardware.camera.device@1.0.vendor \
    vendor.qti.hardware.camera.postproc@1.0.vendor \
    vendor.qti.hardware.capabilityconfigstore@1.0.vendor \
    vendor.qti.hardware.display.allocator@1.0.vendor \
    vendor.qti.hardware.display.allocator@3.0.vendor \
    vendor.qti.hardware.display.allocator@4.0.vendor \
    vendor.qti.hardware.display.composer@1.0.vendor \
    vendor.qti.hardware.display.composer@2.0.vendor \
    vendor.qti.hardware.display.composer@3.0.vendor \
    vendor.qti.hardware.display.mapper@1.0.vendor \
    vendor.qti.hardware.display.mapper@1.1.vendor \
    vendor.qti.hardware.display.mapper@2.0.vendor \
    vendor.qti.hardware.display.mapper@3.0.vendor \
    vendor.qti.hardware.display.mapper@4.0.vendor \
    vendor.qti.hardware.display.mapperextensions@1.0.vendor \
    vendor.qti.hardware.display.mapperextensions@1.1.vendor \
    vendor.qti.hardware.fstman@1.0.vendor \
    vendor.qti.hardware.perf@1.0.vendor \
    vendor.qti.hardware.perf@2.0.vendor \
    vendor.qti.hardware.perf@2.1.vendor \
    vendor.qti.hardware.perf@2.2.vendor \
    vendor.qti.hardware.servicetracker@1.0.vendor \
    vendor.qti.hardware.servicetracker@1.1.vendor \
    vendor.qti.hardware.servicetracker@1.2.vendor \
    vendor.qti.hardware.systemhelper@1.0.vendor

# HIDL/AIDL interface libraries used by HO4 vendor blobs. VNDK 32 no longer ships them,
# and /system copies are not visible from the vendor linker namespace.
PRODUCT_PACKAGES += \
    android.hardware.authsecret@1.0.vendor \
    android.hardware.automotive.vehicle@2.0.vendor \
    android.hardware.biometrics.fingerprint@2.1.vendor \
    android.hardware.bluetooth@1.0.vendor \
    android.hardware.drm@1.0.vendor \
    android.hardware.drm@1.1.vendor \
    android.hardware.drm@1.2.vendor \
    android.hardware.drm@1.3.vendor \
    android.hardware.gatekeeper@1.0.vendor \
    android.hardware.gnss@1.0.vendor \
    android.hardware.gnss@1.1.vendor \
    android.hardware.gnss@2.0.vendor \
    android.hardware.gnss@2.1.vendor \
    android.hardware.gnss.measurement_corrections@1.0.vendor \
    android.hardware.gnss.measurement_corrections@1.1.vendor \
    android.hardware.gnss.visibility_control@1.0.vendor \
    android.hardware.health@1.0.vendor \
    android.hardware.health@2.0.vendor \
    android.hardware.health@2.1.vendor \
    android.hardware.keymaster@4.0.vendor \
    android.hardware.keymaster@4.1.vendor \
    android.hardware.neuralnetworks@1.0.vendor \
    android.hardware.neuralnetworks@1.1.vendor \
    android.hardware.neuralnetworks@1.2.vendor \
    android.hardware.neuralnetworks@1.3.vendor \
    android.hardware.nfc@1.2.vendor \
    android.hardware.power@1.0.vendor \
    android.hardware.power@1.2.vendor \
    android.hardware.radio@1.2.vendor \
    android.hardware.radio@1.3.vendor \
    android.hardware.radio@1.4.vendor \
    android.hardware.radio@1.5.vendor \
    android.hardware.radio.config@1.0.vendor \
    android.hardware.radio.config@1.1.vendor \
    android.hardware.radio.config@1.2.vendor \
    android.hardware.radio.deprecated@1.0.vendor \
    android.hardware.secure_element@1.0.vendor \
    android.hardware.secure_element@1.1.vendor \
    android.hardware.secure_element@1.2.vendor \
    android.hardware.tetheroffload.config@1.0.vendor \
    android.hardware.tetheroffload.control@1.0.vendor \
    android.hardware.thermal@1.0.vendor \
    android.hardware.usb@1.0.vendor \
    android.hardware.usb@1.1.vendor \
    android.hardware.usb@1.2.vendor \
    android.hardware.wifi@1.0.vendor \
    android.hardware.wifi@1.1.vendor \
    android.hardware.wifi@1.2.vendor \
    android.hardware.wifi@1.3.vendor \
    android.hardware.wifi@1.4.vendor \
    android.hardware.wifi.hostapd@1.0.vendor \
    android.hardware.wifi.hostapd@1.1.vendor \
    android.hardware.wifi.hostapd@1.2.vendor \
    android.hardware.wifi.supplicant@1.0.vendor \
    android.hardware.wifi.supplicant@1.1.vendor \
    android.hardware.wifi.supplicant@1.2.vendor \
    android.hardware.wifi.supplicant@1.3.vendor \
    android.hidl.memory.block@1.0.vendor \
    android.system.net.netd@1.1.vendor

# Remote file system of the DSPs
PRODUCT_PACKAGES += \
    rfs_apq_gnss_hlos_symlink \
    rfs_apq_gnss_ramdumps_symlink \
    rfs_apq_gnss_readonly_firmware_symlink \
    rfs_apq_gnss_readonly_vendor_firmware_symlink \
    rfs_apq_gnss_readwrite_symlink \
    rfs_apq_gnss_shared_symlink \
    rfs_mdm_adsp_hlos_symlink \
    rfs_mdm_adsp_ramdumps_symlink \
    rfs_mdm_adsp_readonly_firmware_symlink \
    rfs_mdm_adsp_readonly_vendor_firmware_symlink \
    rfs_mdm_adsp_readwrite_symlink \
    rfs_mdm_adsp_shared_symlink \
    rfs_mdm_cdsp_hlos_symlink \
    rfs_mdm_cdsp_ramdumps_symlink \
    rfs_mdm_cdsp_readonly_firmware_symlink \
    rfs_mdm_cdsp_readonly_vendor_firmware_symlink \
    rfs_mdm_cdsp_readwrite_symlink \
    rfs_mdm_cdsp_shared_symlink \
    rfs_mdm_mpss_hlos_symlink \
    rfs_mdm_mpss_ramdumps_symlink \
    rfs_mdm_mpss_readonly_vendor_firmware_symlink \
    rfs_mdm_mpss_readwrite_symlink \
    rfs_mdm_mpss_shared_symlink \
    rfs_mdm_slpi_hlos_symlink \
    rfs_mdm_slpi_ramdumps_symlink \
    rfs_mdm_slpi_readonly_firmware_symlink \
    rfs_mdm_slpi_readonly_vendor_firmware_symlink \
    rfs_mdm_slpi_readwrite_symlink \
    rfs_mdm_slpi_shared_symlink \
    rfs_mdm_tn_hlos_symlink \
    rfs_mdm_tn_ramdumps_symlink \
    rfs_mdm_tn_readonly_firmware_symlink \
    rfs_mdm_tn_readonly_vendor_firmware_symlink \
    rfs_mdm_tn_readwrite_symlink \
    rfs_mdm_tn_shared_symlink \
    rfs_mdm_wpss_hlos_symlink \
    rfs_mdm_wpss_ramdumps_symlink \
    rfs_mdm_wpss_readonly_firmware_symlink \
    rfs_mdm_wpss_readonly_vendor_firmware_symlink \
    rfs_mdm_wpss_readwrite_symlink \
    rfs_mdm_wpss_shared_symlink \
    rfs_msm_adsp_hlos_symlink \
    rfs_msm_adsp_ramdumps_symlink \
    rfs_msm_adsp_readonly_firmware_symlink \
    rfs_msm_adsp_readonly_vendor_firmware_symlink \
    rfs_msm_adsp_readwrite_symlink \
    rfs_msm_adsp_shared_symlink \
    rfs_msm_cdsp_hlos_symlink \
    rfs_msm_cdsp_ramdumps_symlink \
    rfs_msm_cdsp_readonly_firmware_symlink \
    rfs_msm_cdsp_readonly_vendor_firmware_symlink \
    rfs_msm_cdsp_readwrite_symlink \
    rfs_msm_cdsp_shared_symlink \
    rfs_msm_mpss_hlos_symlink \
    rfs_msm_mpss_ramdumps_symlink \
    rfs_msm_mpss_readonly_firmware_symlink \
    rfs_msm_mpss_readonly_vendor_firmware_symlink \
    rfs_msm_mpss_readwrite_symlink \
    rfs_msm_mpss_shared_symlink \
    rfs_msm_slpi_hlos_symlink \
    rfs_msm_slpi_ramdumps_symlink \
    rfs_msm_slpi_readonly_firmware_symlink \
    rfs_msm_slpi_readonly_vendor_firmware_symlink \
    rfs_msm_slpi_readwrite_symlink \
    rfs_msm_slpi_shared_symlink \
    rfs_msm_wpss_hlos_symlink \
    rfs_msm_wpss_ramdumps_symlink \
    rfs_msm_wpss_readonly_firmware_symlink \
    rfs_msm_wpss_readonly_vendor_firmware_symlink \
    rfs_msm_wpss_readwrite_symlink \
    rfs_msm_wpss_shared_symlink

# Libraries that HO4 vendor blobs took from the VNDK, which Android 15 no longer has
PRODUCT_PACKAGES += \
    android.frameworks.sensorservice@1.0.vendor \
    android.hidl.token@1.0-utils.vendor \
    com.dsi.ant@1.0.vendor \
    android.hardware.thermal@2.0.vendor \
    libaudioroute.vendor \
    libclang_rt.ubsan_standalone.vendor \
    libcurl.vendor \
    libexpat.vendor \
    libion.vendor \
    libnetutils.vendor \
    libpng.vendor \
    libprocessgroup.vendor \
    libsqlite.vendor \
    libssl.vendor \
    libsysutils.vendor \
    libwifi-system-iface.vendor

# The NN HAL blob needs protobuf 3.9.1
PRODUCT_PACKAGES += \
    libprotobuf-cpp-full-3.9.1-vendorcompat \
    libprotobuf-cpp-lite-3.9.1-vendorcompat

# VNDK 30 libraries for HO4 blobs (generated by scripts/fixup_blobs.py)
ifneq ($(wildcard vendor/huawei/dby_w09/proprietary/vendor/lib64/libjsonv30.so),)
PRODUCT_COPY_FILES += \
    vendor/huawei/dby_w09/proprietary/vendor/lib64/libbs30.so:$(TARGET_COPY_OUT_VENDOR)/lib64/libbs30.so \
    vendor/huawei/dby_w09/proprietary/vendor/lib64/libcryp30.so:$(TARGET_COPY_OUT_VENDOR)/lib64/libcryp30.so \
    vendor/huawei/dby_w09/proprietary/vendor/lib64/libjsonv30.so:$(TARGET_COPY_OUT_VENDOR)/lib64/libjsonv30.so \
    vendor/huawei/dby_w09/proprietary/vendor/lib64/libtinyxv30.so:$(TARGET_COPY_OUT_VENDOR)/lib64/libtinyxv30.so \
    vendor/huawei/dby_w09/proprietary/vendor/lib64/libs30.so:$(TARGET_COPY_OUT_VENDOR)/lib64/libs30.so

# Interface libraries that LineageOS 24.0 no longer builds
PRODUCT_COPY_FILES += \
    $(foreach l,lib lib64,$(foreach f,input.classifier@1.0 input.common@1.0 light@2.0 light-V1-ndk_platform power-V1-ndk_platform vibrator@1.0, \
        vendor/huawei/dby_w09/proprietary/vendor/$(l)/android.hardware.$(f).so:$(TARGET_COPY_OUT_VENDOR)/$(l)/android.hardware.$(f).so))
endif

# Inherit vendor blobs when extracted (Phase 2)
$(call inherit-product-if-exists, vendor/huawei/dby_w09/dby_w09-vendor.mk)
