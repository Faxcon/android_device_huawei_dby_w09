LOCAL_PATH := $(call my-dir)

ifeq ($(TARGET_DEVICE),dby_w09)
include $(call all-makefiles-under,$(LOCAL_PATH))
endif
