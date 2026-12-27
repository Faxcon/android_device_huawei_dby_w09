#!/usr/bin/env python3
#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

"""Point HO4 blobs at library versions that no longer exist under their original names.

libjsoncpp:      VNDK 32 dropped Json::Value::operator=(Value) and Value(long long); ship the VNDK 30 build.
libtinyxml2:     version 11 in Android 17 made its classes bigger; blobs that place them in their own memory crash
                 (display composer, touch daemon). Ship the VNDK 30 build under another name.
libbase, libcrypto, libssl: LineageOS 22.2 dropped functions that a few blobs call (android::base::Trim with a
                 string, sk_dup, CBS_init). Those blobs get the VNDK 30 builds under other names.
libprotobuf-cpp: the unsuffixed stock HO4 build clashes with an AOSP module (which has an older ABI).
libwifi-hal:     HO4 wifi@1.3-service (serves IWifi and starts the built-in driver through
                 /proc/wifi_built_in) needs the Huawei build; the name clashes with the AOSP module.
libwpa_client:   the HO4 build has the same name as the AOSP module, like the program wpa_supplicant.
libjson:         a Qualcomm library, but LineageOS 22.2 has json-c under that name.
removed HIDL:    LineageOS 24.0 no longer has the interface libraries in VNDK30_WHOLE; ship the VNDK 30 builds.
                 It has no prebuilts/vndk/v30 either: set VNDK30_DIR to the one of an older tree.
camera.postproc: asks for 4 HIDL threads after the provider started 6; VNDK 32 aborts on shrinking.
audio policy:    HO4 loads odm/etc/audio, AOSP loads vendor/etc, whose copy has no HDMI (DisplayPort) output.
                 It also sends Bluetooth music to the DSP encoder, which is off.
hdr_engine.xml:  a misspelled closing tag and an encoding that xmllint does not know break the build.
Histen:          two libraries name one that vendor code can not load and that they do not use.
audio effects:   add the Histen effect of histen/.
display service: Huawei emptied SetColorTransform and RestoreColorTransform, so Night Light has no effect.
fstab.qcom:      Android 17 reads the wrapped key flag from the /metadata line, which HO4 only has in the device tree.
Old and new names have equal length, so the dynamic string table can be edited in place.
Safe to run repeatedly.
usage: fixup_blobs.py <ANDROID_ROOT> <proprietary dir>
"""
import glob, hashlib, os, re, struct, sys
RENAMES = {
    b"libjsoncpp.so\0": b"libjsonv30.so\0",
    b"libtinyxml2.so\0": b"libtinyxv30.so\0",
    b"libprotobuf-cpp-lite.so\0": b"libprotobuf-ho4-lite.so\0",
    b"libprotobuf-cpp-full.so\0": b"libprotobuf-ho4-full.so\0",
    b"libwifi-hal.so\0": b"libwifi-ho4.so\0",
    b"libwpa_client.so\0": b"libwpa_cl_ho4.so\0",
    b"libjson.so\0": b"libjsho.so\0",
    # Vendor properties need a vendor prefix to get an SELinux label
    b"hw_mc.wifi.support_sapcoexist\0": b"vendor.hwwifi.sap_sta_coexist\0",
}
assert all(len(a) == len(b) for a, b in RENAMES.items())
# configureRpcThreadpool(4, true) -> (6, true): mov w0,#4 / mov w1,#1
CODE = {
    "vendor/lib64/vendor.qti.hardware.camera.postproc@1.0-service-impl.so":
        (0x652C, bytes.fromhex("8000805221008052"), bytes.fromhex("c000805221008052")),
}
# HWCDisplayBuiltIn::RestoreColorTransform() and ::SetColorTransform(matrix, hint) only write a log line in the
# stock file. The new code does what the open source display HAL does, without the log line:
#   Set:      convert the 16 floats to color_mode_->color_matrix_ (+392, +48), then as below;
#             color_transform_failed_ (+388) = validated_ (+8) = false
#   Restore:  display_intf_->SetColorTransform(16, color_matrix_) (+72, slot 248); callbacks_->Refresh(id_)
# As long as no color was asked for (the diagonal of the old and the new matrix is 1, 1, 1) only Refresh is
# called, like in the stock file. Source: scripts/composer_color_transform.S
# The stock code is known by its SHA-256.
FUNCTIONS = {
    "vendor/bin/hw/vendor.qti.hardware.display.composer-service": (
        0x74A7C, "7f895cd6f624ff3a8162fb2cda66d220b498f48270928d4f18e9399bcbd34251", bytes.fromhex(
        "ffc300d1fd7b01a9f31300f9fd430091f30300aa68c640f9480100b4602640f9000100b40f000094ca00003402c10091"
        "01028052090040f9297d40f920013fd6601240f9611e40f994400094f31340f9fd7b41a9e0031f2affc30091c0035fd6"
        "101940fd112d40fd124140fd13106e1e0022731e2006731e4006731eea079f1ac0035fd680008052c0035fd600000000"
        "0000000000000000000000000000000021ffffb4ffc300d1fd7b01a9f31300f9fd430091f30300aa68c640f9480300b4"
        "e8ffff97eb030a2a200440ad220c41ad02c100910478610e0578614e2678610e2778614e441400ad461c01ad4478610e"
        "4578614e6678610e6778614e441402ad461c03add7ffff974a010b2aca000034602640f901028052090040f9297d40f9"
        "20013fd6601240f9611e40f95b4000947f1206397f220039f31340f9fd7b41a9e0031f2affc30091c0035fd600000000")),
}
# VNDK 30 builds for single blobs: new names of equal length, and who uses them
VNDK30 = {"libbase.so": "libbs30.so", "libcrypto.so": "libcryp30.so", "libssl.so": "libs30.so"}
assert all(len(a) == len(b) for a, b in VNDK30.items())
VNDK30_USERS = {
    "vendor/lib/hw/android.hardware.health@2.0-impl-2.1-ho4.so": ("libbase.so",),
    "vendor/lib64/hw/android.hardware.health@2.0-impl-2.1-ho4.so": ("libbase.so",),
    "vendor/lib/nfc_nci_huawei.so": ("libbase.so",),
    "vendor/lib64/nfc_nci_huawei.so": ("libbase.so",),
    "vendor/lib/libmultidrm.so": ("libcrypto.so",),
    # LineageOS 24.0: android::base::WriteStringToFd with a string
    "vendor/lib/libxcollie.so": ("libbase.so",),
    "vendor/lib64/libxcollie.so": ("libbase.so",),
    "vendor/bin/hw/vendor.huawei.hardware.sensors@2.1-service": ("libbase.so",),
    "vendor/bin/hw/wpa_supplicant_ho4": ("libcrypto.so", "libssl.so"),
}
VNDK30_WHOLE = ("android.hardware.input.classifier@1.0.so", "android.hardware.light@2.0.so",
                "android.hardware.light-V1-ndk_platform.so", "android.hardware.power-V1-ndk_platform.so",
                "android.hardware.vibrator@1.0.so", "android.hardware.input.common@1.0.so")
root, prop = sys.argv[1:3]
vndk30 = os.environ.get("VNDK30_DIR", f"{root}/prebuilts/vndk/v30")
for arch, lib in (("arch-arm64-armv8-a", "lib64"), ("arch-arm-armv8-a", "lib")):
    src, = glob.glob(f"{vndk30}/arm64/{arch}/shared/vndk-*/libjsoncpp.so")
    open(f"{prop}/vendor/{lib}/libjsonv30.so", "wb").write(open(src, "rb").read())
    src, = glob.glob(f"{vndk30}/arm64/{arch}/shared/vndk-*/libtinyxml2.so")
    open(f"{prop}/vendor/{lib}/libtinyxv30.so", "wb").write(open(src, "rb").read())
    for name in VNDK30_WHOLE:
        src, = glob.glob(f"{vndk30}/arm64/{arch}/shared/vndk-*/{name}")
        open(f"{prop}/vendor/{lib}/{name}", "wb").write(open(src, "rb").read())
    for name, new_name in VNDK30.items():
        src, = glob.glob(f"{vndk30}/arm64/{arch}/shared/vndk-*/{name}")
        lib_data = open(src, "rb").read()
        for a, b in VNDK30.items():     # the SONAME, and libcrypto in libssl
            assert lib_data.count(a.encode() + b"\0") <= 1, src
            lib_data = lib_data.replace(a.encode() + b"\0", b.encode() + b"\0")
        assert new_name.encode() + b"\0" in lib_data, src
        open(f"{prop}/vendor/{lib}/{new_name}", "wb").write(lib_data)
for f, names in VNDK30_USERS.items():
    path = os.path.join(prop, f)
    data = new = open(path, "rb").read()
    for a in names:
        b = VNDK30[a]
        assert new.count(a.encode() + b"\0") + new.count(b.encode() + b"\0") == 1, (f, a)
        new = new.replace(a.encode() + b"\0", b.encode() + b"\0")
    if new != data:
        with open(path, "r+b") as out:
            out.write(new)
        print("patched:", f)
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
for f, (off, old, new) in FUNCTIONS.items():
    with open(os.path.join(prop, f), "r+b") as h:
        h.seek(off)
        cur = h.read(len(new))
        if cur != new:
            assert hashlib.sha256(cur).hexdigest() == old, f
            h.seek(off)
            h.write(new)
            print("patched function:", f)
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
# The Bluetooth stack encodes the music itself (persist.bluetooth.a2dp_offload.disabled), but this
# policy sends it to the encoder of the audio DSP, which has no session, and the speakers go on
# playing. Use the "bluetooth" module of the policy that stock reads.
text = open(policy).read()
if '<module name="bluetooth"' not in text:
    stock = open(os.path.join(prop, "vendor/etc/audio/audio_policy_configuration.xml")).read()
    module, = re.findall(r'        <module name="bluetooth".*?</module>\n', stock, re.S)
    text, ports = re.subn(r' *<devicePort tagName="BT A2DP (?:Out|Headphones|Speaker)".*?'
                          r'</devicePort>\n', "", text, flags=re.S)
    text, routes = re.subn(r' *<route type="mix" sink="BT A2DP (?:Out|Headphones|Speaker)".*?/>\n',
                           "", text, flags=re.S)
    anchor = "        <!-- Usb Audio HAL -->\n"
    assert (ports, routes, text.count(anchor)) == (3, 3, 1), (ports, routes)
    text = text.replace(anchor, "        <!-- Bluetooth Audio HAL -->\n" + module + "\n" + anchor)
    with open(policy, "w") as out:
        out.write(text)
    print("patched: audio policy Bluetooth output")
# Libraries that vendor code can not load and that are named without being used. Point the DT_NEEDED
# entry at another library of the same file.
UNUSED = {
    "vendor/lib64/libhistenmobile7_0.so": (b"libaudioclient.so", b"liblog.so"),
    "vendor/lib64/libimedia_histen_7_0_armv8.so": (b"libstdc++.so", b"libm.so"),
}
for f, (unused, other) in UNUSED.items():
    path = os.path.join(prop, f)
    data = open(path, "rb").read()
    shoff, = struct.unpack_from("<Q", data, 40)
    shentsize, shnum = struct.unpack_from("<HH", data, 58)
    sections = [struct.unpack_from("<IIQQQQIIQQ", data, shoff + i * shentsize) for i in range(shnum)]
    dynamic, = [s for s in sections if s[1] == 6]
    strings = sections[dynamic[6]]
    needed = {}
    for at in range(dynamic[4], dynamic[4] + dynamic[5], 16):
        tag, value = struct.unpack_from("<QQ", data, at)
        if tag == 1:
            start = strings[4] + value
            needed[data[start:data.index(b"\0", start)]] = (at, value)
    if unused in needed:
        new = bytearray(data)
        struct.pack_into("<QQ", new, needed[unused][0], 1, needed[other][1])
        open(path, "wb").write(new)
        print("patched:", os.path.basename(f))
effects = os.path.join(prop, "vendor/etc/audio_effects.xml")
text = open(effects).read()
if "libdbyhisten.so" not in text:
    for anchor, add in (
        ("    </libraries>", '''        <library name="dby_histen" path="libdbyhisten.so"/>
'''),
        ("    </effects>", '''        <effect name="dby_histen" library="dby_histen" uuid="2b9d6e52-7c84-4d0e-8f3a-51c0d7e4b902"/>
'''),
    ):
        assert text.count(anchor) == 1, anchor
        text = text.replace(anchor, add + anchor)
    with open(effects, "w") as out:
        out.write(text)
    print("patched: audio effects")
# The Huawei build of wpa_supplicant has its own name, see proprietary-files.txt
for f in ("android.hardware.wifi.supplicant-service.rc", "hw/init.qcom.rc"):
    path = os.path.join(prop, "vendor/etc/init", f)
    text = open(path, newline="").read()
    new = re.sub(r"(/vendor/bin/hw/wpa_supplicant)(?= )", r"\1_ho4", text)
    assert "wpa_supplicant_ho4 " in new, f
    if new != text:
        with open(path, "w", newline="") as out:
            out.write(new)
        print("patched: wpa_supplicant in", f)
# init of Android 15 accepts one user only
path = os.path.join(prop, "vendor/etc/init/vendor.huawei.hardware.hwupdate@1.0-service.rc")
text = open(path, newline="").read()
if "user root system" in text:
    with open(path, "w", newline="") as out:
        out.write(text.replace("user root system", "user root"))
    print("patched: hwupdate service")
# vold of Android 17 crashes without a /metadata line. The device tree mounts it, so first_stage_mount and no formattable.
path = os.path.join(prop, "vendor/etc/fstab.qcom")
text = open(path, newline="").read()
if not re.search(r"(?m)^\S+\s+/metadata\s", text):
    new = re.sub(r"(?m)^(/dev/block/bootdevice/by-name/)userdata(\s+/data\s)",
                 r"\1metadata       /metadata          ext4     noatime,nosuid,nodev,discard     "
                 r"wait,check,first_stage_mount,wrappedkey\n\g<0>", text, count=1)
    assert new != text, path
    with open(path, "w", newline="") as out:
        out.write(new)
    print("patched: fstab.qcom")
