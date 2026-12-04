"""Maintainer tool: embed the library's native icon catalog in the standalone editor."""
import argparse
import base64
import json
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/io/terslenk/dialoGui/item-assets/26.3"


def payload():
    catalog = json.loads((ASSETS / "catalog.json").read_text(encoding="utf-8"))
    order = json.loads((ASSETS / "editor-order.json").read_text(encoding="utf-8"))
    ids = order["items"]
    if order["minecraftVersion"] != catalog["minecraftVersion"] or len(set(ids)) != len(ids) or set(ids) != set(catalog["icons"]):
        raise ValueError("Creative order must cover every bundled item exactly once")
    atlases = sorted({icon["atlas"] for icon in catalog["icons"].values()})
    return {"version": catalog["minecraftVersion"], "cellSize": catalog["cellSize"], "order": ids,
            "icons": {id: [atlases.index(v["atlas"]), v["x"], v["y"]] for id, v in catalog["icons"].items()},
            "atlases": ["data:image/png;base64," + base64.b64encode((ASSETS / file).read_bytes()).decode("ascii") for file in atlases]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    path = ROOT / "editor/js/generated/native-item-icons.js"
    source = path.read_text(encoding="utf-8")
    block = "// BEGIN BUNDLED ITEM ICONS\n    const BUNDLED_ITEM_ICONS = " + json.dumps(payload(), separators=(",", ":")) + ";\n    // END BUNDLED ITEM ICONS"
    updated, count = re.subn(r"// BEGIN BUNDLED ITEM ICONS.*?// END BUNDLED ITEM ICONS", lambda _: block, source, flags=re.S)
    if count != 1:
        raise ValueError("Expected one bundled item icon marker")
    if args.check:
        if source != updated:
            raise SystemExit("Editor item assets are stale; run python tools/embed_item_icons.py")
        print("Editor icons match the bundled library assets")
    else:
        path.write_text(updated, encoding="utf-8")
        print(f"Updated {len(payload()['order'])} native item icons; regenerate standalone with python tools/build_editor.py")


if __name__ == "__main__":
    main()
