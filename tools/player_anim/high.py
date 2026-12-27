# Удар над головою (Fij, 27.12): chop_log до замаху, далі обидві руки разом ідуть згори вперед — кулаки на руків'ї лишаються поруч
import json, math, os, numpy as np
D = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../src/main/resources/assets/hungrycows/player_animations/')
RAISE, HIT = -8, 82          # градуси: у замаху — ще трохи за голову, в ударі — руки прямо перед собою, лезо в стовбурі над головою
def rx(a): c, s = math.cos(a), math.sin(a); return np.array([[1, 0, 0], [0, c, -s], [0, s, c]])
def ry(a): c, s = math.cos(a), math.sin(a); return np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])
def rz(a): c, s = math.cos(a), math.sin(a); return np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]])
def mat(e): x, y, z = map(math.radians, e); return rz(z) @ ry(y) @ rx(x)
def near(v, p): return v + 360 * round((p - v) / 360)
def euler(m, prev):
    y = math.asin(max(-1, min(1, -m[2, 0])))
    a = [math.degrees(v) for v in (math.atan2(m[2, 1], m[2, 2]), y, math.atan2(m[1, 0], m[0, 0]))]
    b = [a[0] + 180, 180 - a[1], a[2] + 180]
    c = [[near(v, p) for v, p in zip(o, prev)] for o in (a, b)]
    return min(c, key=lambda o: sum(abs(v - p) for v, p in zip(o, prev)))
clip = json.load(open(D + 'chop_log.json'))
b = clip['animations'].pop('animation.hungrycows.chop_log')
clip['animations']['animation.hungrycows.chop_high'] = b
B = b['bones']
for arm in ('rightArm', 'leftArm'):
    r = B[arm]['rotation']
    up, prev, out = mat(r['0.5']), r['0.5'], {'0.0': r['0.0'], '0.25': r['0.25']}
    for i in range(0, 9):
        t = 0.5 + i / 16
        d = RAISE + (HIT - RAISE) * i / 8
        prev = euler(rx(math.radians(d)) @ up, prev)
        out['%.1f' % t if t * 10 == int(t * 10) else '%.4f' % t] = [round(v, 2) for v in prev]
    B[arm]['rotation'] = out
def bend(p): a = math.radians(p); return [0, round(-12 * (1 - math.cos(a)), 2), round(-12 * math.sin(a), 2)]
body = {'0.0': 0, '0.25': -5, '0.5': -12, '0.75': -6, '1.0': -2}
B['body'] = {'rotation': {k: [v, 0, 0] for k, v in body.items()}, 'position': {k: bend(v) for k, v in body.items()}}
B['head']['rotation'] = {'0.0': [0, 0, 0]}
json.dump(clip, open(D + 'chop_high.json', 'w'), indent=1)
