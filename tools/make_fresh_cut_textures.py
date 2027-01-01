"""Свіже дерево в зарубці (Fij, 25.12: «не подобається, як виглядає розруб»): світле, з довгими волокнами. dark_oak — темніше."""
import os, random
from PIL import Image
OUT = 'src/main/resources/assets/hungrycows/textures/block/fresh_cut'
os.makedirs(OUT, exist_ok=True)
for name, base in {'oak': (222, 188, 130), 'spruce': (212, 172, 116), 'dark_oak': (150, 112, 72)}.items():
    random.seed(11)
    im = Image.new('RGB', (16, 16))
    for x in range(16):
        y = 0
        while y < 16:                                   # волокно: 3–8 пікс. однакового відтінку
            n, d = random.randint(3, 8), random.choice([-20, -9, -5, 0, 0, 4, 8, 13])
            for k in range(y, min(16, y + n)):
                im.putpixel((x, k), tuple(max(0, min(255, c + d)) for c in base))
            y += n
    im.save(os.path.join(OUT, name + '.png'))

# Fij (26.12): «зроби види розрубу більш детальними, бо вони всі якісь однакові» — ще три різні: з тріщинами, з темнішими смугами, з задирками
for name, base in {'oak': (222, 188, 130), 'spruce': (212, 172, 116), 'dark_oak': (150, 112, 72)}.items():
    for kind in (1, 2, 3):
        random.seed(100 + kind)
        im = Image.new('RGB', (16, 16))
        def put(x, y, d):
            if 0 <= x < 16 and 0 <= y < 16: im.putpixel((x, y), tuple(max(0, min(255, c + d)) for c in base))
        for x in range(16):
            y = 0
            while y < 16:
                n = random.randint(2, 6)
                d = random.choice([-12, -6, 0, 3, 7, 12]) - (14 if kind == 2 and x % 5 in (1, 2) else 0)
                for k in range(y, y + n): put(x, k, d)
                y += n
        for _ in range({1: 5, 2: 2, 3: 4}[kind]):       # тріщина вздовж волокон: темна риска, поруч світла
            x, y, n = random.randrange(15), random.randrange(12), random.randint(3, 6)
            for k in range(n):
                put(x, y + k, -46 if kind != 3 else -30)
                if kind == 3: put(x + 1, y + k, 20)
        if kind == 2:                                    # сучок
            for x, y, d in [(9, 6, -50), (10, 6, -62), (9, 7, -62), (10, 7, -50), (8, 6, -24), (11, 7, -24), (9, 5, -24), (10, 8, -24)]: put(x, y, d)
        im.save(os.path.join(OUT, f'{name}_{kind}.png'))

# Fij (1.01.2027): волокна, що тягнуться в зрубі («щоб виглядало гарно»), — довгі світлі смужки вздовж, як на його відео
for name, base in {'oak': (232, 202, 148), 'spruce': (226, 190, 136), 'dark_oak': (166, 126, 84)}.items():
    random.seed(7)
    im = Image.new('RGB', (16, 16))
    for x in range(16):
        tone = random.choice([-30, -18, -8, 0, 4, 10, 15])
        y = 0
        while y < 16:
            n, d = random.randint(5, 11), tone + random.choice([-4, 0, 0, 3])
            for k in range(y, min(16, y + n)): im.putpixel((x, k), tuple(max(0, min(255, c + d)) for c in base))
            y += n
    im.save(os.path.join(OUT, f'fibre_{name}.png'))
