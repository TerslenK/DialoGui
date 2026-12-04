#!/usr/bin/env python3
"""Fast asset/geometry regression checks for the combined live JEI inventory demo."""
from __future__ import annotations
import json
from pathlib import Path
from import_jei_project import process_brushes

ROOT = Path(__file__).resolve().parents[1]
project = json.loads((ROOT / 'src/main/resources/dialo_gui/demo-layout/inventory_jei_project.json').read_text())
screen = project['screens'][0]
layers = screen['data']['layers']
slots = {
    'Inventory / Armor Slots': (1, 4, (8,80)),
    'Inventory / Offhand Slot': (1, 1, (78,134)),
    'Inventory / Inventory': (9, 3, (8,154)),
    'Inventory / Hotbar': (9, 1, (8,210)),
}
for name, (cols,rows,pos) in slots.items():
    layer = next(l for l in layers if l['name'] == name)
    coords = {(x,y) for y,row in enumerate(layer['grid']) for x,ch in enumerate(row) if ch == 'I'}
    left,top = min(x for x,y in coords), min(y for x,y in coords)
    assert coords == {(left+x,top+y) for y in range(rows) for x in range(cols)}
    assert (layer['offsetX'] + layer['cellW']*left,
            layer['offsetY'] + layer['cellH']*top) == pos

# Original brush PNG files are preserved, no precomposited panel assets.
assets = process_brushes(project['customBrushes'])
for file, content in assets.items():
    assert (ROOT/'resourcepack'/file).read_bytes() == content
assert not (ROOT/'resourcepack/assets/dialo_gui/font/inventory_static_panel.json').exists()
assert not (ROOT/'resourcepack/assets/dialo_gui/font/jei_static_panel.json').exists()
for group in ('inventory_static', 'jei_static'):
    assert not (ROOT/'resourcepack/assets/dialo_gui/textures'/group).exists()

assert sum(l['name'].startswith('Inventory / ') for l in layers) == 13
assert len(screen['data']['itemDefs']) == 127 and screen['data']['itemDefs'][-1]['char'] == 'A'
src = (ROOT/'src/main/kotlin/io/terslenk/dialoGui/demo/JeiDemoDialog.kt').read_text()
for group in ('armor','offhand','storage','hotbar'):
    assert f'playerSlots("{group}"' in src
assert 'PlayerInventorySnapshot.capture(player.inventory)' in src
assert 'PlayerInventorySnapshot.FONT_WARMUP' in src
print('Inventory/JEI source geometry, independent brush assets and dynamic slot mapping: OK')
