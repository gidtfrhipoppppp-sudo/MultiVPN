#!/usr/bin/env python3
"""Validate the repository store (store/) used by MultiVPN.

Extensions (`store/index.json` + `store/extensions/*.json`):
  every extension listed in the index must point to an existing JSON file
  inside store/, and every descriptor must contain the fields the Android app
  needs to download and install a core binary.

Themes (`store/themes/index.json` + `store/themes/*.json`):
  every theme listed in the theme index must point to an existing JSON file
  inside store/themes/ that satisfies the strict theme schema: top-level
  meta, density, colors, shapeAndEffects and layoutOverrides with validated
  values and safe UI ranges. Defaults exist in the app, but store themes must
  be complete so preview cards and exported JSON are predictable.
"""
from __future__ import annotations

import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
STORE = ROOT / "store"
THEMES = STORE / "themes"

REQUIRED_FIELDS = ("id", "name", "downloadUrl", "fileName", "binaryName")
VALID_FORMATS = {"tar.gz", "zip", "gz"}

THEME_SECTIONS = ("meta", "density", "colors", "shapeAndEffects", "layoutOverrides")
DENSITY_SCALES = {"compact", "standard", "comfortable"}
CONNECT_POSITIONS = {"top-bar", "bottom", "floating"}
COLOR_KEYS = (
    "bgPrimary", "bgSecondary", "bgCard", "bgHover",
    "textPrimary", "textSecondary", "accentPrimary", "accentText",
    "statusConnected", "statusConnecting", "statusError", "border",
)
DENSITY_RULES = {
    "buttonHeight": (32.0, 44.0),
    "connectButtonSize": (48.0, 72.0),
    "cardPadding": (8.0, 24.0),
    "elementGap": (4.0, 20.0),
    "fontSizeBase": (12.0, 16.0),
    "fontSizeMono": (10.0, 14.0),
}
SHAPE_RULES = {
    "borderRadiusCard": (0.0, 28.0),
    "borderRadiusButton": (0.0, 24.0),
    "borderWidth": (0.0, 4.0),
    "cardBlur": (0.0, 24.0),
}
CSS_STRING_KEYS = ("shadow", "fontFamilyUI", "fontFamilyMono")
LAYOUT_BOOL_KEYS = ("showSpeedGraph", "compactServerList", "sidebarCollapsed")

ID_RE = re.compile(r"^[a-z0-9][a-z0-9._-]{0,47}$")
COLOR_RE = re.compile(r"^#[0-9a-fA-F]{6}$")
DIMENSION_RE = re.compile(r"^\s*(\d+(?:\.\d+)?)\s*(px|dp|sp|rem|em)?\s*$", re.IGNORECASE)
UNSAFE_CSS_RE = re.compile(r"[;{}<>\r\n]")


def fail(message: str) -> None:
    print(f"ERROR: {message}", file=sys.stderr)
    sys.exit(1)


def is_number(value: object) -> bool:
    return isinstance(value, (int, float)) and not isinstance(value, bool)


def validate_dimension(raw: object, rules: tuple[float, float], where: str) -> None:
    if not isinstance(raw, str):
        fail(f"{where} must be a CSS dimension string such as \"40px\"")
    match = DIMENSION_RE.match(raw)
    if not match:
        fail(f"{where} has invalid dimension: {raw!r}")
    number = float(match.group(1))
    unit = (match.group(2) or "").lower()
    px = number * 16.0 if unit in ("rem", "em") else number
    low, high = rules
    if not (low <= px <= high):
        fail(f"{where}={raw!r} is outside the safe range {low:g}..{high:g}px")


def validate_css_string(raw: object, where: str) -> None:
    if not isinstance(raw, str) or not raw.strip():
        fail(f"{where} must be a non-empty CSS string")
    value = raw.strip()
    if len(value) > 200:
        fail(f"{where} is too long")
    if UNSAFE_CSS_RE.search(value):
        fail(f"{where} contains unsupported CSS characters")


def validate_theme_file(theme_id: str, entry: dict, target: pathlib.Path, rel_file: str) -> None:
    try:
        data = json.loads(target.read_text(encoding="utf-8"))
    except json.JSONDecodeError as e:
        fail(f"{rel_file} is not valid JSON: {e}")
    if not isinstance(data, dict):
        fail(f"{rel_file} must contain a JSON object")

    for section in THEME_SECTIONS:
        if section not in data:
            fail(f"{rel_file}: missing required section '{section}'")
        if not isinstance(data[section], dict):
            fail(f"{rel_file}: section '{section}' must be a JSON object")

    # meta -----------------------------------------------------------------
    meta = data["meta"]
    meta_id = meta.get("id")
    if not isinstance(meta_id, str) or not ID_RE.match(meta_id):
        fail(f"{rel_file}: meta.id must match [a-z0-9._-] and be at most 48 characters")
    if meta_id != theme_id:
        fail(f"{rel_file}: meta.id '{meta_id}' must match theme index id '{theme_id}'")
    name = meta.get("name")
    if not isinstance(name, str) or not name.strip():
        fail(f"{rel_file}: meta.name is required")
    for optional in ("author", "version", "description"):
        if optional in meta and not isinstance(meta[optional], str):
            fail(f"{rel_file}: meta.{optional} must be a string")

    # density --------------------------------------------------------------
    density = data["density"]
    scale = density.get("scale")
    if scale not in DENSITY_SCALES:
        fail(f"{rel_file}: density.scale must be one of {sorted(DENSITY_SCALES)}")
    if entry.get("density") not in DENSITY_SCALES:
        fail(f"theme index entry '{theme_id}': density must be one of {sorted(DENSITY_SCALES)}")
    for key, rules in DENSITY_RULES.items():
        if key not in density:
            fail(f"{rel_file}: missing density.{key}")
        validate_dimension(density[key], rules, f"{rel_file}: density.{key}")

    # colors ---------------------------------------------------------------
    colors = data["colors"]
    for key in COLOR_KEYS:
        value = colors.get(key)
        if not isinstance(value, str) or not COLOR_RE.match(value):
            fail(f"{rel_file}: colors.{key} must be a #RRGGBB colour (got {value!r})")

    # shapeAndEffects ------------------------------------------------------
    shape = data["shapeAndEffects"]
    for key, rules in SHAPE_RULES.items():
        if key not in shape:
            fail(f"{rel_file}: missing shapeAndEffects.{key}")
        validate_dimension(shape[key], rules, f"{rel_file}: shapeAndEffects.{key}")
    for key in CSS_STRING_KEYS:
        if key not in shape:
            fail(f"{rel_file}: missing shapeAndEffects.{key}")
        validate_css_string(shape[key], f"{rel_file}: shapeAndEffects.{key}")

    # layoutOverrides ------------------------------------------------------
    layout = data["layoutOverrides"]
    position = layout.get("connectButtonPosition")
    if position not in CONNECT_POSITIONS:
        fail(f"{rel_file}: layoutOverrides.connectButtonPosition must be one of {sorted(CONNECT_POSITIONS)}")
    for key in LAYOUT_BOOL_KEYS:
        if key not in layout:
            fail(f"{rel_file}: missing layoutOverrides.{key}")
        if not isinstance(layout[key], bool):
            fail(f"{rel_file}: layoutOverrides.{key} must be a boolean")


def validate_themes() -> int:
    index_path = THEMES / "index.json"
    if not index_path.exists():
        fail("store/themes/index.json is missing")
    try:
        index = json.loads(index_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as e:
        fail(f"store/themes/index.json is not valid JSON: {e}")
    if not isinstance(index, dict):
        fail("store/themes/index.json must contain a JSON object")

    entries = index.get("themes")
    if not isinstance(entries, list) or not entries:
        fail("store/themes/index.json must contain a non-empty 'themes' array")

    themes_root = THEMES.resolve()
    seen: set[str] = set()
    referenced: set[pathlib.Path] = set()
    for entry in entries:
        if not isinstance(entry, dict):
            fail("every themes[] entry must be an object")
        theme_id = entry.get("id")
        theme_name = entry.get("name")
        rel_file = entry.get("file")
        if not isinstance(theme_id, str) or not theme_id:
            fail(f"theme entry needs 'id': {entry}")
        if theme_id in seen:
            fail(f"duplicate theme id in store/themes/index.json: {theme_id}")
        seen.add(theme_id)
        if not isinstance(theme_name, str) or not theme_name.strip():
            fail(f"theme entry '{theme_id}' needs a non-empty 'name'")
        if not isinstance(rel_file, str) or not rel_file:
            fail(f"theme entry '{theme_id}' needs 'file'")
        if rel_file == "index.json":
            fail("theme entry file must not be index.json")

        target = (THEMES / rel_file).resolve()
        if themes_root not in target.parents:
            fail(f"theme file escapes store/themes/: {rel_file}")
        if not target.exists():
            fail(f"theme file not found: {rel_file}")
        if target in referenced:
            fail(f"theme file listed more than once in store/themes/index.json: {rel_file}")
        referenced.add(target)
        validate_theme_file(theme_id, entry, target, rel_file)

    # Every theme JSON in store/themes/ (except index.json) must be listed in
    # the catalogue, otherwise the app would auto-scan an unvalidated theme.
    for path in sorted(THEMES.glob("*.json")):
        if path.name == "index.json":
            continue
        resolved = path.resolve()
        if resolved not in referenced:
            fail(f"theme file is not listed in store/themes/index.json: {path.name}")

    return len(entries)


def validate_extensions() -> int:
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

    return len(entries)


def main() -> None:
    extensions = validate_extensions()
    themes = validate_themes()
    print(f"Store OK: {extensions} extension(s), {themes} theme(s) validated")


if __name__ == "__main__":
    main()
