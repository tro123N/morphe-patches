#!/usr/bin/env python3
"""Offline extension-only build on top of the exact official v2.45.0 bundle.

The Java extension is the only module recompiled. All Kotlin hooks and other
extensions come from the input release. A separate local build label is added
to the manifest. No signing, publishing or APK patching is performed.
"""
import argparse
import hashlib
from pathlib import Path
import struct
import subprocess
import tempfile
from zipfile import ZipFile, ZipInfo
import zlib

ROOT = Path(__file__).resolve().parents[1]
UPSTREAM = '0437a3aacf94edb9c26accbe9c9c339048540d546a5393ded4abe09b9f07aed6'
EXTENSION = 'extensions/tro123n-blitzer.mpe'
MANIFEST = 'META-INF/MANIFEST.MF'
LABEL = b'Name: Blitzer.de for Google Maps + bearinmind'


def check(condition, message):
    if not condition:
        raise SystemExit(message)


def verify_dex(data):
    check(data[:8] == b'dex\n038\0' and len(data) >= 112, 'Expected one API 26 DEX')
    check(struct.unpack_from('<I', data, 32)[0] == len(data), 'Wrong DEX length')
    check(struct.unpack_from('<I', data, 8)[0] == zlib.adler32(data[12:]), 'Bad DEX checksum')
    check(hashlib.sha1(data[32:]).digest() == data[12:32], 'Bad DEX signature')
    for name in ['BlitzerDe', 'AppData', 'RequestBudget', 'BlitzerBanner', 'RetryPolicy', 'LoadDiagnostics']:
        check(('Lio/github/tro123n/blitzer/' + name + ';').encode() in data, 'Missing class ' + name)
    check(b'Lio/github/tro123n/blitzer/AppLoadingTest;' not in data, 'Test classes in DEX')


def build(args, tmp):
    classes = tmp / 'classes'
    classes.mkdir()
    sources = sorted((ROOT / 'extensions/blitzer/src/main/java').rglob('*.java'))
    subprocess.run(['javac', '-encoding', 'UTF-8', '-g:source,lines', '-source', '11', '-target', '11',
                    '-Xlint:-options', '-cp', args.android_jar, '-d', classes, *sources], check=True)
    subprocess.run(['python3', 'tests/check_stubs.py', classes], cwd=ROOT, check=True)
    jar = tmp / 'extension.jar'
    with ZipFile(jar, 'w') as archive:
        for path in sorted(classes.rglob('*.class')):
            archive.writestr(ZipInfo(path.relative_to(classes).as_posix()), path.read_bytes())
    subprocess.run([args.tools / 'd8', '--release', '--min-api', '26', '--lib', args.android_jar,
                    '--output', tmp, jar], check=True)
    dex = tmp / 'classes.dex'
    check(list(tmp.glob('*.dex')) == [dex], 'Expected a single DEX file')
    subprocess.run([args.tools / 'dexdump', '-c', dex], check=True)
    data = dex.read_bytes()
    verify_dex(data)
    return data


def package(source, dex, tmp):
    target = tmp / 'patches-2.45.0-blitzer-local.mpp'
    with ZipFile(source) as base:
        check(len(base.namelist()) == len(set(base.namelist())), 'Duplicate ZIP entries')
        manifest = base.read(MANIFEST)
        check(manifest.count(LABEL) == 1, 'Unexpected manifest')
        manifest = manifest.replace(LABEL, LABEL + b' (local build)')
        with ZipFile(target, 'w') as out:
            for info in base.infolist():
                name = info.filename
                data = dex if name == EXTENSION else manifest if name == MANIFEST else base.read(name)
                out.writestr(info, data)
    with ZipFile(source) as base, ZipFile(target) as result:
        check(result.testzip() is None, 'ZIP CRC mismatch')
        check(base.namelist() == result.namelist(), 'Bundle entries changed')
        changed = {n for n in result.namelist() if result.read(n) != base.read(n)}
        check(changed == {EXTENSION, MANIFEST}, 'Unexpected changed entries')
        check(result.read(EXTENSION) == dex and result.read(MANIFEST) == manifest, 'Wrong payload')
        print(f'{len(result.namelist()) - 2} unchanged entries, verified local manifest and extension')
    return target


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('official_bundle', type=Path)
    parser.add_argument('android_jar', type=Path)
    parser.add_argument('tools', type=Path, help='Android SDK build-tools/35.0.0 directory')
    args = parser.parse_args()
    check(hashlib.sha256(args.official_bundle.read_bytes()).hexdigest() == UPSTREAM,
          'Expected the original patches-2.45.0.mpp from tro123N/morphe-patches')
    out = ROOT / 'build/local'
    out.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=out) as folder:
        tmp = Path(folder)
        dex = build(args, tmp)
        mpp = package(args.official_bundle, dex, tmp)
        digest = hashlib.sha256(mpp.read_bytes()).hexdigest()
        mpp.replace(out / mpp.name)
        checksum = f'{digest}  {mpp.name}\n'
        (out / (mpp.name + '.sha256')).write_text(checksum, encoding='ascii')
        print(out / mpp.name)
        print(checksum, end='')


if __name__ == '__main__':
    main()
