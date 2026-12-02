"""
Модель теляти Fij (Blockbench, GeckoLib, 02.12) → ресурси мода.

Бере models_todo/calf/{calf.geo.json, calf.png} (файли Fij, не змінюються) і анімації корови Fij (models_todo/cow/cow.animation.json —
скелет той самий, Fij: «перенеси анімації корови на теля») і пише:
  src/main/resources/assets/hungrycows/geo/calf.geo.json
  src/main/resources/assets/hungrycows/textures/entity/calf_model.png
  src/main/resources/assets/hungrycows/animations/calf.animation.json

Що змінюється (як у корови, tools/make_cow_model.py):
 1) кожна нога — дві кістки: верх `…_kopyto` і низ `…_kopyto_kolino`, копито — дитина коліна (згин у коліні, падіння тілом);
 2) очі — окремі деталі на лиці (білок, зіниця, більмо, повіка), намальовані очі замальовано кольором шкіри під ними;
 3) анімації корови — без кісток, яких у теляти немає (`wyma` вим'я, `veki` повіки). Ноги теляти такої ж довжини, як у корови
    (17 пікс.), тож позиції в анімаціях (лягає на 13 пікс.) лишаються як є.
Запуск: python3 tools/make_calf_model.py
"""
import json, os, sys
from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from make_cow_model import front, LEGS, HOOVES   # спільне з коровою

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, 'models_todo', 'calf')
COW = os.path.join(ROOT, 'models_todo', 'cow')
RES = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'hungrycows')

# ---- очі (пікселі моделі): морда — куб [-3,20,-16] 6×6×6, лице на z = -16; очі Fij — 2×1 на висоті 23, x −3…−1 і 1…3
EYE_Y = 23
EYES = {'l': -3, 'r': 1}
FRONT_Z = -16
EYE_ROW = 38                     # рядок текстури з очима (лице морди: uv [0,30] + 6 → рядки 36..41, стовпці 6..11)
EYE_COLS = (6, 7, 10, 11)
# кольори деталей очей — у вільному (прозорому) низу текстури 64×64
UV_WHITE, UV_PUPIL, UV_SKIN, UV_CLOUDY = (0, 60), (4, 60), (8, 60), (12, 60)
CLOUDY = (0xc4, 0xcc, 0xcf, 255)  # більмо сліпого теляти — як у корови


def tex(src, dst):
    im = Image.open(src).convert('RGBA')
    p = im.load()
    white = next(p[x, EYE_ROW] for x in EYE_COLS if sum(p[x, EYE_ROW][:3]) > 600)
    skin = p[8, EYE_ROW]          # шкіра між очима
    for x in EYE_COLS:
        p[x, EYE_ROW] = p[x, EYE_ROW + 1]   # намальовані очі — кольором шкіри під ними
    for (u, v), col in ((UV_WHITE, white), (UV_PUPIL, (0, 0, 0, 255)), (UV_SKIN, skin), (UV_CLOUDY, CLOUDY)):
        for dx in range(3):
            for dy in range(3):
                p[u + dx, v + dy] = col
    im.save(dst)


def main():
    geo = json.load(open(os.path.join(SRC, 'calf.geo.json')))
    g = geo['minecraft:geometry'][0]
    g['description']['identifier'] = 'geometry.calf'
    bones = g['bones']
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
    y = EYE_Y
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
    json.dump(geo, open(os.path.join(RES, 'geo', 'calf.geo.json'), 'w'), indent=1)
    tex(os.path.join(SRC, 'calf.png'), os.path.join(RES, 'textures', 'entity', 'calf_model.png'))
    an = json.load(open(os.path.join(COW, 'cow.animation.json')))
    for a in an['animations'].values():
        for gone in ('veki', 'wyma'):
            a.get('bones', {}).pop(gone, None)
    json.dump(an, open(os.path.join(RES, 'animations', 'calf.animation.json'), 'w'), indent=1)
    print('ok:', len(out), 'кісток')


if __name__ == '__main__':
    main()
