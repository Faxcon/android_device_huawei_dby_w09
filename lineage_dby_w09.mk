#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

# Inherit from those products. Most specific first.
$(call inherit-product, $(SRC_TARGET_DIR)/product/core_64_bit.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/full_base.mk)

# Inherit device configuration
$(call inherit-product, device/huawei/dby_w09/device.mk)

# Inherit LineageOS tablet Wi-Fi-only configuration
$(call inherit-product, vendor/lineage/config/common_full_tablet_wifionly.mk)

# Device identifiers
PRODUCT_NAME := lineage_dby_w09
PRODUCT_DEVICE := dby_w09
PRODUCT_MANUFACTURER := HUAWEI
PRODUCT_BRAND := HUAWEI
PRODUCT_MODEL := DBY-W09

PRODUCT_GMS_CLIENTID_BASE := android-huawei

# Stock vendor fingerprint (HarmonyOS 4.2 / Vendor Android 11)
PRODUCT_BUILD_PROP_OVERRIDES += \
    PRIVATE_BUILD_DESC="DBY-W09-user 104.2.0 HUAWEIDBY-W09 208-CHN-LGRP3 release-keys" \
    PRODUCT_NAME="DBY-W09" \
    TARGET_DEVICE="HWDBY"

BUILD_FINGERPRINT := HUAWEI/DBY-W09/HWDBY:12/HUAWEIDBY-W09/104.2.0.208C00:user/release-keys
