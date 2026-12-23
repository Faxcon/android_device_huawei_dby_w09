#!/bin/bash
#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

# Make vendor/huawei/dby_w09 from Huawei's full OTA package. Works on the computer only.
# Usage: ./extract-from-ota.sh /path/to/update_full_base.zip
# Needs python3, erofs-utils (1.9 is tested) and 14 GB of free space in out/.

set -euo pipefail

# HarmonyOS 4.2.0.208 (C00E100). scripts/fixup_blobs.py patches fixed offsets, so no other version will do.
OTA_SHA256=65c6039f24f9ba9c040e1ba9cf050e1720bf37f9ab293de7b16e7d004bc02213

if [ "${#}" -ne 1 ] || [ ! -f "${1}" ]; then
    echo "Usage: ${0} /path/to/update_full_base.zip"
    exit 1
fi
OTA="$(realpath "${1}")"
MY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_ROOT="$(cd "${MY_DIR}/../../.." && pwd)"
LPUNPACK="${ANDROID_ROOT}/prebuilts/extract-tools/linux-x86/bin/lpunpack"
METADATA_LIB="${MY_DIR}/prebuilt/libcamera_metadata_v30_ho4.so"

for tool in python3 fsck.erofs dump.erofs "${LPUNPACK}"; do
    command -v "${tool}" > /dev/null || { echo "Error: ${tool} not found"; exit 1; }
done

mkdir -p "${ANDROID_ROOT}/out"
if [ "$(df --output=avail -BG "${ANDROID_ROOT}/out" | tail -1 | tr -dc 0-9)" -lt 14 ]; then
    echo "Error: 14 GB of free space needed in ${ANDROID_ROOT}/out"
    exit 1
fi

echo "[1/4] Checking the package"
if [ "$(sha256sum < "${OTA}" | cut -d' ' -f1)" != "${OTA_SHA256}" ]; then
    echo "Error: this is not the full OTA of HarmonyOS 4.2.0.208 (C00E100) for DBY-W09"
    exit 1
fi

WORK="$(mktemp -d "${ANDROID_ROOT}/out/ota_extract.XXXXXX")"
trap 'rm -rf "${WORK:?}"' EXIT

echo "[2/4] Unpacking super"
python3 "${MY_DIR}/scripts/unpack_ota.py" "${OTA}" "${WORK}/super.img"
for partition in vendor odm system; do
    "${LPUNPACK}" -p "${partition}" "${WORK}/super.img" "${WORK}"
done
rm "${WORK}/super.img"

echo "[3/4] Unpacking vendor and odm"
mkdir "${WORK}/dump"
for partition in vendor odm; do
    fsck.erofs --extract="${WORK}/dump/${partition}" "${WORK}/${partition}.img"
done
if [ ! -f "${METADATA_LIB}" ]; then
    dump.erofs --cat --path=/system/lib64/libcamera_metadata.so "${WORK}/system.img" > "${WORK}/metadata.so"
    [ "$(head -c 4 "${WORK}/metadata.so" | tail -c 3)" = ELF ] || { echo "Error: libcamera_metadata.so not read"; exit 1; }
    mkdir -p "${MY_DIR}/prebuilt"
    cp "${WORK}/metadata.so" "${METADATA_LIB}"
fi

echo "[4/4] Copying the files, takes a few minutes"
# extract_utils.sh deletes ${TMPDIR} when it ends, so do not hand over the one of the user
if ! env -u TMPDIR "${MY_DIR}/extract-files.sh" "${WORK}/dump" > "${WORK}/log" 2>&1; then
    tail -20 "${WORK}/log"
    exit 1
fi
# extract-files.sh does not fail when a file is missing
if grep "file not found in source" "${WORK}/log"; then
    exit 1
fi
echo "Done: ${ANDROID_ROOT}/vendor/huawei/dby_w09"
