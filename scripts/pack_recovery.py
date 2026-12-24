#!/usr/bin/env python3
#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

"""Put the recovery images shipped for "Update recovery" into prebuilt/recovery.

usage: pack_recovery.py <tested recovery kernel image> [--ota-cert releasekey.x509.pem] [--image recovery_ramdisk.img]

Run "mka recoveryimage" first and test the result on the tablet before shipping it. Huawei splits
recovery: the kernel image goes to "recovery" as it is, the ramdisk is packed for "recovery_ramdisk"
in a version 0 image without a kernel.

--ota-cert: the only key whose packages this recovery accepts. Needed if the build is signed afterwards, because
sign_target_files_apks does not look into these images.
--image: take the ramdisk of an earlier recovery_ramdisk.img instead of the one of the build.
"""
import argparse
import gzip
import hashlib
import io
import os
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile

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


def replace_file(data, wanted, content):
    """Replace the content of one file in a cpio newc archive, everything else stays as it is."""
    pos = found = 0
    out = bytearray()
    while data[pos:pos + 6] == b"070701":
        size, length = (int(data[pos + o:pos + o + 8], 16) for o in (54, 94))
        body = pos + 110 + length + 3 & ~3
        end = body + size + 3 & ~3
        if data[pos + 110:pos + 109 + length].decode() == wanted:
            found += 1
            out += data[pos:pos + 54] + b"%08X" % len(content) + data[pos + 62:body] + content
            out += bytes(-len(out) % 4)
        else:
            out += data[pos:end]
        pos = end
    out += data[pos:]
    if found != 1:
        sys.exit("%s is not in the ramdisk" % wanted)
    out += bytes(-len(out) % 512)
    return bytes(out)


def image_ramdisk(path):
    """Ramdisk of a version 0 image without a kernel."""
    with open(path, "rb") as f:
        data = f.read()
    kernel, _, ramdisk, _, _, _, _, page = struct.unpack_from("<8I", data, 8)
    if data[:8] != b"ANDROID!" or kernel:
        sys.exit("%s is not a recovery_ramdisk image" % path)
    return data[page:page + ramdisk]


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("kernel")
    parser.add_argument("--ota-cert")
    parser.add_argument("--image")
    args = parser.parse_args()
    if args.image:
        ramdisk = image_ramdisk(args.image)
    else:
        with open(RAMDISK, "rb") as f:
            ramdisk = f.read()
    cpio = gzip.decompress(ramdisk)
    if args.ota_cert:
        certs = io.BytesIO()
        with zipfile.ZipFile(certs, "w") as z, open(args.ota_cert, "rb") as f:
            z.writestr(zipfile.ZipInfo("releasekey.x509.pem"), f.read())
        cpio = replace_file(cpio, "system/etc/security/otacerts.zip", certs.getvalue())
        ramdisk = gzip.compress(cpio, 9, mtime=0)
    if "adb_keys" in cpio_names(cpio):
        sys.exit("the ramdisk contains a personal adb key, build it without DBY_RECOVERY_ADB_KEYS")
    os.makedirs(OUT, exist_ok=True)
    if os.path.abspath(args.kernel) != os.path.join(OUT, "recovery.img"):
        shutil.copyfile(args.kernel, os.path.join(OUT, "recovery.img"))
    empty = os.path.join(OUT, "empty")
    open(empty, "w").close()
    with tempfile.NamedTemporaryFile() as packed:
        packed.write(ramdisk)
        packed.flush()
        subprocess.run([sys.executable, os.path.join(TOP, "system/tools/mkbootimg/mkbootimg.py"),
                        "--kernel", empty, "--ramdisk", packed.name, *HEADER,
                        "--output", os.path.join(OUT, "recovery_ramdisk.img")], check=True)
    os.remove(empty)
    # dby_update_recovery.sh writes and compares blocks of 4096 bytes
    with open(os.path.join(OUT, "recovery_ramdisk.img"), "ab") as f:
        f.write(bytes(-f.tell() % 4096))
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
