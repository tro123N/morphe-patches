"""Germany grid derived from isellsoap/deutschlandGeoJSON, 2_bundeslaender/4_niedrig
(GIS-DATA / DIVA-GIS). Include each intersecting 0.2° cell plus 0.015° boundary tolerance.
Row 0 starts at 46 degrees. Positions are grid indices, never user positions.
"""
import json
from pathlib import Path


def blocks():
    rows=json.loads(Path(__file__).with_name('germany.json').read_text())
    groups={}
    for y,row in enumerate(rows,230):
        for x in row:
            groups.setdefault((y//2,x//2),[]).append(((y+.5)/5,(x+.5)/5))
    return {( (2*y+1)/5, (2*x+1)/5 ): cells for (y,x),cells in groups.items()}


def region(part):
    grid=blocks()
    # Every block touching the 20 km circle is refreshed in every run.
    import math
    focus=[k for k in grid if math.hypot(max(0,abs(k[0]-51.4344)-.2)*111,
                                         max(0,abs(k[1]-6.7623)-.2)*68)<=20.2]
    return {k:grid[k] for k in focus+sorted(set(grid)-set(focus))[part::4]}
