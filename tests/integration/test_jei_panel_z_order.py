"""Regressions: no screenshot strips, correct independent layer + brush rendering."""
import json
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RESOURCE = ROOT / 'resourcepack/assets/dialo_gui'
PROJECT = ROOT / 'src/main/resources/dialo_gui/demo-layout/inventory_jei_project.json'
ADAPTER = ROOT / 'src/main/kotlin/io/terslenk/dialoGui/demo/ImportedJeiProjectLayout.kt'
DEMO = ROOT / 'src/main/kotlin/io/terslenk/dialoGui/demo/JeiDemoDialog.kt'
SCENE = ROOT / 'src/main/kotlin/io/terslenk/dialoGui/layout/GridScene.kt'
GRID = ROOT / 'src/main/kotlin/io/terslenk/dialoGui/layout/GridBuilder.kt'
MANIFEST = ROOT / 'src/main/kotlin/io/terslenk/dialoGui/assets/DemoPackResources.kt'
IMPORTER = ROOT / 'tools/import_jei_project.py'

class NoPanelSlices(unittest.TestCase):
    def test_panel_artwork_is_never_precomposited(self):
        adapter = ADAPTER.read_text()
        demo = DEMO.read_text()
        manifest = MANIFEST.read_text()
        importer = IMPORTER.read_text()
        self.assertIn('gridComponent("dialo_gui:imported_inventory_jei")', adapter)
        self.assertIn('for (source in sources)', adapter)
        self.assertIn("autoTile('M', mainField)", adapter)
        self.assertIn("autoTile('S', subField)", adapter)
        self.assertIn('GridRenderOrder.LAYER_MAJOR', demo)
        self.assertIn('include(importedLayout.createJei(', demo)
        self.assertLess(demo.index('include(importedLayout.createJei('), demo.index('smartItemGrid(itemRegion.x, itemRegion.y,'))
        self.assertNotIn('if (!independentLayers', adapter)
        self.assertNotIn('System.getProperty("dialogui.independentLayers"', demo)
        self.assertNotIn('generate_jei_static_panel', importer)
        self.assertNotIn('generate_inventory_static_panel', importer)
        for name in ('inventory_static_panel.json', 'jei_static_panel.json'):
            self.assertFalse((RESOURCE / 'font' / name).exists())
            manifest_entries = manifest.split('val files: List<String> = listOf(', 1)[1].split('\n    )', 1)[0]
            self.assertNotIn('"assets/dialo_gui/font/' + name + '"', manifest_entries)
        for directory in ('inventory_static', 'jei_static'):
            self.assertFalse((RESOURCE / 'textures' / directory).exists())

    def test_image_glyphs_use_no_text_shadow(self):
        sources = {
            'importer': ADAPTER,
            'autotiles': ROOT / 'src/main/kotlin/io/terslenk/dialoGui/layout/Tileset.kt',
            'legacy_inventory': ROOT / 'src/main/kotlin/io/terslenk/dialoGui/demo/ImportedInventoryLayout.kt',
            'item_icons': ROOT / 'src/main/kotlin/io/terslenk/dialoGui/assets/VanillaItemIcons.kt',
            'grid_sprites': GRID,
        }
        for kind, path in sources.items():
            with self.subTest(kind=kind):
                self.assertIn('shadowColor(ShadowColor.none())', path.read_text())

    def test_large_player_brush_uses_intrinsic_dimensions_and_no_shadow(self):
        project = json.loads(PROJECT.read_text())
        brushes = {brush['char']: brush for brush in project['customBrushes']}
        layer = next(layer for layer in project['screens'][0]['data']['layers']
                     if layer['name'] == 'Inventory / Player Background')
        self.assertEqual((brushes['P']['width'], brushes['P']['height']), (52, 72))
        self.assertEqual((layer['renderW'], layer['renderH']), (16, 16))
        adapter = ADAPTER.read_text()
        grid = GRID.read_text()
        scene = SCENE.read_text()
        self.assertIn('renderSize(char, brush.width, brush.height)', adapter)
        self.assertIn('.shadowColor(ShadowColor.none())', adapter)
        self.assertIn('fun renderSize(char: Char, width: Int, height: Int)', grid)
        self.assertIn('layer.renderDimensionsAt(x, y)', scene)
        self.assertIn('glyphWidth, glyphHeight', scene)

if __name__ == '__main__':
    unittest.main()

class SlotBackgroundSizeRegression(unittest.TestCase):
    def test_editor_geometry_fixture_keeps_native_brushes_and_centered_live_items(self):
        fixture = json.loads((ROOT / 'tests/fixtures/inventory_jei_geometry.json').read_text())
        cells = {layer['name']: layer['cells'] for layer in fixture}
        self.assertEqual(cells['Inventory / Armor Slots'][0], [8, 80, 18, 18])
        self.assertEqual(cells['Inventory / Armor Items'][0], [9, 81, 16, 16])
        self.assertEqual(cells['Inventory / Arrow'], [[133, 98, 18, 18]])
        self.assertEqual(cells['Inventory / Player Background'], [[26, 80, 52, 72]])
        self.assertEqual(cells['JEI / JEI items'][0], [207, 25, 16, 16])
        self.assertEqual(cells['JEI / JEI items'][-1], [351, 259, 16, 16])
