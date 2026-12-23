#!/bin/bash
# Apply required LineageOS 19.1 source patches for DBY-W09.
# Usage: ./scripts/apply_patches.sh [LINEAGE_ROOT]

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEVICE_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
PATCH_DIR="${DEVICE_DIR}/patches"
LOS_ROOT="${1:-$(cd "${DEVICE_DIR}/../../.." && pwd)}"

apply_one() {
    local target="$1"
    local patch="$2"
    local repo="${LOS_ROOT}/${target}"
    local patch_path="${PATCH_DIR}/${patch}"

    if git -C "${repo}" apply --reverse --check "${patch_path}" >/dev/null 2>&1; then
        echo "[SKIP] ${patch} already applied in ${target}"
        return 0
    fi
    echo "[APPLY] ${patch} -> ${target}"
    git -C "${repo}" apply "${patch_path}"
}

apply_one "bootable/recovery" "0001-minui-dual-plane-atomic.patch"
apply_one "system/core"       "0002-init-nfc-fscrypt-compat.patch"
apply_one "system/sepolicy"   "0003-sepolicy-perf-event-cap2.patch"
apply_one "frameworks/base"   "0004-build-hybrid-vintf-warning.patch"
apply_one "system/bt"         "0005-bt-bta-hh-le-rewrite-ccc-on-reconnect.patch"
apply_one "frameworks/base"   "0006-display-use-backlight-minimum.patch"
apply_one "frameworks/base"   "0007-wifi-display-find-and-pair-5ghz-sinks.patch"

echo "Done."
