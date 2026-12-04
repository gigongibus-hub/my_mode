"""
Модель корови Fij (Blockbench, GeckoLib) → ресурси мода.

Бере models_todo/cow/{cow.geo.json, cow.png, cow.animation.json} (файли Fij, не змінюються) і пише:
  src/main/resources/assets/hungrycows/geo/cow.geo.json
  src/main/resources/assets/hungrycows/textures/entity/cow_model.png
  src/main/resources/assets/hungrycows/animations/cow.animation.json

Що змінюється (Fij, 28.11):
 1) повіки Fij (`veki`, окрема коренева кістка) прибрано — і з моделі, і з анімації сну («можеш видалити»);
 2) кожна нога — дві кістки, як у бика: верх `…_kopyto` і низ `…_kopyto_kolino` (коліно посередині ноги), копито — дитина коліна;
 3) очі — окремі деталі на лиці, щоб їх рухати кодом (`client/CowFace`): намальовані на лиці очі й брови
    замальовано кольором шкіри (брови лишились); на лице додано для кожного ока білок `oko_*`, зіницю `zinycja_*` (дитина білка),
    більмо `bilmo_*` (показується лише сліпій, `CowFace`), повіку `povika_*` (Fij спершу хотів очі на боках — потім «залиш, які були»). Кольори — у вільному куті текстури (x 0..15, y 116..121);
 4) голова з шиєю нижче на HEAD_DROP пікс. (Fij: «на 2–3 пікселі нижче спини»); ×1,25 — у коді (`BullModel.HEAD_SCALE`).
Запуск: python3 tools/make_cow_model.py
"""
import json, copy, os
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, 'models_todo', 'cow')
RES = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'hungrycows')

LEGS = ['prawa_perednr_kopyto', 'liwa_peredne_kopyto', 'prawa_zadne_kopyto', 'liwe_zadne_kopyto']
HOOVES = {'prawa_perednr_kopyto': 'bone5', 'liwa_peredne_kopyto': 'bone2', 'prawa_zadne_kopyto': 'bone9', 'liwe_zadne_kopyto': 'bone7'}

# Fij (28.11): «голова ×1,25 (у коді, `BullModel.HEAD_SCALE`) + очі на боки голови + голову на 2–3 пікс. нижче спини»
HEAD_DROP = 1.5             # уся голова з шиєю (`golowa`) нижче на 1,5 пікс. (Fij: спершу 2,5, потім «підійми все на піксель») …
NECK_RAISE = 1.0            # … а шия (`sija`) — на 1 пікс. вище за голову (Fij: «у шиї… підійми її на піксель»)
# ---- очі (у пікселях моделі, до опускання): морда — куб [-4,22,-27] 8×8×9; очі НА БОКАХ (x = ±4), ближче до потилиці
# (Fij спершу попросив очі на боки, потім: «ні, очі залиш, які були» — лишились на лиці)
EYE_Y = 26                  # низ ока
EYES = {'l': -3, 'r': 1}    # лівий край білка (білок 2 пікс. завширшки)
FRONT_Z = -27
# Fij (29.11: «у білка якась сіра сітка»): білок/зіниця/більмо/повіка були за 0,02–0,06 пікс. від лиця — гра малювала їх упереміш
# з лицем (z-fighting, смуги). Справжня причина — задня грань плоскої деталі в тій самій площині; тепер лише передня грань, відступи 0,03 / 0,06 / 0,07 / 0,09.
# кольори в куті текстури (u, v) → колір; для бокових граней (box UV, товщина 0) колір має бути на рядку v + глибина
WHITE = (0x75, 0x7f, 0x78, 255)   # білок — той самий сірий, що в Fij
PUPIL = (0x00, 0x00, 0x00, 255)
SKIN = (0x23, 0x12, 0x07, 255)    # шкіра навколо очей (для повік і замальовування)
CLOUDY = (0xc4, 0xcc, 0xcf, 255)  # більмо сліпої корови (вроджена сліпота): каламутне, білясто-сіре
UV_WHITE, UV_PUPIL, UV_SKIN, UV_CLOUDY = (0, 116), (6, 116), (10, 116), (16, 116)


BASE_COAT = 'coww.png'   # основний варіант шкури (стає coat_0)


def front(uv, w, h):
    """лише передня грань (north): модель малюється з обох боків, і задня грань плоскої деталі в тій самій площині
    «билася» з передньою — сіра сітка (Fij, 29.11)"""
    return {'north': {'uv': list(uv), 'uv_size': [w, h]}}


def tex(src, dst):
    """замалювати намальовані очі на лиці (рядок 77, x 54..61) кольором шкіри під ними; кольори деталей очей — у кут"""
    im = Image.open(src).convert('RGBA')
    p = im.load()
    for x in range(54, 62):
        for yy in (77,):   # лише очі; брови (рядок 76) лишаються
            if p[x, yy][:3] in ((0x75, 0x7f, 0x78), (0, 0, 0), (0x0f, 0x07, 0x03)):
                p[x, yy] = p[x, 78]
    # box UV з товщиною 0 по x: бокові грані — (u, v+d) і (u+d, v+d), d — довжина вздовж z; фарбуємо з запасом
    for (u, v), col in ((UV_WHITE, WHITE), (UV_PUPIL, PUPIL), (UV_SKIN, SKIN), (UV_CLOUDY, CLOUDY)):
        for dx in range(5):
            for dy in range(5):
                p[u + dx, v + dy] = col
    im.save(dst)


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
    # опустити голову з шиєю (`golowa` і всі її кістки) на HEAD_DROP
    head_bones = {'golowa'}
    changed = True
    while changed:
        changed = False
        for b in out:
            if b.get('parent') in head_bones and b['name'] not in head_bones:
                head_bones.add(b['name']); changed = True
    for b in out:
        if b['name'] in head_bones:
            if 'pivot' in b: b['pivot'] = [b['pivot'][0], b['pivot'][1] - HEAD_DROP, b['pivot'][2]]
            for c in b.get('cubes', []):
                c['origin'] = [c['origin'][0], c['origin'][1] - HEAD_DROP + (NECK_RAISE if b['name'] == 'sija' else 0), c['origin'][2]]
                if 'pivot' in c: c['pivot'] = [c['pivot'][0], c['pivot'][1] - HEAD_DROP, c['pivot'][2]]
    # очі на лиці: білок (2×1, тонкий), зіниця (1×1) трохи перед ним, повіка (2×1) ще перед ними; шарнір повіки — угорі ока
    y = EYE_Y - HEAD_DROP
    for side, x0 in EYES.items():
        out.append({'name': 'oko_' + side, 'parent': 'morda', 'pivot': [x0 + 1, y + 0.5, FRONT_Z],
                    'cubes': [{'origin': [x0, y, FRONT_Z - 0.03], 'size': [2, 1, 0], 'uv': front(UV_WHITE, 2, 1)}]})
        out.append({'name': 'zinycja_' + side, 'parent': 'oko_' + side, 'pivot': [x0 + 1, y + 0.5, FRONT_Z],
                    'cubes': [{'origin': [x0 + 0.5, y, FRONT_Z - 0.06], 'size': [1, 1, 0], 'uv': front(UV_PUPIL, 1, 1)}]})
        out.append({'name': 'bilmo_' + side, 'parent': 'oko_' + side, 'pivot': [x0 + 1, y + 0.5, FRONT_Z],
                    'cubes': [{'origin': [x0 + 0.25, y, FRONT_Z - 0.07], 'size': [1.5, 1, 0], 'uv': front(UV_CLOUDY, 1.5, 1)}]})
        out.append({'name': 'povika_' + side, 'parent': 'morda', 'pivot': [x0 + 1, y + 1, FRONT_Z],
                    'cubes': [{'origin': [x0 - 0.05, y, FRONT_Z - 0.09], 'size': [2.1, 1.05, 0], 'uv': front(UV_SKIN, 2.1, 1.05)}]})
    g['bones'] = out
    json.dump(geo, open(os.path.join(RES, 'geo', 'cow.geo.json'), 'w'), indent=1)

    # текстура: основна (cow.png) і варіанти шкури Fij (coats/*.png, 29.11) — однаково обробити
    tex(os.path.join(SRC, 'cow.png'), os.path.join(RES, 'textures', 'entity', 'cow_model.png'))
    coats = sorted(os.listdir(os.path.join(SRC, 'coats')), key=lambda n: (n != BASE_COAT, n))
    os.makedirs(os.path.join(RES, 'textures', 'entity', 'cow_coats'), exist_ok=True)
    for i, n in enumerate(coats):
        tex(os.path.join(SRC, 'coats', n), os.path.join(RES, 'textures', 'entity', 'cow_coats', 'coat_%d.png' % i))
    print('варіанти шкури:', ', '.join('%d=%s' % (i, n) for i, n in enumerate(coats)))

    # анімації: прибрати повіки Fij з усіх анімацій
    an = json.load(open(os.path.join(SRC, 'cow.animation.json')))
    for a in an['animations'].values():
        a.get('bones', {}).pop('veki', None)
    json.dump(an, open(os.path.join(RES, 'animations', 'cow.animation.json'), 'w'), indent=1)
    print('ok:', len(out), 'кісток')


if __name__ == '__main__':
    main()
