"""Торець товстого стовбура 2×2, 32×32 (Fij, 2.01.2027: «просто копію маленького бревна», без зайвих точок): ті самі рівні квадратні
кільця й ті самі відтінки, що в торця колоди гри, пікселі такі ж дрібні — лише кілець більше.
Запуск: python3 tools/make_big_log_textures.py <тека з spruce_log_top.png, stripped_spruce_log_top.png, dark_oak_…>"""
import os, sys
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


for name in ('spruce', 'dark_oak'):
    for src, kind in ((f'{name}_log_top', '_top'), (f'stripped_{name}_log_top', '_bare_top')):
        small = Image.open(os.path.join(sys.argv[1], src + '.png')).convert('RGB')
        im = Image.new('RGB', (N, N))
        for r, v in enumerate(RINGS):
            tones = ring(small, v)
            if v:
                tones.sort(key=sum)
                # кільце — його звичайний відтінок; трохи темніші й світліші лежать рисками, а не поодинокими точками
                mid = max(set(tones), key=tones.count)
                other = [t for t in tones if t != mid and abs(sum(t) - sum(mid)) < 32] or [mid]
            a, b = r, N - 1 - r
            way = [(x, a) for x in range(a, b)] + [(b, y) for y in range(a, b)] + [(x, b) for x in range(b, a, -1)] + [(a, y) for y in range(b, a, -1)]
            for i, q in enumerate(way):
                im.putpixel(q, tones[i % len(tones)] if v == 0 else other[(i // 11 + r) % len(other)] if (i + r * 5) % 11 < 4 else mid)
        im.save(f'{OUT}/{name}{kind}.png')
