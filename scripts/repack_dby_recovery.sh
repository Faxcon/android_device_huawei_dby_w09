#!/usr/bin/env bash
# Repack LineageOS Recovery for Huawei MatePad 11 (DBY-W09) 4-part layout:
#   recovery         (sda19, 96MB, header v2) : kernel + DTB + recovery_dtbo + stub ramdisk
#   recovery_ramdisk (sda20, 32MB, header v0) : EMPTY kernel + actual LineageOS recovery ramdisk
set -euo pipefail

DBY_WS="${DBY_WS:-/run/media/pc/Development/dby_workspace}"
LOS_OUT="${1:-$DBY_WS/los19/out/target/product/dby_w09}"
OUT_DIR="${2:-$DBY_WS/out}"
MKBOOTIMG="${MKBOOTIMG:-$DBY_WS/los19/out/host/linux-x86/bin/mkbootimg}"
[ -x "$MKBOOTIMG" ] || MKBOOTIMG="$(command -v mkbootimg)"

REC_RAMDISK_SRC="$LOS_OUT/ramdisk-recovery.img"
if [ ! -f "$REC_RAMDISK_SRC" ]; then
    echo "ERROR: $REC_RAMDISK_SRC not found (build recoveryimage first)" >&2
    exit 1
fi

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
: > "$TMP/empty_kernel"

REC_RD_OUT="$OUT_DIR/dby_los19_recovery_ramdisk.img"
"$MKBOOTIMG" \
    --kernel "$TMP/empty_kernel" \
    --ramdisk "$REC_RAMDISK_SRC" \
    --base 0x80000000 --kernel_offset 0x00008000 --ramdisk_offset 0x02000000 \
    --second_offset 0x00f00000 --tags_offset 0x00000100 \
    --pagesize 2048 --header_version 0 \
    --os_version 12.1.0 --os_patch_level 2022-09 \
    --cmdline 'androidboot.hardware=qcom msm_rtb.filter=0x237 ehci-hcd.park=3 lpm_levels.sleep_disabled=1 androidboot.bootdevice=7824900.sdhci slub_min_objects=12 unmovable_isolate1=2:192M,3:224M,4:256M androidboot.selinux=permissive buildvariant=userdebug' \
    -o "$REC_RD_OUT"

RD_SIZE="$(stat -c%s "$REC_RD_OUT")"
MAX_RD=33554432
if [ "$RD_SIZE" -gt "$MAX_RD" ]; then
    echo "ERROR: recovery_ramdisk too large: $RD_SIZE > $MAX_RD bytes (Volume Full!)" >&2
    exit 1
fi
echo "OK: $REC_RD_OUT ($RD_SIZE / $MAX_RD bytes)"
