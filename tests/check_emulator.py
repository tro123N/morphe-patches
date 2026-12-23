#!/usr/bin/env python3
"""Checks what tests/emulator.sh recorded for one patched Maps.

Must hold (else the test fails):
  - it installed, and Blitzer.de started in Maps' process (App.start's line in the log);
  - nothing of ours crashed or failed to load: no FATAL EXCEPTION in Maps, no VerifyError, NoSuchMethodError,
    IllegalAccessError, ClassCastException or NoClassDefFoundError naming our classes;
  - the settings and their Diagnose page opened and show what they should.
Reported (depend on the emulator's network and Google Play services, so they warn rather than fail, unless STRICT):
  - Blitzer.de answered (items kept), the pins went onto Maps' map, the card is on the map, navigation was seen.

Usage: tests/check_emulator.py <out dir> <label>
"""
import os
import pathlib
import html
import re
import sys

out = pathlib.Path(sys.argv[1])
label = sys.argv[2] if len(sys.argv) > 2 else out.name
strict = os.environ.get('STRICT') == '1'
log = (out / 'logcat.txt').read_text(errors='replace') if (out / 'logcat.txt').exists() else ''
crash = (out / 'crash.txt').read_text(errors='replace') if (out / 'crash.txt').exists() else ''
install = (out / 'install.txt').read_text(errors='replace') if (out / 'install.txt').exists() else ''
must, may, info = [], [], []
pkg_file = out / 'package-name.txt'
pkg = pkg_file.read_text().split(':', 1)[-1].strip() if pkg_file.exists() else 'com.google.android.apps.maps'


def xml(name):
    p = out / f'{name}.xml'
    return p.read_text(errors='replace') if p.exists() else ''


def texts(name):
    return [html.unescape(t) for t in re.findall(r' (?:text|content-desc)="([^"]+)"', xml(name))]


def blitzer(pattern):
    return re.findall(r'Blitzer\s*:\s*' + pattern, log)


if (out / 'setup-failed.txt').exists():
    text = f'### Emulator: {label}\n- ⚠️ skipped: the emulator could not be set up for this run ({(out / "setup-failed.txt").read_text().strip()})'
    print(text)
    if os.environ.get('SUMMARY'):
        with open(os.environ['SUMMARY'], 'a') as f:
            f.write(text + '\n')
    sys.exit(0)
if 'Success' not in install:
    must.append('install failed: ' + install.strip()[-300:])
started = re.findall(r'Blitzer\s*: started in (\S+), hooks: ([^\n]*)', log)
if started:
    info.append(f'started in {started[0][0]}, hooks: {started[0][1]}')
else:
    must.append('Blitzer.de did not start (no "started in" line)')
ours = r'io\.github\.tro123n'
for kind in ('VerifyError', 'NoSuchMethodError', 'NoSuchFieldError', 'IllegalAccessError', 'ClassCastException', 'NoClassDefFoundError',
             'AbstractMethodError', 'IncompatibleClassChangeError'):
    for m in re.finditer(kind + r'[^\n]*', log + '\n' + crash):
        context = (log + crash)[max(0, m.start() - 200):m.end() + 1500]
        if re.search(ours, context):
            must.append(f'{kind}: {m.group(0)[:300]}')
for m in re.finditer(r'FATAL EXCEPTION[^\n]*\n(?:[^\n]*\n){0,40}', log + '\n' + crash):
    block = m.group(0)
    if f'Process: {pkg}' in block or re.search(ours, block):
        must.append('crash: ' + ' | '.join(block.strip().splitlines()[:12])[:1500])
if re.search(r'Rejecting re-init on previously-failed class[^\n]*tro123n', log):
    must.append('a class of ours failed to load (see "Rejecting re-init")')

settings = texts('05-settings') + texts('06-settings-scrolled')
if not any('Blitzer.de' in t for t in settings):
    must.append('the settings did not open (no "Blitzer.de" on screen)')
elif not any('Blitzer' in t and '📷' in t for t in settings) or not any('Sperrungen' in t for t in settings):
    must.append('the settings opened without their feature pages ("📷 Blitzer", "⛔ Sperrungen …")')
else:
    info.append(f'settings: {len(settings)} texts on screen')
diag = texts('07-diagnose') + texts('07-diagnose-2') + texts('07-diagnose-3')
(info if any('Aufnahme starten' in t for t in diag) else must).append(
    'Diagnose offers the troubleshooting recording' if any('Aufnahme starten' in t for t in diag) else 'Diagnose has no recording button')
if not any('Pins auf der Karte' in t for t in diag):
    must.append('the Diagnose page did not show its rows')
else:
    info.append('diagnose: ' + ', '.join(t for t in diag if t.startswith(('✅', '⏳', '❌'))))
    # Each hook's row says what the patch found in this Maps version.
    rows = {'pins': 'Pins auf der Karte', 'zoom': 'Pins weit rausgezoomt', 'camera': 'Der Karte folgen',
            'directions': 'Routen (Warnen auf der Route, Umfahren)', 'navigation': 'Navigation erkennen',
            'mute': 'Stumm wie die Navigation', 'route': 'Route einfärben', 'lines': 'Sperrungen als Linie'}
    found_hooks = dict(re.findall(r'(\w+)([+-])', started[0][1].split(',')[0])) if started else {}
    for hook, row in rows.items():
        if hook not in found_hooks:
            continue
        # ✅ found and gone through since Maps started, ⏳ found and not gone through yet, ❌ not found.
        want = ('✅ ', '⏳ ') if found_hooks[hook] == '+' else ('❌ ',)
        shown = next((t[:2] for t in diag if t.endswith(row) and t.startswith(('✅', '⏳', '❌'))), None)
        if shown is None:
            must.append(f'the Diagnose page has no row "{row}"')
        elif shown not in want:
            must.append(f'the Diagnose page shows "{shown}{row}", but the patch reported the {hook} hook as "{found_hooks[hook]}"')
    # What Maps went through before the page opened shows as in use: its map layer of places (pins) at least.
    if found_hooks.get('pins') == '+' and re.search(r'pins: [1-9]\d* drawn', log.split('STEP diagnose')[0]):
        if not any(t == '✅ Pins auf der Karte' for t in diag):
            must.append('Maps drew its places with our pins before the Diagnose page opened, which does not show the pins hook as in use')
radar = texts('06-messradar') + texts('06-messradar-stats') + texts('06-messradar-end')
if not any('Punkte beim Navigieren' in text for text in radar) or not any('Prognoseprüfung' in text for text in radar):
    must.append('Messradar display settings or validation missing')
else:
    info.append('Messradar display settings and validation opened')
card = texts('04-card-tap')
if any('Blitzer.de starten' in text or 'Blitzer.de im Hintergrund' in text for text in card):
    must.append('obsolete duplicate background controls')
(info if sum('Blitzer.me im Hintergrund' in text for text in card)==1 else may).append(
    'number of Blitzer.me controls in the open card: ' + str(sum('Blitzer.me im Hintergrund' in text for text in card)))
found = texts('06-settings-search')
# The closure settings as they are named now (the red line, the avoid button, avoiding by itself).
closure_rows = ('Sperrungen als rote Linie', 'Knopf „Sperrung umfahren“ im Kästchen', 'Sperrungen von selbst umfahren')
if sum(1 for row in closure_rows if any(t.startswith(row) for t in found)) < 2:
    must.append('searching the settings for "Sperrung" did not find the closure settings')
else:
    info.append('the settings\' search finds the closure settings')
if not blitzer(r'blitzer\.de: settings: page blitzer_map'):
    must.append('the settings page "blitzer_map" did not open')

loaded = [int(n) for n in re.findall(r'loaded: (\d+) items kept', log)]
(info if loaded and max(loaded) > 0 else may).append(f'Blitzer.de answered: up to {max(loaded) if loaded else 0} items kept')
failed = blitzer(r'blitzer\.de: failed: ([^\n]*)')
if failed:
    may.append(f'downloads failed {len(failed)} times, last: {failed[-1][:200]}')
pins = [int(n) for n in re.findall(r'pins: (\d+) drawn', log)]
if pins:
    (info if max(pins) > 0 else may).append(f'pins on Maps\' map: up to {max(pins)} (the pins hook works)')
else:
    may.append('Maps never drew its personal places layer (no "pins: N drawn"): the map did not show, or the hook is not called')
labelled = [int(n) for n in re.findall(r'(\d+) labelled by Maps', log)]
if labelled and max(labelled) > 0:
    info.append(f'Maps\' own label builder took up our pins {max(labelled)} times (pins are drawn by Maps)')
elif pins and max(pins) > 0:
    may.append('Maps took the pins but its label builder did not draw any yet')
if blitzer(r'blitzer\.de: location: listening'):
    info.append('location: listening')
else:
    may.append('location never listened')
card = any(t.startswith('Blitzer.de') for t in texts('02-map') + texts('03-map-moved'))
(info if card else may).append('the card is on the map' if card else 'no card on the map (Maps\' map screen not reached?)')
if card:
    # On a clear map, compare the folded control to the native Layers touch target.
    # An expanded warning has a different layout. Other map versions may expose no Layers label.
    from ui_facts import clearance, drag_target, folded_card, map_buttons, nodes
    items = list(nodes(xml('02-map')))
    layers = next((n['box'] for n in items if n['desc'] in ('Layers', 'Ebenen')), None)
    if layers:
        x, y = (layers[0]+layers[2])/2, (layers[1]+layers[3])/2
        target = next((n['box'] for n in items if n['click'] and not n['desc'].startswith('Blitzer.de:')
                       and n['box'][0] <= x < n['box'][2]
                       and n['box'][1] <= y < n['box'][3] and abs(n['box'][2]-n['box'][0]-n['box'][3]+n['box'][1]) <= 2), None)
        small = folded_card(items)
        if target and small:
            dx = (small[0]+small[2]-target[0]-target[2])/2
            dy = (small[1]+small[3]-target[1]-target[3])/2
            size = target[2]-target[0]
            # Maps may reserve the next one or two rows for its compass and other controls.
            on_grid = any(abs(dy - rows * size * 4 / 3) <= 3 for rows in (1, 2, 3))
            aligned = abs(dx) <= 1 and on_grid and abs(small[2]-small[0]-size) <= 1
            (info if aligned else must).append(f'folded card vs Layers: dx={dx} px, dy={dy} px, width {small[2]-small[0]} vs {size} px')
    for step in ('02-map', '03-map-moved', '03-card-dragged', '09-navigation', '10-driving'):
        items = list(nodes(xml(step)))
        small = folded_card(items)
        if small:
            size = small[2] - small[0]
            gaps = [clearance(small, button) for button in map_buttons(items, size)]
            if gaps:
                # At least 4 dp clearance on a 48 dp button, allowing a pixel for rounding.
                (info if min(gaps) >= size / 12 - 1 else must).append(
                    f'{step}: folded card {small}, nearest Maps control {min(gaps)} px away')
    if out.name == 'ours':
        drag = drag_target(list(nodes(xml('03-map-moved'))))
        if drag:
            moved = folded_card(list(nodes(xml('03-card-dragged'))))
            # Last ACTION_MOVE can be a few pixels short of ACTION_UP.
            held = moved and abs((moved[1] + moved[3]) / 2 - drag[2]) < (drag[2] - drag[1]) / 4
            (info if held else must).append(f'folded card four seconds after drag to y={drag[2]}: {moved}')
        else:
            may.append('no free drop target below a folded card for the drag test')
    # Small on the map with nothing to tell (a button like Maps' own): its switch and refresh show once it is tapped.
    opened = texts('02-map') + texts('03-map-moved') + texts('04-card-tap')
    # The quick switch for the pins: "📍 Pins" in the card's actions ("Pins: an" / "Pins: aus" to a screen reader).
    switch = any(t in ('Pins', 'Blitzer auf der Karte') or t.startswith(('Pins: ', 'Pins:')) for t in opened)
    (info if switch else must).append('the card has its switch for the cameras on the map' if switch else
                                      'the card has no switch for the cameras on the map')
    again = any(t == 'Aktualisieren' for t in opened)
    (info if again else must).append('the card has its refresh button' if again else 'the card has no refresh button')
if blitzer(r'blitzer\.de: steer: Maps builds its directions requests through the hook'):
    info.append('Maps built a directions request through the directions hook (no error)')
routes = re.findall(r'blitzer\.de: (route[^\n]*)', log)
if routes:
    info.append(f'routes seen: {len(routes)}, first: {routes[0][:120]}')
nav = blitzer(r'blitzer\.de: navigation started')


def state(name):
    """What tests/emulator.sh's settle() saw: guidance, route, no-location, no-route, cannot or unknown ('' if not run)."""
    p = out / f'{name}.txt'
    return p.read_text(errors='replace').split('\n', 1)[0].strip() if p.exists() else ''


if out.name == 'ours':
    import xml.etree.ElementTree as ET

    def switches_on(page):
        return {v.get('content-desc'): v.get('checked') for v in ET.fromstring(xml(page) or '<empty/>').iter('node')
                if v.get('class') == 'android.widget.Switch'}

    def service_off(name):
        service = out / (name + '.txt')
        return service.exists() and not re.search('isForeground=true|query failed', service.read_text())

    for step, expected in (('default', ('true', 'true')), ('tolls', ('false', 'true')),
                           ('reopen', ('false', 'false')), ('restrictions', ('true', 'false')),
                           ('reset', ('true', 'true'))):
        switches = switches_on('08-notices-' + step)
        actual = (switches.get('Maut und Vignetten ausblenden'), switches.get('Zufahrtsbeschränkungen ausblenden'))
        (info if actual == expected else must).append(f'route notice switches {step}: {actual}, expected {expected}')
    if state('04-animation') not in ('1', '1.0') or not (out / '04-card-open.png').is_file():
        must.append('card opening with Android animations enabled was not exercised')
    source = texts('11-source')
    if 'App-Quelle verwenden' not in source or not any('Blitzer.de-App' in s for s in source):
        must.append('app source is not shown as active on a new install')
    for page in ('11-default', '11-restored'):
        nav_only = ('Auch bei laufender Navigation' in texts(page)
                    and switches_on(page).get('GPS-Dauerbetrieb') == 'false'
                    and service_off(page + '-service'))
        (info if nav_only else must).append(f'{page}: navigation mode without a permanent GPS service = {nav_only}')
    screen = texts('11-background') + texts('11-probe-button')
    if (switches_on('11-background').get('GPS-Dauerbetrieb') != 'true'
            or not all(name in screen for name in ('Dienststatus', 'Hintergrund testen', 'Auch ohne Route und in anderen Apps'))):
        must.append('independent background mode could not be selected in settings')
    if not re.search('mWakefulness=(Asleep|Dozing)', state('11-screen')):
        must.append('screen did not go to sleep before the probe')
    service = out / '11-service.txt'
    if not service.exists() or 'isForeground=true' not in service.read_text():
        must.append('location service not in foreground when locked')
    if f'|{pkg}|23322|' in state('11-probe'):
        info.append('Android posted the delayed test warning after leaving Maps and switching the screen off')
    else:
        must.append('no active test warning while locked')
    if 'Nur bei sichtbarer Karte' not in texts('11-map-only') or not service_off('11-stopped'):
        must.append('switching back to map-only did not stop the foreground service')
    else:
        info.append('map-only mode ends the independent service')

found = ('route', 'guidance')
stock_nav, patched_nav = state('00-stock-navigation'), state('09-navigation')
if stock_nav:
    info.append(f'navigation link on this emulator: Google\'s unpatched Maps "{stock_nav}", the patched one "{patched_nav}"')
if patched_nav == 'guidance':
    (info if nav else must).append('navigation runs, and the navigation hook saw it start' if nav else
                                   'navigation runs, but the navigation hook did not see it start')
elif patched_nav in found:
    (must if stock_nav == 'guidance' else info).append(
        'Google\'s own Maps starts navigation here, the patched one only shows the route' if stock_nav == 'guidance' else
        'the patched Maps got a route (navigation did not start)')
elif stock_nav in found:
    must.append(f'Google\'s own Maps gets a route here, the patched one does not ("{patched_nav}")')
elif stock_nav:
    info.append('Google\'s own Maps gets no route on this emulator either (Google\'s servers answer neither here): '
                'routes and navigation are left to a phone')
else:
    may.append(f'no route on this emulator ("{patched_nav}")')
camera = re.findall(r'map view read as ([^\n]*)', log)
(info if camera else may).append('map camera followed: ' + camera[0][:120] if camera else 'the map camera was not followed')
errors = re.findall(r'Blitzer\s*: [^\n]*(?:Exception|Error)[^\n]*', log)
if errors:
    may.append(f'{len(errors)} logged exceptions of ours, first: {errors[0][:300]}')

# bearinmind's Waze page, where its settings are in this Maps: our rows, and the switch turning its Waze pins and chime off.
if (out / 'waze-page-start.txt').exists():
    page = texts('12-waze-page')
    # The switch as it is named now ("Waze nur über Blitzer.de (hier alles aus)"), or as it was.
    only = any(t.startswith(('Waze nur über Blitzer.de', 'Waze-Meldungen nur über Blitzer.de')) for t in page)
    if not any(t == 'Blitzer.de' for t in page) or not only:
        must.append('bearinmind\'s "Waze & external data source" page does not show Blitzer.de\'s rows')
    else:
        info.append('bearinmind\'s Waze page shows Blitzer.de\'s rows')
        theirs = (out / 'their-prefs.txt').read_text(errors='replace') if (out / 'their-prefs.txt').exists() else ''
        ours_p = (out / 'our-prefs.txt').read_text(errors='replace') if (out / 'our-prefs.txt').exists() else ''
        off = all(re.search(rf'name="{k}" value="false"', theirs) for k in ('waze_alerts_map', 'waze_alerts_chime'))
        if 'name="waze_only_blitzer" value="true"' in ours_p and off:
            info.append('"Waze-Meldungen nur über Blitzer.de" turned bearinmind\'s Waze pins and chime off')
        else:
            must.append('"Waze-Meldungen nur über Blitzer.de" did not turn bearinmind\'s Waze pins and chime off')
    wlog = (out / 'waze-page-logcat.txt').read_text(errors='replace') if (out / 'waze-page-logcat.txt').exists() else ''
    for m in re.finditer(r'FATAL EXCEPTION[^\n]*\n(?:[^\n]*\n){0,20}', wlog):
        must.append('crash on bearinmind\'s Waze page: ' + ' | '.join(m.group(0).splitlines()[:8])[:800])

if strict:
    must += may
    may = []
lines = [f'### Emulator: {label}'] + [f'- ✅ {i}' for i in info] + [f'- ⚠️ {m}' for m in may] + [f'- ❌ {m}' for m in must]
text = '\n'.join(lines)
print(text)
if os.environ.get('SUMMARY'):
    with open(os.environ['SUMMARY'], 'a') as f:
        f.write(text + '\n')
sys.exit(1 if must else 0)
