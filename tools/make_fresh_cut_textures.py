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
