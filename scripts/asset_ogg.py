#!/usr/bin/env python3
"""Ogg containerのdeterministic化に使う小さな部品。"""
from __future__ import annotations

from pathlib import Path

OGG_POLYNOMIAL = 0x04C11DB7


def _crc_table() -> list[int]:
    table: list[int] = []
    for index in range(256):
        value = index << 24
        for _ in range(8):
            if value & 0x80000000:
                value = ((value << 1) ^ OGG_POLYNOMIAL) & 0xFFFFFFFF
            else:
                value = (value << 1) & 0xFFFFFFFF
        table.append(value)
    return table


CRC_TABLE = _crc_table()


def ogg_crc32(data: bytes | bytearray) -> int:
    """Ogg pageが使うMSB-first CRC32を返す。"""
    crc = 0
    for byte in data:
        crc = ((crc << 8) & 0xFFFFFFFF) ^ CRC_TABLE[((crc >> 24) ^ byte) & 0xFF]
    return crc


def page_bounds(data: bytes | bytearray, offset: int) -> tuple[int, int]:
    if offset + 27 > len(data) or data[offset : offset + 4] != b"OggS":
        raise ValueError(f"Ogg page magicがありません: byte {offset}")
    if data[offset + 4] != 0:
        raise ValueError(f"Ogg versionが0ではありません: byte {offset}")
    segment_count = data[offset + 26]
    header_end = offset + 27 + segment_count
    if header_end > len(data):
        raise ValueError(f"Ogg segment tableが途中で切れています: byte {offset}")
    body_size = sum(data[offset + 27 : header_end])
    page_end = header_end + body_size
    if page_end > len(data):
        raise ValueError(f"Ogg page bodyが途中で切れています: byte {offset}")
    return header_end, page_end


def validate_ogg_bytes(data: bytes | bytearray, expected_serial: int | None = None) -> None:
    """Ogg page構造・CRC・必要ならserialを検査する。"""
    offset = 0
    pages = 0
    while offset < len(data):
        _, page_end = page_bounds(data, offset)
        page = bytes(data[offset:page_end])
        without_crc = bytearray(page)
        without_crc[22:26] = b"\0" * 4
        expected_crc = int.from_bytes(page[22:26], "little")
        if ogg_crc32(without_crc) != expected_crc:
            raise ValueError(f"Ogg page CRCが不正です: byte {offset}")
        if expected_serial is not None and int.from_bytes(page[14:18], "little") != expected_serial:
            raise ValueError(f"Ogg serialが期待値{expected_serial}ではありません: byte {offset}")
        offset = page_end
        pages += 1
    if pages == 0:
        raise ValueError("Ogg pageがありません")


def normalize_ogg_bytes(data: bytes, serial: int = 1) -> bytes:
    """全pageのbitstream serialを固定し、CRCを正しく計算し直す。"""
    if not 0 <= serial <= 0xFFFFFFFF:
        raise ValueError("serialは0..0xffffffffである必要があります")
    normalized = bytearray(data)
    validate_ogg_bytes(normalized)
    offset = 0
    pages = 0
    while offset < len(normalized):
        _, page_end = page_bounds(normalized, offset)
        normalized[offset + 14 : offset + 18] = serial.to_bytes(4, "little")
        normalized[offset + 22 : offset + 26] = b"\0" * 4
        crc = ogg_crc32(normalized[offset:page_end])
        normalized[offset + 22 : offset + 26] = crc.to_bytes(4, "little")
        offset = page_end
        pages += 1
    if pages == 0:
        raise ValueError("Ogg pageがありません")
    return bytes(normalized)


def normalize_ogg_file(path: Path, serial: int = 1) -> None:
    path.write_bytes(normalize_ogg_bytes(path.read_bytes(), serial))
