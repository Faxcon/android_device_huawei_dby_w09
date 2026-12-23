#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

"""OTA packaging hooks for DBY-W09.

- super also holds hw_product and cust, which this build does not produce. A stock full OTA starts
  with remove_all_groups and would delete them, so only resize system, vendor and odm.
- The boot image needs the stock ramdisk, but the build system puts an AOSP one into it. Ship
  prebuilt/boot.img if there is one, else pack the kernel of this build with the stock ramdisk.
- addon.d scripts use here-documents, for which sh writes to /data/local by default. TWRP cannot
  decrypt /data, so point it to /tmp.
"""
import os
import re

import common

# This file runs from its copy in target_files META/; the build runs from the top of the tree.
PREBUILT = "device/huawei/dby_w09/prebuilt/"
BOOT_IMAGE = PREBUILT + "boot.img"
BOOT_RAMDISK = PREBUILT + "boot_ramdisk.gz"
BOOT_SIZE = 96 << 20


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
    if os.path.getsize(image) > BOOT_SIZE:
        raise common.ExternalError("DBY-W09: boot.img is too big")
    return image


def FullOTA_Assertions(info):
    # A kernel in prebuilt/ is the tested one and belongs to the tested boot image. Never mix them.
    if os.path.isfile(PREBUILT + "Image.gz") != os.path.isfile(BOOT_IMAGE):
        raise common.ExternalError("DBY-W09: prebuilt/ needs both Image.gz and boot.img, or none of them")
    if os.path.isfile(BOOT_IMAGE):
        boot_image = BOOT_IMAGE
    elif os.path.isfile(BOOT_RAMDISK):
        boot_image = make_boot_image(info)
    else:
        raise common.ExternalError("DBY-W09: %s is missing, run extract-from-ota.sh" % BOOT_RAMDISK)
    init = common.DynamicPartitionsDifference.__init__
    get_image = common.GetBootableImage

    def resize_only_init(self, *args, **kwargs):
        kwargs["build_without_vendor"] = True
        init(self, *args, **kwargs)

    def our_boot_image(name, *args, **kwargs):
        if name == "boot.img":
            return common.File.FromLocalFile(name, boot_image)
        return get_image(name, *args, **kwargs)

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


def IncrementalOTA_Assertions(info):
    raise common.ExternalError("DBY-W09: incremental OTAs are not supported, build a full OTA")
