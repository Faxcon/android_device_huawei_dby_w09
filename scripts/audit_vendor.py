#!/usr/bin/env python3
#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

"""Pre-flash audit of a built vendor tree.

1. Every rc service must have an exec label with an init domain transition (init refuses it otherwise).
2. Every vendor/odm ELF must resolve its libraries and symbols the way the vendor linker namespace does.
usage: audit_vendor.py <PRODUCT_OUT> <llvm-readelf>
"""
import collections, functools, glob, os, re, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
P, RE = sys.argv[1:3]
VNDK = P + "/system/apex/com.android.vndk.current"
LL = set(open(glob.glob(VNDK + "/etc/llndk.libraries.*.txt")[0]).read().split())
LL |= {"ld-android.so", "libdl_android.so"}
# poweropt-service: not startable on stock HO4 either. true: services disabled by our zz_*.rc overrides.
LABEL_OK = {"/vendor/bin/poweropt-service", "/vendor/bin/true"}

def labels():
    svc = {}
    # init parses each directory in name order, so a later override wins
    for f in sorted(glob.glob(P + "/vendor/etc/init/**/*.rc", recursive=True)) + sorted(glob.glob(P + "/odm/etc/init/**/*.rc", recursive=True)):
        cur = None
        for l in open(f, errors="replace"):
            t = l.split()
            if not t or t[0][0] == "#": continue
            if t[0] == "service" and len(t) > 2: cur = t[1]; svc[cur] = [t[2], None]
            elif t[0] == "on": cur = None
            elif cur and t[0] == "seclabel": svc[cur][1] = t[1]
    se = [P + "/system/etc/selinux/plat", P + "/system/system_ext/etc/selinux/system_ext", P + "/vendor/etc/selinux/vendor"]
    rules = []
    for b in se:
        for l in open(b + "_file_contexts"):
            t = l.split()
            if len(t) >= 2 and l[0] != "#": rules.append((re.compile(t[0]), t[-1]))
    cil = "".join(open(b + "_sepolicy.cil").read() for b in se)
    trans = {re.sub(r"_\d+_0$", "", m) for m in re.findall(r"\(typetransition init(?:_\d+_0)? (\S+) process", cil)}
    types = set(re.findall(r"^\(type (\S+)\)", cil, re.M))
    bad = []
    for s, (p, sl) in sorted(svc.items()):
        if not p.startswith(("/vendor", "/odm")) or not os.path.exists(P + p) or p in LABEL_OK: continue
        lab = None
        for r, c in rules:
            if r.fullmatch(p): lab = c
        if sl:
            if sl.split(":")[2] not in types: bad.append(f"{s}: seclabel {sl} tanimsiz")
        elif not lab or lab.split(":")[2] not in trans: bad.append(f"{s}: {p} etiketi {lab}")
    return len(svc), bad

def dirs(b):
    l = "lib64" if b == 64 else "lib"
    return [f"{P}/odm/{l}", f"{P}/vendor/{l}", f"{P}/vendor/{l}/hw", f"{P}/vendor/{l}/egl", f"{P}/vendor/{l}/mediadrm",
            f"{P}/vendor/{l}/mediacas", f"{P}/vendor/{l}/camera", f"{P}/vendor/{l}/soundfx", f"{VNDK}/{l}"]

def sysdirs(b):
    l = "lib64" if b == 64 else "lib"
    return [f"{P}/system/{l}", f"{P}/system/{l}/bootstrap"] + sorted(glob.glob(f"{P}/system/apex/*/{l}")) + sorted(glob.glob(f"{P}/apex/*/{l}"))

@functools.lru_cache(None)
def info(f):
    h = open(f, "rb").read(20)
    if h[:4] != b"\x7fELF" or h[18] not in (40, 183): return None
    o = subprocess.run([RE, "-d", "--dyn-syms", "-W", f], capture_output=True, text=True).stdout
    need, und, de = [], set(), set()
    for l in o.splitlines():
        if "(NEEDED)" in l: need.append(l.split("[")[1].split("]")[0]); continue
        t = l.split()
        if len(t) >= 8 and t[0][-1] == ":" and t[0][:-1].isdigit():
            n = t[7].split("@")[0]
            if t[6] == "UND":
                if t[4] == "GLOBAL": und.add(n)
            elif t[4] in ("GLOBAL", "WEAK"): de.add(n)
    return 64 if h[4] == 2 else 32, need, und, de

@functools.lru_cache(None)
def find(n, b):
    for d in dirs(b) + (sysdirs(b) if n in LL else []):
        if os.path.exists(f"{d}/{n}"): return f"{d}/{n}"

def audit(f):
    b = info(f)[0]; seen = {f}; q = [f]; miss = []
    while q:
        c = q.pop(0)
        if c.startswith(P + "/system") or c.startswith(P + "/apex"):
            if not c.startswith(VNDK): continue          # LL-NDK libs load in their own namespace
        for n in info(c)[1]:
            p = find(n, b)
            if not p: miss.append((n, os.path.basename(c)))
            elif p not in seen: seen.add(p); q.append(p)
    have = set().union(*(info(s)[3] for s in seen))
    bad = [(os.path.basename(s), u) for s in seen if s.startswith((P + "/vendor/", P + "/odm/")) for u in sorted(info(s)[2] - have)]
    return miss, bad

def elfs(sub):
    r = []
    for d, _, ff in os.walk(P + sub):
        r += [f"{d}/{x}" for x in ff if not os.path.islink(f"{d}/{x}")]
    return r

def hwservice_labels():
    """hwservicemanager enforces policy even on the permissive bring-up kernel: a HAL left on
    default_android_hwservice can neither read its VINTF entry nor register."""
    import xml.etree.ElementTree as ET
    lab = {}
    for f in glob.glob(P + "/system/etc/selinux/*_hwservice_contexts") + glob.glob(P + "/system/*/etc/selinux/*_hwservice_contexts") + glob.glob(P + "/vendor/etc/selinux/*_hwservice_contexts"):
        for l in open(f):
            t = l.split()
            if len(t) >= 2 and l[0] != "#": lab[t[0]] = t[1]
    bad = set()
    for f in glob.glob(P + "/vendor/etc/vintf/manifest.xml") + glob.glob(P + "/vendor/etc/vintf/manifest/*.xml") + glob.glob(P + "/odm/etc/vintf/**/*.xml", recursive=True):
        for h in ET.parse(f).getroot().findall("hal"):
            if h.get("format", "hidl") != "hidl" or (h.findtext("transport") or "").strip() != "hwbinder": continue
            for i in h.findall("interface"):
                k = h.findtext("name") + "::" + i.findtext("name")
                if k not in lab: bad.add(k)
    return sorted(bad)

n, bad = labels()
print(f"ETIKET: {n} servis, sorunlu {len(bad)}")
for b in bad: print("  ETIKET", b)
hw = hwservice_labels()
print(f"HWSERVICE: etiketsiz HAL arayuzu {len(hw)}")
for b in hw: print("  HWSERVICE", b)
exe = elfs("/vendor/bin") + elfs("/odm/bin")
lib = [f for s in ("/vendor/lib", "/vendor/lib64", "/odm/lib", "/odm/lib64") for f in elfs(s) if ".so" in f]
with ThreadPoolExecutor(12) as e:
    list(e.map(info, exe + lib + [f"{VNDK}/{l}/{x}" for l in ("lib", "lib64") for x in os.listdir(f"{VNDK}/{l}") if x.endswith(".so")]))
rc = bool(bad) or any(h.startswith("vendor.huawei") for h in hw)
for kind, fs in (("PROGRAM", exe), ("KUTUPHANE", lib)):
    cnt = 0; fs = [f for f in fs if info(f)]
    for f in sorted(fs):
        m, u = audit(f)
        if m or u:
            cnt += 1; print("  " + kind, f[len(P):])
            for x in sorted({a for a, _ in m}): print("      eksik kutuphane", x, "<-", ",".join(sorted({c for a, c in m if a == x})[:3]))
            if not m:
                for x in u[:5]: print("      eksik sembol", *x)
    print(f"{kind}: {len(fs)} denetlendi, sorunlu {cnt}")
    if kind == "PROGRAM" and cnt: rc = True
sys.exit(rc)
