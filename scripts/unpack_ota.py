#!/usr/bin/env python3
#
# Copyright (C) 2026 Faxcon
#
# SPDX-License-Identifier: Apache-2.0
#

"""Unpack super.img (raw), BOOT.img, DTBO.img and the recovery images from a Huawei full OTA (update_full_base.zip).

UPDATE.APP is a list of records: header (its length differs per record), data, padding to 4 bytes.
The size field has 32 bits, so super comes as several sparse images. Each of them describes the whole
partition and leaves the parts of the others out: write them over each other, not one after the other.
usage: unpack_ota.py <update_full_base.zip> <output dir>
"""
import os, struct, sys, zipfile
MAGIC = b"\x55\xaa\x5a\xa5"
BUF = 4 << 20
WANTED = ("BOOT", "DTBO", "RECOVERY", "RECOVERY_VBMETA")


class Limited:
    """Forward-only view of the next `size` bytes of a stream."""
    def __init__(self, stream, size):
        self.stream, self.left = stream, size

    def read(self, size):
        if size > self.left:
            sys.exit("Error: a record of UPDATE.APP ends too early")
        data = b""
        while len(data) < size:
            part = self.stream.read(size - len(data))
            if not part:
                sys.exit("Error: UPDATE.APP ends too early")
            data += part
        self.left -= size
        return data

    def pieces(self, size):
        while size:
            data = self.read(min(size, BUF))
            size -= len(data)
            yield data


def write_sparse(src, out):
    magic, major, _, header, chunk_header, block, blocks, chunks, _ = struct.unpack("<IHHHHIIII", src.read(28))
    if magic != 0xED26FF3A or major != 1:
        sys.exit("Error: SUPER is not a sparse image")
    src.read(header - 28)
    pos = written = 0
    for _ in range(chunks):
        kind, _, count, total = struct.unpack("<HHII", src.read(12))
        src.read(chunk_header - 12)
        body, size = total - chunk_header, count * block
        out.seek(pos)
        if kind == 0xCAC1:                                     # raw
            if body != size:
                sys.exit("Error: bad raw chunk")
            for data in src.pieces(body):
                out.write(data)
            written += size
        elif kind == 0xCAC2:                                   # fill
            data = src.read(body) * (block // 4)
            for _ in range(count):
                out.write(data)
            written += size
        else:                                                  # don't care, CRC
            src.read(body)
        pos += size
    if pos != blocks * block:
        sys.exit("Error: chunks do not add up to the image size")
    return pos, written


def main():
    ota, target = sys.argv[1:3]
    supers, found = set(), set()
    with zipfile.ZipFile(ota) as z, z.open("UPDATE.APP") as app, open(os.path.join(target, "super.img"), "wb") as out:
        rest = Limited(app, z.getinfo("UPDATE.APP").file_size)
        rest.read(92)
        while rest.left >= 98:
            head = rest.read(98)
            if head[:4] != MAGIC:
                sys.exit("Error: no record header where one was expected")
            length, = struct.unpack_from("<I", head, 4)
            size, = struct.unpack_from("<I", head, 24)
            name = head[60:76].split(b"\0")[0].decode()
            rest.read(length - 98)
            print(f"{name:16} {size:>12}", flush=True)
            before = rest.left
            if name == "SUPER":
                body = Limited(rest, size)
                full, written = write_sparse(body, out)
                for _ in body.pieces(body.left):
                    pass
                supers.add(full)
                print(f"  -> {written} of {full} bytes", flush=True)
            elif name in WANTED:
                with open(os.path.join(target, name + ".img"), "wb") as image:
                    for data in rest.pieces(size):
                        image.write(data)
                found.add(name)
            else:
                for _ in rest.pieces(size):
                    pass
            assert before - rest.left == size
            rest.read(min(-(length + size) % 4, rest.left))
        rest.read(rest.left)
        if app.read(1):                                        # reaching the end makes zipfile check the CRC
            sys.exit("Error: data after the end of UPDATE.APP")
        if len(supers) != 1:
            sys.exit(f"Error: expected SUPER images of one size, found {sorted(supers)}")
        out.truncate(supers.pop())
    if found != set(WANTED):
        sys.exit(f"Error: only found {sorted(found)}")


main()
