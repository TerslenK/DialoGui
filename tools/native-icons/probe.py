"""Isolated Minecraft 26.3 icon export. Requires Python 3.11+ and a JDK 25+.

Only build/native-icons is written. Existing Minecraft assets/libraries are read-only caches.
No launcher account files, access tokens, worlds, or normal client settings are used.
"""
import argparse
import concurrent.futures
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[2]
WORK = ROOT / "build/native-icons"
VERSION = "26.3"


def fetch(url, destination, sha1=None, candidates=()):
    def valid(path):
        return path.is_file() and (sha1 is None or hashlib.sha1(path.read_bytes()).hexdigest() == sha1)
    if valid(destination):
        return destination
    destination.parent.mkdir(parents=True, exist_ok=True)
    for path in candidates:
        if valid(path):
            shutil.copyfile(path, destination)
            return destination
    temporary = destination.with_suffix(destination.suffix + ".download")
    try:
        with urllib.request.urlopen(url, timeout=90) as response, temporary.open("wb") as output:
            shutil.copyfileobj(response, output)
        if sha1 and hashlib.sha1(temporary.read_bytes()).hexdigest() != sha1:
            raise RuntimeError(f"Hash mismatch: {destination.name}")
        temporary.replace(destination)
    finally:
        temporary.unlink(missing_ok=True)
    return destination


def allowed(library):
    if "natives-windows-arm64" in library["name"] or "natives-windows-x86" in library["name"]:
        return False
    result = not library.get("rules")
    for rule in library.get("rules", []):
        system = rule.get("os", {})
        if system.get("name", "windows") != "windows":
            continue
        if system.get("arch") and system["arch"] not in ("x86_64", "amd64"):
            continue
        result = rule["action"] == "allow"
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jdk", type=Path, required=True)
    parser.add_argument("--minecraft", type=Path, default=Path(os.environ.get("APPDATA", "~")) / ".minecraft")
    parser.add_argument("--nova-pack", type=Path)
    parser.add_argument("--nova-model", default="nova:unknown_item_filter")
    parser.add_argument("--prepare-only", action="store_true")
    parser.add_argument("--catalog", action="store_true", help="Export every vanilla default item for a library release")
    parser.add_argument("--compare", action="store_true", help="Also compare with the compiled DialoGui software renderer (requires --nova-pack)")
    args = parser.parse_args()
    if args.catalog and (args.nova_pack or args.compare):
        parser.error("--catalog must use unmodified vanilla assets; omit --nova-pack and --compare")
    if args.compare and not args.nova_pack:
        parser.error("--compare requires --nova-pack for the Nova sample")
    if args.compare and args.nova_model != "nova:unknown_item_filter":
        parser.error("The fixed comparison sample currently requires nova:unknown_item_filter")
    if sys.platform != "win32":
        parser.error("This initial prototype launcher currently supports Windows x64 only")
    WORK.mkdir(parents=True, exist_ok=True)
    import msvcrt
    lock = (WORK / "probe.lock").open("a+b")
    lock.write(b"0")
    lock.flush()
    lock.seek(0)
    try:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
    except OSError:
        raise RuntimeError("Another icon probe is running; wait for it to finish") from None
    manifest = json.loads(fetch("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json",
        WORK / "manifest.json", candidates=[ROOT / "build/native-render-manifest.json"]).read_text())
    version_entry = next(v for v in manifest["versions"] if v["id"] == VERSION)
    version = json.loads(fetch(version_entry["url"], WORK / "version.json", version_entry.get("sha1"),
        [ROOT / "build/native-render-version.json"]).read_text())
    client = version["downloads"]["client"]
    client_jar = fetch(client["url"], WORK / "client.jar", client["sha1"],
        [ROOT / f"run/plugins/DialoGui/client-{VERSION}.jar", args.minecraft / f"versions/{VERSION}/{VERSION}.jar"])
    libraries = [x["downloads"]["artifact"] for x in version["libraries"] if allowed(x) and "artifact" in x.get("downloads", {})]
    print(f"Preparing {len(libraries)} matching libraries; reusing local files where possible.", flush=True)
    def library(artifact):
        return fetch(artifact["url"], WORK / "libraries" / artifact["path"], artifact["sha1"],
            [args.minecraft / "libraries" / artifact["path"], ROOT / "run/libraries" / artifact["path"]])
    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
        jars = list(pool.map(library, libraries))

    index_info = version["assetIndex"]
    assets = WORK / "assets"
    index = json.loads(fetch(index_info["url"], assets / "indexes" / (index_info["id"] + ".json"),
        index_info["sha1"], [args.minecraft / "assets/indexes" / (index_info["id"] + ".json")]).read_text())
    # Keep startup metadata and UI assets, but omit audio and unused translations (~468 MB).
    needed = [(name, data) for name, data in index["objects"].items()
              if not name.startswith("minecraft/sounds/") and
              ("/lang/" not in name or name.endswith("/lang/en_us.json"))]
    print(f"Preparing {len(needed)} visual/startup assets ({sum(d['size'] for _, d in needed) / 1e6:.1f} MB); audio assets excluded.", flush=True)
    def asset(entry):
        _, data = entry
        digest = data["hash"]
        relative = f"objects/{digest[:2]}/{digest}"
        return fetch(f"https://resources.download.minecraft.net/{digest[:2]}/{digest}", assets / relative, digest,
            [args.minecraft / "assets" / relative])
    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
        list(pool.map(asset, needed))

    natives = WORK / "natives"
    natives.mkdir(exist_ok=True)
    for jar in jars:
        if "natives-windows" in jar.name:
            with zipfile.ZipFile(jar) as archive:
                for entry in archive.infolist():
                    if entry.filename.endswith(".dll"):
                        # Flatten only native DLLs; never extract arbitrary archive paths.
                        (natives / Path(entry.filename).name).write_bytes(archive.read(entry))

    classes = WORK / "classes"
    classes.mkdir(exist_ok=True)
    classpath = os.pathsep.join(map(str, [client_jar, *jars]))
    sources = list((ROOT / "tools/native-icons/src").glob("*.java"))
    if subprocess.run([str(args.jdk / "bin/javac.exe"), "--release", "25", "-cp", classpath,
        "-d", str(classes), *map(str, sources)]).returncode:
        raise RuntimeError("Prototype compilation failed; see compiler output above")
    agent = WORK / "icon-probe.jar"
    with zipfile.ZipFile(agent, "w", zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nPremain-Class: io.terslenk.dialogui.probe.IconProbeAgent\n\n")
        for path in classes.rglob("*.class"):
            archive.write(path, path.relative_to(classes).as_posix())

    game = WORK / "game"
    game.mkdir(exist_ok=True)
    packs = []
    if args.nova_pack:
        source = args.nova_pack.resolve(strict=True)
        (game / "resourcepacks").mkdir(exist_ok=True)
        shutil.copyfile(source, game / "resourcepacks/nova-probe.zip")
        packs.append("file/nova-probe.zip")
    (game / "options.txt").write_text("\n".join([
        "version:0", "guiScale:4", "maxFps:30", "enableVsync:false", "onboardAccessibility:false",
        "soundCategory_master:0.0", "pauseOnLostFocus:false", "showSubtitles:false",
        "resourcePacks:" + json.dumps(packs), "incompatibleResourcePacks:[]", "" ]))
    output = WORK / ("catalog" if args.catalog else "output")
    output.mkdir(exist_ok=True)
    command = [str(args.jdk / "bin/java.exe"), "-Xmx2G", "-XX:StackShadowPages=32",
        "--enable-native-access=ALL-UNNAMED", "--add-exports", "java.base/jdk.internal.misc=ALL-UNNAMED",
        f"-javaagent:{agent}", f"-Djava.library.path={natives}",
        f"-Dorg.lwjgl.system.SharedLibraryExtractPath={natives}",
        f"-Ddialogui.probe.output={output}"]
    if args.nova_pack:
        command.append(f"-Ddialogui.probe.novaModel={args.nova_model}")
    if args.catalog:
        command.append("-Ddialogui.probe.catalog=true")
    command += ["-cp", os.pathsep.join([str(agent), classpath]), version["mainClass"],
        "--username", "IconProbe", "--version", VERSION, "--gameDir", str(game),
        "--assetsDir", str(assets), "--assetIndex", index_info["id"],
        "--uuid", "00000000000000000000000000000001", "--accessToken", "0",
        "--versionType", "release", "--width", "1440" if args.catalog else "1280",
        "--height", "1080" if args.catalog else "720"]
    if args.prepare_only:
        print("Prototype compiled successfully. Run again without --prepare-only to export.")
        return
    for name in ("result.json", "failure.txt"):
        (output / name).unlink(missing_ok=True)
    print("Starting isolated Minecraft renderer; log: " + str(WORK / "client.log"), flush=True)
    with (WORK / "client.log").open("w", encoding="utf-8") as log:
        process = subprocess.Popen(command, cwd=game, stdout=log, stderr=subprocess.STDOUT,
            creationflags=subprocess.CREATE_NO_WINDOW)
        try:
            status = process.wait(timeout=180)
        except subprocess.TimeoutExpired:
            process.terminate()
            process.wait(timeout=15)
            raise RuntimeError("Native renderer timed out; see build/native-icons/client.log") from None
    if status or not (output / "result.json").is_file():
        raise RuntimeError(f"Native render failed (exit {status}); see build/native-icons/client.log")
    print((output / "result.json").read_text())
    print("Native images: " + str(output))
    if args.compare:
        compiled = ROOT / "build/classes/kotlin/main"
        stdlibs = sorted((ROOT / "run/libraries/org/jetbrains/kotlin/kotlin-stdlib").glob("*/*.jar"))
        if not compiled.is_dir() or not stdlibs:
            raise RuntimeError("For comparison, run gradlew classes and provide the test server's kotlin-stdlib first")
        comparison_cp = os.pathsep.join([str(classes), str(compiled), str(stdlibs[-1]), classpath])
        if subprocess.run([str(args.jdk / "bin/java.exe"), "-cp", comparison_cp,
            "io.terslenk.dialogui.probe.RenderComparison", str(output), str(client_jar), str(args.nova_pack.resolve())]).returncode:
            raise RuntimeError("Comparison validation failed; see output above")


if __name__ == "__main__":
    main()
