"""Regression coverage for uploaded 17-layer /jei template and runtime bindings.

Source geometry tests do not replace Kotlin compilation or in-game interaction tests.
"""
import json
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PROJECT = ROOT / 'src/main/resources/dialo_gui/demo-layout/inventory_jei_project.json'
EDITOR = ROOT / 'examples/editor/inventory_jei_live_source.json'
DEMO = ROOT / 'src/main/kotlin/io/terslenk/dialoGui/demo/JeiDemoDialog.kt'
LAYOUT = ROOT / 'src/main/kotlin/io/terslenk/dialoGui/demo/ImportedJeiProjectLayout.kt'
WIDGETS = ROOT / 'src/main/kotlin/io/terslenk/dialoGui/layout/GridWidgets.kt'

OVERLAYS = (
    ('Inventory / Armor Slots', 'Inventory / Armor Items', 'I', 4),
    ('Inventory / Offhand Slot', 'Inventory / Offhand Item', 'I', 1),
    ('Inventory / Inventory', 'Inventory / Inventory Items', 'I', 27),
    ('Inventory / Hotbar', 'Inventory / Hotbar Items', 'I', 9),
)


def absolute_cells(layer, marker):
    return {(layer['offsetX'] + x * layer['cellW'],
             layer['offsetY'] + y * layer['cellH'])
            for y, row in enumerate(layer['grid'])
            for x, c in enumerate(row) if c == marker}


class LiveOverlayInteractionTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.project = json.loads(PROJECT.read_text())
        cls.layers = {layer['name']: layer
                      for layer in cls.project['screens'][0]['data']['layers']}

    def test_exact_uploaded_layout_is_kept_as_editable_17_layers(self):
        self.assertEqual(PROJECT.read_bytes(), EDITOR.read_bytes())
        self.assertEqual(len(self.layers), 17)
        self.assertEqual(len([x for x in self.layers if x.startswith('Inventory / ')]), 13)
        self.assertEqual(len([x for x in self.layers if x.startswith('JEI / ')]), 4)

    def test_all_41_placeholders_align_with_actual_inventory_slots(self):
        self.assertEqual(sum(count for _, _, _, count in OVERLAYS), 41)
        for slot_name, item_name, marker, count in OVERLAYS:
            with self.subTest(region=item_name):
                slots = self.layers[slot_name]
                overlay = self.layers[item_name]
                self.assertEqual(len(absolute_cells(slots, marker)), count)
                self.assertEqual(absolute_cells(slots, marker), absolute_cells(overlay, 'A'))
                self.assertEqual({x for row in overlay['grid'] for x in row if x != ' '}, {'A'})
                self.assertEqual((overlay['renderW'], overlay['renderH']), (16, 16))

    def test_jei_catalog_is_9_by_14_with_real_offset(self):
        catalog = self.layers['JEI / JEI items']
        occupied = [(x, y) for y, row in enumerate(catalog['grid'])
                    for x, ch in enumerate(row) if ch != ' ']
        self.assertEqual(len(occupied), 126)
        self.assertEqual(len({x for x, _ in occupied}), 9)
        self.assertEqual(len({y for _, y in occupied}), 14)
        self.assertEqual((min(x for x, _ in occupied), min(y for _, y in occupied)), (11, 1))
        self.assertEqual((min(x for x, _ in occupied) * catalog['cellW'] + catalog['offsetX'],
                          min(y for _, y in occupied) * catalog['cellH'] + catalog['offsetY']), (206, 24))
        defs = self.project['screens'][0]['data']['itemDefs']
        self.assertEqual(len([entry for entry in defs if entry['char'] != 'A']), 126)
        self.assertEqual(len([entry for entry in defs if entry['char'] == 'A']), 1)

    def test_runtime_only_uses_placeholder_positions_not_placeholder_sprite(self):
        layout = LAYOUT.read_text()
        demo = DEMO.read_text()
        self.assertIn('LIVE_INVENTORY_LAYERS', layout)
        self.assertIn('in LIVE_INVENTORY_LAYERS', layout)
        self.assertIn("'A' -> x to y", layout)
        self.assertIn('liveRegion("Inventory / Inventory Items"', layout)
        self.assertIn('PlayerInventorySnapshot.capture(player.inventory)', demo)
        self.assertIn('playerSlots("storage"', demo)
        self.assertIn('playerSlots("armor"', demo)
        self.assertIn('playerSlots("hotbar"', demo)
        self.assertIn('playerSlots("offhand"', demo)

    def test_only_independent_renderer_and_empty_inventory_slots(self):
        layout = LAYOUT.read_text()
        demo = DEMO.read_text()
        widgets = WIDGETS.read_text()
        self.assertNotIn('independentLayers', layout)
        self.assertNotIn('System.getProperty("dialogui.independentLayers"', demo)
        self.assertIn('GridRenderOrder.LAYER_MAJOR', demo)
        self.assertIn('iconAtRow = catalogAtRow', demo)
        self.assertIn('iconAtRow: ((String, Int) -> Component?)?', widgets)
        self.assertIn('stack?.let { GuiItem("$name/$index", it, enabled = false) }', demo)
        smart = (ROOT / 'src/main/kotlin/io/terslenk/dialoGui/items/SmartItemWidgets.kt').read_text()
        self.assertIn('?.context?.id ?: ""', smart)
        self.assertIn("'A' -> x to y", layout)
        self.assertNotIn("ingredient('A'", layout)

    def test_item_clicks_are_wired_to_safe_inspection_and_filter(self):
        demo = DEMO.read_text()
        widgets = WIDGETS.read_text()
        self.assertIn('state.onInspect(event.event.player, event.context.data)', demo)
        self.assertIn('model.click(item.context.id, instance.scope(', demo)
        self.assertIn('view.set(View.ItemRecipe(id))', demo)
        self.assertIn('itemDetailsDialog(ui, browser, view, screen.id)', demo)
        self.assertIn('"Back to JEI"', demo)
        self.assertIn('"Filter to this item"', demo)
        self.assertIn('onClick: (String) -> ClickEvent<*>?', widgets)
        self.assertIn('?.clickEvent(onClick(id))', widgets)
        self.assertIn('clickEvent(glyph.clickEvent())', widgets)
        self.assertNotIn('player.inventory.addItem(', demo)
        self.assertNotIn('player.inventory.setItem(', demo)


if __name__ == '__main__':
    unittest.main()
