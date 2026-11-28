"""
Модель корови Fij (Blockbench, GeckoLib) → ресурси мода.

Бере models_todo/cow/{cow.geo.json, cow.png, cow.animation.json} (файли Fij, не змінюються) і пише:
  src/main/resources/assets/hungrycows/geo/cow.geo.json
  src/main/resources/assets/hungrycows/textures/entity/cow_model.png
  src/main/resources/assets/hungrycows/animations/cow.animation.json

Що змінюється (Fij, 28.11):
 1) повіки Fij (`veki`, окрема коренева кістка) прибрано — і з моделі, і з анімації сну («можеш видалити»);
 2) кожна нога — дві кістки, як у бика: верх `…_kopyto` і низ `…_kopyto_kolino` (коліно посередині ноги), копито — дитина коліна;
 3) очі тепер окремі деталі, щоб їх рухати кодом (`client/CowFace`): на текстурі намальовані очі замальовано кольором шкіри
    (брови лишились), а на морду додано для кожного ока: білок `oko_*`, зіницю `zinycja_*` (дитина білка) і повіку `povika_*`.
    Кольори — у вільному куті текстури (x 0..15, y 120..127).
Запуск: python3 tools/make_cow_model.py
"""
import json, copy, os
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, 'models_todo', 'cow')
RES = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'hungrycows')

LEGS = ['prawa_perednr_kopyto', 'liwa_peredne_kopyto', 'prawa_zadne_kopyto', 'liwe_zadne_kopyto']
HOOVES = {'prawa_perednr_kopyto': 'bone5', 'liwa_peredne_kopyto': 'bone2', 'prawa_zadne_kopyto': 'bone9', 'liwe_zadne_kopyto': 'bone7'}

# ---- очі (у пікселях моделі): морда — куб [-4,22,-27] 8×8×9, лице (північ) на z = −27; очі на рядку 3 зверху (y 26..27)
EYE_Y = 26                  # низ ока
EYES = {'l': -3, 'r': 1}    # лівий край білка (білок 2 пікс. завширшки)
FRONT_Z = -27
# кольори в куті текстури (u, v) → колір
WHITE = (0x75, 0x7f, 0x78, 255)   # білок — той самий сірий, що в Fij
PUPIL = (0x00, 0x00, 0x00, 255)
SKIN = (0x23, 0x12, 0x07, 255)    # шкіра навколо очей (для повік і замальовування)
UV_WHITE, UV_PUPIL, UV_SKIN = (0, 120), (4, 120), (8, 120)


def main():
    geo = json.load(open(os.path.join(SRC, 'cow.geo.json')))
    g = geo['minecraft:geometry'][0]
    g['description']['identifier'] = 'geometry.cow'
    bones = [b for b in g['bones'] if b['name'] != 'veki']
    by = {b['name']: b for b in bones}
    out = []
    for b in bones:
        out.append(b)
        if b['name'] in LEGS:
            (c,) = b['cubes']
            ox, oy, oz = c['origin']; sx, sy, sz = c['size']; u, v = c['uv']
            top = oy + sy
            upper_h = round(sy / 2)
            knee_y = top - upper_h
            b['cubes'] = [{'origin': [ox, knee_y, oz], 'size': [sx, upper_h, sz], 'uv': [u, v]}]
            knee = {'name': b['name'] + '_kolino', 'parent': b['name'], 'pivot': [b['pivot'][0], knee_y, b['pivot'][2]],
                    'cubes': [{'origin': [ox, oy, oz], 'size': [sx, knee_y - oy, sz], 'uv': [u, v + upper_h]}]}
            out.append(knee)
            by[HOOVES[b['name']]]['parent'] = knee['name']
    # очі: білок (2×1, тонкий), зіниця (1×1) трохи перед ним, повіка (2×1) ще перед ними; шарнір повіки — угорі ока
    for side, x0 in EYES.items():
        out.append({'name': 'oko_' + side, 'parent': 'morda', 'pivot': [x0 + 1, EYE_Y + 0.5, FRONT_Z],
                    'cubes': [{'origin': [x0, EYE_Y, FRONT_Z - 0.02], 'size': [2, 1, 0], 'uv': list(UV_WHITE)}]})
        out.append({'name': 'zinycja_' + side, 'parent': 'oko_' + side, 'pivot': [x0 + 1, EYE_Y + 0.5, FRONT_Z],
                    'cubes': [{'origin': [x0 + 0.5, EYE_Y, FRONT_Z - 0.04], 'size': [1, 1, 0], 'uv': list(UV_PUPIL)}]})
        out.append({'name': 'povika_' + side, 'parent': 'morda', 'pivot': [x0 + 1, EYE_Y + 1, FRONT_Z],
                    'cubes': [{'origin': [x0 - 0.05, EYE_Y, FRONT_Z - 0.06], 'size': [2.1, 1.05, 0], 'uv': list(UV_SKIN)}]})
    g['bones'] = out
    json.dump(geo, open(os.path.join(RES, 'geo', 'cow.geo.json'), 'w'), indent=1)

    # текстура: замалювати намальовані очі (рядок 77 на лиці 54..61), лишити брови; кольори деталей у кут
    im = Image.open(os.path.join(SRC, 'cow.png')).convert('RGBA')
    p = im.load()
    for x in range(54, 62):
        if p[x, 77][:3] in ((0x75, 0x7f, 0x78), (0, 0, 0)):
            p[x, 77] = p[x, 78]
    for (u, v), col, w in ((UV_WHITE, WHITE, 2), (UV_PUPIL, PUPIL, 1), (UV_SKIN, SKIN, 3)):
        for dx in range(w):
            for dy in range(2):
                p[u + dx, v + dy] = col
    im.save(os.path.join(RES, 'textures', 'entity', 'cow_model.png'))

    # анімації: прибрати повіки Fij з усіх анімацій
    an = json.load(open(os.path.join(SRC, 'cow.animation.json')))
    for a in an['animations'].values():
        a.get('bones', {}).pop('veki', None)
    json.dump(an, open(os.path.join(RES, 'animations', 'cow.animation.json'), 'w'), indent=1)
    print('ok:', len(out), 'кісток')


if __name__ == '__main__':
    main()
