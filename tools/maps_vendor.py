"""Reproducible Maps-only variant of the imported sources. Never modify the upstream checkout."""
import re
from pathlib import Path


def cut(text, start, end, replacement=""):
    """Delimit whole integration blocks. Fail on upstream drift before replacing the local copy."""
    if text.count(start) != 1 or text.count(end) != 1:
        raise ValueError(f"review changed upstream integration at {start!r}")
    a = text.index(start)
    b = text.index(end, a)
    return text[:a] + replacement + text[b:]


def adapt(name, text):
    if name == 'CustomizationActivity.java':
        text = cut(text, '        if (Shapes.wazeAlertsPatched()) {',
                   '    /** "Speed cameras: 42 cameras around you"', '    }\n\n')
        text = text.replace("speed cameras and Waze's alerts", "speed cameras")
        text = text.replace("screen's Waze page", "screen's driving page")
    elif name == 'BlackThemePatch.kt':
        # The default day/night BitChord palette needs separate surface greys.
        # Explicitly selecting the independent AMOLED option still pins the theme to black.
        if text.count('default = true,') != 1:
            raise ValueError('review changed AMOLED theme defaults')
        text = text.replace('default = true,', 'default = false,')
    elif name == 'Shapes.java':
        text = ''.join(line for line in text.splitlines(True) if 'wazeAlertsPatched()' not in line)
        # Keep the home tabs available on a fresh install. An explicit user choice always wins.
        text = text.replace('prefs(c).getBoolean(KEY_HIDE_TABS, !microgPatched())',
                            'prefs(c).getBoolean(KEY_HIDE_TABS, false)')
    elif name == 'SavedOnMap.java':
        text = cut(text, '            if (Shapes.wazeAlertsPatched()) {', '            return immutable(out);')
        text = re.sub(r'return \(Shapes\.wazeAlertsPatched\(\) && WazeAlerts\.MAP\)\s*\|\| ', 'return ', text)
    elif name == 'Chime.java':
        text = cut(text, '    /** A Waze alert ahead:', '    /** [notes] in Hz,')
    elif name == 'Ahead.java':
        text = text.replace("WAZE = 0, CAMERAS = 1", "CAMERAS = 0")
        text = text.replace('new String[2]', 'new String[1]').replace('new double[2]', 'new double[1]')
        text = text.replace('new long[2]', 'new long[1]').replace('s < 2; s++', 's < at.length; s++')
    for before, after in (
        ('Waze & external data source', 'Driving alerts'),
        ('Waze alert or ', ''), ('Waze alerts or ', ''), (', Waze alerts', ''),
        ("speed cameras', Flock cameras' and Waze alerts'", "speed cameras' and Flock cameras'"),
        (', the part of Waze people keep it for', ''), (', as Waze does', ''), (', as Waze has', ''),
        ('wazeFeaturesRowPatch', 'drivingFeaturesRowPatch'), ('uaWazeRow', 'uaDrivingRow'),
        ('OpenWaze', 'OpenDriving'), ('buildWazePage', 'buildDrivingPage'),
        ('OPEN_WAZE', 'OPEN_DRIVING'), ('PAGE_WAZE', 'PAGE_DRIVING'), ('"waze"', '"driving"'),
    ):
        text = text.replace(before, after)
    if 'waze' in text.lower():
        raise ValueError(f"unexpected Waze dependency in {name}, review upstream changes")
    return text


def stage(base, sources, target):
    """Produce both trees before syncing, so an unrecognized dependency can't undo removal."""
    for source in sources:
        rel = source.relative_to(base)
        if source.name in ('WazeAlertsPatch.kt', 'WazeAlerts.java'):
            continue
        if source.name == 'WazeFeaturesRowPatch.kt':
            rel = rel.with_name('DrivingFeaturesRowPatch.kt')
        if 'waze' in str(rel).lower():
            raise ValueError(f"review new upstream file {rel}")
        out = Path(target) / rel
        out.parent.mkdir(parents=True, exist_ok=True)
        if source.suffix in {'.kt', '.java'}:
            out.write_text(adapt(source.name, source.read_text(encoding='utf-8')), encoding='utf-8')
        else:
            out.write_bytes(source.read_bytes())
        out.chmod(source.stat().st_mode)
