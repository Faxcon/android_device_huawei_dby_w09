#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

"""OTA packaging hooks for DBY-W09.

- super also holds hw_product and cust, which this build does not produce. A stock full OTA starts
  with remove_all_groups and would delete them, so only resize system, vendor and odm. LineageOS 22.2 also
  hands an empty partition table to the updater, which writes it when it can not read the one of the tablet.
  Do not pass it on: the installation has to stop then.
- The boot image needs the stock ramdisk, but the build system puts an AOSP one into it. Ship
  prebuilt/boot.img if there is one, else pack the kernel of this build with the stock ramdisk.
- Dynamic System Updates (DSU) need the stock AVB signature at the end of the boot partition. Put it into
  every boot image, else a big kernel would overwrite it.
- prebuilt/dtbo.img has more refresh rates than the stock dtbo. Always write it together with the boot image: it
  needs a kernel that knows these rates, so stop without the file or with an older kernel.
- addon.d scripts use here-documents, for which sh writes to /data/local by default. TWRP cannot
  decrypt /data, so point it to /tmp.
"""
import os
import re
import struct
import zlib

import common

# This file runs from its copy in target_files META/; the build runs from the top of the tree.
PREBUILT = "device/huawei/dby_w09/prebuilt/"
BOOT_IMAGE = PREBUILT + "boot.img"
BOOT_RAMDISK = PREBUILT + "boot_ramdisk.gz"
BOOT_VBMETA = PREBUILT + "boot_vbmeta.img"
BOOT_SIZE = 96 << 20
STOCK_VBMETA_OFFSET = 0x1763000
DTBO_IMAGE = PREBUILT + "dtbo.img"
DTBO_SIZE = 24 << 20
DTBO_NEEDS = (b"qcom,mdss-dsi-to-96-cmds\0", b"qcom,mdss-dsi-to-15-cmds\0", b"qcom,mdss-dsi-to-12-cmds\0")


def make_boot_image(info):
    """Pack kernel, dtb and command line of this build with the stock ramdisk."""
    parts = {}
    for name in ("kernel", "dtb", "cmdline"):
        parts[name] = common.MakeTempFile(prefix="boot-", suffix="-" + name)
        with open(parts[name], "wb") as out:
            out.write(info.input_zip.read("BOOT/" + name))
    with open(parts["cmdline"]) as f:
        # The build system adds its own variant to the one of the stock command line
        cmdline = re.sub(r"( buildvariant=user) buildvariant=\S+$", r"\1", f.read().strip())
    image = common.MakeTempFile(prefix="boot-", suffix=".img")
    common.RunAndCheckOutput([
        "mkbootimg", "--header_version", "2", "--kernel", parts["kernel"], "--ramdisk", BOOT_RAMDISK,
        "--dtb", parts["dtb"], "--cmdline", cmdline, "--pagesize", "4096", "--base", "0",
        "--kernel_offset", "0x8000", "--ramdisk_offset", "0x2000000", "--second_offset", "0",
        "--tags_offset", "0x100", "--dtb_offset", "0x1f00000", "--os_version", "12.1.0",
        "--os_patch_level", "2022-09", "--output", image])
    return image


def boot_dtb(data):
    """Device trees of a boot image with header version 2."""
    page, = struct.unpack_from("<I", data, 36)
    pos = page
    for offset in (8, 16, 24, 1632):  # kernel, ramdisk, second, recovery dtbo
        size, = struct.unpack_from("<I", data, offset)
        pos += (size + page - 1) // page * page
    size, = struct.unpack_from("<I", data, 1648)
    return data[pos:pos + size]


def add_boot_signature(path):
    """Fill the boot partition: image, stock signature and an AVB footer that points to it.

    The stock first stage init reads the signature when it starts a DSU, see scripts/make_prebuilts.py. The
    content of the signature stays as it is. It belongs to the stock kernel, which nobody checks with an
    unlocked bootloader. A smaller image gets it at the stock offset.
    """
    with open(path, "rb") as f:
        data = f.read()
    with open(BOOT_VBMETA, "rb") as f:
        vbmeta = f.read()
    offset = max((len(data) + 4095) // 4096 * 4096, STOCK_VBMETA_OFFSET)
    if offset + len(vbmeta) + 64 > BOOT_SIZE:
        raise common.ExternalError("DBY-W09: boot.img is too big")
    footer = struct.pack(">4sIIQQQ28x", b"AVBf", 1, 0, offset, offset, len(vbmeta))
    image = common.MakeTempFile(prefix="boot-", suffix=".img")
    with open(image, "wb") as out:
        out.write((data.ljust(offset, b"\0") + vbmeta).ljust(BOOT_SIZE - 64, b"\0") + footer)
    return image


def check_dtbo(boot_image):
    """Do not ship refresh rates that the kernel does not know: touch would stop at some of them."""
    if not os.path.isfile(DTBO_IMAGE):
        raise common.ExternalError("DBY-W09: %s is missing, run scripts/make_dtbo.py" % DTBO_IMAGE)
    if os.path.getsize(DTBO_IMAGE) != DTBO_SIZE:
        raise common.ExternalError("DBY-W09: prebuilt/dtbo.img does not fill the partition")
    with open(boot_image, "rb") as f:
        data = f.read()
    size, = struct.unpack_from("<I", data, 8)
    page, = struct.unpack_from("<I", data, 36)
    kernel = zlib.decompress(data[page:page + size], 31)
    if any(command not in kernel for command in DTBO_NEEDS):
        raise common.ExternalError("DBY-W09: prebuilt/dtbo.img needs the kernel with experimental 15 Hz commands")


def FullOTA_Assertions(info):
    # A kernel in prebuilt/ is the tested one and belongs to the tested boot image. Never mix them.
    if os.path.isfile(PREBUILT + "Image.gz") != os.path.isfile(BOOT_IMAGE):
        raise common.ExternalError("DBY-W09: prebuilt/ needs both Image.gz and boot.img, or none of them")
    if os.path.isfile(BOOT_IMAGE):
        boot_image = BOOT_IMAGE
        with open(BOOT_IMAGE, "rb") as f:
            if boot_dtb(f.read()) != info.input_zip.read("BOOT/dtb"):
                raise common.ExternalError("DBY-W09: prebuilt/boot.img has other device trees than prebuilt/dtb.dtb")
    elif os.path.isfile(BOOT_RAMDISK):
        boot_image = make_boot_image(info)
    else:
        raise common.ExternalError("DBY-W09: %s is missing, run extract-from-ota.sh" % BOOT_RAMDISK)
    if not os.path.isfile(BOOT_VBMETA):
        raise common.ExternalError("DBY-W09: %s is missing, run extract-from-ota.sh" % BOOT_VBMETA)
    boot_image = add_boot_signature(boot_image)
    check_dtbo(boot_image)
    init = common.DynamicPartitionsDifference.__init__
    get_image = common.GetBootableImage

    def resize_only_init(self, *args, **kwargs):
        init(self, *args, **kwargs)
        # LineageOS 24.0 has no build_without_vendor any more, so replace the finished list
        updates = {p: u.tgt_size for p, u in self._partition_updates.items()}
        if set(updates) != {"system", "vendor", "odm"} or not all(updates.values()):
            raise common.ExternalError("DBY-W09: unexpected dynamic partitions %s" % updates)
        self._op_list = ["resize %s %s" % item for item in updates.items()]
        self._have_super_empty = False

    def our_boot_image(name, *args, **kwargs):
        if name == "boot.img":
            return common.File.FromLocalFile(name, boot_image)
        return get_image(name, *args, **kwargs)

    check_size = common.CheckSize

    def our_check_size(data, target, info_dict):
        # The stock check allows 99 percent. Our boot image has to fill the partition.
        if target != "boot.img":
            check_size(data, target, info_dict)
        elif len(data) != BOOT_SIZE:
            raise common.ExternalError("DBY-W09: boot.img does not fill the partition")

    script_type = type(info.script)
    run_backup = script_type.RunBackup

    def run_backup_in_tmp(self, *args, **kwargs):
        first = len(self.script)
        run_backup(self, *args, **kwargs)
        plain = 'run_program("/tmp/install/bin/backuptool.sh", '
        found = [i for i in range(first, len(self.script)) if plain in self.script[i]]
        if len(found) != 1:
            raise common.ExternalError("DBY-W09: unexpected RunBackup output")
        self.script[found[0]] = self.script[found[0]].replace(
            plain, 'run_program("/system/bin/sh", "-c", '
            '"TMPDIR=/tmp exec /tmp/install/bin/backuptool.sh $0 $1 $2", ')

    script_type.RunBackup = run_backup_in_tmp
    common.DynamicPartitionsDifference.__init__ = resize_only_init
    common.GetBootableImage = our_boot_image
    common.CheckSize = our_check_size


def FullOTA_InstallEnd(info):
    with open(DTBO_IMAGE, "rb") as f:
        common.ZipWriteStr(info.output_zip, "dtbo.img", f.read())
    info.script.Print("Writing dtbo image...")
    info.script.WriteRawImage("/dtbo", "dtbo.img")


def IncrementalOTA_Assertions(info):
    raise common.ExternalError("DBY-W09: incremental OTAs are not supported, build a full OTA")
