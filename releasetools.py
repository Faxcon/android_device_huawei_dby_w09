#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

"""OTA packaging hooks for DBY-W09.

- super also holds hw_product and cust, which this build does not produce. A stock full OTA starts
  with remove_all_groups and would delete them, so only resize system, vendor and odm.
- Ship the tested boot image (kernel + stock ramdisk). The boot.img assembled by the build system
  has a different kernel and an AOSP ramdisk.
- addon.d scripts use here-documents, for which sh writes to /data/local by default. TWRP cannot
  decrypt /data, so point it to /tmp.
"""
import os

import common

# This file runs from its copy in target_files META/; the build runs from the top of the tree.
BOOT_IMAGE = "device/huawei/dby_w09/prebuilt/boot.img"


def FullOTA_Assertions(info):
    if not os.path.isfile(BOOT_IMAGE):
        raise common.ExternalError("DBY-W09: %s is missing (run from the source root)" % BOOT_IMAGE)
    init = common.DynamicPartitionsDifference.__init__
    get_image = common.GetBootableImage

    def resize_only_init(self, *args, **kwargs):
        kwargs["build_without_vendor"] = True
        init(self, *args, **kwargs)

    def tested_boot_image(name, *args, **kwargs):
        if name == "boot.img":
            return common.File.FromLocalFile(name, BOOT_IMAGE)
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
    common.GetBootableImage = tested_boot_image


def IncrementalOTA_Assertions(info):
    raise common.ExternalError("DBY-W09: incremental OTAs are not supported, build a full OTA")
