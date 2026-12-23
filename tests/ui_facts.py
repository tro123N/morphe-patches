#!/usr/bin/env python3
"""What a UI dump of Maps says about the card, in a few lines for the CI log (where screenshots cannot be looked at).

    tests/ui_facts.py <ui dump .xml> [label]
    tests/ui_facts.py <ui dump .xml> --drag    # print x, start y and end y if a free drop site exists

Prints the screen, the card (the view described as "Blitzer.de: ..."), Maps' buttons at the right edge, and whether the
card covers one of them or stands away from the right edge (in the middle of the screen). Never fails the run.
"""
import html
import re
import sys


def nodes(xml):
    for m in re.finditer(r'<node [^>]*>', xml):
        node = m.group(0)
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
        if not b:
            continue
        text = re.search(r' text="([^"]*)"', node)
        desc = re.search(r' content-desc="([^"]*)"', node)
        yield {
            'box': tuple(map(int, b.groups())),
            'text': html.unescape(text.group(1)) if text else '',
            'desc': html.unescape(desc.group(1)) if desc else '',
            'click': ' clickable="true"' in node,
        }


def folded_card(items):
    for n in items:
        x1, y1, x2, y2 = n['box']
        if (n['desc'].startswith('Blitzer.de:') and n['click'] and x2 > x1
                and abs((x2 - x1) - (y2 - y1)) <= 2):
            return n['box']


def map_buttons(items, size):
    # Compose exposes the clickable target above the smaller labelled image.
    # Some compass implementations expose only the image.
    for n in items:
        if n['desc'].startswith('Blitzer.de:'):
            continue
        x1, y1, x2, y2 = n['box']
        w, h = x2 - x1, y2 - y1
        if (n['click'] or re.search('compass|kompass', n['desc'], re.I)) and (
                size / 3 <= min(w, h) <= max(w, h) <= 1.6 * size):
            yield n['box']


def clearance(a, b):
    return max(a[0] - b[2], b[0] - a[2], a[1] - b[3], b[1] - a[3])


def drag_target(items):
    """Move one 64 dp row down on an unobstructed map, starting from the 48 dp button."""
    small = folded_card(items)
    if not small:
        return
    x1, y1, x2, y2 = small
    size = x2 - x1
    step = round(size * 4 / 3)
    target = (x1, y1 + step, x2, y2 + step)
    if target[3] < max(n['box'][3] for n in items) * 0.6 and all(
            clearance(target, b) >= size / 6 for b in map_buttons(items, size)):
        return (x1 + x2) // 2, (y1 + y2) // 2, (y1 + y2) // 2 + step


def main():
    path = sys.argv[1]
    label = sys.argv[2] if len(sys.argv) > 2 else path
    try:
        xml = open(path, encoding='utf-8', errors='replace').read()
    except OSError:
        print(f"facts {label}: no dump", file=sys.stderr)
        return
    all_nodes = list(nodes(xml))
    if label == '--drag':
        target = drag_target(all_nodes)
        if target:
            print(*target)
        return
    if not all_nodes:
        print(f"facts {label}: empty dump")
        return
    width = max(n['box'][2] for n in all_nodes)
    height = max(n['box'][3] for n in all_nodes)
    cards = [n for n in all_nodes if n['desc'].startswith('Blitzer.de')]
    card = max(cards, key=lambda n: (n['box'][2] - n['box'][0]) * (n['box'][3] - n['box'][1]), default=None)
    edge = [n for n in all_nodes if n['click'] and n['box'][2] >= width - width * 0.06
            and 80 <= n['box'][2] - n['box'][0] <= width * 0.25 and n is not card
            and not n['desc'].startswith('Blitzer.de')]
    print(f"facts {label}: screen {width}x{height}, {len(edge)} buttons at the right edge")
    for n in edge[:10]:
        print(f"  button {n['box']} {n['desc'][:40] or n['text'][:40]!r}")
    if card is None:
        print("  card: not in the dump")
        return
    x1, y1, x2, y2 = card['box']
    print(f"  card {card['box']} {card['desc'][:90]!r}")
    covered = [n for n in edge if n['box'][0] < x2 and n['box'][2] > x1 and n['box'][1] < y2 and n['box'][3] > y1]
    for n in covered:
        print(f"  CARD COVERS a button {n['box']} {n['desc'][:40]!r}")
    if x2 < width * 0.8 and (x2 - x1) < width * 0.9:
        print(f"  CARD AWAY FROM THE RIGHT EDGE: its right edge at {x2} of {width}")
    if not covered and x2 >= width * 0.8:
        print("  card at the right edge, clear of Maps' buttons")
    # Small (a button like Maps' own): how well it lines up with Maps' buttons at the edge (their right edges).
    if (x2 - x1) <= width * 0.2 and edge:
        rights = sorted(n['box'][2] for n in edge)
        print(f"  small card's right edge {x2} vs Maps' buttons' {rights[len(rights) // 2]} (median)")


if __name__ == '__main__':
    try:
        main()
    except Exception as e:  # never fails the run
        print(f"facts: {e}", file=sys.stderr)
