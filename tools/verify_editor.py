"""Run both editor modes and asset checks without changing generated files.

Requires Node.js 24+, Python 3.12+ and tests/requirements.txt.
Run from any directory: python -B tools/verify_editor.py
The first failed check stops the run and returns its exit code.
"""
from pathlib import Path
import os
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]


def main():
    environment = os.environ.copy()
    environment['PYTHONDONTWRITEBYTECODE'] = '1'
    environment.pop('DIALOGUI_EDITOR_SOURCE', None)
    checks = [
        ('Standalone editor', ['node', '--test', 'tests/editor/GridEditor.test.cjs'], {}),
        ('Modular editor', ['node', '--test', 'tests/editor/GridEditor.test.cjs'],
         {'DIALOGUI_EDITOR_SOURCE': 'modular'}),
        ('Standalone bundle parity', [sys.executable, '-B', 'tools/build_editor.py', '--check'], {}),
        ('Embedded item catalog parity', [sys.executable, '-B', 'tools/embed_item_icons.py', '--check'], {}),
        ('Python integration suite', [sys.executable, '-B', '-m', 'unittest',
                                      'discover', '-s', 'tests/integration', '-v'], {}),
        ('Inventory/JEI assets and slots', [sys.executable, '-B', 'tools/test_jei_player_inventory.py'], {}),
    ]
    for label, command, overrides in checks:
        print(f'\n{label}', flush=True)
        try:
            subprocess.run(command, cwd=ROOT, env=environment | overrides, check=True)
        except subprocess.CalledProcessError as error:
            print(f'{label} failed (exit {error.returncode}).', file=sys.stderr)
            return error.returncode
        except OSError as error:
            print(f'Could not run {label}: {error}', file=sys.stderr)
            return 1
    print('\nAll editor and asset checks passed.', flush=True)
    return 0


if __name__ == '__main__':
    sys.exit(main())
