/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

#include "ChargingControl.h"

#include <android-base/file.h>
#include <android-base/logging.h>
#include <android-base/strings.h>
#include <unistd.h>
#include <vector>

#define LOG_TAG "vendor.lineage.health-service.dby"

namespace aidl {
namespace vendor {
namespace lineage {
namespace health {

static const std::vector<ChargingEnabledNode> kChargingEnabledNodes = {
        {"/sys/class/power_supply/battery/charging_enabled", "1", "0"},
        {"/sys/class/power_supply/battery/input_suspend", "0", "1"},
};

ChargingControl::ChargingControl() : mChargingEnabledNode(nullptr) {
    for (int attempt = 0; attempt < 50 && !mChargingEnabledNode; ++attempt) {
        for (const auto& node : kChargingEnabledNodes) {
            if (access(node.path.c_str(), R_OK | W_OK) == 0) {
                mChargingEnabledNode = &node;
                LOG(INFO) << "Selected charging control node: " << node.path;
                break;
            }
        }
        if (!mChargingEnabledNode) {
            usleep(200000);
        }
    }
    if (!mChargingEnabledNode) {
        LOG(ERROR) << "No writable charging control sysfs node found";
    }
}

ndk::ScopedAStatus ChargingControl::getChargingEnabled(bool* _aidl_return) {
    if (!mChargingEnabledNode) {
        return ndk::ScopedAStatus::fromExceptionCode(EX_UNSUPPORTED_OPERATION);
    }
    std::string content;
    if (!android::base::ReadFileToString(mChargingEnabledNode->path, &content, true)) {
        PLOG(ERROR) << "Failed to read " << mChargingEnabledNode->path;
        return ndk::ScopedAStatus::fromExceptionCode(EX_ILLEGAL_STATE);
    }
    content = android::base::Trim(content);
    if (content == mChargingEnabledNode->value_true) {
        *_aidl_return = true;
    } else if (content == mChargingEnabledNode->value_false) {
        *_aidl_return = false;
    } else {
        LOG(ERROR) << "Unexpected value '" << content << "' in " << mChargingEnabledNode->path;
        return ndk::ScopedAStatus::fromExceptionCode(EX_ILLEGAL_STATE);
    }
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus ChargingControl::setChargingEnabled(bool enabled) {
    if (!mChargingEnabledNode) {
        return ndk::ScopedAStatus::fromExceptionCode(EX_UNSUPPORTED_OPERATION);
    }
    const auto& value =
            enabled ? mChargingEnabledNode->value_true : mChargingEnabledNode->value_false;
    if (!android::base::WriteStringToFile(value, mChargingEnabledNode->path, true)) {
        PLOG(ERROR) << "Failed to write '" << value << "' to " << mChargingEnabledNode->path;
        return ndk::ScopedAStatus::fromExceptionCode(EX_ILLEGAL_STATE);
    }
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus ChargingControl::setChargingDeadline(int64_t /* deadline */) {
    return ndk::ScopedAStatus::fromExceptionCode(EX_UNSUPPORTED_OPERATION);
}

ndk::ScopedAStatus ChargingControl::getChargingDeadline(int64_t* /* _aidl_return */) {
    return ndk::ScopedAStatus::fromExceptionCode(EX_UNSUPPORTED_OPERATION);
}

ndk::ScopedAStatus ChargingControl::getChargingLimit(ChargingLimitInfo* /* _aidl_return */) {
    return ndk::ScopedAStatus::fromExceptionCode(EX_UNSUPPORTED_OPERATION);
}

ndk::ScopedAStatus ChargingControl::setChargingLimit(const ChargingLimitInfo& /* limit */) {
    return ndk::ScopedAStatus::fromExceptionCode(EX_UNSUPPORTED_OPERATION);
}

ndk::ScopedAStatus ChargingControl::getSupportedMode(int* _aidl_return) {
    *_aidl_return = mChargingEnabledNode ? static_cast<int>(ChargingControlSupportedMode::TOGGLE) : 0;
    return ndk::ScopedAStatus::ok();
}

binder_status_t ChargingControl::dump(int fd, const char** /* args */, uint32_t /* numArgs */) {
    bool isChargingEnabled = false;
    int supportedMode = 0;
    getChargingEnabled(&isChargingEnabled);
    getSupportedMode(&supportedMode);
    dprintf(fd, "Charging control node selected: %s\n",
            mChargingEnabledNode ? mChargingEnabledNode->path.c_str() : "none");
    dprintf(fd, "Charging enabled: %s\n", isChargingEnabled ? "true" : "false");
    dprintf(fd, "Charging control supported mode: %d\n", supportedMode);
    return STATUS_OK;
}

}  // namespace health
}  // namespace lineage
}  // namespace vendor
}  // namespace aidl
