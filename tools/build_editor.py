"""Build or verify the self-contained legacy tools/GridEditor.html from split editor sources.

Usage:
    python tools/build_editor.py
    python tools/build_editor.py --check

A standalone HTML bundle is intentionally maintained at its existing path to
preserve IndexedDB recovery for users opening the editor as a local file.
"""
from pathlib import Path
import argparse
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "editor/index.html"
TARGET = ROOT / "tools/GridEditor.html"

def bundle():
    html = SOURCE.read_text(encoding="utf-8")
    def css(match):
        path = ROOT / "editor" / match.group(1)
        return "<style>" + path.read_text(encoding="utf-8") + "</style>"
    html, css_count = re.subn(r'<link rel="stylesheet" href="(styles/[^"]+)">', css, html)
    if css_count != 1:
        raise ValueError(f"Expected one editor stylesheet, got {css_count}")
    script_pattern = re.compile(r'<script src="(js/[^"]+)"></script>')
    matches = list(script_pattern.finditer(html))
    if not matches:
        raise ValueError("Missing editor source scripts")
    for first, second in zip(matches, matches[1:]):
        if html[first.end():second.start()].strip():
            raise ValueError("Unexpected markup separating editor scripts")
    paths = [match.group(1) for match in matches]
    script = ''.join((ROOT / 'editor' / path).read_text(encoding='utf-8') for path in paths)
    html = html[:matches[0].start()] + '<script>' + script + '</script>' + html[matches[-1].end():]
    return html

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true', help='Fail if the generated editor is stale')
    args = parser.parse_args()
    built = bundle()
    if args.check:
        if not TARGET.exists() or TARGET.read_text(encoding='utf-8') != built:
            sys.exit('Generated HTML is stale: run python tools/build_editor.py')
        print('Standalone editor matches modular sources')
    else:
        TARGET.write_text(built, encoding='utf-8')
        print(f'Created {TARGET.relative_to(ROOT)} ({len(built):,} characters)')

if __name__ == '__main__':
    main()
