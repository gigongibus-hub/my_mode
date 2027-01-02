#!/usr/bin/env python3
"""Клубки куряви (haze_0..2) й бризки (spray_0..2) для падіння дерева: пікселі 16×16, кілька рівнів прозорості."""
import os, random, math
from PIL import Image
OUT = os.path.join(os.path.dirname(__file__), "../src/main/resources/assets/hungrycows/textures/particle")
for n in range(3):
    r = random.Random(40 + n)
    im = Image.new("RGBA", (16, 16), (255, 255, 255, 0))
    blobs = [(8, 8, 5.2)] + [(8 + r.uniform(-4, 4), 8 + r.uniform(-3.5, 3.5), r.uniform(2, 3.4)) for _ in range(6)]
    for x in range(16):
        for y in range(16):
            d = max(1 - math.hypot(x + .5 - a, y + .5 - b) / c for a, b, c in blobs)
            if d > 0:
                a = [70, 130, 190, 235][min(3, int(d * 5 + r.uniform(-.35, .35)))] if d * 5 > .2 else 0
                g = 255 - int((y / 15) * 22) - r.randrange(8)
                im.putpixel((x, y), (g, g, g, a))
    im.save(f"{OUT}/haze_{n}.png")
    im = Image.new("RGBA", (8, 8), (255, 255, 255, 0))
    for x, y in [[(3, 3), (4, 3), (3, 4), (4, 4), (3, 2), (4, 5)], [(3, 2), (3, 3), (4, 3), (3, 4), (4, 4), (4, 5), (5, 4), (2, 3)], [(3, 3), (4, 4), (3, 4)]][n]:
        im.putpixel((x, y), (255, 255, 255, 255 if (x + y) % 3 else 200))
    im.save(f"{OUT}/spray_{n}.png")
