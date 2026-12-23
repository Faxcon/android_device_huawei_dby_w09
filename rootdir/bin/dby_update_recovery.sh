#!/vendor/bin/sh
#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

#
# Writes the LineageOS Recovery shipped in /vendor/etc/recovery to the recovery
# partitions. Started by init when "Update recovery" is enabled in the Updater.
#
# Huawei splits recovery: "recovery" holds the kernel, "recovery_ramdisk" the UI.
# A partition is written only if it differs, and is read back afterwards. If the
# tablet loses power in between, the next boot finds the difference and retries.

DIR=/vendor/etc/recovery
DEV=/dev/block/bootdevice/by-name
TAG=dby_update_recovery

say() {
    log -t "$TAG" "$*"
}

# $1: partition, $2: length in bytes, a multiple of 4096
partition_hash() {
    dd if="$DEV/$1" bs=4096 count=$(($2 / 4096)) 2>/dev/null | sha256sum | cut -d ' ' -f 1
}

# $1: name of both the image and the partition
expected_hash() {
    while read -r hash file; do
        [ "$file" = "$1.img" ] && echo "$hash"
    done < "$DIR/sha256sums"
}

# Check both images before writing either of them
for part in recovery recovery_ramdisk; do
    want=$(expected_hash "$part")
    size=$(stat -c %s "$DIR/$part.img")
    if [ "${#want}" -ne 64 ] || [ -z "$size" ] || [ "$size" -eq 0 ] || [ $((size % 4096)) -ne 0 ]; then
        say "$part: image or checksum is unusable, nothing written"
        exit 1
    fi
    if [ "$(sha256sum "$DIR/$part.img" | cut -d ' ' -f 1)" != "$want" ]; then
        say "$part: image is damaged, nothing written"
        exit 1
    fi
done

result=0
for part in recovery recovery_ramdisk; do
    want=$(expected_hash "$part")
    size=$(stat -c %s "$DIR/$part.img")
    if [ "$(partition_hash "$part" "$size")" = "$want" ]; then
        say "$part: already up to date"
        continue
    fi

    written=0
    for try in 1 2; do
        dd if="$DIR/$part.img" of="$DEV/$part" bs=4096 conv=notrunc,fsync 2>/dev/null
        # Read back from the storage, not from the page cache
        sync
        echo 3 > /proc/sys/vm/drop_caches
        if [ "$(partition_hash "$part" "$size")" = "$want" ]; then
            written=1
            break
        fi
        say "$part: verification failed (attempt $try)"
    done

    if [ "$written" = 1 ]; then
        say "$part: updated"
    else
        say "$part: NOT updated"
        result=1
    fi
done
exit $result
