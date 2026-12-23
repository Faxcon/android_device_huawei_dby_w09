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
