#!/usr/bin/env python3
#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

"""Make prebuilt/dtbo.img, the stock dtbo image with more refresh rates for the 110_20d panel.

The result is the same as the change of huawei-lcd.dtsi in the kernel, branch lineage-24.0-4.19.325-experimentation-12hz.
It only works with that kernel: an older one sends the command of 60 Hz for a rate it does not know, then the
picture moves or touch stops. releasetools.py checks this.

The panel scans the touch sensor in steps of 8.33 ms. Page 2A of its registers has four sets of timings and
register 23 selects one: 0C is that of 60 Hz, 0D of 120 Hz, 0E of 30 Hz. The other rates borrow a set, so every
rate writes all values it needs: touch scans per frame - 1 and the vertical front porch.

The partition size and stock signature area stay fixed. The 15 and 12 Hz entries require the overlay to grow into
zero padding before the stock signature. All other FDTs are preserved byte-for-byte.
usage: make_dtbo.py <prebuilt/recovery_dtbo> <prebuilt/dtbo.img>
"""
import hashlib
import struct
import sys

STOCK_SHA256 = "51a5d7b81bc149765c1b4038e9aba5917392cd7370e029ea9f1b2933a8970c0c"
RESULT_SHA256 = "610e843bca225460d538cf478e43fe7af6893d9bf3ba352eb69af23076af5c62"
ENTRY = 2  # the overlay of DBY-W09
PANEL = b"lcd_kit_debussy_110_20d_10p9_qcom"
UNUSED = (b"lcd-kit,fps-60-cmd", b"lcd-kit,fps-90-cmd", b"lcd-kit,fps-120-cmd")
# The display HAL uses the positions of 60 and 120, so new rates come last
RATES = (60, 120, 30, 48, 72, 24, 90, 96, 15, 12)
FDT_BEGIN_NODE, FDT_END_NODE, FDT_PROP = 1, 2, 3


def write(register, value, last=0):
    """One DSI packet: long write of a register."""
    return bytes((0x39, last, 0, 0, 0, 0, 2, register, value))


def command(*registers):
    page = write(0xFF, 0x2A) + write(0xFB, 0x01)
    return page + b"".join(write(*r) for r in registers) + write(0xFF, 0x10, 1)


def set_of_60(scans, porch):
    return command((0x24, scans - 1), (0x25, 0x49), (0x2B, porch >> 8), (0x2D, porch & 0xFF), (0x23, 0x0C))


def set_of_30(scans, porch):
    return command((0x38, scans - 1), (0x39, 0x49), (0x41, porch >> 8), (0x42, porch & 0xFF), (0x23, 0x0E))


STOCK = {30: command((0x23, 0x0E)), 60: command((0x23, 0x0C)), 120: command((0x23, 0x0D))}
CHANGED = {30: set_of_30(4, 0x213B), 60: set_of_60(2, 0x0B25), 120: STOCK[120]}
ADDED = {
    48: set_of_30(3, 0x10AB),
    72: set_of_60(1, 0x0777),
    24: set_of_30(5, 0x2C46),
    90: set_of_60(1, 0x03C8),
    96: set_of_60(1, 0x02DD),
    15: set_of_30(8, 0x4D67),
    12: set_of_30(10, 0x637D),
}


def pad(data):
    return data + bytes(-len(data) % 4)


def prop(name_offset, value):
    return struct.pack(">3I", FDT_PROP, len(value), name_offset) + pad(value)


def change_overlay(fdt):
    header = list(struct.unpack_from(">10I", fdt))
    struct_start, strings_start, strings_size, struct_size = header[2], header[3], header[8], header[9]
    assert struct_start + struct_size == strings_start and strings_start + strings_size == len(fdt)
    strings = fdt[strings_start:]

    def name_of(offset):
        return strings[offset:strings.index(b"\0", offset)]

    # The names of 24 Hz take the place of the unused names, the others go to the end
    old = b"\0".join(UNUSED) + b"\0"
    new = b"qcom,mdss-dsi-to-24-cmds\0qcom,mdss-dsi-to-24-cmds-status\0"
    assert strings.count(old) == 1 and len(new) <= len(old)
    place = strings.index(old)
    strings_out = strings.replace(old, new.ljust(len(old), b"\0"))
    offsets = {24: (place, place + new.index(b"\0") + 1)}
    for rate in ADDED:
        if rate not in offsets:
            names = [b"qcom,mdss-dsi-to-%d-cmds\0" % rate, b"qcom,mdss-dsi-to-%d-cmds-status\0" % rate]
            offsets[rate] = (len(strings_out), len(strings_out) + len(names[0]))
            strings_out += b"".join(names)
    strings_out = pad(strings_out)

    out, path, changes, pos, end = bytearray(), [], 0, struct_start, struct_start + struct_size
    while pos < end:
        token, = struct.unpack_from(">I", fdt, pos)
        following = pos + 4
        if token == FDT_BEGIN_NODE:
            name = fdt[following:fdt.index(b"\0", following)]
            path.append(name)
            following += len(pad(name + b"\0"))
        elif token == FDT_END_NODE:
            path.pop()
        elif token == FDT_PROP:
            size, name_offset = struct.unpack_from(">2I", fdt, following)
            value, name = fdt[following + 8:following + 8 + size], name_of(name_offset)
            following += 8 + len(pad(value))
            if name in UNUSED:
                pos = following
                continue
            if PANEL in path:
                if name == b"qcom,dsi-supported-dfps-list":
                    assert value == struct.pack(">2I", 60, 120)
                    value = struct.pack(">%dI" % len(RATES), *RATES)
                    changes += 1
                for rate, stock in STOCK.items():
                    if name == b"qcom,mdss-dsi-to-%d-cmds" % rate:
                        assert value == stock
                        value = CHANGED[rate]
                        changes += 1
            out += prop(name_offset, value)
            if PANEL in path and name == b"qcom,mdss-dsi-to-120-cmds-status":
                for rate, data in ADDED.items():
                    out += prop(offsets[rate][0], data) + prop(offsets[rate][1], b"dsi_hs_mode\0")
                changes += 1
            pos = following
            continue
        out += fdt[pos:following]
        pos = following
    assert changes == 5, changes

    room = struct_size + strings_size - len(out) - len(strings_out)
    strings_out += bytes(max(room, 0))
    header[0] = 0xD00DFEED
    header[1] = struct_start + len(out) + len(strings_out)
    header[3], header[8], header[9] = struct_start + len(out), len(strings_out), len(out)
    return struct.pack(">10I", *header) + fdt[40:struct_start] + bytes(out) + strings_out


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    with open(sys.argv[1], "rb") as f:
        image = f.read()
    if hashlib.sha256(image).hexdigest() != STOCK_SHA256:
        sys.exit("%s is not the stock dtbo image" % sys.argv[1])
    size, offset = struct.unpack_from(">2I", image, 32 + ENTRY * 32)
    overlay = change_overlay(image[offset:offset + size])
    # Keep all other FDT blobs identical, moving only their table offsets if necessary.
    magic, total, hdr_size, entry_size, count, table, page, version = struct.unpack_from(">8I", image)
    assert (magic, hdr_size, entry_size, count, table, page, version) == (0xD7B7AB1E, 32, 32, 9, 32, 4096, 0)
    growth = len(overlay) - size
    assert growth >= 0 and growth % 4 == 0
    # Never move or overwrite a nonzero stock signature/padding byte.
    assert image[total:total + growth] == bytes(growth)
    assert (total + growth + page - 1) // page == (total + page - 1) // page
    original = image
    image = bytearray(image[:offset] + overlay + image[offset + size:total] + image[total + growth:])
    struct.pack_into(">I", image, 4, total + growth)
    struct.pack_into(">I", image, table + ENTRY * entry_size, len(overlay))
    for i in range(ENTRY + 1, count):
        entry = table + i * entry_size
        old_size, old_offset = struct.unpack_from(">2I", original, entry)
        struct.pack_into(">I", image, entry + 4, old_offset + growth)
        assert image[old_offset + growth:old_offset + growth + old_size] == original[old_offset:old_offset + old_size]
    assert len(image) == len(original)
    assert image[total + growth:] == original[total + growth:]
    if hashlib.sha256(image).hexdigest() != RESULT_SHA256:
        sys.exit("The result is not the tested image")
    with open(sys.argv[2], "xb") as f:
        f.write(image)


if __name__ == "__main__":
    main()
