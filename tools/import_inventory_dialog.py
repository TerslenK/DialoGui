#!/usr/bin/env python3
"""Regenerate the demo inventory GridComponent from an exported inventory.dialog.

Usage:
  python tools/import_inventory_dialog.py path/to/inventory.dialog

Imports the exact layer data and original font/PNG bytes. The script does not
reconstruct the inventory by hand; changes in the editor can be reapplied here.
"""
import argparse
import json
from pathlib import Path, PurePosixPath
import shutil
import zipfile

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / 'src/main/kotlin/io/terslenk/dialoGui/demo/ImportedInventoryLayout.kt'
MANIFEST = ROOT / 'src/main/kotlin/io/terslenk/dialoGui/assets/DemoPackResources.kt'
BEGIN = '// GENERATED_INVENTORY_BRUSH_ASSETS_BEGIN'
END = '// GENERATED_INVENTORY_BRUSH_ASSETS_END'


def kstr(s):
    return '"' + s.replace('\\', '\\\\').replace('"', '\\"').replace('$', '\\$').replace('\n', '\\n') + '"'


def generate_component(data):
    layers = data.get('renderLayers') or data['layers']
    lines = [
        'package io.terslenk.dialoGui', '',
        'import net.kyori.adventure.key.Key',
        'import net.kyori.adventure.text.Component', '',
        '/** Generated from inventory.dialog. Edit the .dialog template, not this Kotlin file. */',
        'internal object ImportedInventoryLayout {',
        '    fun create(mainFieldTileset: Tileset): GridComponent = gridComponent("dialo_gui:uploaded_inventory") {',
        '        val brushFont = Key.key("dialo_gui:editor_brushes")',
        "        autoTile('M', mainFieldTileset)",
    ]
    for b in data.get('customBrushes', []):
        char,uni=b['char'],b['assignedUnicode']
        if len(char)!=1 or len(uni)!=1 or char in '\'\\':
            raise ValueError(f'Invalid single-character brush: {char!r}')
        lines.append(f'        ingredient(\'{char}\', Component.text("\\u{ord(uni):04X}").font(brushFont))')
    lines.append('')
    for layer in layers:
        grid=layer['grid']
        last=max((i for i,row in enumerate(grid) if any(c!=' ' for c in row)),default=-1)
        if last<0: continue
        lines.append(f'        // {layer["name"]}')
        lines.append('        layer {')
        for key in ('offsetX','offsetY'):
            if layer.get(key,0):lines.append(f'            {key} = {layer[key]}')
        if layer.get('cellW',18)!=18:lines.append(f'            defaultCharWidth = {layer["cellW"]}')
        if layer.get('cellH',18)!=18:lines.append(f'            rowHeight = {layer["cellH"]}')
        if layer.get('renderW') is not None:lines.append(f'            renderWidth = {layer["renderW"]}')
        if layer.get('renderH') is not None:lines.append(f'            renderHeight = {layer["renderH"]}')
        lines.append('            structure(')
        for i,row in enumerate(grid[:last+1]):
            lines.append('                '+kstr(''.join(row).rstrip())+(',' if i<last else ''))
        lines += ['            )', '        }', '']
    lines += ['    }', '}']
    return '\n'.join(lines)+'\n'


def run(source: Path):
    with zipfile.ZipFile(source) as z:
        data=json.loads(z.read('dialog.json'))
        brushes=data.get('customBrushes',[])
        if not data.get('layers') or not brushes:
            raise ValueError('Expected a textured inventory .dialog with grid layers and custom brushes')
        contents={}
        for member in z.infolist():
            n=member.filename
            path=PurePosixPath(n)
            if member.is_dir():continue
            if path.is_absolute() or '..' in path.parts or '\\' in n:
                raise ValueError(f'Unsafe asset name {n!r}')
            if n=='assets/dialo_gui/font/editor_brushes.json' or n.startswith('assets/dialo_gui/textures/editor_brushes/'):
                contents[n]=z.read(member)
        if 'assets/dialo_gui/font/editor_brushes.json' not in contents:
            raise ValueError('Missing exported editor_brushes.json; export .dialog from the editor')
        providers=json.loads(contents['assets/dialo_gui/font/editor_brushes.json']).get('providers',[])
        if not all(any(b.get('assignedUnicode') in p.get('chars',[]) for p in providers) for b in brushes):
            raise ValueError('One or more brush glyphs are missing from font manifest')
        for p in providers:
            raw=p.get('file','')
            if ':' not in raw:raise ValueError('Invalid font texture path')
            ns,tx=raw.split(':',1)
            if f'assets/{ns}/textures/{tx}' not in contents:raise ValueError(f'Missing font PNG: {raw}')
        kotlin=generate_component(data)
    # Write only after all input validation succeeds.
    MAIN.write_text(kotlin)
    target=ROOT/'resourcepack'
    for name,raw in contents.items():
        path=target/name
        path.parent.mkdir(parents=True,exist_ok=True)
        path.write_bytes(raw)
    file=MANIFEST.read_text()
    if BEGIN not in file or END not in file:raise RuntimeError('DemoPackResources.kt lacks generated asset markers')
    replacement=BEGIN+'\n'+''.join(f'        "{name}",\n' for name in sorted(contents))+f'        {END}'
    prefix=file[:file.index(BEGIN)]
    suffix=file[file.index(END)+len(END):]
    # When the generated section is followed by a closing list bracket, drop the trailing comma.
    replacement=replacement.replace(',\n        '+END,'\n        '+END)
    MANIFEST.write_text(prefix+replacement+suffix)
    snapshot=ROOT/'examples/editor/inventory_source.dialog'
    if source.resolve() != snapshot.resolve():shutil.copyfile(source,snapshot)
    print(f'Generated {MAIN.relative_to(ROOT)} ({len(data["layers"])} visual layers); copied {len(contents)} resource-pack assets')

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('input',nargs='?',type=Path,default=ROOT/'examples/editor/inventory_source.dialog')
    run(parser.parse_args().input)
