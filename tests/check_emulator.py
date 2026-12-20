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
radar = texts('06-messradar') + texts('06-messradar-stats') + texts('06-messradar-end') + texts('06-days')
if not any('Lokale Statistik speichern' in text for text in radar):
    must.append('Messradar local export unavailable')
if not any('Messradar in der Navigation' in text for text in radar) or not any('Prognoseprüfung' in text for text in radar):
    must.append('Messradar display settings or validation missing')
else:
    info.append('Messradar display settings and validation opened')
card = texts('04-card-tap')
controls = sum('Blitzer.de im Hintergrund' in text for text in card)
if controls > 1 or any('Blitzer.de starten' in text for text in card):
    must.append('duplicate background controls')
(info if controls == 1 else may).append('number of background controls in the open card: ' + str(controls))
found = texts('06-settings-search') + texts('06-settings-search-2')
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
elif recovered := re.search(r'navpins: fallback drew ([1-9]\d*) projected pins',log):
    info.append(f'The map overlay drew {recovered[1]} projected pins after the label timeout')
elif pins and max(pins) > 0:
    may.append('Maps took the pins but neither native labels nor projected pins were seen')
if blitzer(r'blitzer\.de: location: listening'):
    info.append('location: listening')
else:
    may.append('location never listened')
card = any(t.startswith('Blitzer.de') for t in texts('02-map') + texts('03-map-moved'))
(info if card else may).append('the card is on the map' if card else 'no card on the map (Maps\' map screen not reached?)')
if card:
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
if 'directions_mode_tabs' in xml('09-navigation'):
    if any('Blitzer in diesem Gebiet suchen' in t for t in texts('09-navigation')):
        must.append('camera area search overlaps the directions editor')
    else:
        info.append('directions editor clear of the camera area search')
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
    # In the standard portrait fixture, the top-right gap under Layers fits the menu.
    # Check bounds from Android. A small or collapsed badge is not an open menu.
    if xml('04-card-tap').strip():
        nodes=list(ET.fromstring(xml('04-card-tap')).iter('node'))
        def rect(n):
            return tuple(map(int,re.findall(r'\d+',n.get('bounds',''))))
        width=max((rect(n)[2] for n in nodes if len(rect(n))==4),default=0)
        menus=[rect(n) for n in nodes if n.get('content-desc','').startswith('Blitzer.de:')
               and len(rect(n))==4 and rect(n)[2]-rect(n)[0]>width*.35]
        if menus:
            x,y,r,b=menus[0]
            if r<width*.92:
                must.append('expanded card left its free upper right anchor')
            else:
                info.append(f'expanded card anchored at right [{x},{y}][{r},{b}]')
            for n in nodes:
                if n.get('content-desc') not in ('Layers','Directions','Your location') or len(rect(n))!=4:
                    continue
                l,t,u,v=rect(n)
                if min(u,r)>max(l,x) and min(v,b)>max(t,y):
                    must.append('expanded card covers '+n.get('content-desc'))
        else:
            may.append('no expanded card bounds for placement check')
    if re.search(r'saved_tab_strip_button"[^>]*selected="true"',xml('12-night-saved')):
        if re.search(r'explore_tab_strip_button"[^>]*selected="true"',xml('12-drag-explore')):
            info.append("drag from selected Saved tab activates Explore")
            if state('12-animation') not in ('1','1.0'):
                must.append("tab drag ran with animations disabled")
        else:
            must.append("drag from Saved did not select Explore")
    else:
        may.append("Saved tab not available for the gesture test")
    if state('04-animation') not in ('1', '1.0') or not (out / '04-card-open.png').is_file():
        must.append('card opening with Android animations enabled was not exercised')
    source = texts('11-source')
    if 'App-Quelle verwenden' not in source or not any('Blitzer.de-App' in s for s in source):
        must.append('app source is not shown as active on a new install')
    screen = texts('11-background') + texts('11-background-scrolled')
    if not all(name in screen for name in ('Dienststatus', 'Hintergrund testen', 'Auch ohne Route und in anderen Apps')):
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
    stopped = out / '11-stopped.txt'
    if 'Nur bei sichtbarer Karte' not in texts('11-map-only') or not stopped.exists() or 'isForeground=true' in stopped.read_text():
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

if (out / '12-customization.xml').exists():
    if not any('Blitzer.de' in t for t in texts('12-customization')):
        must.append('Blitzer.de is missing from Maps customization')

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
