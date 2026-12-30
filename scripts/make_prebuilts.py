#!/usr/bin/env python3
#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

"""Make the files of prebuilt/ that come from the stock BOOT, DTBO and recovery images.

recovery_dtbo      the stock dtbo image as it is
dtb.dtb            the stock device trees; the first one gets a ramoops node, for crash logs in pstore, and all
                   get what Dynamic System Updates (DSU) need, see add_dsu()
boot_ramdisk.gz    the ramdisk of the stock boot image, a part of prebuilt/boot.img
boot_vbmeta.img    the AVB signature of the stock boot image, for DSU. releasetools.py puts it into boot.img
recovery_dtb.img   the device trees of the stock recovery image, only for recovery builds (TWRP, OrangeFox)
recovery_vbmeta.img  the stock recovery_vbmeta image, only for recovery builds, which sign it again
Every result has a fixed SHA-256. Existing files are never replaced.
usage: make_prebuilts.py <ANDROID_ROOT> <dir with the images of unpack_ota.py> <prebuilt dir>
"""
import hashlib, os, struct, subprocess, sys
SHA256 = {
    "recovery_dtbo": "51a5d7b81bc149765c1b4038e9aba5917392cd7370e029ea9f1b2933a8970c0c",
    "dtb.dtb": "063fffb992161afb0673280d61b19621ddaf68f53ae9fe37d68f5f268ee09bfa",
    "boot_ramdisk.gz": "a4b94ff6bb2d9525fa6ad0010d8efa4c6fe2bd49d36956115c26a656b631af3c",
    "boot_vbmeta.img": "8087901ad35c4a921f6a63e00dc26853322217a33635d2908a5c8fe97abcbc34",
    "recovery_dtb.img": "5824389a4159a4c3b2174ecf4fb7ec3161d1b49f3b3e7642835955698ac4115f",
    "recovery_vbmeta.img": "6d59e1a5bd489f5e03d16f79c28ce5308f5744b08a240e60cce5a74ff24defb1",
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
DSU_NODE = """\t\t\t\tboot_emmc {
\t\t\t\t\tmnt_point = "/boot";
\t\t\t\t\tdev = "/dev/block/by-name/boot";
\t\t\t\t\ttype = "emmc";
\t\t\t\t\tmnt_flags = "defaults";
\t\t\t\t\tfsmgr_flags = "nofail";
\t\t\t\t\tstatus = "ok";
\t\t\t\t};

"""
DSU_ANCHOR = "\t\t\t\tsystem_ext4 {\n"
TA_PARTS = ('\t\t\t\tta_parts = "boot,ramdisk,vbmeta_system,vbmeta_vendor,vbmeta_odm,vbmeta_hw_product,preas,preavs,'
            'vbmeta_cust,dtbo";\n')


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


def read_vbmeta(data):
    """AVB signature of a boot image that fills its partition. The AVB footer is in the last 64 bytes."""
    magic, _, _, _, offset, size = struct.unpack_from(">4sIIQQQ", data, len(data) - 64)
    if magic != b"AVBf" or data[offset:offset + 4] != b"AVB0":
        sys.exit("Error: BOOT has no AVB signature")
    return data[offset:offset + size]


def add_dsu(text):
    """Let the stock first stage init verify the system image of a DSU.

    It insists on AVB for a DSU, also with an unlocked bootloader, but creates no device for vbmeta. Without
    vbmeta, libavb takes the signature at the end of the boot partition. So make init create that device and
    ask for no other partition than boot. The normal start does not use either of them.
    """
    if text.count(DSU_ANCHOR) != 1 or text.count(TA_PARTS) != 1:
        sys.exit("Error: no place for the DSU changes in the stock device tree")
    return text.replace(DSU_ANCHOR, DSU_NODE + DSU_ANCHOR).replace(TA_PARTS, '\t\t\t\tta_parts = "boot";\n')


def patch_dtb(dtc, data):
    def run(source, target, stdin):
        return subprocess.run([dtc, "-q", "-I", source, "-O", target], input=stdin, stdout=subprocess.PIPE,
                              check=True).stdout
    # After the device trees of the three chip revisions comes a small one with only Huawei's checksums
    out, pos = b"", 0
    for i in range(3):
        size, = struct.unpack_from(">I", data, pos + 4)
        text = run("dtb", "dts", data[pos:pos + size]).decode()
        pos += size
        if i == 0:
            if text.count(ANCHOR) != 1:
                sys.exit("Error: no place for the ramoops node in the stock device tree")
            text = text.replace(ANCHOR, NODE + ANCHOR)
        out += run("dts", "dtb", add_dsu(text).encode())
    return out


def main():
    root, source, prebuilt = sys.argv[1:4]
    boot = open(os.path.join(source, "BOOT.img"), "rb").read()
    ramdisk, dtb = read_boot(boot)
    _, recovery_dtb = read_boot(open(os.path.join(source, "RECOVERY.img"), "rb").read())
    files = {
        "recovery_dtbo": open(os.path.join(source, "DTBO.img"), "rb").read(),
        "dtb.dtb": patch_dtb(os.path.join(root, "prebuilts/misc/linux-x86/dtc/dtc"), dtb),
        "boot_ramdisk.gz": ramdisk,
        "boot_vbmeta.img": read_vbmeta(boot),
        "recovery_dtb.img": recovery_dtb,
        "recovery_vbmeta.img": open(os.path.join(source, "RECOVERY_VBMETA.img"), "rb").read(),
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
