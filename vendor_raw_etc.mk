#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

# Non-standard Huawei XML-extension files installed verbatim (skip xmllint).
ifneq ($(wildcard vendor/huawei/dby_w09/proprietary/vendor/etc/native_packages.xml),)
include $(CLEAR_VARS)
LOCAL_MODULE := native_packages.xml
LOCAL_MODULE_CLASS := ETC
LOCAL_MODULE_PATH := $(TARGET_OUT_VENDOR)/etc
LOCAL_SRC_FILES := ../../../vendor/huawei/dby_w09/proprietary/vendor/etc/native_packages.xml
include $(BUILD_PREBUILT)
endif

ifneq ($(wildcard vendor/huawei/dby_w09/proprietary/vendor/etc/xml/sched_config_cust.xml),)
include $(CLEAR_VARS)
LOCAL_MODULE := sched_config_cust.xml
LOCAL_MODULE_CLASS := ETC
LOCAL_MODULE_PATH := $(TARGET_OUT_VENDOR)/etc/xml
LOCAL_SRC_FILES := ../../../vendor/huawei/dby_w09/proprietary/vendor/etc/xml/sched_config_cust.xml
include $(BUILD_PREBUILT)
endif

# Files that must not be in PRODUCT_COPY_FILES, see scripts/adapt_vendor_mk.py
include vendor/huawei/dby_w09/raw-files.mk

# VNDK 30 libraries for HO4 blobs, see device.mk
DBY_RAW_VENDOR_FILES += \
    vendor/huawei/dby_w09/proprietary/vendor/lib/libbs30.so:lib/libbs30.so \
    vendor/huawei/dby_w09/proprietary/vendor/lib/libcryp30.so:lib/libcryp30.so \
    vendor/huawei/dby_w09/proprietary/vendor/lib/libjsonv30.so:lib/libjsonv30.so \
    vendor/huawei/dby_w09/proprietary/vendor/lib/libtinyxv30.so:lib/libtinyxv30.so \
    vendor/huawei/dby_w09/proprietary/vendor/lib/libs30.so:lib/libs30.so

$(foreach pair,$(DBY_RAW_VENDOR_FILES), \
    $(eval _src := $(call word-colon,1,$(pair))) \
    $(eval _dst := $(TARGET_OUT_VENDOR)/$(call word-colon,2,$(pair))) \
    $(eval $(call copy-one-file,$(_src),$(_dst))) \
    $(eval ALL_DEFAULT_INSTALLED_MODULES += $(_dst)))
