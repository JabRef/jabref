#!/usr/bin/env python3
"""Generate and verify the Architecture Decision Records table of contents in docs/decisions/index.md."""

from __future__ import annotations

import argparse
import difflib
import re
import sys
from pathlib import Path
from urllib.parse import quote

START_MARKER = "<!-- adrlog -->"
END_MARKER = "<!-- adrlogstop -->"
ADR_FILENAME_RE = re.compile(r"^(\d{4})-.+\.md$")
HEADING_RE = re.compile(r"^#\s+(.+?)\s*$")
LEADING_NUMBER_RE = re.compile(r"^\d+\.\s+")


def extract_title(adr_path: Path) -> str:
    text = adr_path.read_text(encoding="utf-8")
    lines = text.splitlines()
    idx = 0

    # Skip YAML frontmatter if present
    if lines and lines[0].strip() == "---":
        idx = 1
        while idx < len(lines) and lines[idx].strip() != "---":
            idx += 1
        if idx < len(lines) and lines[idx].strip() == "---":
            idx += 1

    for line in lines[idx:]:
        match = HEADING_RE.match(line.strip())
        if match:
            title = match.group(1).strip()
            return LEADING_NUMBER_RE.sub("", title)

    raise ValueError(f"Could not find an H1 heading in {adr_path}")


def build_toc(decisions_dir: Path) -> str:
    entries: list[tuple[str, str, str]] = []
    for path in sorted(decisions_dir.iterdir(), key=lambda p: p.name):
        if not path.is_file():
            continue
        match = ADR_FILENAME_RE.match(path.name)
        if not match:
            continue
        adr_number = match.group(1)
        title = extract_title(path)
        entries.append((adr_number, quote(path.name), title))

    return "\n".join(
        f"- [ADR-{adr_number}]({filename}) - {title}"
        for adr_number, filename, title in entries
    )


def render_index(index_path: Path, toc_markdown: str) -> str:
    content = index_path.read_text(encoding="utf-8")
    start_idx = content.find(START_MARKER)
    end_idx = content.find(END_MARKER)

    if start_idx == -1 or end_idx == -1 or end_idx < start_idx:
        raise ValueError(
            f"{index_path} must contain {START_MARKER} followed by {END_MARKER}"
        )

    before = content[: start_idx + len(START_MARKER)]
    after = content[end_idx:]
    return f"{before}\n\n{toc_markdown}\n\n{after}"


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Update or verify the ADR table of contents in docs/decisions/index.md."
    )
    parser.add_argument(
        "--decisions-dir",
        type=Path,
        default=Path("docs/decisions"),
        help="Directory containing ADR markdown files (default: docs/decisions).",
    )
    parser.add_argument(
        "--check",
        action="store_true",
        help="Check whether docs/decisions/index.md is up to date without modifying it.",
    )
    args = parser.parse_args()

    index_path = args.decisions_dir / "index.md"
    toc_markdown = build_toc(args.decisions_dir)
    expected = render_index(index_path, toc_markdown)
    current = index_path.read_text(encoding="utf-8")

    if args.check:
        if current != expected:
            diff = difflib.unified_diff(
                current.splitlines(keepends=True),
                expected.splitlines(keepends=True),
                fromfile=str(index_path),
                tofile=f"{index_path} (expected)",
            )
            sys.stderr.writelines(diff)
            sys.stderr.write(
                "\nADR table of contents is out of date. "
                "Run `python3 scripts/update-adr-toc.py` to update it.\n"
            )
            return 1
        print("ADR table of contents is up to date.")
        return 0

    if current != expected:
        index_path.write_text(expected, encoding="utf-8")
        print(f"Updated {index_path}.")
    else:
        print(f"{index_path} is already up to date.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
