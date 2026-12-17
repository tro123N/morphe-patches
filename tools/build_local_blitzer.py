#!/usr/bin/env python3
"""Offline full build for a review bundle when Gradle's GitHub Packages plugin is unavailable.

Requires JDK 21, the Gradle 9.7.1 distribution, Android API 36, D8 9.6.3, the
Morphe desktop CLI containing patcher 2.0.0, and Gson 2.14.0. See docs/build.md.
This compiles both Java extensions AND the Kotlin hooks. No release APK, previous
bundle, signing key, network access or account is required.
"""
import argparse
import hashlib
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import tempfile
import time
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo
import zlib

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "build/local"
# These versions were tested together. Do not silently compile the hooks against another ABI.
JARS = {
    "cli": "deb5d931f3899b20a119637473d338c52585f0c561b5d8b2856b916fe90163b5",
    "gson": "2cbd119bf1961c28788310963dc80ba65f58cdeec1dd139c8bdb1240faa2c36f",
    "r8": "1b6a1ae2e088c7821256c71e1e5df7b0d0b1e4ed397bede779bfe116754895ac",
}


def check(condition, message):
    if not condition:
        raise SystemExit(message)


def verify_dex(data, version):
    check(len(data) >= 112 and data[:8] == b"dex\n" + version + b"\0", "Unexpected DEX version")
    check(struct.unpack_from("<I", data, 32)[0] == len(data), "Wrong DEX length")
    check(struct.unpack_from("<I", data, 8)[0] == zlib.adler32(data[12:]), "Bad DEX checksum")
    check(hashlib.sha1(data[32:]).digest() == data[12:32], "Bad DEX signature")


def write(archive, name, data):
    # Fixed ZIP metadata for a reproducible build.
    entry = ZipInfo(name, (1980, 2, 1, 0, 0, 0))
    entry.external_attr = 0o100644 << 16
    archive.writestr(entry, data, compress_type=ZIP_DEFLATED, compresslevel=9)


def run(*cmd):
    subprocess.run([str(x) for x in cmd], cwd=ROOT, check=True)


def classpath(*parts):
    return os.pathsep.join(map(str, parts))


def java(tmp, module, name, sdk, *deps):
    classes = tmp / name
    classes.mkdir()
    src = ROOT / "extensions" / module / "src/main/java"
    run("javac", "-encoding", "UTF-8", "-g:source,lines", "-source", 11, "-target", 11, "-Xlint:-options",
        "-cp", classpath(sdk, *deps), "-d", classes, *sorted(src.rglob("*.java")))
    if name == "blitzer":
        run(sys.executable, "tests/check_stubs.py", classes)
    jar = tmp / (name + ".jar")
    with ZipFile(jar, "w") as archive:
        for path in sorted(classes.rglob("*.class")):
            write(archive, path.relative_to(classes).as_posix(), path.read_bytes())
    return jar


def kotlin(tmp, args):
    version = tmp / "PatchVersion.kt"
    version.write_text("package io.github.tro123n.blitzer.patches\n"
                       f'internal const val PATCH_VERSION = "{args.version}"\n', encoding="utf-8")
    jar = tmp / "hooks.jar"
    run("java", "-Xmx2250m", "-cp", args.gradle / "lib/*", "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
        "-no-stdlib", "-no-reflect", "-jvm-target", 11, "-cp", classpath(args.cli, args.gson),
        "-module-name", "io.github.tro123n_patches", "-d", jar, "patches/src/main/kotlin", version)
    return jar


def dex(tmp, args, jar, api, *deps):
    folder = tmp / (jar.stem + "-dex")
    folder.mkdir()
    cp = [arg for path in deps for arg in ("--classpath", path)]
    run("java", "-Xmx1800m", "-cp", args.r8, "com.android.tools.r8.D8", "--release", "--min-api", api,
        "--lib", args.sdk, *cp, "--output", folder, jar)
    file = folder / "classes.dex"
    check(list(folder.glob("*.dex")) == [file], f"Expected exactly one DEX for {jar.name}")
    data = file.read_bytes()
    verify_dex(data, b"039" if api == 29 else b"038")
    return data


def manifest(version, epoch):
    build = (ROOT / "patches/build.gradle.kts").read_text(encoding="utf-8")
    fields = dict(re.findall(r'^        (\w+) = "([^"]+)"', build, re.MULTILINE))
    catalog = (ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8")
    check('morphe-patcher = "2.0.0"' in catalog, "Review the patcher dependency first")
    rows = [("Manifest-Version", "1.0"), ("Name", fields["name"]), ("Description", fields["description"]),
            ("Version", version), ("Timestamp", str(epoch * 1000))]
    rows.extend((name.title(), fields[name]) for name in ("source", "author", "contact", "website", "license"))
    rows.append(("Patcher-Version", "2.0.0"))
    result = bytearray()
    for key, value in rows:
        line = f"{key}: {value}".encode("utf-8")
        result.extend(line[:72])
        for i in range(72, len(line), 71):
            result.extend(b"\r\n " + line[i:i + 71])
        result.extend(b"\r\n")
    return bytes(result) + b"\r\n"


def build(tmp, args):
    app = java(tmp, "blitzer", "blitzer", args.sdk)
    stubs = java(tmp, "extension/stub", "stubs", args.sdk)
    vendor = java(tmp, "extension", "vendor", args.sdk, stubs)
    hooks = kotlin(tmp, args)
    content = {
        "META-INF/MANIFEST.MF": manifest(args.version, args.epoch),
        "extensions/tro123n-blitzer.mpe": dex(tmp, args, app, 26),
        "extensions/extension.mpe": dex(tmp, args, vendor, 29, stubs),
        "classes.dex": dex(tmp, args, hooks, 26, args.cli, args.gson),
    }
    for cls in ("BlitzerDe", "MapsAppearance", "Messradar", "BlitzerService", "StreetModels"):
        check(f"Lio/github/tro123n/blitzer/{cls};".encode() in content["extensions/tro123n-blitzer.mpe"],
              "Missing Android extension class " + cls)
    with ZipFile(hooks) as library:
        for name in library.namelist():
            if name.endswith((".class", ".kotlin_module")):
                data = library.read(name)
                if name.endswith(".class"):
                    check(int.from_bytes(data[6:8], "big") == 55, "Not targeting JVM 11")
                content[name] = data
    check("io/github/tro123n/blitzer/patches/BitChordPatchKt.class" in content, "Missing Maps theme")
    target = tmp / f"patches-{args.version}.mpp"
    with ZipFile(target, "w") as result:
        for name, data in content.items():
            write(result, name, data)
    with ZipFile(target) as result:
        check(result.testzip() is None, "Bad ZIP CRC")
        check(all(result.read(key) == value for key, value in content.items()), "Payload changed")
    return target


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("sdk", "gradle", *JARS):
        parser.add_argument("--" + name, type=lambda s: Path(s).expanduser().resolve(), required=True)
    parser.add_argument("--version", default="2.52.0-bitchord.1")
    args = parser.parse_args()
    args.epoch = int(os.environ.get("SOURCE_DATE_EPOCH", int(time.time())))
    check(re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+-[a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)*", args.version),
          "Select a local pre-release version")
    check(args.sdk.is_file(), "Specify the path to android.jar")
    check((args.gradle / "lib/kotlin-compiler-embeddable-2.4.0.jar").is_file(), "Specify Gradle 9.7.1 home")
    for name, expected in JARS.items():
        path = getattr(args, name)
        check(path.is_file() and hashlib.sha256(path.read_bytes()).hexdigest() == expected,
              f"Missing or unexpected file for --{name}. See docs/build.md")
    OUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=OUT) as folder:
        result = build(Path(folder), args)
        digest = hashlib.sha256(result.read_bytes()).hexdigest()
        target = result.replace(OUT / result.name)
        (OUT / (target.name + ".sha256")).write_text(f"{digest}  {target.name}\n", encoding="ascii")
        print(f"{target.relative_to(ROOT)}  {digest}")


if __name__ == "__main__":
    main()
