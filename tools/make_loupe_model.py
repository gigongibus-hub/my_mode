"""Аметистова лупа Fij (Blockbench, GeckoLib .geo.json з UV на кожну грань) → модель предмета Майнкрафта.
Текстура: фіолетові аметистові лінзи (кут 6×6 пікс.) — напівпрозорі (Fij, 22.11), решта як у Fij.
Запуск: python3 tools/make_loupe_model.py"""
import json, os
from PIL import Image

SRC = 'tools/models_src/magnifier.geo.json'
TEX_SRC = 'models_todo/magnifier/magnifier.png'
TEX_OUT = 'src/main/resources/assets/hungrycows/textures/item/amethyst_loupe.png'
MODEL_OUT = 'src/main/resources/assets/hungrycows/models/item/amethyst_loupe.json'
GLASS_ALPHA = 120          # лінза: 120 з 255 — видно крізь неї, але фіолетово (Fij «прозорою»)
GLASS = (0, 0, 6, 6)       # де на текстурі скло (x0, y0, x1, y1)

im = Image.open(TEX_SRC).convert('RGBA')
for y in range(GLASS[1], GLASS[3]):
    for x in range(GLASS[0], GLASS[2]):
        r, g, b, a = im.getpixel((x, y))
        if a and b > r and b > g:                # фіолетове
            im.putpixel((x, y), (r, g, b, GLASS_ALPHA))
im.save(TEX_OUT)

g = json.load(open(SRC))['minecraft:geometry'][0]
els = []
for bone in g['bones']:
    for c in bone.get('cubes', []):
        (ox, oy, oz), (w, h, d) = c['origin'], c['size']
        frm = [8 - (ox + w), oy + 3, oz + 8]       # Bedrock: X дзеркальне; +3 вгору, щоб лупа стояла посередині
        to = [8 - ox, oy + h + 3, oz + d + 8]
        faces = {}
        for name, f in c['uv'].items():
            (u, v), (du, dv) = f['uv'], f['uv_size']
            if du == 0 or dv == 0:
                continue                                  # грань нульової товщини (скло — лише перед і зад)
            # дзеркальне X: схід ↔ захід
            java = {'east': 'west', 'west': 'east'}.get(name, name)
            faces[java] = {'uv': [u, v, u + du, v + dv], 'texture': '#tex'}
        els.append({'from': frm, 'to': to, 'faces': faces})
model = {
    'render_type': 'minecraft:translucent',
    'textures': {'tex': 'hungrycows:item/amethyst_loupe', 'particle': 'hungrycows:item/amethyst_loupe'},
    'elements': els,
    'display': {
        'gui': {'rotation': [0, 0, 0], 'translation': [0, -1, 0], 'scale': [1.8, 1.8, 1.8]},
        'ground': {'rotation': [0, 0, 0], 'translation': [0, 2, 0], 'scale': [0.6, 0.6, 0.6]},
        'fixed': {'rotation': [0, 180, 0], 'translation': [0, 0, 0], 'scale': [1, 1, 1]},
        'thirdperson_righthand': {'rotation': [0, 90, 0], 'translation': [0, 3, 1], 'scale': [0.85, 0.85, 0.85]},
        'thirdperson_lefthand': {'rotation': [0, -90, 0], 'translation': [0, 3, 1], 'scale': [0.85, 0.85, 0.85]},
        'firstperson_righthand': {'rotation': [0, 0, 10], 'translation': [1, 2, -2], 'scale': [0.9, 0.9, 0.9]},   # лінзою до гравця (підібрано в грі)
        'firstperson_lefthand': {'rotation': [0, 0, -10], 'translation': [1, 2, -2], 'scale': [0.9, 0.9, 0.9]},
    },
}
json.dump(model, open(MODEL_OUT, 'w'), indent=1)
print('лупа:', len(els), 'брусків')
