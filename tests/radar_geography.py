"""No network. Check national rotation and all parts of the Duisburg disk."""
from pathlib import Path
import math
import sys
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"tools/messradar"))
from germany import region, blocks

grid=blocks()
parts=[region(i) for i in range(4)]
assert set().union(*parts)==set(grid)
assert max(map(len,parts))<=100
def home(y,x):
    return ((math.floor(y*5)+.5)/5,(math.floor(x*5)+.5)/5)
covered=[{cell for group in part.values() for cell in group} for part in parts]
assert len(set.union(*covered))==1315
for y,x in [(52.52,13.4),(53.55,9.99),(48.14,11.58),(47.4,10.28),(54.91,8.32),
            (50.98,11.03),(49.25,6.99),(51.06,13.74),(54.32,10.14),(53.07,8.8)]:
    assert home(y,x) in set.union(*covered)
for deg in range(360):
    for km in range(21):
        point=home(51.4344+km*math.sin(math.radians(deg))/111.195,
                   6.7623+km*math.cos(math.radians(deg))/69.3)
        assert all(point in part for part in covered)
print("PASS all cells scheduled and 7,560 probes around Duisburg present in every part")
