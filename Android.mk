#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

LOCAL_PATH := $(call my-dir)

ifeq ($(TARGET_DEVICE),dby_w09)
include $(call all-makefiles-under,$(LOCAL_PATH))

ifneq ($(wildcard $(LOCAL_PATH)/prebuilt/libcamera_metadata_v30_ho4.so),)
include $(CLEAR_VARS)
LOCAL_MODULE := libcamera_metadata_v30_ho4
LOCAL_MODULE_CLASS := SHARED_LIBRARIES
LOCAL_MODULE_SUFFIX := .so
LOCAL_MODULE_PATH := $(TARGET_OUT_SHARED_LIBRARIES)
LOCAL_MULTILIB := 64
LOCAL_SRC_FILES := prebuilt/libcamera_metadata_v30_ho4.so
LOCAL_CHECK_ELF_FILES := false
LOCAL_UNINSTALLABLE_MODULE := false
include $(BUILD_PREBUILT)
endif

# Proprietary vendor symlinks (Adreno EGL, WLAN)
ifneq ($(wildcard vendor/huawei/dby_w09/dby_w09-vendor.mk),)
DBY_VENDOR_SYMLINKS := \
    $(TARGET_OUT_VENDOR)/lib64/libEGL_adreno.so:egl/libEGL_adreno.so \
    $(TARGET_OUT_VENDOR)/lib64/libGLESv2_adreno.so:egl/libGLESv2_adreno.so \
    $(TARGET_OUT_VENDOR)/lib64/libq3dtools_adreno.so:egl/libq3dtools_adreno.so \
    $(TARGET_OUT_VENDOR)/lib/libEGL_adreno.so:egl/libEGL_adreno.so \
    $(TARGET_OUT_VENDOR)/lib/libGLESv2_adreno.so:egl/libGLESv2_adreno.so \
    $(TARGET_OUT_VENDOR)/lib/libq3dtools_adreno.so:egl/libq3dtools_adreno.so \
    $(TARGET_OUT_VENDOR)/firmware/wlan/qca_cld/WCNSS_qcom_cfg.ini:/mnt/vendor/persist/WCNSS_qcom_cfg.ini \
    $(TARGET_OUT_VENDOR)/firmware/wlanmdsp.otaupdate:/data/vendor/firmware/wlanmdsp.mbn

DBY_VENDOR_SYMLINK_TARGETS :=
$(foreach pair,$(DBY_VENDOR_SYMLINKS), \
    $(eval _link := $(firstword $(subst :, ,$(pair)))) \
    $(eval _tgt := $(patsubst $(_link):%,%,$(pair))) \
    $(eval DBY_VENDOR_SYMLINK_TARGETS += $(_link)) \
    $(eval $(_link): ; mkdir -p $$(dir $$@) && ln -sf $(_tgt) $$@))

ALL_DEFAULT_INSTALLED_MODULES += $(DBY_VENDOR_SYMLINK_TARGETS)

# Mount points used by vendor/etc/fstab.qcom (/vendor is read-only, so they must exist in the image)
DBY_VENDOR_MOUNT_POINTS := $(addprefix $(TARGET_OUT_VENDOR)/,bt_firmware dsp firmware_mnt preavs)
$(DBY_VENDOR_MOUNT_POINTS):
	@echo "Creating mount point $@"
	@mkdir -p $@

ALL_DEFAULT_INSTALLED_MODULES += $(DBY_VENDOR_MOUNT_POINTS)

include $(LOCAL_PATH)/vendor_raw_etc.mk
endif

include $(LOCAL_PATH)/recovery_sepolicy.mk
endif
