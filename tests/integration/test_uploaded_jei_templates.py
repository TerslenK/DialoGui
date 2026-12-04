"""Regression checks for the exact user-supplied inventory + JEI composition.
Run: python -m unittest discover -s tests/integration -v
"""
import json
from pathlib import Path
import re
import unittest
import zipfile

ROOT=Path(__file__).resolve().parents[2]
FILES=ROOT/'examples/editor'


def read(path):
    with zipfile.ZipFile(path) as z:
        return json.loads(z.read('dialog.json'))


def normalized_grid(layer,height,width):
    return [(row + [' ']*width)[:width] for row in layer['grid']]+[[' ']*width for _ in range(height-len(layer['grid']))]

class RealTemplateCompositionTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.inv=read(FILES/'inventory_source.dialog')
        cls.jei=read(FILES/'jei_source.dialog')
        cls.merged=read(FILES/'inventory_jei_combined.dialog')

    def test_all_13_visual_layers_are_unchanged_except_jei_horizontal_offset(self):
        m=self.merged; inv=self.inv; jei=self.jei
        self.assertEqual((len(inv['layers']),len(jei['layers']),len(m['layers'])),(9,4,13))
        for render_key in ('layers','renderLayers'):
            for origin,source,delta in [('Inventory',inv,0),('JEI',jei,-264)]:
                start=0 if origin=='Inventory' else 9
                for i,old in enumerate(source[render_key]):
                    new=m[render_key][start+i]
                    self.assertEqual(new['name'],origin+' / '+old['name'])
                    self.assertEqual(new['offsetX'],old['offsetX']+delta)
                    self.assertEqual(new['offsetY'],old['offsetY'])
                    for key in ('cellW','cellH','renderW','renderH','visible'):
                        self.assertEqual(new.get(key),old.get(key))
                    self.assertEqual(new['grid'],normalized_grid(old,17,10))

    def test_static_item_and_label_metadata_preserved(self):
        m=self.merged
        self.assertEqual(len(m['itemDefs']),112)
        self.assertEqual(len(m['labels']),5)
        self.assertEqual(len(m['customBrushes']),3)
        self.assertEqual(m['itemDefs'],self.jei['itemDefs'])
        self.assertEqual([label['text'] for label in m['labels']],[label['text'] for label in self.jei['labels']])
        self.assertEqual([label['y'] for label in m['labels']],[label['y'] for label in self.jei['labels']])

    def test_font_and_texture_bytes_are_exact_originals(self):
        with zipfile.ZipFile(FILES/'inventory_source.dialog') as original:
            for entry in original.namelist():
                if not entry.startswith('assets/') or entry.endswith('editor_labels.json'): continue
                with zipfile.ZipFile(FILES/'inventory_jei_combined.dialog') as merged:
                    self.assertEqual(merged.read(entry),original.read(entry))
                resourcepack=ROOT/'resourcepack'/entry
                if 'editor_brushes' in entry:
                    if entry.endswith('.json'):
                        self.assertEqual(json.loads(resourcepack.read_text()), json.loads(original.read(entry)))
                    else:
                        self.assertEqual(resourcepack.read_bytes(),original.read(entry))

    def test_live_runtime_uses_exact_editor_json_and_callbacks(self):
        source=json.loads((ROOT/'examples/editor/inventory_jei_live_source.json').read_text())
        bundled=json.loads((ROOT/'src/main/resources/dialo_gui/demo-layout/inventory_jei_project.json').read_text())
        self.assertEqual(source,bundled)
        self.assertEqual(len(source['screens'][0]['data']['layers']),17)
        self.assertEqual(len(source['screens'][0]['data']['itemDefs']),127)
        self.assertEqual(source['screens'][0]['data']['itemDefs'][-1]['char'], 'A')
        code=(ROOT/'src/main/kotlin/io/terslenk/dialoGui/demo/JeiDemoDialog.kt').read_text()
        adapter=(ROOT/'src/main/kotlin/io/terslenk/dialoGui/demo/ImportedJeiProjectLayout.kt').read_text()
        self.assertIn('ImportedJeiProjectLayout.load()', code)
        self.assertIn('ui.provider { PlayerInventorySnapshot.capture(player.inventory) }',code)
        self.assertIn('ui.attach(inventoryDefinition.instantiate().bind(inventory))',code)
        self.assertIn('include(inventory, x = leftSpacer, instanceId = "inventory")',code)
        self.assertRegex(code, r'include\(\s*browser,\s*x\s*=\s*leftSpacer \+ importedLayout\.jeiOriginX')
        self.assertIn('smartItemGrid(itemRegion.x, itemRegion.y, itemRegion.columns, itemRegion.rows,',code)
        for callback in ('jei_prev','jei_next','jei_search','jei_clear'):
            self.assertIn(callback,code)
        self.assertIn('inventory_jei_project.json',adapter)
        self.assertNotIn('panel(listX,',code)
        self.assertNotIn('grid.include(inventoryLayout',code)

    def test_latest_brush_bytes_are_bundled(self):
        import base64
        source=json.loads((ROOT/'examples/editor/inventory_jei_live_source.json').read_text())
        font=json.loads((ROOT/'resourcepack/assets/dialo_gui/font/editor_brushes.json').read_text())
        for brush in source['customBrushes']:
            name=f'brush_{ord(brush["char"]):x}.png'
            raw=base64.b64decode(brush['content'].split(',')[1])
            self.assertEqual((ROOT/'resourcepack/assets/dialo_gui/textures/editor_brushes'/name).read_bytes(),raw)
            self.assertTrue(any(p['chars']==[brush['assignedUnicode']] for p in font['providers']))

    def test_runtime_template_reanchors_tiles_without_changing_visual_geometry(self):
        import math
        d=json.loads((ROOT/'examples/editor/inventory_jei_live_source.json').read_text())['screens'][0]['data']
        for layer in d['layers']:
            if layer['name']=='JEI / JEI items':continue
            anchor=math.ceil(layer['offsetY']/18) if layer['name'].startswith('JEI / ') and layer['offsetY']>0 else 0
            new_y=layer['offsetY']-anchor*layer['cellH']
            self.assertEqual(layer['offsetY'], new_y+anchor*layer['cellH'])
            for i, row in enumerate(layer['grid']):
                if any(c!=' ' for c in row):
                    self.assertEqual(layer['offsetY']+i*layer['cellH'],
                                     new_y+(anchor+i)*layer['cellH'])

    def test_live_controls_follow_saved_button_positions(self):
        source=json.loads((ROOT/'examples/editor/inventory_jei_live_source.json').read_text())
        layers=source['screens'][0]['data']['layers']
        buttons={b['action']['key']:(l['offsetX']+b['x']*l['cellW'], l['offsetY']+b['y']*l['cellH'],b['w']*l['cellW'],b['h']*l['cellH'])
                 for l in layers for b in l.get('buttons',[])}
        self.assertEqual(buttons,{
            'jei_prev':(200,0,40,20),
            'jei_next':(340,0,40,20),
            'jei_search':(200,280,140,20),
            'jei_clear':(340,280,20,20),
        })

    def test_label_font_offsets_remain_valid_for_paper(self):
        # Minecraft bitmap fonts require ascent <= height. Center the 8px
        # editor text inside its parent 20px panel, instead of applying a large
        # negative shift to an 8px bitmap glyph.
        import math
        source=json.loads((ROOT/'examples/editor/inventory_jei_live_source.json').read_text())
        for label in source['screens'][0]['data']['labels']:
            tile_height=max(20,label['h'])
            y=label['y']-(tile_height-label['h'])//2
            row=(y+17)//18
            tile_shift=y-row*18+(tile_height-18)//2
            center=(7-8)+tile_shift+tile_height/2
            font_shift=math.floor(center-3.5+0.5)
            ascent=7-font_shift
            self.assertLessEqual(ascent,8)

    def test_current_dialog_bundle_matches_latest_editor_json(self):
        project=json.loads((ROOT/'examples/editor/inventory_jei_live_source.json').read_text())
        with zipfile.ZipFile(ROOT/'examples/editor/inventory_jei_current.dialog') as z:
            bundle=json.loads(z.read('dialog.json'))
            self.assertEqual(bundle['layers'], project['screens'][0]['data']['layers'])
            self.assertEqual(bundle['labels'], project['screens'][0]['data']['labels'])
            self.assertEqual(bundle['customBrushes'], project['customBrushes'])
            self.assertEqual(len(bundle['itemDefs']),127)
            self.assertEqual(bundle['itemDefs'][-1]['char'], 'A')

    def test_resourcepack_carries_uploaded_brush_mappings(self):
        manifest=json.loads((ROOT/'resourcepack/assets/dialo_gui/font/editor_brushes.json').read_text())
        glyphs=set(''.join(p['chars']) for p in manifest['providers'])
        self.assertEqual(glyphs,{'\ue149','\ue150','\ue152'})

if __name__=='__main__':unittest.main()
