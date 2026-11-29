"""
Очі бику (Fij, 29.11: «зроби очі й для бика»), як у корови (`make_cow_model.py`): білок `oko_*`, зіниця `zinycja_*`, більмо
`bilmo_*` (сліпий), повіка `povika_*` — окремі деталі на морді (`morda`), щоб їх рухав код (`client/CowFace`).
Намальовані очі на текстурі бика (рядок 85, x 60–61 і 66–67) замальовуються кольором шкіри під ними.
Бере geo з ресурсів (там уже ноги з колінами) і текстуру Fij `models_todo/bull/bull.png`; повторний запуск нічого не дублює.
Запуск: python3 tools/add_bull_eyes.py
"""
import json, os
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'hungrycows')
GEO = os.path.join(RES, 'geo', 'bull.geo.json')
TEX_SRC = os.path.join(ROOT, 'models_todo', 'bull', 'bull.png')
TEX = os.path.join(RES, 'textures', 'entity', 'bull.png')

# морда бика: куб [-5,23,-28] 10×10×10, лице z = -28; очі Fij — 4-й рядок лиця зверху (y 29..30), по 2 пікс. від країв
EYE_Y = 29
EYES = {'l': -4, 'r': 2}          # лівий край білка (2 пікс. завширшки)
FRONT_Z = -28
# (як у корови: деталі очей далі від лиця — 0,12 / 0,22 / 0,26 / 0,32 пікс., інакше «сіра сітка» на білках)
EYE_ROW, EYE_XS, SKIN_ROW = 85, (60, 61, 66, 67), 86
WHITE, PUPIL, SKIN, CLOUDY = (0x75, 0x7f, 0x78, 255), (0, 0, 0, 255), (0x41, 0x21, 0x0d, 255), (0xc4, 0xcc, 0xcf, 255)
UV_WHITE, UV_PUPIL, UV_SKIN, UV_CLOUDY = (100, 98), (105, 98), (110, 98), (115, 98)   # вільний кут текстури


def front(uv, w, h):
    """лише передня грань (north): модель малюється з обох боків, і задня грань плоскої деталі в тій самій площині
    «билася» з передньою — сіра сітка (Fij, 29.11)"""
    return {'north': {'uv': list(uv), 'uv_size': [w, h]}}


def main():
    geo = json.load(open(GEO))
    g = geo['minecraft:geometry'][0]
    bones = [b for b in g['bones'] if not b['name'].startswith(('oko_', 'zinycja_', 'bilmo_', 'povika_'))]
    y = EYE_Y
    for side, x0 in EYES.items():
        bones.append({'name': 'oko_' + side, 'parent': 'morda', 'pivot': [x0 + 1, y + 0.5, FRONT_Z],
                      'cubes': [{'origin': [x0, y, FRONT_Z - 0.03], 'size': [2, 1, 0], 'uv': front(UV_WHITE, 2, 1)}]})
        bones.append({'name': 'zinycja_' + side, 'parent': 'oko_' + side, 'pivot': [x0 + 1, y + 0.5, FRONT_Z],
                      'cubes': [{'origin': [x0 + 0.5, y, FRONT_Z - 0.06], 'size': [1, 1, 0], 'uv': front(UV_PUPIL, 1, 1)}]})
        bones.append({'name': 'bilmo_' + side, 'parent': 'oko_' + side, 'pivot': [x0 + 1, y + 0.5, FRONT_Z],
                      'cubes': [{'origin': [x0 + 0.25, y, FRONT_Z - 0.07], 'size': [1.5, 1, 0], 'uv': front(UV_CLOUDY, 1.5, 1)}]})
        bones.append({'name': 'povika_' + side, 'parent': 'morda', 'pivot': [x0 + 1, y + 1, FRONT_Z],
                      'cubes': [{'origin': [x0 - 0.05, y, FRONT_Z - 0.09], 'size': [2.1, 1.05, 0], 'uv': front(UV_SKIN, 2.1, 1.05)}]})
    g['bones'] = bones
    json.dump(geo, open(GEO, 'w'), indent=1)

    im = Image.open(TEX_SRC).convert('RGBA')
    p = im.load()
    for x in EYE_XS:
        p[x, EYE_ROW] = p[x, SKIN_ROW]
    for (u, v), col in ((UV_WHITE, WHITE), (UV_PUPIL, PUPIL), (UV_SKIN, SKIN), (UV_CLOUDY, CLOUDY)):
        for dx in range(4):      # грань товщиною 0: потрібно щонайбільше 3 × 2 пікс.
            for dy in range(3):
                assert p[u + dx, v + dy][3] == 0 or p[u + dx, v + dy] == col, 'зайняте місце текстури'
                p[u + dx, v + dy] = col
    im.save(TEX)
    print('ok:', len(bones), 'кісток')


if __name__ == '__main__':
    main()
