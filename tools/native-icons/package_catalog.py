"""Maintainer-only: package a validated native catalog and compact vanilla model assets."""
import hashlib
import json
from pathlib import Path
import shutil
import struct
import zipfile

ROOT = Path(__file__).resolve().parents[2]
WORK = ROOT / "build/native-icons"


def main():
    source = WORK / "catalog"
    catalog = json.loads((source / "catalog.json").read_text())
    version = catalog["minecraftVersion"]
    if version != "26.3":
        raise RuntimeError("Review and update the exporter before packaging another version")
    icons = catalog["icons"]
    if catalog["missing"] or len(icons) != catalog["registeredItems"]:
        raise RuntimeError("Native catalog is incomplete; inspect missing/failed entries first")
    if "Too many items" in (WORK / "client.log").read_text(encoding="utf-8", errors="replace"):
        raise RuntimeError("Client skipped items due to atlas capacity; export smaller batches")
    client = WORK / "client.jar"
    version_info = json.loads((WORK / "version.json").read_text())
    digest = hashlib.sha1(client.read_bytes()).hexdigest()
    if digest != version_info["downloads"]["client"]["sha1"]:
        raise RuntimeError("Client hash does not match the version metadata")
    destination = ROOT / "src/main/resources/io/terslenk/dialoGui/item-assets" / version
    destination.mkdir(parents=True, exist_ok=True)
    assets = destination / "models.zip"
    prefixes = ("assets/minecraft/items/", "assets/minecraft/models/", "assets/minecraft/textures/")
    with zipfile.ZipFile(client) as archive, zipfile.ZipFile(assets, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as output:
        for name in sorted(archive.namelist()):
            if name.startswith(prefixes) and not name.endswith("/"):
                entry = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
                entry.compress_type = zipfile.ZIP_DEFLATED
                output.writestr(entry, archive.read(name))
    for filename in sorted({entry["atlas"] for entry in icons.values()}):
        path = source / filename
        data = path.read_bytes()
        if data[:8] != b"\x89PNG\r\n\x1a\n":
            raise RuntimeError(f"Invalid atlas: {filename}")
        width, height = struct.unpack(">II", data[16:24])
        for item in (entry for entry in icons.values() if entry["atlas"] == filename):
            if item["x"] < 0 or item["y"] < 0 or item["x"] + catalog["cellSize"] > width or item["y"] + catalog["cellSize"] > height:
                raise RuntimeError(f"Atlas cell out of bounds: {filename}")
        shutil.copyfile(path, destination / filename)
    catalog["formatVersion"] = 1
    catalog["sourceClientSha1"] = digest
    catalog["modelAssetsSha256"] = hashlib.sha256(assets.read_bytes()).hexdigest()
    (destination / "catalog.json").write_text(json.dumps(catalog, separators=(",", ":")), encoding="utf-8")
    print(f"Packaged {len(icons)} native icons; {sum(p.stat().st_size for p in destination.iterdir() if p.is_file()) / 1e6:.2f} MB total")


if __name__ == "__main__":
    main()
