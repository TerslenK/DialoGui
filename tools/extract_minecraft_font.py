"""Embed Minecraft's default bitmap font from a locally installed client JAR.

Usage: python tools/extract_minecraft_font.py path/to/minecraft-client.jar [--check]
Requires Pillow. No downloads; the editor remains a standalone HTML file.
"""
import argparse
import io
import json
from pathlib import Path
import zipfile

from PIL import Image

START = '        // BEGIN MINECRAFT DEFAULT FONT'
END = '        // END MINECRAFT DEFAULT FONT'


def extract_font(jar):
    glyphs = {}
    with zipfile.ZipFile(jar) as archive:
        def read(path):
            return archive.read(path)

        def visit(font):
            namespace, path = font.split(':')
            definition = json.loads(read(f'assets/{namespace}/font/{path}.json'))
            for provider in definition['providers']:
                if provider.get('filter', {}).get('uniform') is True:
                    continue
                if provider['type'] == 'reference':
                    visit(provider['id'])
                elif provider['type'] == 'space':
                    for char, advance in provider['advances'].items():
                        glyphs.setdefault(char, [advance, 0])
                elif provider['type'] == 'bitmap':
                    namespace, path = provider['file'].split(':')
                    image = Image.open(io.BytesIO(read(f'assets/{namespace}/textures/{path}'))).convert('RGBA')
                    chars = provider['chars']
                    width, height = image.width // len(chars[0]), image.height // len(chars)
                    if provider.get('height', 8) != height:
                        raise ValueError('Expected native-resolution default bitmap providers')
                    for cy, row in enumerate(chars):
                        for cx, char in enumerate(row):
                            if char == '\0' or char in glyphs:
                                continue
                            masks = [sum(1 << x for x in range(width)
                                         if image.getpixel((cx * width + x, cy * height + y))[3])
                                     for y in range(height)]
                            # Minecraft trims only the right edge and adds one pixel of advance.
                            advance = max((mask.bit_length() for mask in masks), default=0) + 1
                            glyphs[char] = [advance, 7 - provider['ascent'], *masks]

        visit('minecraft:default')
    return glyphs


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('jar', type=Path)
    parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    glyphs = extract_font(args.jar)
    editor = Path(__file__).resolve().parents[1] / 'editor/js/generated/minecraft-font.js'
    text = editor.read_text(encoding='utf-8')
    block = ['    const MINECRAFT_FONT = {']
    for char, data in sorted(glyphs.items()):
        block.append('        ' + json.dumps(char, ensure_ascii=True) + ':' + json.dumps(data, separators=(',', ':')) + ',')
    block.extend(['    };'])
    replacement = '\n'.join(block)
    start = text.index('    const MINECRAFT_FONT = {')
    end = text.index('    };', start) + len('    };')
    if args.check:
        assert text[start:end] == replacement, 'Embedded font differs from the client assets'
        print(f'Font verified: {len(glyphs)} glyphs match {args.jar.name}')
    else:
        editor.write_text(text[:start] + replacement + text[end:], encoding='utf-8')
        print(f'Updated {len(glyphs)} glyphs from {args.jar.name}; regenerate standalone with python tools/build_editor.py')



if __name__ == '__main__':
    main()
