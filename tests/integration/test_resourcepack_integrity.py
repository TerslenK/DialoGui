"""Validate checked-in demo resources and ZIP files without launching a Paper server.

This checks all resource file references that the Kotlin installer copies, and all
bitmap font texture references, before those bytes are packaged into the plugin JAR.
"""
import json
import re
import struct
import unittest
import zipfile
from pathlib import Path, PurePosixPath

ROOT = Path(__file__).resolve().parents[2]
PACK = ROOT / 'resourcepack'
MANIFEST = ROOT / 'src/main/kotlin/io/terslenk/dialoGui/assets/DemoPackResources.kt'


def listed_manifest_entries():
    text = MANIFEST.read_text(encoding='utf-8')
    block = text.split('val files: List<String> = listOf(', 1)[1].split('\n    )', 1)[0]
    return re.findall(r'^\s*"([^"]+)"\s*,?\s*$', block, re.M)


def safe_path(name):
    # Reject separators/platform variations and unsafe or ambiguous paths.
    if '\\' in name or name.startswith('/') or name.startswith('//') or '\x00' in name:
        return False
    segments = PurePosixPath(name).parts
    return bool(segments) and all(segment not in ('.', '..') for segment in name.split('/'))


def png_dimensions(path):
    raw = path.read_bytes()[:24]
    if len(raw) != 24 or raw[:8] != b'\x89PNG\r\n\x1a\n' or raw[12:16] != b'IHDR':
        raise ValueError(f'Invalid PNG signature or header: {path}')
    return struct.unpack('>II', raw[16:24])


class ResourcePackIntegrity(unittest.TestCase):
    def test_all_declared_installer_resources_are_safe_and_exist(self):
        files = listed_manifest_entries()
        self.assertGreaterEqual(len(files), 14, 'Unexpectedly empty installer manifest')
        self.assertEqual(len(files), len(set(files)), 'Duplicate resource-pack manifest entries')
        for relative in files:
            with self.subTest(file=relative):
                self.assertTrue(safe_path(relative), 'Unsafe manifest path')
                path = PACK / relative
                self.assertTrue(path.is_file(), 'Missing resource-pack file')
                self.assertGreater(path.stat().st_size, 0)
                if path.suffix == '.png':
                    width, height = png_dimensions(path)
                    self.assertGreater(width, 0)
                    self.assertGreater(height, 0)

    def test_installer_manifest_covers_every_bundled_pack_file(self):
        """A texture present on disk but omitted by DemoPackResources won't reach the server.

        This caught the missing player_background.png and right_arrow.png entries
        that broke /layerproof before its first dialog could be displayed.
        """
        bundled = {path.relative_to(PACK).as_posix()
                   for path in PACK.rglob('*') if path.is_file()}
        installed = set(listed_manifest_entries())
        self.assertEqual(bundled, installed,
                         f'Installer manifest missing: {sorted(bundled - installed)}; '
                         f'unknown installer files: {sorted(installed - bundled)}')

    def test_all_font_textures_are_in_installer_manifest(self):
        installed = set(listed_manifest_entries())
        for font in (PACK / 'assets').glob('*/font/*.json'):
            self.assertIn(font.relative_to(PACK).as_posix(), installed,
                          f'Font missing from installer manifest: {font.name}')
            for provider in json.loads(font.read_text(encoding='utf-8'))['providers']:
                texture_ref = provider.get('file')
                if not texture_ref:
                    continue
                namespace, relative = texture_ref.split(':', 1)
                image = f'assets/{namespace}/textures/{relative}'
                self.assertIn(image, installed,
                              f'{font.name} references texture not installed at runtime: {image}')

    def test_every_bitmap_font_provider_has_a_real_texture(self):
        fonts = list((PACK / 'assets').glob('*/font/*.json'))
        self.assertGreaterEqual(len(fonts), 3)
        for font in fonts:
            providers = json.loads(font.read_text(encoding='utf-8'))['providers']
            self.assertTrue(providers, f'Empty font providers: {font}')
            for provider in providers:
                if provider['type'] != 'bitmap':
                    continue  # e.g. default font also has a space-advance provider
                with self.subTest(font=font.name, file=provider['file']):
                    namespace, location = provider['file'].split(':', 1)
                    self.assertTrue(safe_path(location))
                    image = PACK / 'assets' / namespace / 'textures' / location
                    self.assertTrue(image.is_file(), f'{font.name} refers to missing {image}')
                    w, h = png_dimensions(image)
                    rows = provider['chars']
                    self.assertTrue(rows)
                    self.assertEqual(len({len(row) for row in rows}), 1)
                    self.assertEqual(w % len(rows[0]), 0)
                    self.assertEqual(h % len(rows), 0)
                    self.assertLessEqual(provider['ascent'], provider['height'])

    def test_imported_dialog_assets_have_no_traversal_or_duplicate_paths(self):
        bundles = sorted((ROOT / 'examples/editor').glob('*.dialog'))
        self.assertGreaterEqual(len(bundles), 4)
        for archive in bundles:
            with zipfile.ZipFile(archive) as zip_file:
                names = zip_file.namelist()
                self.assertIn('dialog.json', names, archive.name)
                self.assertEqual(len(names), len(set(names)), f'Duplicate ZIP entries in {archive}')
                for name in names:
                    with self.subTest(zip=archive.name, member=name):
                        self.assertTrue(safe_path(name), 'Unsafe ZIP member')
                        self.assertFalse(name.startswith('assets/') and name.endswith('/../'))
                self.assertIsNone(zip_file.testzip(), f'CRC mismatch in {archive}')


if __name__ == '__main__':
    unittest.main()
