#!/usr/bin/env python3
#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

"""Sanitize Huawei HarmonyOS 4.2 vendor/odm init .rc files for Android 12.1 host_init_verifier."""
import pathlib
import re
import sys

def main():
    prop_root = pathlib.Path(sys.argv[1])
    bad_keywords = {
        "load_usb_mode_cfg",
        "cust_parse",
        "load_system_props",
        "usb_init_setting",
        "user_hota_update_oem",
        "echo",
        "update_hyperhold_key",
        "update_hyperhold_ux_switch_key",
    }
    changed = 0
    for rc in sorted(prop_root.glob("*/etc/init/**/*.rc")):
        rel = str(rc.relative_to(prop_root))
        lines = rc.read_text(errors="replace").splitlines()
        out = []
        in_c_comment = False
        seen_libqmi = False
        in_dup_libqmi = False
        file_changed = False

        for i, line in enumerate(lines):
            s = line.strip()

            # Comment out duplicate libqmi_oem_main service block in init.huawei.os.rc
            if rel == "vendor/etc/init/init.huawei.os.rc":
                if s.startswith("service libqmi_oem_main "):
                    if seen_libqmi:
                        in_dup_libqmi = True
                        out.append("# [dby_w09 duplicate] " + line)
                        file_changed = True
                        continue
                    seen_libqmi = True
                elif in_dup_libqmi:
                    if s == "":
                        in_dup_libqmi = False
                        out.append(line)
                    else:
                        out.append("# [dby_w09 duplicate] " + line)
                        file_changed = True
                    continue

            # Fix C-style block comment in vendor.huawei.hardware.nfc@1.0-service.rc
            if rel.endswith("vendor.huawei.hardware.nfc@1.0-service.rc"):
                if s.startswith("/*"):
                    in_c_comment = True
                    out.append("# " + line)
                    file_changed = True
                    continue
                if in_c_comment:
                    out.append("# " + line)
                    if "*/" in s:
                        in_c_comment = False
                    continue

            # Fix stray indented setprop inside service block in init.odm.rc
            if rel == "odm/etc/init/init.odm.rc" and s.startswith("setprop ro.odm.build.fingerprint"):
                out.append("# " + line)
                file_changed = True
                continue

            # Fix deprecated 'disable' inside init.hw.debug.rc
            if rel == "vendor/etc/init/init.hw.debug.rc" and s == "disable":
                out.append("    disabled")
                file_changed = True
                continue

            # Comment out duplicate libqmi_oem_main / Huawei-only commands
            first = s.split()[0] if s and not s.startswith("#") else ""
            if first in bad_keywords:
                out.append("# [dby_w09] " + line)
                file_changed = True
                continue

            # Remove unsupported PERF_EVENT capability token from hwsched rc (host_init_verifier API 32)
            if rel.endswith("vendor.huawei.hardware.hwsched@1.0-service.rc") and "PERF_EVENT" in line:
                out.append(re.sub(r"\s*PERF_EVENT\s*", " ", line).rstrip())
                file_changed = True
                continue

            # Comment out unknown proprietary HIDL interface declarations in .rc (daemons still register via HIDL)
            if s.startswith("interface ") and (
                "vendor.huawei.hardware." in s or "vendor.qti.hardware." in s
                or "android.hardware.light@2.0::" in s  # gone from LineageOS 24.0
            ):
                out.append("# [dby_w09] " + line)
                file_changed = True
                continue

            out.append(line)

        if file_changed:
            rc.write_text("\n".join(out) + "\n")
            changed += 1
            print(f"Sanitized: {rel}")

    print(f"Total sanitized rc files: {changed}")

if __name__ == "__main__":
    main()
