#!/usr/bin/env python3
#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

"""Put the recovery images shipped for "Update recovery" into prebuilt/recovery.

usage: pack_recovery.py <tested recovery kernel image>

Run "mka recoveryimage" first and test the result on the tablet before shipping it. Huawei splits
recovery: the kernel image goes to "recovery" as it is, the ramdisk is packed for "recovery_ramdisk"
in a version 0 image without a kernel.
"""
import gzip
import hashlib
import os
import shutil
import subprocess
import sys

DEVICE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TOP = os.path.abspath(os.path.join(DEVICE, "../../.."))
RAMDISK = os.path.join(TOP, "out/target/product/dby_w09/ramdisk-recovery.img")
OUT = os.path.join(DEVICE, "prebuilt/recovery")
LIMITS = {"recovery.img": 96 << 20, "recovery_ramdisk.img": 32 << 20}
# Header of the stock recovery_ramdisk
HEADER = [
    "--header_version", "0", "--os_version", "12.1.0", "--os_patch_level", "2022-09",
    "--pagesize", "2048", "--base", "0", "--kernel_offset", "0x80008000",
    "--ramdisk_offset", "0x82000000", "--second_offset", "0", "--tags_offset", "0x80000100",
    "--cmdline", "androidboot.hardware=qcom msm_rtb.filter=0x237 ehci-hcd.park=3 "
    "lpm_levels.sleep_disabled=1 androidboot.bootdevice=7824900.sdhci slub_min_objects=12 "
    "unmovable_isolate1=2:192M,3:224M,4:256M androidboot.selinux=permissive buildvariant=userdebug",
]


def cpio_names(data):
    """File names in a cpio newc archive."""
    pos, names = 0, []
    while data[pos:pos + 6] == b"070701":
        size, length = (int(data[pos + o:pos + o + 8], 16) for o in (54, 94))
        name = data[pos + 110:pos + 109 + length].decode()
        if name == "TRAILER!!!":
            return names
        names.append(name)
        pos = (pos + 110 + length + 3 & ~3) + (size + 3 & ~3)
    raise ValueError("not a cpio newc archive")


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    with gzip.open(RAMDISK) as f:
        names = cpio_names(f.read())
    if "adb_keys" in names:
        sys.exit("the ramdisk contains a personal adb key, build it without DBY_RECOVERY_ADB_KEYS")
    os.makedirs(OUT, exist_ok=True)
    shutil.copyfile(sys.argv[1], os.path.join(OUT, "recovery.img"))
    empty = os.path.join(OUT, "empty")
    open(empty, "w").close()
    subprocess.run([sys.executable, os.path.join(TOP, "system/tools/mkbootimg/mkbootimg.py"),
                    "--kernel", empty, "--ramdisk", RAMDISK, *HEADER,
                    "--output", os.path.join(OUT, "recovery_ramdisk.img")], check=True)
    os.remove(empty)
    with open(os.path.join(OUT, "sha256sums"), "w") as sums:
        for name, limit in LIMITS.items():
            with open(os.path.join(OUT, name), "rb") as f:
                data = f.read()
            if not data or len(data) % 4096 or len(data) > limit:
                sys.exit("%s: bad size %d" % (name, len(data)))
            sums.write("%s %s\n" % (hashlib.sha256(data).hexdigest(), name))
            print(name, len(data))


if __name__ == "__main__":
    main()
