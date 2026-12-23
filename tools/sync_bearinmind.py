#!/usr/bin/env python3
"""Copies bearinmind's Google Maps patches into this bundle (GPLv3, https://github.com/bearinmindcat/morphe-patches).

Usage: tools/sync_bearinmind.py <bearinmind checkout> <tag>

What is taken, each time anew (the copies here are replaced whole, with this bundle’s exclusions and defaults):
  - patches/src/main/kotlin/org/ungoogled/patches/maps and .../shared, except the excluded features below;
  - from other packages, what those import: the file declaring each imported name, and in turn the files of its
    package declaring the names it uses without an import;
  - extensions/extension (the Maps extension, with its compile-only stub), whole.
Writes vendor/bearinmind.txt with the tag and the commit. Prints "changed" when anything differs from before.
"""
import pathlib
import re
import shutil
import subprocess
import sys

SRC = pathlib.Path(sys.argv[1]).resolve()
TAG = sys.argv[2]
DST = pathlib.Path(__file__).resolve().parent.parent
PKG = 'patches/src/main/kotlin/org/ungoogled/patches'
ROOTS = ['maps', 'shared']
PATCH = re.compile(r'\b(bytecodePatch|resourcePatch|rawResourcePatch)\s*\(')
IMPORT = re.compile(r'^import\s+org\.ungoogled\.patches\.([\w.]+?)(?:\s+as\s+\w+)?\s*$', re.M)

src_pkg = SRC / PKG


def is_patch_file(f):
    return bool(PATCH.search(f.read_text(errors='replace')))


def declares(f, name):
    text = f.read_text(errors='replace')
    return re.search(r'(?m)^\s*(?:(?:private|internal|public|inline|const|data|sealed|enum|abstract|open)\s+)*'
                     r'(?:fun\s+(?:<[^>]*>\s*)?(?:[\w.<>?, ]+\.)?|val\s+(?:[\w.<>?, ]+\.)?|var\s+|class\s+|object\s+|interface\s+|typealias\s+)'
                     + re.escape(name) + r'\b', text) is not None


# Top-level names other files can use (a private one is its file's own).
DECL = re.compile(r'(?m)^(?!private\b)(?:(?:internal|public|inline|const|data|sealed|enum|abstract|open|annotation)\s+)*'
                  r'(?:fun\s+(?:<[^>]*>\s*)?(?:[\w.<>?, ]+\.)?|val\s+(?:[\w.<>?, ]+\.)?|var\s+|class\s+|object\s+|interface\s+|typealias\s+)(\w+)')
WORD = re.compile(r'\b[A-Za-z_]\w*\b')
_decls = {}


def decls(f):
    if f not in _decls:
        _decls[f] = set(DECL.findall(f.read_text(errors='replace')))
    return _decls[f]


def in_roots(p):
    return any(str(p).startswith(str(src_pkg / r) + '/') for r in ROOTS)


# Only remove the public zoom patch. Power saving still needs NavigationCameraHook.
# The separate speed integrations (including their two private hooks) are not shipped.
EXCLUDED = {
    'maps/ui/rectangle/RectangleShapesPatch.kt',
    'maps/ui/navzoom/NavigationZoomControlsPatch.kt',
    'maps/ui/speed/FlockAvoidPatch.kt',
    'maps/ui/speed/FlockCamerasPatch.kt',
    'maps/ui/speed/SpeedCamerasPatch.kt',
    'maps/ui/speed/SpeedingChimePatch.kt',
    'maps/ui/speed/WazeAlertsPatch.kt',
    'maps/ui/speed/WazeFeaturesRowPatch.kt',
    'maps/ui/speed/NavigationMuteHook.kt',
}
DEFAULTS = {
    'maps/ui/speed/NavVoiceFocusPatch.kt': False,
    'maps/ui/black/BlackThemePatch.kt': True,
    'maps/ui/lightmap/LightMapPatch.kt': False,
    'maps/network/ProxyPatch.kt': False,
    'maps/microg/MicrogSupportPatch.kt': True,
}


chosen = set()
for root in ROOTS:
    chosen.update((src_pkg / root).rglob('*.kt'))
excluded = {src_pkg / path for path in EXCLUDED}
chosen -= excluded
for path in DEFAULTS:
    if src_pkg / path not in chosen:
        sys.exit(f'Missing Maps patch: {path}. Check the upstream selection before syncing.')
todo = list(chosen)
while todo:
    f = todo.pop()
    text = f.read_text(errors='replace')
    wanted = []
    for imp in IMPORT.findall(text):
        parts = imp.split('.')
        # The longest prefix that is a package directory; the rest is the name imported (or *).
        for n in range(len(parts), 0, -1):
            d = src_pkg.joinpath(*parts[:n])
            if d.is_dir():
                break
        else:
            continue
        rest = parts[n:]
        if not rest:
            continue
        files = sorted(d.glob('*.kt'))
        wanted += files if rest[0] == '*' else [p for p in files if rest[0] in decls(p)]
    if not in_roots(f):
        # Names of its own package it uses without an import: the files declaring them.
        words = set(WORD.findall(text))
        wanted += [p for p in sorted(f.parent.glob('*.kt')) if p != f and decls(p) & words]
    for p in wanted:
        if p not in chosen and p not in excluded:
            if is_patch_file(p) and not in_roots(p):
                print(f'note: {p.relative_to(src_pkg)} declares patches')
            chosen.add(p)
            todo.append(p)


def tree(base, files):
    return {str(p.relative_to(base)): p for p in files}


def bundle_file(p):
    data = p.read_bytes()
    if p.is_relative_to(src_pkg) and (path := p.relative_to(src_pkg).as_posix()) in DEFAULTS:
        # Fail before copying if upstream changed the declaration. Newer Manager versions
        # prefer the availability resolver over the static default. Keep root mount excluded.
        if len(re.findall(rb'(?m)^    default = (?:true|false),', data)) != 1:
            sys.exit(f'Unknown patch default in {path}')
        default = b'true' if DEFAULTS[path] else b'false'
        data = re.sub(rb'(?m)^    default = (?:true|false),', b'    default = ' + default + b',', data)
        if path == 'maps/ui/speed/NavVoiceFocusPatch.kt':
            # Chime and BlitzerVoice make their own audio focus requests in this bundle.
            data = data.replace(b'if (c.type.startsWith("Lorg/ungoogled/"))',
                                b'if (c.type.startsWith("Lorg/ungoogled/") || c.type.startsWith("Lio/github/tro123n/blitzer/"))')
        if path == 'maps/microg/MicrogSupportPatch.kt':
            mount = b'if (installer == InstallerType.MOUNT) PatchAvailability.UNAVAILABLE else PatchAvailability.'
            if data.count(mount) != 1:
                sys.exit(f'Unknown microG availability in {path}')
            data = data.replace(mount + b'DISABLED', mount + b'ENABLED')
        return data
    if p.as_posix().endswith('/org/ungoogled/ui/Shapes.java'):
        data = data.replace(b"// Shown by default in microG Maps: the You and Contribute tabs hold the account's\n"
                            b"        // saved lists and contributions.",
                            b"// Show the native tabs by default and respect an explicit choice to hide them.")
        return data.replace(b'getBoolean(KEY_HIDE_TABS, !microgPatched())', b'getBoolean(KEY_HIDE_TABS, false)')
    return data


def copy_set(src_base, dst_base, files):
    """Replaces dst_base with exactly [files] (relative to src_base). Returns whether anything differed."""
    want = tree(src_base, files)
    have = tree(dst_base, [p for p in dst_base.rglob('*') if p.is_file()]) if dst_base.exists() else {}
    changed = set(want) != set(have) or any(bundle_file(want[k]) != have[k].read_bytes() for k in want)
    if changed:
        shutil.rmtree(dst_base, ignore_errors=True)
        for rel, p in want.items():
            out = dst_base / rel
            out.parent.mkdir(parents=True, exist_ok=True)
            out.write_bytes(bundle_file(p))
            shutil.copymode(p, out)
    return changed


changed = copy_set(src_pkg, DST / PKG, chosen)
ext_src = SRC / 'extensions/extension'
ext_files = [p for p in ext_src.rglob('*') if p.is_file() and 'build' not in p.relative_to(ext_src).parts
             and '.gradle' not in p.relative_to(ext_src).parts]
changed |= copy_set(ext_src, DST / 'extensions/extension', ext_files)

commit = subprocess.run(['git', '-C', str(SRC), 'rev-parse', 'HEAD'], capture_output=True, text=True).stdout.strip()
info = DST / 'vendor/bearinmind.txt'
info.parent.mkdir(exist_ok=True)
text = (f'bearinmind patches {TAG} ({commit})\n'
        'Source: https://github.com/bearinmindcat/morphe-patches -- GPLv3, by bearinmindcat.\n'
        'Copied by tools/sync_bearinmind.py: patches/src/main/kotlin/org/ungoogled/patches/{maps,shared} (and what they '
        'import), extensions/extension. Patch exclusions, selection and tab defaults applied during import.\n')
old = info.read_text() if info.exists() else ''
if old != text:
    info.write_text(text)
    changed = True
print(f'{len(chosen)} patch files, {len(ext_files)} extension files')
print('changed' if changed else 'unchanged')
