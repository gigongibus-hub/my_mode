"""Торець товстого стовбура 2×2 (Fij, 2.01.2027: «не 4 різні стовпи, а один великий»): 32×32, пікселі такі ж дрібні, як у грі; кільця — одні на весь зріз."""
import math, os, random
from PIL import Image
OUT = 'src/main/resources/assets/hungrycows/textures/block/big_log'
os.makedirs(OUT, exist_ok=True)
N = 32
# (кора, обтесаний край, світле кільце, темне кільце) — по кілька відтінків
TREES = {
    'spruce': ([(85, 58, 31)] * 4 + [(68, 51, 33)] * 2 + [(90, 68, 36)], [(70, 58, 32), (66, 54, 29), (69, 57, 32)],
               [(122, 90, 52), (130, 97, 58), (130, 97, 58), (136, 101, 57)], [(97, 75, 46), (97, 75, 46), (112, 82, 46), (90, 68, 36)]),
    'dark_oak': ([(63, 49, 29)] * 3 + [(74, 56, 30)] * 2 + [(51, 39, 21), (41, 32, 17)], [(53, 43, 28), (51, 41, 26), (56, 45, 29)],
                 [(73, 47, 23), (79, 50, 24), (79, 50, 24), (83, 56, 26)], [(58, 36, 17), (58, 36, 17), (62, 41, 18), (48, 30, 14)]),
}
# від кори до серця: 0 — край, 1 — світле, 2 — темне; нерівні проміжки, як у справжнього старого дерева
RINGS = [0, 1, 1, 2, 1, 1, 2, 1, 2, 1, 1, 2, 1, 2, 1, 2]
for name, (bark, bare, light, dark) in TREES.items():
    for kind, edge in (('_top', bark), ('_bare_top', bare)):
        random.seed(5)
        im = Image.new('RGB', (N, N))
        for y in range(N):
            for x in range(N):
                dx, dy = abs(x - 15.5), abs(y - 15.5)
                square = max(dx, dy)
                k = min(1, (15.5 - square) / 5)                     # край квадратний, далі до серця кільця кругліші
                p = 8 - 5 * k
                r = (dx ** p + dy ** p) ** (1 / p) if square else 0
                r = square if square > 14 else min(14.5, r * (1 - 0.06 * k))
                wob = 0.35 * math.sin(3 * math.atan2(y - 15.5, x - 15.5) + 1) * k
                ring = RINGS[max(0, min(15, int(15.5 - r + wob + 0.5)))] if square < 15 else 0
                im.putpixel((x, y), random.choice(edge if ring == 0 else light if ring == 1 else dark))
        im.save(f'{OUT}/{name}{kind}.png')
