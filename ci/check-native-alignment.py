#!/usr/bin/python3 -I
"""Checks that the 64-bit native libraries in an Android bundle suit phones with 16 KB pages.

usage: python3 -I ci/check-native-alignment.py <file>

Google Play refuses an app whose 64-bit native libraries have a LOAD segment aligned below 16 KB,
because such a library cannot load on a phone whose memory pages are 16 KB. The file is read as a
zip, as a bundle, an APK and an AAR are, and every entry in it whose name ends in .so as an ELF
file. Play asks it of 64-bit libraries alone, so 32-bit ones are left out. ci/local-check.sh runs
it on the release bundle that it builds, and ci/android-bundle.sh on the one for play.yml.

Exit codes: 0 when every 64-bit library is aligned to 16 KB or more, 1 when one is not, when the
file holds none or when it cannot be read, 2 on a wrong call.
"""

import struct
import sys
import zipfile

PAGE = 16 * 1024
PT_LOAD = 1


def load_alignments(name, elf):
    """The alignment of each LOAD segment of a 64-bit ELF file, or None for a 32-bit one."""
    if len(elf) < 64 or elf[:4] != b"\x7fELF":
        raise ValueError(f"{name} is no ELF file")
    if elf[4] == 1:
        return None
    if elf[4] != 2 or elf[5] not in (1, 2):
        raise ValueError(f"{name} has an ELF class or byte order that this does not know")
    order = "<" if elf[5] == 1 else ">"
    (offset,) = struct.unpack_from(order + "Q", elf, 0x20)
    size, count = struct.unpack_from(order + "HH", elf, 0x36)
    # 0xFFFF would put the count elsewhere, which no library of a phone needs.
    if size < 56 or count == 0xFFFF or offset + count * size > len(elf):
        raise ValueError(f"{name} has program headers that this cannot read")
    alignments = []
    for index in range(count):
        start = offset + index * size
        (kind,) = struct.unpack_from(order + "I", elf, start)
        if kind == PT_LOAD:
            alignments.append(struct.unpack_from(order + "Q", elf, start + 48)[0])
    return alignments


def main(path):
    checked = 0
    aligned = True
    try:
        with zipfile.ZipFile(path) as archive:
            for entry in archive.infolist():
                if not entry.filename.endswith(".so"):
                    continue
                alignments = load_alignments(entry.filename, archive.read(entry))
                if alignments is None:
                    continue
                checked += 1
                if alignments and min(alignments) >= PAGE:
                    print(f"{entry.filename}: 16 KB aligned")
                elif not alignments:
                    print(f"{entry.filename}: no LOAD segment, so it cannot be loaded")
                    aligned = False
                else:
                    lowest = min(alignments)
                    print(f"{entry.filename}: a LOAD segment aligned to {lowest} bytes, below 16 KB")
                    aligned = False
    except (OSError, ValueError, zipfile.BadZipFile) as error:
        print(f"{path} cannot be checked: {error}", file=sys.stderr)
        return 1
    if checked == 0:
        print(f"{path} holds no 64-bit native library", file=sys.stderr)
        return 1
    return 0 if aligned else 1


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("usage: python3 -I ci/check-native-alignment.py <file>", file=sys.stderr)
        sys.exit(2)
    sys.exit(main(sys.argv[1]))
