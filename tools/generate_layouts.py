#!/usr/bin/env python3
"""Generate compact keyboard layout assets from AOSP KCM files.

Inputs are the Apache-2.0 AOSP packages/InputDevices layout files and Generic.kl
checked into tools/aosp-layouts. Outputs go to app/src/main/assets/layouts.

State cell order is: caps-off/on x altgr-off/on x shift-off/on, i.e.
index = (caps << 2) | (altgr << 1) | shift.
A cell is null (no output), a literal string, or {"dead": <dead-key index>}.
"""

from __future__ import annotations

import json
import re
import unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "tools" / "aosp-layouts"
OVERRIDES = ROOT / "tools" / "overrides"
OUT = ROOT / "app" / "src" / "main" / "assets" / "layouts"

LAYOUTS = [
    ("en_us", "keyboard_layout_english_us.kcm"),
    ("en_gb", "keyboard_layout_english_uk.kcm"),
    ("de_de", "keyboard_layout_german.kcm"),
    ("fr_fr", "keyboard_layout_french.kcm"),
    ("ru_ru", "keyboard_layout_russian.kcm"),
    ("uk_ua", "keyboard_layout_ukrainian.kcm"),
    ("bg_bds", "keyboard_layout_bulgarian.kcm"),
    ("bg_phonetic", "keyboard_layout_bulgarian_phonetic_traditional.kcm"),
]

# The five combining marks Android's KeyCharacterMap recognises as dead keys,
# with their spacing fallback glyphs.
DEAD_SPACING = {
    0x0300: "\u0060",  # grave
    0x0301: "\u00b4",  # acute
    0x0302: "\u005e",  # circumflex
    0x0303: "\u007e",  # tilde
    0x0308: "\u00a8",  # diaeresis
}

SUPPORTED_MODIFIERS = {
    "shift": lambda shift, caps, ralt: shift,
    "lshift": lambda shift, caps, ralt: shift,
    "rshift": lambda shift, caps, ralt: shift,
    "capslock": lambda shift, caps, ralt: caps,
    "ralt": lambda shift, caps, ralt: ralt,
    "alt": lambda shift, caps, ralt: ralt,
    "base": lambda shift, caps, ralt: True,
}


def strip_comments(text: str) -> str:
    """Remove KCM comments while respecting '#' inside quoted literals."""
    out = []
    for line in text.splitlines():
        in_quote = False
        escaped = False
        cut = len(line)
        for i, ch in enumerate(line):
            if in_quote:
                if escaped:
                    escaped = False
                elif ch == "\\":
                    escaped = True
                elif ch == "'":
                    in_quote = False
            else:
                if ch == "'":
                    in_quote = True
                elif ch == "#":
                    cut = i
                    break
        if in_quote:
            raise ValueError(f"unterminated literal in line: {line!r}")
        out.append(line[:cut])
    return "\n".join(out)


def decode_literal(token: str) -> str:
    token = token.strip()
    if not (token.startswith("'") and token.endswith("'")):
        raise ValueError(f"unsupported KCM behavior token: {token!r}")
    inner = token[1:-1]
    out = []
    i = 0
    while i < len(inner):
        ch = inner[i]
        if ch != "\\":
            out.append(ch)
            i += 1
            continue
        if i + 1 >= len(inner):
            raise ValueError(f"dangling escape in {token!r}")
        esc = inner[i + 1]
        if esc == "u":
            out.append(chr(int(inner[i + 2 : i + 6], 16)))
            i += 6
        elif esc == "n":
            out.append("\n")
            i += 2
        elif esc == "t":
            out.append("\t")
            i += 2
        elif esc == "r":
            out.append("\r")
            i += 2
        elif esc in ("\\", "'", '"'):
            out.append(esc)
            i += 2
        else:
            raise ValueError(f"unsupported escape \\{esc} in {token!r}")
    return "".join(out)


def parse_key_blocks(text: str) -> dict[str, list[tuple[set[str], str | None]]]:
    """Return keycode name -> ordered [(modifier tokens, literal or None)].

    The block parser is line-based because a '}' inside a quoted literal such as
    shift: '}' must not terminate the block.
    """
    blocks: dict[str, list[tuple[set[str], str | None]]] = {}
    current_name: str | None = None
    body_lines: list[str] = []

    def finish_block(name: str, lines: list[str]) -> None:
        props: list[tuple[set[str], str | None]] = []
        for line in lines:
            line = line.strip()
            if not line or ":" not in line:
                continue
            names, value = line.split(":", 1)
            value = value.strip()
            if not value:
                continue
            # A line may declare several properties separated by commas, e.g.
            # "shift, capslock: 'A'".
            for raw_name in names.split(","):
                prop = raw_name.strip()
                if prop in ("label", "number"):
                    continue  # display/numeric-only properties are not typed output
                if value == "none":
                    behavior = None
                elif value.startswith("fallback "):
                    behavior = None  # no fallback behaviors occur in the selected files
                else:
                    behavior = decode_literal(value)
                    if len(behavior) != 1:
                        raise ValueError(
                            f"non-single-character behavior on key {name}: {behavior!r}"
                        )
                props.append((set(p for p in prop.split("+") if p), behavior))
        blocks[name] = props

    for line in text.splitlines():
        stripped = line.strip()
        m = re.match(r"^key\s+([A-Za-z0-9_]+)\s*\{\s*$", stripped)
        if m:
            if current_name is not None:
                raise ValueError(f"nested key block {m.group(1)} in {current_name}")
            current_name = m.group(1)
            body_lines = []
            continue
        if current_name is not None:
            if stripped == "}":
                finish_block(current_name, body_lines)
                current_name = None
                body_lines = []
            else:
                body_lines.append(line)
    if current_name is not None:
        raise ValueError(f"unterminated key block {current_name}")
    return blocks


def applicable(tokens: set[str], shift: bool, caps: bool, ralt: bool) -> bool:
    if not tokens:
        return True
    for token in tokens:
        fn = SUPPORTED_MODIFIERS.get(token)
        if fn is None:
            return False  # ctrl/meta/sym/fn/numlock etc. are never active here
        if not fn(shift, caps, ralt):
            return False
    return True


def resolve(blocks, keycode: str, shift: bool, caps: bool, ralt: bool) -> str | None:
    result = None
    for tokens, behavior in blocks[keycode]:
        if applicable(tokens, shift, caps, ralt):
            result = behavior
    return result


def parse_generic_kl() -> dict[int, str]:
    mapping: dict[int, str] = {}
    for line in strip_comments((SRC / "Generic.kl").read_text(encoding="utf-8")).splitlines():
        m = re.match(r"\s*key\s+(\d+)\s+([A-Za-z0-9_]+)\s*$", line)
        if m:
            mapping[int(m.group(1))] = m.group(2)
    return mapping


def layout_source(layout_id: str, filename: str) -> Path:
    if layout_id == "bg_phonetic":
        return OVERRIDES / filename
    return SRC / filename


def parse_layout(path: Path, generic: dict[int, str]):
    text = strip_comments(path.read_text(encoding="utf-8"))
    if not re.search(r"^\s*type\s+OVERLAY\s*$", text, re.M):
        raise ValueError(f"{path.name}: expected OVERLAY key character map")
    blocks = parse_key_blocks(text)
    mapping = dict(generic)
    for m in re.finditer(r"^\s*map\s+key\s+(\d+)\s+([A-Za-z0-9_]+)\s*$", text, re.M):
        mapping[int(m.group(1))] = m.group(2)

    raw_rows: dict[int, list[str | None]] = {}
    for scancode, keycode in sorted(mapping.items()):
        if keycode not in blocks:
            continue
        cells: list[str | None] = []
        any_output = False
        for caps in (False, True):
            for ralt in (False, True):
                for shift in (False, True):
                    value = resolve(blocks, keycode, shift, caps, ralt)
                    if value is not None:
                        any_output = True
                    cells.append(value)
        if any_output:
            raw_rows[scancode] = cells
    return raw_rows


def make_layout(layout_id: str, source_path: Path, generic, all_bases: set[str]):
    rows = parse_layout(source_path, generic)
    marks_used = sorted(
        {
            ord(cell)
            for cells in rows.values()
            for cell in cells
            if cell is not None and len(cell) == 1 and ord(cell) in DEAD_SPACING
        }
    )
    dead_index = {mark: index for index, mark in enumerate(marks_used)}
    dead_keys = [
        {"mark": chr(mark), "spacing": DEAD_SPACING[mark]} for mark in marks_used
    ]

    json_rows = {}
    for scancode, cells in rows.items():
        out_cells = []
        for cell in cells:
            if cell is None:
                out_cells.append(None)
            elif len(cell) == 1 and ord(cell) in dead_index:
                out_cells.append({"dead": dead_index[ord(cell)]})
            else:
                out_cells.append(cell)
        json_rows[str(scancode)] = out_cells

    compose = []
    for mark in marks_used:
        mark_char = chr(mark)
        for base in sorted(all_bases):
            if len(base) != 1:
                continue
            composed = unicodedata.normalize("NFC", base + mark_char)
            if composed != base + mark_char:
                compose.append([dead_index[mark], base, composed])

    return {
        "id": layout_id,
        "deadKeys": dead_keys,
        "keys": json_rows,
        "compose": compose,
    }


def main() -> None:
    generic = parse_generic_kl()
    raw = {
        layout_id: parse_layout(layout_source(layout_id, filename), generic)
        for layout_id, filename in LAYOUTS
    }
    all_bases = {
        cell
        for rows in raw.values()
        for cells in rows.values()
        for cell in cells
        if cell is not None
    }
    OUT.mkdir(parents=True, exist_ok=True)
    for old in OUT.glob("*.json"):
        old.unlink()
    for layout_id, filename in LAYOUTS:
        data = make_layout(layout_id, layout_source(layout_id, filename), generic, all_bases)
        (OUT / f"{layout_id}.json").write_text(
            json.dumps(data, ensure_ascii=False, separators=(",", ":")) + "\n",
            encoding="utf-8",
        )
        print(
            f"{layout_id}: {len(data['keys'])} keys, {len(data['deadKeys'])} dead keys, "
            f"{len(data['compose'])} compositions"
        )

    notice = OUT / "NOTICE.txt"
    source_lines = "\n".join(
        f"- {layout_source(layout_id, filename).relative_to(ROOT)}"
        for layout_id, filename in LAYOUTS
    )
    notice.write_text(
        "Keyboard layout data is generated from the Android Open Source Project\n"
        "packages/InputDevices keyboard layout files and Generic.kl\n"
        "(Copyright (C) The Android Open Source Project) and from a project-local\n"
        "Bulgarian Phonetic Traditional override, all licensed under the Apache\n"
        "License, Version 2.0:\n"
        "https://www.apache.org/licenses/LICENSE-2.0\n\n"
        "The bg_phonetic table uses tools/overrides/\n"
        "keyboard_layout_bulgarian_phonetic_traditional.kcm, a modified version\n"
        "of AOSP's keyboard_layout_bulgarian_phonetic.kcm whose primary states\n"
        "follow the traditional Bulgarian phonetic layout (Windows KBDBGPH1).\n"
        "Its AltGr Latin/symbol fallbacks remain from the AOSP file.\n\n"
        "Source files:\n"
        + source_lines
        + "\n- tools/aosp-layouts/Generic.kl\n",
        encoding="utf-8",
    )

    # Human-checkable fixtures / assertions for key spots.
    def cell(layout_id, scancode, shift=False, altgr=False, caps=False):
        idx = (4 if caps else 0) | (2 if altgr else 0) | (1 if shift else 0)
        return raw[layout_id][scancode][idx]

    checks = [
        ("en_us", 30, False, False, False, "a"),
        ("en_us", 30, True, False, False, "A"),
        ("en_us", 30, False, False, True, "A"),
        ("en_us", 30, True, False, True, "a"),
        ("en_us", 2, True, False, False, "!"),
        ("de_de", 21, False, False, False, "z"),  # physical scan 21 is Z on QWERTZ
        ("de_de", 44, False, False, False, "y"),
        ("de_de", 16, False, True, False, "@"),
        ("fr_fr", 16, False, False, False, "a"),
        ("fr_fr", 30, False, False, False, "q"),
        ("fr_fr", 2, True, False, False, "1"),
        ("fr_fr", 2, False, False, False, "&"),
        ("ru_ru", 16, False, False, False, "\u0439"),
        ("uk_ua", 16, False, False, False, "\u0439"),
        # Traditional Bulgarian phonetic: QWERTY -> явертъ.
        ("bg_phonetic", 16, False, False, False, "\u044f"),
        ("bg_phonetic", 17, False, False, False, "\u0432"),
        ("bg_phonetic", 18, False, False, False, "\u0435"),
        ("bg_phonetic", 19, False, False, False, "\u0440"),
        ("bg_phonetic", 20, False, False, False, "\u0442"),
        ("bg_phonetic", 21, False, False, False, "\u044a"),
        ("bg_phonetic", 41, False, False, False, "\u0447"),
        ("bg_phonetic", 26, False, False, False, "\u0448"),
        ("bg_phonetic", 43, False, False, False, "\u044e"),
        ("bg_phonetic", 86, False, False, False, "\u044e"),
        ("bg_phonetic", 47, False, False, False, "\u0436"),
        ("bg_phonetic", 45, False, False, False, "\u044c"),
        ("bg_phonetic", 45, True, False, False, "\u045d"),
        ("bg_phonetic", 45, False, False, True, "\u042c"),
        ("bg_phonetic", 45, True, False, True, "\u040d"),
        ("bg_phonetic", 51, True, False, False, "<"),
        ("bg_phonetic", 52, True, False, False, ">"),
        ("bg_phonetic", 12, True, False, False, "_"),
        ("bg_phonetic", 16, False, True, False, "q"),
    ]
    for layout_id, sc, sh, ag, caps, expected in checks:
        actual = cell(layout_id, sc, sh, ag, caps)
        if actual != expected:
            raise AssertionError(
                f"fixture failed: {layout_id} sc={sc} shift={sh} altgr={ag} caps={caps}: "
                f"expected {expected!r}, got {actual!r}"
            )
    for layout_id in ("en_gb", "fr_fr", "de_de", "uk_ua"):
        dead = sum(
            1
            for cells in raw[layout_id].values()
            for c in cells
            if c is not None and len(c) == 1 and ord(c) in DEAD_SPACING
        )
        assert dead > 0, f"{layout_id}: expected at least one dead-key cell"
    print("fixtures ok")


if __name__ == "__main__":
    main()
