#!/usr/bin/env python3
"""Point HO4 blobs at library versions that no longer exist under their original names.

libjsoncpp:      VNDK 32 dropped Json::Value::operator=(Value) and Value(long long); ship the VNDK 30 build.
libprotobuf-cpp: the unsuffixed stock HO4 build clashes with an AOSP module (which has an older ABI).
libwifi-hal:     HO4 wifi@1.3-service (serves IWifi and starts the built-in driver through
                 /proc/wifi_built_in) needs the Huawei build; the name clashes with the AOSP module.
camera.postproc: asks for 4 HIDL threads after the provider started 6; VNDK 32 aborts on shrinking.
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
