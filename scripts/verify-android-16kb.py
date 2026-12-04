#!/usr/bin/env python3
"""Verify 16 KB ELF page-size alignment for all 64-bit native libraries inside an Android .aab or .apk.

Google Play enforces 16 KB (16384 byte / 2**14) PT_LOAD alignment for all 64-bit native
shared objects (`arm64-v8a` and `x86_64`) on apps targeting Android 15 (API 35) and higher.

This script inspects ELF64 program headers directly with the Python standard library
(zero Android NDK / `readelf` dependency).
"""
from __future__ import annotations

import argparse
import struct
import sys
import zipfile
from pathlib import Path

ELF_MAGIC = b"\x7fELF"
ELFCLASS64 = 2
ELFDATA2LSB = 1
PT_LOAD = 1
REQUIRED_ALIGN = 16384  # 16 KB (2**14)
TARGET_64BIT_ABIS = ("arm64-v8a", "x86_64")


def check_elf64_load_alignments(data: bytes) -> tuple[bool, list[int], str | None]:
    if len(data) < 64 or data[:4] != ELF_MAGIC:
        return False, [], "Not a valid ELF binary"
    ei_class = data[4]
    ei_data = data[5]
    if ei_class != ELFCLASS64:
        return True, [], None  # 32-bit ELF; exempt from 16 KB 64-bit requirement
    if ei_data != ELFDATA2LSB:
        return False, [], f"Unsupported ELF endianness: {ei_data}"

    e_phoff = struct.unpack_from("<Q", data, 32)[0]
    e_phentsize, e_phnum = struct.unpack_from("<HH", data, 54)
    if e_phentsize < 56 or e_phoff + e_phentsize * e_phnum > len(data):
        return False, [], "Truncated ELF64 program header table"

    load_aligns: list[int] = []
    for idx in range(e_phnum):
        offset = e_phoff + idx * e_phentsize
        # Elf64_Phdr: p_type(I), p_flags(I), p_offset(Q), p_vaddr(Q), p_paddr(Q),
        #             p_filesz(Q), p_memsz(Q), p_align(Q)
        p_type = struct.unpack_from("<I", data, offset)[0]
        if p_type == PT_LOAD:
            p_align = struct.unpack_from("<Q", data, offset + 48)[0]
            load_aligns.append(p_align)

    if not load_aligns:
        return False, [], "No PT_LOAD segments found"
    all_aligned = all(align >= REQUIRED_ALIGN and (align % REQUIRED_ALIGN == 0) for align in load_aligns)
    return all_aligned, load_aligns, None


def inspect_archive(archive_path: Path) -> int:
    if not archive_path.is_file():
        print(f"[FAIL] Archive not found: {archive_path}", file=sys.stderr)
        return 2

    checked = 0
    failures: list[str] = []

    with zipfile.ZipFile(archive_path, "r") as zf:
        for info in sorted(zf.infolist(), key=lambda i: i.filename):
            name = info.filename
            if not name.endswith(".so"):
                continue
            if not any(f"/{abi}/" in f"/{name}" for abi in TARGET_64BIT_ABIS):
                continue
            checked += 1
            raw = zf.read(info)
            ok, aligns, err = check_elf64_load_alignments(raw)
            align_desc = ", ".join(hex(a) for a in aligns) if aligns else "none"
            if ok:
                print(f"[OK]   16KB aligned ({align_desc}): {name}")
            else:
                reason = err or f"PT_LOAD p_align={align_desc} (< 0x4000)"
                msg = f"[FAIL] {name}: {reason}"
                print(msg, file=sys.stderr)
                failures.append(msg)

    if checked == 0:
        print(f"[OK]   {archive_path.name}: no 64-bit native .so libraries bundled (16KB compliant)")
        return 0
    if failures:
        print(
            f"[FAIL] {archive_path.name}: {len(failures)}/{checked} 64-bit libraries failed 16KB alignment",
            file=sys.stderr,
        )
        return 1
    print(f"[OK]   {archive_path.name}: all {checked}/{checked} 64-bit .so libraries are 16KB aligned")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Verify 16KB ELF alignment of 64-bit .so files in an AAB/APK.")
    parser.add_argument("archives", nargs="+", type=Path, help="Path(s) to .aab or .apk files")
    args = parser.parse_args()

    exit_code = 0
    for archive in args.archives:
        rc = inspect_archive(archive)
        if rc != 0:
            exit_code = rc
    return exit_code


if __name__ == "__main__":
    raise SystemExit(main())
