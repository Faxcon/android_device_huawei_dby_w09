#!/usr/bin/env python3
#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

"""Point HO4 blobs at library versions that no longer exist under their original names.

libjsoncpp:      VNDK 32 dropped Json::Value::operator=(Value) and Value(long long); ship the VNDK 30 build.
libprotobuf-cpp: the unsuffixed stock HO4 build clashes with an AOSP module (which has an older ABI).
libwifi-hal:     HO4 wifi@1.3-service (serves IWifi and starts the built-in driver through
                 /proc/wifi_built_in) needs the Huawei build; the name clashes with the AOSP module.
camera.postproc: asks for 4 HIDL threads after the provider started 6; VNDK 32 aborts on shrinking.
audio policy:    HO4 loads odm/etc/audio, AOSP loads vendor/etc, whose copy has no HDMI (DisplayPort) output.
hdr_engine.xml:  a misspelled closing tag and an encoding that xmllint does not know break the build.
Old and new names have equal length, so the dynamic string table can be edited in place.
Safe to run repeatedly.
usage: fixup_blobs.py <ANDROID_ROOT> <proprietary dir>
"""
import glob, os, sys
RENAMES = {
    b"libjsoncpp.so\0": b"libjsonv30.so\0",
    b"libprotobuf-cpp-lite.so\0": b"libprotobuf-ho4-lite.so\0",
    b"libprotobuf-cpp-full.so\0": b"libprotobuf-ho4-full.so\0",
    b"libwifi-hal.so\0": b"libwifi-ho4.so\0",
    # Vendor properties need a vendor prefix to get an SELinux label
    b"hw_mc.wifi.support_sapcoexist\0": b"vendor.hwwifi.sap_sta_coexist\0",
}
assert all(len(a) == len(b) for a, b in RENAMES.items())
# configureRpcThreadpool(4, true) -> (6, true): mov w0,#4 / mov w1,#1
CODE = {
    "vendor/lib64/vendor.qti.hardware.camera.postproc@1.0-service-impl.so":
        (0x652C, bytes.fromhex("8000805221008052"), bytes.fromhex("c000805221008052")),
}
root, prop = sys.argv[1:3]
for arch, lib in (("arch-arm64-armv8-a", "lib64"), ("arch-arm-armv8-a", "lib")):
    src, = glob.glob(f"{root}/prebuilts/vndk/v30/arm64/{arch}/shared/vndk-*/libjsoncpp.so")
    open(f"{prop}/vendor/{lib}/libjsonv30.so", "wb").write(open(src, "rb").read())
for d, _, files in os.walk(prop):
    for f in files:
        p = os.path.join(d, f)
        if os.path.islink(p):
            continue
        data = new = open(p, "rb").read()
        if data[:4] != b"\x7fELF":
            continue
        for a, b in RENAMES.items():
            assert new.count(a) <= 1, p
            new = new.replace(a, b)
        if new != data:
            with open(p, "r+b") as out:
                out.write(new)
            print("patched:", os.path.relpath(p, prop))
for f, (off, old, new) in CODE.items():
    with open(os.path.join(prop, f), "r+b") as h:
        h.seek(off)
        cur = h.read(len(old))
        assert cur in (old, new), f
        if cur == old:
            h.seek(off)
            h.write(new)
            print("patched code:", f)
hdr = os.path.join(prop, "odm/etc/display/effect/algorithm/hdr_engine.xml")
data = open(hdr, "rb").read()
new = data.replace(b'encoding="gb2312"', b'encoding="utf-8"').replace(b"</subverison>", b"</subversion>")
assert b'encoding="utf-8"' in new and b"</subversion>" in new, hdr
if new != data:
    open(hdr, "wb").write(new)
    print("patched: hdr_engine.xml")
# Folders of HarmonyOS services. init wants every top-level folder in /data to have an encryption
# policy and goes to recovery if it can not set one, so do not create what LineageOS does not use.
FOLDERS = {
    "init.huawei.wcnss.rc": ("/data/nfc", "/data/nfc/param"),
    "init.huawei.nfc.rc": ("/data/nfc_socket",),
    "init.huawei.os.rc": ("/data/update", "/data/share"),
    "hw/init.qcom.rc": ("/data/core",),
}
for f, folders in FOLDERS.items():
    path = os.path.join(prop, "vendor/etc/init", f)
    lines = open(path, newline="").read().split("\n")
    for folder in folders:
        assert any(folder in line.split() for line in lines), (f, folder)
    new = ["    #" + line.strip() if set(line.split()) & set(folders)
           and not line.strip().startswith("#") else line for line in lines]
    if new != lines:
        with open(path, "w", newline="") as out:
            out.write("\n".join(new))
        print("patched: folders in", f)
# Port and route from the odm policy, limited to the outputs that exist in the vendor one.
policy = os.path.join(prop, "vendor/etc/audio_policy_configuration.xml")
text = open(policy).read()
if 'tagName="HDMI"' not in text:
    for anchor, add in (
        ('''                <devicePort tagName="USB Device Out"''',
         '''                <devicePort tagName="HDMI" type="AUDIO_DEVICE_OUT_AUX_DIGITAL" role="sink">
                    <profile name="" format="AUDIO_FORMAT_PCM_16_BIT"
                             samplingRates="8000,11025,16000,22050,32000,44100,48000,64000,88200,96000,128000,176400,192000" channelMasks="dynamic"/>
                </devicePort>
'''),
        ('''                <route type="mix" sink="USB Device Out"''',
         '''                <route type="mix" sink="HDMI"
                       sources="primary output,deep_buffer,compressed_offload,voip_rx"/>
'''),
    ):
        assert text.count(anchor) == 1, anchor
        text = text.replace(anchor, add + anchor)
    with open(policy, "w") as out:
        out.write(text)
    print("patched: audio policy HDMI output")
