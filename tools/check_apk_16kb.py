"""Check 64-bit APK native LOAD segments and ZIP offsets for 16 KB compatibility.

Usage: python tools/check_apk_16kb.py app/build/outputs/apk/debug/app-debug.apk
This checks static alignment; a 16 KB device is still required for runtime testing.
"""

import argparse
import struct
import zipfile
from pathlib import Path

PAGE_SIZE = 16384
ABIS = {"arm64-v8a", "x86_64"}


def check_apk(path: Path) -> bool:
    failures = []
    checked = 0
    with zipfile.ZipFile(path) as archive, path.open("rb") as raw:
        for entry in archive.infolist():
            parts = entry.filename.split("/")
            if len(parts) != 3 or parts[0] != "lib" or parts[1] not in ABIS or not parts[2].endswith(".so"):
                continue
            checked += 1
            data = archive.read(entry)
            if data[:6] != b"\x7fELF\x02\x01":
                failures.append(f"{entry.filename}: expected little-endian ELF64")
                continue
            offset = struct.unpack_from("<Q", data, 32)[0]
            size, count = struct.unpack_from("<HH", data, 54)
            loads = []
            for index in range(count):
                header = offset + index * size
                kind, _, file_offset, address, _, _, _, alignment = struct.unpack_from("<IIQQQQQQ", data, header)
                if kind == 1:  # PT_LOAD
                    loads.append(alignment)
                    if alignment < PAGE_SIZE or alignment % PAGE_SIZE or (address - file_offset) % PAGE_SIZE:
                        failures.append(f"{entry.filename}: LOAD {index} is not 16 KB aligned (p_align={alignment})")
            if not loads:
                failures.append(f"{entry.filename}: no LOAD segments")
            zip_status = "compressed"
            if entry.compress_type == zipfile.ZIP_STORED:
                raw.seek(entry.header_offset + 26)
                name_size, extra_size = struct.unpack("<HH", raw.read(4))
                data_offset = entry.header_offset + 30 + name_size + extra_size
                zip_status = str(data_offset % PAGE_SIZE)
                if data_offset % PAGE_SIZE:
                    failures.append(f"{entry.filename}: ZIP data offset is not 16 KB aligned")
            print(f"{entry.filename}: LOAD alignments={loads}; ZIP offset remainder={zip_status}")
    for failure in failures:
        print(f"FAIL: {failure}")
    print(f"{'FAIL' if failures else 'PASS'}: {checked} 64-bit libraries, {len(failures)} alignment failures")
    return not failures


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    args = parser.parse_args()
    raise SystemExit(0 if check_apk(args.apk) else 1)
