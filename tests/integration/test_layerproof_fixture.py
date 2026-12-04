"""Source-level checks for the unflattened Phase 0 client test fixture.

These checks do not replace an actual server/client screenshot and click test.
"""
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
FIXTURE = ROOT / 'src/main/kotlin/io/terslenk/dialoGui/demo/LayerProofDialog.kt'
PLUGIN = ROOT / 'src/main/kotlin/io/terslenk/dialoGui/demo/DialoGuiTestPlugin.kt'


class LayerProofFixtureTest(unittest.TestCase):
    def test_fixture_retains_three_separate_visual_layers(self):
        text = FIXTURE.read_text(encoding='utf-8')
        self.assertEqual(text.count('                    layer {'), 3)
        self.assertIn('autoTile(\'M\', background)', text)
        self.assertIn('autoTile(\'S\', slot)', text)
        self.assertIn("ingredient('D', iconAt(13))", text)
        self.assertIn("ingredient('E', iconAt(49))", text)
        self.assertIn('renderOrder = GridRenderOrder.LAYER_MAJOR', text)
        self.assertIn('hoverEvent(tooltip).clickEvent(onClick)', text)
        self.assertNotIn('inventory_static_panel', text)
        self.assertNotIn('jei_static_panel', text)

    def test_fixture_is_registered_and_built_before_pack_export(self):
        source = PLUGIN.read_text(encoding='utf-8')
        self.assertIn('register("layerproof")', source)
        self.assertIn('showDialog(layerProofDialog)', source)
        self.assertIn('layerProofDialog = LayerProofDialog.create(guiBuilder, icons)', source)
        self.assertLess(source.index('layerProofDialog = LayerProofDialog.create(guiBuilder, icons)'),
                        source.index('jeiDemo.prepareResources()'))


if __name__ == '__main__':
    unittest.main()
