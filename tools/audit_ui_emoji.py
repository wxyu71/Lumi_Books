#!/usr/bin/env python3
"""Report potential hard-coded emoji in shipped app source, without rewriting text.

Unicode ranges intentionally include symbols that can be textual. Inspect matches
in context; reader/parser character tables, user book content and comments are
not UI decoration and must not be changed automatically.
"""
import pathlib
import re
import subprocess

CANDIDATE = re.compile(
    r"[\U0001F1E6-\U0001F1FF\U0001F300-\U0001FAFF"
    r"\u2600-\u27BF\uFE0F]"
)
# Include locale XML and embedded web UI, not imported/runtime user content.
SUFFIXES = {".kt", ".java", ".xml", ".html", ".js", ".css", ".json"}
paths = subprocess.check_output(
    ["git", "ls-files", "-z", "app/src/main", "app/src/oss",
     "app/src/debug", "app/src/diagnostic"], text=True
).split("\0")
count = 0
scanned = 0
for name in paths:
    if not name:
        continue
    path = pathlib.Path(name)
    if path.suffix.lower() not in SUFFIXES:
        continue
    try:
        lines = path.read_text(encoding="utf-8").splitlines()
    except UnicodeDecodeError:
        continue
    scanned += 1
    for number, line in enumerate(lines, 1):
        if CANDIDATE.search(line):
            count += 1
            print(f"{name}:{number}: {line.strip()[:240]}")
print(f"UI symbol inventory: {count} candidate lines in {scanned} source/resource files.")
