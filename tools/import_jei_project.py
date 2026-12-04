#!/usr/bin/env python3
"""Import a combined DialoGui v3 editor JSON into the live /jei Kotlin demo.

Unlike the old inventory-only importer, this stores ALL source layers (including
JEI buttons, labels and item placeholders) as a JAR resource. Kotlin reads the
source data when building a dialog, then supplies live search, pages and icons.

Usage: python tools/import_jei_project.py 'my-edited-project.json'
"""
from __future__ import annotations

import argparse
import base64
import binascii
import json
from pathlib import Path
import re
import struct

# The runtime compiles independent visual tiles and never creates panel strips.

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'src/main/resources/dialo_gui/demo-layout/inventory_jei_project.json'
EDITABLE = ROOT / 'examples/editor/inventory_jei_live_source.json'
PACK = ROOT / 'resourcepack'
MANIFEST = ROOT / 'src/main/kotlin/io/terslenk/dialoGui/assets/DemoPackResources.kt'
BEGIN = '// GENERATED_INVENTORY_BRUSH_ASSETS_BEGIN'
END = '// GENERATED_INVENTORY_BRUSH_ASSETS_END'
REQUIRED_ACTIONS = {'jei_prev', 'jei_next', 'jei_search', 'jei_clear'}


def check_source(data):
    if data.get('version') != 3 or len(data.get('screens', [])) != 1:
        raise ValueError('Expected a v3 DialoGui project with one combined screen')
    screen = data['screens'][0]
    layers = screen['data']['layers']
    names = [l['name'] for l in layers]
    if len(set(names)) != len(names):
        raise ValueError('Duplicate layer names')
    if 'JEI / JEI items' not in names or not any(n.startswith('Inventory / ') for n in names):
        raise ValueError('Project must contain the inventory and JEI item layers')
    buttons = [b for l in layers for b in l.get('buttons', [])]
    actions = {b.get('action', {}).get('key') for b in buttons}
    if actions != REQUIRED_ACTIONS:
        raise ValueError(f'Expected JEI actions {sorted(REQUIRED_ACTIONS)}; found {sorted(actions)}')
    for layer in layers:
        grid = layer['grid']
        if not grid or len(grid) > 128 or any(len(row) > 128 for row in grid):
            raise ValueError('Invalid grid dimensions')
        for key in ('cellW', 'cellH', 'renderW', 'renderH'):
            if not isinstance(layer[key], int) or not 1 <= layer[key] <= 512:
                raise ValueError(f'Invalid {key} in {layer["name"]}')
        for b in layer.get('buttons', []):
            if any(not isinstance(b[k], int) for k in ('x', 'y', 'w', 'h')):
                raise ValueError(f'Invalid button bounds in {layer["name"]}')
            for y in range(b['y'], b['y'] + b['h']):
                for x in range(b['x'], b['x'] + b['w']):
                    if y < 0 or x < 0 or y >= len(grid) or x >= len(grid[y]):
                        raise ValueError('Button outside source grid')
                    if grid[y][x] not in ('M', 'S'):
                        raise ValueError(f'Button {b["name"]} must cover M or S tiles')
    item_layer = next(x for x in layers if x['name'] == 'JEI / JEI items')
    positions = [(x, y) for y, row in enumerate(item_layer['grid']) for x, char in enumerate(row) if char != ' ']
    if not positions:
        raise ValueError('JEI item region must not be empty')
    min_x, max_x = min(x for x, _ in positions), max(x for x, _ in positions)
    min_y, max_y = min(y for _, y in positions), max(y for _, y in positions)
    if len(set(positions)) != (max_x - min_x + 1) * (max_y - min_y + 1):
        raise ValueError('JEI item positions must form a contiguous rectangle')
    if item_layer['cellW'] != 18 or item_layer['cellH'] != 18 or item_layer['renderW'] != 16 or item_layer['renderH'] != 16:
        raise ValueError('JEI runtime currently expects 18px cells / 16px icons')
    if not screen['data'].get('labels'):
        raise ValueError('Missing interactive UI labels')
    return screen


def process_brushes(brushes):
    if not brushes:
        raise ValueError('Combined project requires the imported inventory brush textures')
    files = {}
    providers = []
    seen_tokens, seen_glyphs = set(), set()
    for b in brushes:
        token = b['char']
        glyph = b['assignedUnicode']
        if len(token) != 1 or len(glyph) != 1 or token in seen_tokens or glyph in seen_glyphs or token in ('M', 'S', ' '):
            raise ValueError(f'Invalid/duplicate brush token or glyph: {token!r}')
        seen_tokens.add(token); seen_glyphs.add(glyph)
        if b.get('type') != 'texture' or not b.get('content', '').startswith('data:image/png;base64,'):
            raise ValueError(f'Brush {token} must be an embedded PNG texture')
        try:
            raw = base64.b64decode(b['content'].split(',', 1)[1], validate=True)
        except (binascii.Error, ValueError) as exc:
            raise ValueError(f'Invalid PNG base64 for brush {token}') from exc
        if not raw.startswith(b'\x89PNG\r\n\x1a\n') or raw[12:16] != b'IHDR' or len(raw) < 33:
            raise ValueError(f'Invalid PNG header for brush {token}')
        width, height = struct.unpack('>II', raw[16:24])
        if not 1 <= width <= 512 or not 1 <= height <= 512:
            raise ValueError(f'Invalid PNG size for brush {token}: {width}x{height}')
        if (width, height) != (b.get('width'), b.get('height')):
            raise ValueError(f'Brush dimensions must match PNG data for {token}: {width}x{height}')
        name = f'brush_{ord(token):x}.png'
        relative = f'assets/dialo_gui/textures/editor_brushes/{name}'
        files[relative] = raw
        providers.append({
            'type': 'bitmap',
            'file': f'dialo_gui:editor_brushes/{name}',
            'height': height,
            'ascent': min(8, height),
            'chars': [glyph]
        })
    fontpath = 'assets/dialo_gui/font/editor_brushes.json'
    files[fontpath] = (json.dumps({'providers': providers}, ensure_ascii=False, indent=2) + '\n').encode('utf-8')
    return files


def install(source: Path):
    raw = source.read_bytes()
    data = json.loads(raw)
    screen = check_source(data)
    files = process_brushes(data['customBrushes'])
    text = MANIFEST.read_text(encoding='utf-8')
    if BEGIN not in text or END not in text:
        raise ValueError('DemoPackResources is missing the generated brush markers')
    before = text[:text.index(BEGIN) + len(BEGIN)]
    after = text[text.index(END):]
    # Commas belong to the previous item (the last generated item has no comma).
    paths = sorted(files)
    replacement = '\n' + ''.join(f'        "{name}"{"," if i < len(paths)-1 else ""}\n' for i, name in enumerate(paths)) + '        '
    new_text = before + replacement + after

    # All validation is complete. Write the layout and assets atomically enough to
    # avoid committing a half-validated import from arbitrary editor JSON.
    SOURCE.parent.mkdir(parents=True, exist_ok=True)
    SOURCE.write_bytes(raw)
    EDITABLE.parent.mkdir(parents=True, exist_ok=True)
    EDITABLE.write_bytes(raw)
    brush_dir = PACK/'assets/dialo_gui/textures/editor_brushes'
    brush_dir.mkdir(parents=True, exist_ok=True)
    for old in brush_dir.glob('brush_*.png'):
        if f'assets/dialo_gui/textures/editor_brushes/{old.name}' not in files:
            old.unlink()
    for relative, content in files.items():
        path = PACK / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(content)
    MANIFEST.write_text(new_text, encoding='utf-8')
    print(f'Imported {len(screen["data"]["layers"])} editor layers, '
          f'{len(screen["data"].get("itemDefs", []))} preview item definitions, '
          f'{len(data["customBrushes"])} custom textures.')
    print('Individual PNG brushes and autotiles remain independent; no panel strips generated.')
    print('The JEI item contents, page count, search and four callbacks remain dynamic at runtime.')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', nargs='?', type=Path, default=EDITABLE)
    install(parser.parse_args().source)
