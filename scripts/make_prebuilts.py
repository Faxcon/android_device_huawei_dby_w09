#!/usr/bin/env python3
#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

"""Make the files of prebuilt/ that come from the stock BOOT and DTBO images.

recovery_dtbo      the stock dtbo image as it is
dtb.dtb            the stock device trees; the first one gets a ramoops node, for crash logs in pstore
boot_ramdisk.gz    the ramdisk of the stock boot image, a part of prebuilt/boot.img
Every result has a fixed SHA-256. Existing files are never replaced.
usage: make_prebuilts.py <ANDROID_ROOT> <dir with BOOT.img and DTBO.img> <prebuilt dir>
"""
import hashlib, os, struct, subprocess, sys
SHA256 = {
    "recovery_dtbo": "51a5d7b81bc149765c1b4038e9aba5917392cd7370e029ea9f1b2933a8970c0c",
    "dtb.dtb": "05bea6abf7fc790c12105303b1c1a29cbcbf38ea09a6ad5f916a5a6569c23160",
    "boot_ramdisk.gz": "a4b94ff6bb2d9525fa6ad0010d8efa4c6fe2bd49d36956115c26a656b631af3c",
}
NODE = """\t\tramoops@b0500000 {
\t\t\tcompatible = "ramoops";
\t\t\treg = <0x00 0xb0500000 0x00 0x200000>;
\t\t\trecord-size = <0x40000>;
\t\t\tconsole-size = <0x100000>;
\t\t\tftrace-size = <0x00>;
\t\t\tpmsg-size = <0x40000>;
\t\t\tno-map;
\t\t};

"""
ANCHOR = "\t\tkerneldump {\n"


def read_boot(data):
    """Ramdisk and dtb of a boot image with header version 2."""
    if data[:8] != b"ANDROID!" or struct.unpack_from("<I", data, 40)[0] != 2:
        sys.exit("Error: BOOT is not a boot image with header version 2")
    kernel, _, ramdisk, _, second, _, _, page = struct.unpack_from("<8I", data, 8)
    dtbo, = struct.unpack_from("<I", data, 1632)
    dtb, = struct.unpack_from("<I", data, 1648)
    pos, parts = page, []
    for size in (kernel, ramdisk, second, dtbo, dtb):
        parts.append(data[pos:pos + size])
        pos += (size + page - 1) // page * page
    return parts[1], parts[4]


def add_ramoops(dtc, data):
    size, = struct.unpack_from(">I", data, 4)
    first, rest = data[:size], data[size:]
    # After the device trees of the three chip revisions comes a small one with only Huawei's checksums
    keep = 0
    for _ in range(2):
        keep += struct.unpack_from(">I", rest, keep + 4)[0]

    def run(source, target, stdin):
        return subprocess.run([dtc, "-q", "-I", source, "-O", target], input=stdin, stdout=subprocess.PIPE,
                              check=True).stdout
    text = run("dtb", "dts", first).decode()
    if text.count(ANCHOR) != 1:
        sys.exit("Error: no place for the ramoops node in the stock device tree")
    return run("dts", "dtb", text.replace(ANCHOR, NODE + ANCHOR).encode()) + rest[:keep]


def main():
    root, source, prebuilt = sys.argv[1:4]
    ramdisk, dtb = read_boot(open(os.path.join(source, "BOOT.img"), "rb").read())
    files = {
        "recovery_dtbo": open(os.path.join(source, "DTBO.img"), "rb").read(),
        "dtb.dtb": add_ramoops(os.path.join(root, "prebuilts/misc/linux-x86/dtc/dtc"), dtb),
        "boot_ramdisk.gz": ramdisk,
    }
    for name, data in files.items():
        if hashlib.sha256(data).hexdigest() != SHA256[name]:
            sys.exit(f"Error: {name} has a wrong checksum")
    os.makedirs(prebuilt, exist_ok=True)
    for name, data in files.items():
        path = os.path.join(prebuilt, name)
        if not os.path.exists(path):
            with open(path, "wb") as out:
                out.write(data)
            print("made:", name)
        elif open(path, "rb").read() == data:
            print("already there:", name)
        else:
            print("kept, but it differs from the stock one:", name)


main()
