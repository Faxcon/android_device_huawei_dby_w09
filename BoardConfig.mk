#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

DEVICE_PATH := device/huawei/dby_w09

# One slot only. Android 15 takes every device for A/B unless told otherwise.
AB_OTA_UPDATER := false

# Architecture
TARGET_ARCH := arm64
TARGET_ARCH_VARIANT := armv8-a
TARGET_CPU_ABI := arm64-v8a
TARGET_CPU_ABI2 :=
TARGET_CPU_VARIANT := generic
TARGET_CPU_VARIANT_RUNTIME := kryo300

TARGET_2ND_ARCH := arm
TARGET_2ND_ARCH_VARIANT := armv7-a-neon
TARGET_2ND_CPU_ABI := armeabi-v7a
TARGET_2ND_CPU_ABI2 := armeabi
TARGET_2ND_CPU_VARIANT := generic
# ART knows kryo300 only for arm64
TARGET_2ND_CPU_VARIANT_RUNTIME := kryo385

# Platform
TARGET_BOARD_PLATFORM := kona
TARGET_BOARD_SUFFIX := _64
TARGET_OTA_ASSERT_DEVICE := dby_w09,HWDBY,DBY-W09

# Bootloader & Kernel (Header v2, stock DTB + ramoops)
TARGET_NO_BOOTLOADER := true
TARGET_BOOTLOADER_BOARD_NAME := kona
BOARD_BOOTIMG_HEADER_VERSION := 2
BOARD_KERNEL_BASE := 0x00000000
BOARD_KERNEL_OFFSET := 0x00008000
BOARD_RAMDISK_OFFSET := 0x02000000
BOARD_KERNEL_TAGS_OFFSET := 0x00000100
BOARD_DTB_OFFSET := 0x01f00000
BOARD_KERNEL_PAGESIZE := 4096

# Clean cmdline matching stock (no tty0/fbcon, no loglevel=7 — prevents console_sem deadlock w/ aptouch_daemon)
BOARD_KERNEL_CMDLINE := earlycon=msm_geni_serial,0xa90000 androidboot.hardware=qcom androidboot.console=ttyMSM0 androidboot.memcg=1 lpm_levels.sleep_disabled=1 video=vfb:640x400,bpp=32,memsize=3072000 msm_rtb.filter=0x237 service_locator.enable=1 androidboot.usbcontroller=a600000.dwc3 swiotlb=2048 loop.max_part=7 cgroup.memory=nokmem,nosocket reboot=panic_warm unmovable_isolate1=2:256M,3:312M,4:348M buildvariant=user

# Kernel: built from source, unless there is a tested one in prebuilt/ (then releasetools.py also wants its boot.img)
TARGET_KERNEL_SOURCE := kernel/huawei/dby_w09
TARGET_KERNEL_CONFIG := vendor/dby_w09_defconfig
BOARD_KERNEL_IMAGE_NAME := Image.gz
ifneq ($(wildcard $(DEVICE_PATH)/prebuilt/Image.gz),)
TARGET_PREBUILT_KERNEL := $(DEVICE_PATH)/prebuilt/Image.gz
TARGET_FORCE_PREBUILT_KERNEL := true
endif
# The refresh rates of this branch need the changed dtbo in the OTA. Stop now and not at the end of the build.
ifeq ($(wildcard $(DEVICE_PATH)/prebuilt/dtbo.img),)
$(error DBY-W09: prebuilt/dtbo.img is missing, run scripts/make_dtbo.py, see README.md)
endif
BOARD_PREBUILT_DTBIMAGE_DIR := $(DEVICE_PATH)/prebuilt
BOARD_INCLUDE_DTB_IN_BOOTIMG := true
BOARD_INCLUDE_RECOVERY_DTBO := true
BOARD_PREBUILT_DTBOIMAGE := $(DEVICE_PATH)/prebuilt/recovery_dtbo
BOARD_MKBOOTIMG_ARGS += --header_version $(BOARD_BOOTIMG_HEADER_VERSION)
BOARD_MKBOOTIMG_ARGS += --dtb_offset $(BOARD_DTB_OFFSET)

# Partitions (exact sizes from DBY-W09 /proc/partitions & blockdev)
BOARD_FLASH_BLOCK_SIZE := 262144
BOARD_BOOTIMAGE_PARTITION_SIZE := 100663296
BOARD_RECOVERYIMAGE_PARTITION_SIZE := 100663296
BOARD_DTBOIMG_PARTITION_SIZE := 25165824
BOARD_CACHEIMAGE_PARTITION_SIZE := 109051904
BOARD_CACHEIMAGE_FILE_SYSTEM_TYPE := ext4
BOARD_METADATAIMAGE_PARTITION_SIZE := 16777216
BOARD_USERDATAIMAGE_FILE_SYSTEM_TYPE := f2fs
BOARD_USERDATAIMAGE_PARTITION_SIZE := 114521276416

# Dynamic partitions (exact super layout from lpdump)
BOARD_SUPER_PARTITION_SIZE := 7692353536
BOARD_SUPER_PARTITION_GROUPS := qti_dynamic_partitions
BOARD_QTI_DYNAMIC_PARTITIONS_SIZE := 7688159232
BOARD_QTI_DYNAMIC_PARTITIONS_PARTITION_LIST := system vendor odm

# OTA: keep hw_product/cust in super and ship the tested boot image (see releasetools.py)
TARGET_RELEASETOOLS_EXTENSIONS := $(DEVICE_PATH)

# Filesystems & Phase A hybrid systemimage (exact stock system slot inside super)
BOARD_SYSTEMIMAGE_FILE_SYSTEM_TYPE := ext4
BOARD_SYSTEMIMAGE_PARTITION_SIZE := 3581935616
BOARD_VENDORIMAGE_FILE_SYSTEM_TYPE := ext4
TARGET_COPY_OUT_VENDOR := vendor
BOARD_ODMIMAGE_FILE_SYSTEM_TYPE := ext4
TARGET_COPY_OUT_ODM := odm
BOARD_ROOT_EXTRA_FOLDERS := cust hw_product version preload preas preavs patch_hw metadata
TARGET_USERIMAGES_USE_EXT4 := true
TARGET_USERIMAGES_USE_F2FS := true
TARGET_USERIMAGES_SPARSE_EXT_DISABLED := false
TARGET_USES_MKE2FS := true
BOARD_HAS_LARGE_FILESYSTEM := true

# Recovery (Huawei splits recovery -> sda19 (96MB v2) + recovery_ramdisk -> sda20 (32MB v0, empty kernel))
TARGET_RECOVERY_PIXEL_FORMAT := RGBX_8888
TARGET_RECOVERY_FSTAB := $(DEVICE_PATH)/recovery.fstab
TARGET_RECOVERY_UI_MARGIN_HEIGHT := 40
TARGET_RECOVERY_DENSITY := xhdpi

# Vendor patch level (must stay equal to stock HO4: /data keys are bound to it via Keymaster)
VENDOR_SECURITY_PATCH := 2018-06-19

# Vendor AID definitions (QCOM + Huawei vendor_* UID/GIDs)
TARGET_FS_CONFIG_GEN += $(DEVICE_PATH)/config.fs

# Vendor properties override (density=392, Wi-Fi-only, va_odm=1/va_aosp=0)
TARGET_VENDOR_PROP += $(DEVICE_PATH)/vendor.prop

# Product properties (BPF kernel version)
TARGET_PRODUCT_PROP += $(DEVICE_PATH)/product.prop

# VINTF (device-owned copies for clean version control)
DEVICE_MANIFEST_FILE += $(DEVICE_PATH)/vintf/manifest.xml
DEVICE_MANIFEST_FILE += $(DEVICE_PATH)/vintf/manifest_ho4_fragments.xml
DEVICE_MATRIX_FILE += $(DEVICE_PATH)/vintf/compatibility_matrix.xml
DEVICE_FRAMEWORK_COMPATIBILITY_MATRIX_FILE += $(DEVICE_PATH)/vintf/framework_compatibility_matrix.xml
ODM_MANIFEST_FILES += $(DEVICE_PATH)/vintf/odm_manifest.xml

# SELinux policies (private system_ext + clean source-compiled vendor policy)
include device/qcom/sepolicy_vndr/SEPolicy.mk
include device/lineage/sepolicy/libion/sepolicy.mk
SYSTEM_EXT_PRIVATE_SEPOLICY_DIRS += $(DEVICE_PATH)/sepolicy/private
SYSTEM_EXT_PUBLIC_SEPOLICY_DIRS += $(DEVICE_PATH)/sepolicy/public
BOARD_VENDOR_SEPOLICY_DIRS += $(DEVICE_PATH)/sepolicy/vendor

# Allow Hexagon/QDSP6 and closed-source HO4 ELF blobs in PRODUCT_COPY_FILES during bring-up
BUILD_BROKEN_ELF_PREBUILT_PRODUCT_COPY_FILES := true

# The bootloader is unlocked and the stock vbmeta stays in place
BOARD_AVB_ENABLE := false
