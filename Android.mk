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
endif
