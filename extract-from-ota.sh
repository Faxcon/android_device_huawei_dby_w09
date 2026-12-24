#!/bin/bash
#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

# Make vendor/huawei/dby_w09 and the stock parts of prebuilt/ from Huawei's full OTA package.
# Works on the computer only.
# Usage: ./extract-from-ota.sh /path/to/update_full_base.zip
#        ./extract-from-ota.sh --download    get the package (4.8 GB) from Huawei's server into out/ota
# Needs python3, curl, erofs-utils (1.9 is tested) and 14 GB of free space in out/, 19 GB with --download.

set -euo pipefail

# HarmonyOS 4.2.0.208 (C00E100). scripts/fixup_blobs.py patches fixed offsets, so no other version will do.
OTA_SHA256=65c6039f24f9ba9c040e1ba9cf050e1720bf37f9ab293de7b16e7d004bc02213
OTA_SIZE=4788537569
OTA_URL="${OTA_URL:-https://update.dbankcdn.com/download/data/pub_13/HWHOTA_hota_900_9/77/v3/v9yZI3GeRSCCVYPPG7T_5A/full/update_full_base.zip}"

if [ "${#}" -ne 1 ] || { [ "${1}" != --download ] && [ ! -f "${1}" ]; }; then
    echo "Usage: ${0} /path/to/update_full_base.zip"
    echo "       ${0} --download"
    exit 1
fi
MY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_ROOT="$(cd "${MY_DIR}/../../.." && pwd)"
LPUNPACK="${ANDROID_ROOT}/prebuilts/extract-tools/linux-x86/bin/lpunpack"
METADATA_LIB="${MY_DIR}/prebuilt/libcamera_metadata_v30_ho4.so"

for tool in python3 curl fsck.erofs dump.erofs "${LPUNPACK}"; do
    command -v "${tool}" > /dev/null || { echo "Error: ${tool} not found"; exit 1; }
done

mkdir -p "${ANDROID_ROOT}/out"
NEEDED=14
if [ "${1}" = --download ] && [ ! -f "${ANDROID_ROOT}/out/ota/update_full_base.zip" ]; then
    NEEDED=19
fi
if [ "$(df --output=avail -BG "${ANDROID_ROOT}/out" | tail -1 | tr -dc 0-9)" -lt "${NEEDED}" ]; then
    echo "Error: ${NEEDED} GB of free space needed in ${ANDROID_ROOT}/out"
    exit 1
fi

if [ "${1}" = --download ]; then
    # Outside of the temporary directory, so that a second try goes on where the first one stopped
    OTA="${ANDROID_ROOT}/out/ota/update_full_base.zip"
    mkdir -p "$(dirname "${OTA}")"
    if [ "$(stat -c %s "${OTA}" 2> /dev/null || echo 0)" -lt "${OTA_SIZE}" ]; then
        echo "[0/4] Downloading ${OTA_URL}"
        curl --fail --location --retry 5 --continue-at - --output "${OTA}" "${OTA_URL}"
    fi
else
    OTA="$(realpath "${1}")"
fi

echo "[1/4] Checking the package"
if [ "$(sha256sum < "${OTA}" | cut -d' ' -f1)" != "${OTA_SHA256}" ]; then
    echo "Error: ${OTA} is not the full OTA of HarmonyOS 4.2.0.208 (C00E100) for DBY-W09"
    exit 1
fi

WORK="$(mktemp -d "${ANDROID_ROOT}/out/ota_extract.XXXXXX")"
trap 'rm -rf "${WORK:?}"' EXIT

echo "[2/4] Unpacking super"
python3 "${MY_DIR}/scripts/unpack_ota.py" "${OTA}" "${WORK}"
python3 "${MY_DIR}/scripts/make_prebuilts.py" "${ANDROID_ROOT}" "${WORK}" "${MY_DIR}/prebuilt"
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
    cp "${WORK}/metadata.so" "${METADATA_LIB}"
fi

# Two files of the stock system partition, see the end of proprietary-files.txt
mkdir -p "${WORK}/dump/system/lib64"
for lib in libhistenmobile7_0.so libimedia_histen_7_0_armv8.so; do
    dump.erofs --cat --path="/system/lib64/${lib}" "${WORK}/system.img" > "${WORK}/dump/system/lib64/${lib}"
    [ "$(head -c 4 "${WORK}/dump/system/lib64/${lib}" | tail -c 3)" = ELF ] || { echo "Error: ${lib} not read"; exit 1; }
done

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
