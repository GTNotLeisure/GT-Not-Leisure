"""Binary structure format shared by the Python tools. See src/script/README.md."""

from __future__ import annotations

import re
import struct
import zlib
from io import BytesIO
from pathlib import Path
from typing import BinaryIO


_MAX_LAYERS = 1 << 16
_MAX_ROWS = 1 << 24
_MAX_STRINGS = 1 << 22
_MAX_WIDTH = 1 << 20
_MAX_STRING_BYTES = 128 << 20
_RUNS = re.compile(rb" +|[^ ]+")


def _checked(value: int, maximum: int) -> int:
    if not 0 <= value <= maximum:
        raise ValueError(f"Invalid MBS size or reference {value} (maximum {maximum})")
    return value


def _write_int(body: bytearray, value: int) -> None:
    while value >= 128:
        body.append(128 | (value & 127))
        value >>= 7
    body.append(value)


def _write_string(body: bytearray, data: bytes) -> None:
    mirrored = data == data[::-1]
    _write_int(body, len(data) << 1 | mirrored)
    end = (len(data) + 1) // 2 if mirrored else len(data)
    for run in _RUNS.finditer(data, 0, end):
        space = data[run.start()] == 32
        _write_int(body, (run.end() - run.start()) << 1 | space)
        if not space:
            body.extend(run[0])


def write_mbs(path: Path, structure: list[list[str]]) -> None:
    body = bytearray()
    strings: dict[str, int] = {}
    layers: dict[tuple[str, ...], int] = {}
    remaining_rows = _MAX_ROWS
    remaining_bytes = _MAX_STRING_BYTES
    _write_int(body, _checked(len(structure), _MAX_LAYERS))
    for index, rows in enumerate(structure, 1):
        remaining_rows -= _checked(len(rows), remaining_rows)
        key = tuple(rows)
        reference = layers.get(key, 0)
        _write_int(body, reference)
        if reference:
            continue
        layers[key] = index
        _write_int(body, len(rows))
        for row in rows:
            symbol = strings.get(row, 0)
            _write_int(body, symbol)
            if not symbol:
                strings[row] = _checked(len(strings) + 1, _MAX_STRINGS)
                data = row.encode("utf-8")
                remaining_bytes -= _checked(len(data), min(remaining_bytes, _MAX_WIDTH))
                _write_string(body, data)
    path.write_bytes(b"MBS2" + zlib.compress(body))


def _take(stream: BinaryIO, count: int) -> bytes:
    data = stream.read(count)
    if len(data) != count:
        raise ValueError("Truncated MBS data")
    return data


def _read_int(stream: BinaryIO) -> int:
    value = 0
    for shift in range(0, 28, 7):
        byte = _take(stream, 1)[0]
        value |= (byte & 127) << shift
        if byte < 128:
            return value
    raise ValueError("Oversized MBS integer")


def _read_string(stream: BinaryIO, width: int, mirrored: bool) -> str:
    data = bytearray()
    limit = (width + 1) // 2 if mirrored else width
    while len(data) < limit:
        token = _read_int(stream)
        size = _checked(token >> 1, limit - len(data))
        if not size:
            raise ValueError("Empty MBS run")
        data.extend(b" " * size if token & 1 else _take(stream, size))
    if mirrored:
        data.extend(data[:width // 2][::-1])
    return data.decode("utf-8")


def _read_layers(stream: BinaryIO) -> list[list[str]]:
    layers: list[list[str]] = []
    strings: list[str] = []
    remaining_rows = _MAX_ROWS
    remaining_bytes = _MAX_STRING_BYTES
    for _ in range(_checked(_read_int(stream), _MAX_LAYERS)):
        reference = _checked(_read_int(stream), len(layers))
        if reference:
            previous = layers[reference - 1]
            remaining_rows -= _checked(len(previous), remaining_rows)
            layers.append(previous.copy())
            continue
        count = _checked(_read_int(stream), remaining_rows)
        remaining_rows -= count
        rows = []
        for _ in range(count):
            symbol = _checked(_read_int(stream), len(strings))
            if symbol:
                rows.append(strings[symbol - 1])
            else:
                _checked(len(strings) + 1, _MAX_STRINGS)
                header = _read_int(stream)
                width = _checked(header >> 1, min(remaining_bytes, _MAX_WIDTH))
                remaining_bytes -= width
                row = _read_string(stream, width, bool(header & 1))
                strings.append(row)
                rows.append(row)
        layers.append(rows)
    if stream.read(1):
        raise ValueError("Trailing MBS data")
    return layers


def _read_legacy(stream: BinaryIO) -> list[list[str]]:
    def number(maximum: int) -> int:
        return _checked(struct.unpack(">i", _take(stream, 4))[0], maximum)

    strings = []
    remaining_bytes = _MAX_STRING_BYTES
    for _ in range(number(_MAX_STRINGS)):
        width = number(min(remaining_bytes, _MAX_WIDTH))
        remaining_bytes -= width
        strings.append(_take(stream, width).decode("utf-8"))
    layers = []
    remaining_rows = _MAX_ROWS
    for _ in range(number(_MAX_LAYERS)):
        count = number(remaining_rows)
        remaining_rows -= count
        layers.append([strings[number(len(strings) - 1)] for _ in range(count)])
    return layers


def read_mbs(path: Path) -> list[list[str]]:
    with path.open("rb") as stream:
        magic = _take(stream, 4)
        if magic == b"MBS1":
            return _read_legacy(stream)
        if magic != b"MBS2":
            raise ValueError(f"Unknown MBS header in {path}")
        inflater = zlib.decompressobj()
        body = inflater.decompress(stream.read(), 512 << 20)
        if not inflater.eof or inflater.unused_data:
            raise ValueError(f"Invalid or oversized MBS stream in {path}")
        return _read_layers(BytesIO(body))
