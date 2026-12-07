#!/usr/bin/env python3
"""Build the offline IPv6 country asset used by the peer list.

Input : a DB-IP "IP to Country Lite" CSV (start_ip,end_ip,CC), IPv4 rows are
        skipped, one IP range per line.
Output: app/src/main/assets/ipv6_country.bin

The app never calls an external GeoIP service. IPv6 addresses are held at the
/64 boundary - the top 64 bits of the address, one 64-bit "block" - which is
the granularity the peer list needs: a peer's country is a property of the
allocation its address sits in, not of the host. Blocks are stored as one
contiguous, sorted partition of the whole 64-bit block space, so a lookup is an
exact binary search with no end pointer to keep.

File layout:

    "PCG6"                      4 bytes  magic
    country count               uint16   little endian
    "AU" "CN" ...               2 bytes per country; index n means position n-1
    blocks                      varint(start block delta) + uint8(country index)

Index 0 means "unknown", so unallocated space is just another record. A record
ends where the next one starts, and the last one runs to block
0xFFFFFFFFFFFFFFFF.

Free IP to Country Lite data by DB-IP (https://db-ip.com), CC BY 4.0.

Usage:
    python3 tools/build-geoip-ipv6-asset.py dbip-country-lite-2026-12.csv
"""

from __future__ import annotations

import gzip
import ipaddress
import struct
import sys
from pathlib import Path

LAST_BLOCK = 0xFFFFFFFFFFFFFFFF


def varint(value: int) -> bytes:
    out = bytearray()
    while True:
        chunk = value & 0x7F
        value >>= 7
        if value:
            out.append(chunk | 0x80)
        else:
            out.append(chunk)
            return bytes(out)


def main() -> int:
    if len(sys.argv) != 2:
        print(__doc__)
        return 2
    source = Path(sys.argv[1])
    target = Path(__file__).resolve().parent.parent / "app/src/main/assets/ipv6_country.bin"

    ranges: list[tuple[int, int, str]] = []
    with source.open("r", encoding="utf-8") as handle:
        for number, line in enumerate(handle, start=1):
            line = line.strip()
            if not line:
                continue
            parts = line.split(",")
            if len(parts) != 3:
                raise SystemExit(f"{source}:{number}: unexpected line {line!r}")
            start_raw, end_raw, country = parts
            if ":" not in start_raw:
                continue
            start = int(ipaddress.IPv6Address(start_raw)) >> 64
            end = int(ipaddress.IPv6Address(end_raw)) >> 64
            if end < start:
                raise SystemExit(f"{source}:{number}: range reversed")
            if len(country) != 2 or country == "ZZ":
                # "ZZ" is the source's "not a country" marker: unallocated,
                # private and link-local space. It becomes an unknown record.
                continue
            ranges.append((start, end, country))
    ranges.sort()

    # One contiguous partition of the 64-bit block space, gaps marked unknown.
    partition: list[tuple[int, str]] = []
    cursor = 0
    for start, end, country in ranges:
        if start < cursor:
            # Overlapping rows in the source: keep the first allocation.
            start = cursor
            if end < start:
                continue
        if start > cursor:
            partition.append((cursor, ""))
        partition.append((start, country))
        cursor = end + 1
    if cursor <= LAST_BLOCK:
        partition.append((cursor, ""))

    countries = sorted({code for _, code in partition if code})
    index_of = {code: position + 1 for position, code in enumerate(countries)}

    payload = bytearray()
    payload += b"PCG6"
    payload += struct.pack("<H", len(countries))
    for code in countries:
        payload += code.encode("ascii")
    previous = 0
    for start, code in partition:
        payload += varint(start - previous)
        payload.append(index_of.get(code, 0))
        previous = start

    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(bytes(payload))

    starts = [start for start, _ in partition]

    def lookup(address: str) -> str:
        block = int(ipaddress.IPv6Address(address)) >> 64
        low, high = 0, len(starts) - 1
        while low < high:
            middle = (low + high + 1) // 2
            if starts[middle] <= block:
                low = middle
            else:
                high = middle - 1
        return partition[low][1] or "--"

    print(f"countries: {len(countries)}")
    print(f"blocks: {len(partition)}")
    print(f"payload: {len(payload)} bytes (about {len(gzip.compress(bytes(payload), 9))} bytes inside the APK)")
    print(f"written: {target}")
    for probe in (
        "2a00:1f:6e80:da01:f410:9d1:96da:6995",
        "2a00:1f00::1",
        "2a00:400::1",
        "2001:4860:4860::8888",
        "2606:4700:4700::1111",
        "2400:2411::1",
        "2a02:26f0:117::1",
        "::1",
        "fe80::1",
    ):
        print(f"  {probe:42} -> {lookup(probe)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
