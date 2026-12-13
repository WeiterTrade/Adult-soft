#!/usr/bin/env python3
"""
Вшивает настройки (JSON с адресом сервера) в блок подписи APK, не ломая подпись v2/v3.
То же самое делает приложение (ApkPayload.kt), когда создаёт личный установщик.

  python3 scripts/apk_payload.py вход.apk выход.apk payload.json
  python3 scripts/apk_payload.py --read файл.apk
"""
import struct, sys

PAYLOAD_ID = 0x41415356
PADDING_ID = 0x42726577
MAGIC = b"APK Sig Block 42"


def layout(data: bytes):
    eocd = data.rfind(b"PK\x05\x06", max(0, len(data) - 65557))
    if eocd < 0:
        raise SystemExit("не ZIP/APK")
    cd = struct.unpack_from("<I", data, eocd + 16)[0]
    if data[cd - 16:cd] != MAGIC:
        raise SystemExit("APK не подписан схемой v2")
    size = struct.unpack_from("<Q", data, cd - 24)[0]
    start = cd - size - 8
    pairs, p, end = [], start + 8, cd - 24
    while p + 12 <= end:
        ln = struct.unpack_from("<Q", data, p)[0]
        pid = struct.unpack_from("<I", data, p + 8)[0]
        pairs.append((pid, data[p + 12:p + 8 + ln]))
        p += 8 + ln
    return eocd, cd, start, pairs


def write(src, dst, payload: bytes):
    data = open(src, "rb").read()
    eocd, cd, start, pairs = layout(data)
    had_pad = any(pid == PADDING_ID for pid, _ in pairs)
    pairs = [(pid, v) for pid, v in pairs if pid not in (PAYLOAD_ID, PADDING_ID)]
    pairs.append((PAYLOAD_ID, payload))
    psize = lambda: sum(12 + len(v) for _, v in pairs)
    if had_pad:
        total = 8 + psize() + 24
        pad = (4096 - total % 4096) % 4096
        if 0 < pad < 12:
            pad += 4096
        if pad:
            pairs.append((PADDING_ID, b"\0" * (pad - 12)))
    bsize = psize() + 24
    block = struct.pack("<Q", bsize) + b"".join(struct.pack("<QI", 4 + len(v), pid) + v for pid, v in pairs) \
        + struct.pack("<Q", bsize) + MAGIC
    new_cd = start + len(block)
    tail = bytearray(data[eocd:])
    struct.pack_into("<I", tail, 16, new_cd)
    open(dst, "wb").write(data[:start] + block + data[cd:eocd] + bytes(tail))


if __name__ == "__main__":
    if sys.argv[1] == "--read":
        d = open(sys.argv[2], "rb").read()
        print(next((v.decode() for pid, v in layout(d)[3] if pid == PAYLOAD_ID), ""))
    else:
        write(sys.argv[1], sys.argv[2], open(sys.argv[3], "rb").read().strip())
