#!/usr/bin/env python3
"""Validate the repository extension store (store/) used by MultiVPN.

Every extension listed in store/index.json must point to an existing JSON file
inside store/, and every extension file must contain the fields the Android
app needs to download and install a core binary.
"""
from __future__ import annotations

import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
STORE = ROOT / "store"

REQUIRED_FIELDS = ("id", "name", "downloadUrl", "fileName", "binaryName")
VALID_FORMATS = {"tar.gz", "zip", "gz"}


def fail(message: str) -> None:
    print(f"ERROR: {message}", file=sys.stderr)
    sys.exit(1)


def main() -> None:
    index_path = STORE / "index.json"
    if not index_path.exists():
        fail("store/index.json is missing")
    try:
        index = json.loads(index_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as e:
        fail(f"store/index.json is not valid JSON: {e}")

    entries = index.get("extensions")
    if not isinstance(entries, list) or not entries:
        fail("store/index.json must contain a non-empty 'extensions' array")

    seen: set[str] = set()
    for entry in entries:
        if not isinstance(entry, dict):
            fail("every extensions[] entry must be an object")
        ext_id = entry.get("id")
        rel_file = entry.get("file")
        if not ext_id or not rel_file:
            fail(f"extension entry needs 'id' and 'file': {entry}")
        if ext_id in seen:
            fail(f"duplicate extension id in store/index.json: {ext_id}")
        seen.add(ext_id)

        target = (STORE / rel_file).resolve()
        if STORE.resolve() not in target.parents:
            fail(f"extension file escapes store/: {rel_file}")
        if not target.exists():
            fail(f"extension file not found: {rel_file}")

        try:
            data = json.loads(target.read_text(encoding="utf-8"))
        except json.JSONDecodeError as e:
            fail(f"{rel_file} is not valid JSON: {e}")

        if data.get("id") != ext_id:
            fail(f"{rel_file}: id must match index entry '{ext_id}'")
        for field in REQUIRED_FIELDS:
            if not data.get(field):
                fail(f"{rel_file}: missing required field '{field}'")

        fmt = str(data.get("archiveFormat", "tar.gz")).lower()
        if fmt not in VALID_FORMATS:
            fail(f"{rel_file}: unsupported archiveFormat '{fmt}'")
        if data.get("archive", True) and not str(data.get("downloadUrl", "")).startswith("https://"):
            fail(f"{rel_file}: downloadUrl must be https://")

    print(f"Store OK: {len(entries)} extension(s) validated")


if __name__ == "__main__":
    main()
