# Жаринки на обвугленому дереві (client/Flames): 8 кадрів, тліють хвилями
import math, random, json
from PIL import Image
R = random.Random(7); N = 8; out = 'src/main/resources/assets/hungrycows/textures/block/ember.png'
pts = {}
for _ in range(9):                       # короткі тріщини вздовж волокон
    x, y = R.randrange(16), R.randrange(16)
    for _ in range(R.randint(2, 5)):
        pts.setdefault((x % 16, y % 16), R.random()); y += 1
        if R.random() < .35: x += R.choice((-1, 1))
im = Image.new('RGBA', (16, 16 * N))
for f in range(N):
    for (x, y), s in pts.items():
        g = .5 + .5 * math.sin(2 * math.pi * (f / N + s))
        if g < .18: continue
        im.putpixel((x, y + 16 * f), (int(150 + 105 * g), int(30 + 130 * g * g), int(8 + 30 * g ** 3), 255))
im.save(out)
json.dump({"animation": {"frametime": 4, "interpolate": True}}, open(out + '.mcmeta', 'w'))
