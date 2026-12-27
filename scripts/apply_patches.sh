#!/bin/bash
#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

# Apply required LineageOS 24.0 source patches for DBY-W09.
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

# An app (e.g. a video) could switch an external display away from the refresh rate the user selected
apply_one "frameworks/base" "0001-external-display-keep-selected-refresh-rate.patch"

# The kernel keeps the panel at 60 Hz until the first frame, while SurfaceFlinger already assumes 120 Hz
apply_one "frameworks/native" "0002-surfaceflinger-reapply-refresh-rate-after-boot.patch"

echo "Done."
