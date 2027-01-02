"""Торець товстого стовбура 2×2, 32×32 (Fij, 2.01.2027: «просто копію маленького бревна», без зайвих точок): ті самі рівні квадратні
кільця й ті самі відтінки, що в торця колоди гри, пікселі такі ж дрібні — лише кілець більше.
Запуск: python3 tools/make_big_log_textures.py <тека з spruce_log_top.png, stripped_spruce_log_top.png, dark_oak_…>"""
import os, random, sys
from PIL import Image
OUT = 'src/main/resources/assets/hungrycows/textures/block/big_log'
os.makedirs(OUT, exist_ok=True)
N = 32
# котре кільце колоди гри (0 — кора … 7 — серце) стоїть на кожному кільці великого зрізу, від кори до серця
RINGS = [0, 1, 2, 3, 4, 2, 3, 4, 2, 3, 4, 5, 6, 5, 6, 7]


def ring(im, v):
    """Відтінки кільця v колоди гри, за порядком уздовж чотирьох боків"""
    a, b = v, 15 - v
    return [im.getpixel(q) for q in [(x, a) for x in range(a, b)] + [(b, y) for y in range(a, b)] + [(x, b) for x in range(b, a, -1)] + [(a, y) for y in range(b, a, -1)]]


def near(a, b):
    """Чи стоять дві риски (початок, довжина — частки кола) одна навпроти одної; 0,03 — запас"""
    d = (b[0] - a[0]) % 1
    return d < a[1] + 0.03 or 1 - d < b[1] + 0.03


for name in ('spruce', 'dark_oak'):
    for src, kind in ((f'{name}_log_top', '_top'), (f'stripped_{name}_log_top', '_bare_top')):
        random.seed(3)
        small = Image.open(os.path.join(sys.argv[1], src + '.png')).convert('RGB')
        im = Image.new('RGB', (N, N))
        rows = []                                                   # риски кожного кільця: вони не стають навпроти рисок трьох сусідніх (Fij: «світлі лінії від середини до краю»)
        for r, v in enumerate(RINGS):
            tones = ring(small, v)
            a, b = r, N - 1 - r
            way = [(x, a) for x in range(a, b)] + [(b, y) for y in range(a, b)] + [(x, b) for x in range(b, a, -1)] + [(a, y) for y in range(b, a, -1)]
            if v == 0:
                for i, q in enumerate(way): im.putpixel(q, tones[i % len(tones)])
                continue
            # кільце — його звичайний відтінок; трохи темніші й світліші лежать рисками, а не поодинокими точками
            mid = max(sorted(set(tones), key=sum), key=tones.count)
            other = [t for t in sorted(tones, key=sum) if t != mid and abs(sum(t) - sum(mid)) < 32]
            for q in way: im.putpixel(q, mid)
            mine = []
            for _ in range(200):
                if len(mine) >= max(1, len(way) // 26) or not other or len(way) < 12: break
                n = random.randint(3, 6)
                one = (random.randrange(len(way)) / len(way), n / len(way))
                if any(near(one, o) for row in rows[-3:] + [mine] for o in row): continue
                mine.append(one)
                t = random.choice(other)
                for k in range(n): im.putpixel(way[(round(one[0] * len(way)) + k) % len(way)], t)
            rows.append(mine)
        im.save(f'{OUT}/{name}{kind}.png')
