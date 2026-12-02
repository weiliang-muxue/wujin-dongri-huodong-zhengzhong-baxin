"""Replay complete x/N screenshots through the shared bear/hunt map recognizers.

Supply private screenshots as arguments; this tool does not copy them into source.
All generated classes, logs, temporary files and Java user files stay under --output.
The optional --apk supplies assets from a packaged build, not Android bytecode execution.
"""
from pathlib import Path
import argparse
import hashlib
import json
import os
import subprocess
import sys
import zipfile


def main():
    p = argparse.ArgumentParser(description=__doc__)
    for name in ("java-home", "opencv-jar", "native-library", "layout", "six-of-six", "two-of-five", "output"):
        p.add_argument("--" + name, type=Path, required=True)
    p.add_argument("--apk", type=Path, help="Read visual assets from this APK instead of the source assets")
    args = p.parse_args()
    source = Path(__file__).resolve().parents[1]
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    temporary = output / "temp"
    classes = output / "classes"
    home = output / "java-home"
    for directory in (temporary, classes, home):
        directory.mkdir(exist_ok=True)
    env = dict(os.environ, TEMP=str(temporary), TMP=str(temporary), PYTHONDONTWRITEBYTECODE="1")
    assets = source / "app/src/main/assets"
    metadata = {"method": "Desktop production recognizers with bitmap adapters; not Android runtime", "source": str(source)}
    if args.apk:
        assets = output / "apk-assets"
        with zipfile.ZipFile(args.apk) as archive:
            for name in archive.namelist():
                if not name.startswith("assets/") or name.endswith("/"):
                    continue
                destination = (assets / name[len("assets/"):]).resolve()
                if not destination.is_relative_to(assets.resolve()):
                    raise ValueError("APK asset path escapes output directory")
                destination.parent.mkdir(parents=True, exist_ok=True)
                destination.write_bytes(archive.read(name))
        metadata["apkSha256"] = hashlib.sha256(args.apk.read_bytes()).hexdigest()
    files = [source / "app/src/main/java" / line for line in (source / "tools/desktop_sources.txt").read_text("utf-8").splitlines() if line]
    files += list((source / "tools/desktop").rglob("*.java"))
    suffix = ".exe" if os.name == "nt" else ""
    java = args.java_home.resolve() / "bin" / ("java" + suffix)
    javac = args.java_home.resolve() / "bin" / ("javac" + suffix)
    properties = ["-Djava.io.tmpdir=" + str(temporary), "-Duser.home=" + str(home)]
    commands = [
        ("compile", [javac, *("-J" + prop for prop in properties), "-encoding", "UTF-8", "-cp", args.opencv_jar.resolve(), "-d", classes, *files]),
        ("replay", [java, *properties, "-Xmx900m", "-cp", os.pathsep.join(map(str, [classes, args.opencv_jar.resolve()])),
                    "cn.local.winterbear.MarchPanelPairReplayCheck", args.native_library.resolve(), assets.resolve(),
                    args.layout.resolve(), args.six_of_six.resolve(), args.two_of_five.resolve(), output / "failures"]),
    ]
    for name, command in commands:
        log = output / (name + ".log")
        with log.open("wb") as stream:
            result = subprocess.run(list(map(str, command)), cwd=output, env=env, stdout=stream, stderr=subprocess.STDOUT)
        metadata[name + "ExitCode"] = result.returncode
        print(log.read_text("utf-8", errors="replace"))
        if result.returncode:
            break
    (output / "result.json").write_text(json.dumps(metadata, ensure_ascii=False, indent=2), "utf-8")
    return result.returncode


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main())
