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
 3) ШАРНІРИ (Fij, 02.12: «анімація зламана» — лежачи ноги й голова розліталися): у файлі Fij шарніри стоять не там, де частини
    (нога — за 7 пікс. убік), а анімації й падіння тілом крутять частину довкола шарніра; тепер — як у корови: нога — угорі
    посередині, коліно — посередині ноги, голова — на стику з шиєю, вуха — де кріпляться, хвіст — угорі, ніс — посередині;
 4) ЛЯГАННЯ (Fij, 02.12: його анімація `lagaj` рухала кістки, яких у моделі немає, — «доробити, щоб ноги йшли як у корів, і
    покращити»): своя анімація `slepp_2` (замість коров'ячої, для теляти) — як справжня корова: хитається, нюхає землю, стає на
    передні коліна (зад ще стоїть), опускає зад (задні ноги — стегно назад, низ уперед під живіт), лягає на груди, передні
    підгинає під груди; хвіст і голова рухаються; 4,5 с, як у Fij. Ноги не проходять крізь землю (перевірено малюнком збоку).
    Тіло нахиляється довкола стегон — шарнір `tilo` біля задніх ніг. Оригінал Fij — models_todo/calf/calf.animation.json;
 5) анімації корови — без кісток, яких у теляти немає (`wyma` вим'я, `veki` повіки). Ноги теляти такої ж довжини, як у корови
    (17 пікс.), тож позиції в анімаціях (лягає на 13 пікс.) лишаються як є.
 6) ПАДІННЯ НОВОНАРОДЖЕНОГО (Fij, 02.12: «нові анімації падіння; одну можеш розділити — там є нормальна версія і зворотня; якісь
    прискорити, якісь навпаки»): з models_todo/calf/fall_2222.animation.json (`animation2222`, 7 с: ноги роз'їжджаються, падає на живіт,
    лежить і трясе головою, встає) — три: `calf_fall_splay` (0–1,5 с, прискорено), `calf_lie_splay` (1,5–4,75 с, по колу),
    `calf_rise` (4,75–6,5 с, сповільнено — новонародженому важко); з fall_2223.animation.json (`animation2223`, 3 с: хилиться й падає
    на бік) — `calf_fall_side` (0–2 с) і `calf_lie_side` (2–3 с, кивання, сповільнено, по колу). Кістки — як у Fij, без змін;
    грає їх окрема модель `geo/calf_fall.geo.json` — експорт Fij models_todo/calf/calf_fall.geo.json (його скелет для падіння:
    вуха на морді, шия з горлом на корені) + наші очі (Fij 03.12: «ти зламав анімацію, візьми скелет», потім надіслав модель).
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
EYE_Y = 23   # Fij 02.12: на 24 «якийсь відсталий» — повернуто як було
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


# шарніри (пікселі моделі): частина обертається довкола них
PIVOTS = {
    'byk': [0, 25, 0], 'tilo': [0, 17, 8.5],   # тіло нахиляється довкола стегон (лягання) 'tilo1': [0, 15, -8], 'nogi': [0, 2, -14], 'peredni': [0, 0, 2], 'zadne': [0, 0, 2],
    'golowa': [0, 22, -10],          # шия + голова: на стику з тулубом
    'sija': [0, 21, -10],
    'golowabez': [0, 23, -11],       # голова: на стику з шиєю (морда — z −16…−10)
    'morda': [0, 23, -11],
    'nis': [0, 21.5, -16.5],
    'vuho1': [3.5, 24.5, -13], 'vuho2': [-3.5, 24.5, -13],
    'hwist': [0, 24, 10.5],          # хвіст — угорі
}


def fix_pivots(by):
    for name, pv in PIVOTS.items():
        if name in by: by[name]['pivot'] = pv
    for leg in LEGS:                  # нога — угорі посередині
        (c,) = by[leg]['cubes']
        ox, oy, oz = c['origin']; sx, sy, sz = c['size']
        by[leg]['pivot'] = [ox + sx / 2, oy + sy, oz + sz / 2]
        hoof = by[HOOVES[leg]]
        hoof['pivot'] = [ox + sx / 2, oy, oz + sz / 2]


def calf_lie():
    """лягання теляти (`slepp_2`): дивись пункт 4 вгорі; (час, [x, y, z]) — кути в градусах і зсуви в пікселях, як у Blockbench"""
    def K(*pairs):   # (час, [x,y,z]) → ключі
        return {('%g' % t): {'vector': v} for t, v in pairs}
    F = ['prawa_perednr_kopyto', 'liwa_peredne_kopyto']; H = ['prawa_zadne_kopyto', 'liwe_zadne_kopyto']
    B = {}
    # тіло: хитається (як у Fij), нахил передом (стає на коліна), потім зад униз, лягає
    B['tilo'] = {'rotation': K((0, [0,0,0]), (0.4, [-2.5,0,0]), (0.7, [2.5,0,0]), (1.0, [8,0,0]), (1.7, [24,0,0]), (2.2, [24,0,0]), (3.0, [6,0,0]), (3.5, [-2,0,0]), (4.0, [0,0,0])),
                 'position': K((0, [0,0,0]), (1.7, [0,0,0]), (2.2, [0,-1,0]), (3.0, [0,-10,0]), (3.5, [0,-12.5,0]), (4.0, [0,-12,0]))}
    B['hwist'] = {'rotation': K((0, [0,0,0]), (0.5, [3,0,0]), (1.0, [-24,0,0]), (1.7, [-24,0,0]), (2.2, [-20,0,4]), (3.0, [-6,0,-4]), (4.0, [2,0,6]), (4.5, [3,0,8]))}
    B['golowa'] = {'position': K((0, [0,0,0]), (0.6, [0,-1,0]), (1.7, [0,-7,-0.5]), (2.2, [0,-7.5,-0.5]), (3.0, [0,-10,0]), (3.5, [0,-12.5,0]), (4.0, [0,-12,0]))}
    B['golowabez'] = {'rotation': K((0, [0,0,0]), (0.6, [18,0,0]), (1.2, [22,0,0]), (1.7, [10,0,0]), (2.6, [0,0,0]), (3.5, [-6,0,0]), (4.5, [4,0,0]))}
    # передні: на коліна (нижня половина назад по землі), потім під груди (верх уперед, низ назад під нього)
    B['peredni'] = {'position': K((0, [0,0,0]), (1.0, [0,-1,0]), (1.7, [0,-7.5,0]), (2.2, [0,-7.5,0]), (3.0, [0,-10.5,0]), (3.5, [0,-12.5,0]), (4.0, [0,-12,0]))}
    for i, n in enumerate(F):
        d = 0.1 * i   # ноги не в один момент
        B[n] = {'rotation': K((0, [0,0,0]), (0.9 + d, [-8,0,0]), (1.7 + d, [4,0,0]), (2.4, [0,0,0]), (3.2, [-55,0,0]), (4.0, [-80,0,0]))}
        B[n + '_kolino'] = {'rotation': K((0, [0,0,0]), (0.9 + d, [30,0,0]), (1.7 + d, [95,0,0]), (2.4, [100,0,0]), (3.2, [140,0,0]), (4.0, [160,0,0]))}
    # задні: стоять, поки перед на колінах; потім зад опускається — стегно назад, низ уперед під живіт
    B['zadne'] = {'position': K((0, [0,0,0]), (2.2, [0,0,0]), (2.6, [0,-4,0]), (3.0, [0,-10,0]), (3.5, [0,-12.5,0]), (4.0, [0,-12,0]))}
    for i, n in enumerate(H):
        d = 0.15 * i; side = (-1 if i == 0 else 1)
        B[n] = {'rotation': K((0, [0,0,0]), (2.2 + d, [-10,0,0]), (2.6, [25,0,3*side]), (3.0, [50,0,6*side]), (3.5, [72,0,10*side]), (4.0, [80,0,12*side]))}
        B[n + '_kolino'] = {'rotation': K((0, [0,0,0]), (2.2 + d, [20,0,0]), (2.6, [-80,0,0]), (3.0, [-140,0,0]), (3.5, [-155,0,0]), (4.0, [-160,0,0]))}
    return {'animation_length': 4.5, 'bones': B}


# ---- падіння новонародженого (пункт 6): (файл, анімація, назва в нас, від с, до с, швидкість)
FALL_CUTS = [
    ('fall_2222.animation.json', 'animation2222', 'calf_fall_splay', 0.0, 1.5, 1.25, 1.0),
    ('fall_2222.animation.json', 'animation2222', 'calf_lie_splay', 1.5, 4.75, 1.0, 1.0),
    ('fall_2222.animation.json', 'animation2222', 'calf_rise', 4.75, 6.5, 0.6, 1.0),
    # останнє число — скільки лишити від зсуву самої голови відносно шиї: на боці голова Fij їхала під землю (з нашими шарнірами)
    ('fall_2223.animation.json', 'animation2223', 'calf_fall_side', 0.0, 2.0, 1.15, 1.0),
    ('fall_2223.animation.json', 'animation2223', 'calf_lie_side', 2.0, 3.0, 0.5, 1.0),
]


def _keys(ch):
    if ch is None: return []
    if isinstance(ch, list) or (isinstance(ch, dict) and 'vector' in ch): return [(0.0, ch['vector'] if isinstance(ch, dict) else ch)]
    out = []
    for k, v in ch.items():
        out.append((float(k), v['vector'] if isinstance(v, dict) and 'vector' in v else (v.get('post') if isinstance(v, dict) else v)))
    return sorted(out)


def _at(keys, t):
    if not keys: return [0, 0, 0]
    if t <= keys[0][0]: return list(keys[0][1])
    for (t0, a), (t1, b) in zip(keys, keys[1:]):
        if t0 <= t <= t1:
            f = (t - t0) / (t1 - t0) if t1 > t0 else 0
            return [a[i] + (b[i] - a[i]) * f for i in range(3)]
    return list(keys[-1][1])


def _cut(src, t0, t1, speed, head_shift=1.0):
    """кусок анімації [t0, t1] з початку, у `speed` раз швидше; голова — цілою (див. пункт 6)"""
    # Fij (03.12: «ти зламав анімацію, візьми скелет»): кістки — ТІ САМІ, що у Fij (без перенесення на інші кістки);
    # грає їх окрема модель `calf_fall` зі скелетом Fij (blockbench/ttela.bbmodel), див. fall_skeleton()
    bones = {b: {c: _keys(v) for c, v in ch.items()} for b, ch in src['bones'].items()}
    out = {}
    for b, ch in bones.items():
        o = {}
        for c, keys in ch.items():
            if not keys: continue
            ts = [t0] + [t for t, _ in keys if t0 < t < t1] + [t1]
            o[c] = {('%.4f' % ((t - t0) / speed)).rstrip('0').rstrip('.') or '0': {'vector': [round(x, 3) for x in _at(keys, t)]} for t in ts}
        if o: out[b] = o
    return {'animation_length': round((t1 - t0) / speed, 4), 'bones': out}


def fall_skeleton(eyes):
    """модель `calf_fall` — ЕКСПОРТ Fij (03.12, models_todo/calf/calf_fall.geo.json: «модель з кістками, які потрібні для анімацій»):
    кістки, шарніри й деталі — як у нього, без змін; додаються лише наші очі (білок, зіниця, більмо, повіка — на морді)."""
    bones = json.load(open(os.path.join(SRC, 'calf_fall.geo.json')))['minecraft:geometry'][0]['bones']
    # Fij (03.12) виправив точки оберту (голова тепер на стику з шиєю), але анімації падіння/лежання зроблені на СТАРИХ точках:
    # з новими тулуб, ноги й шия оберталися довкола інших місць — теля «розліталось». Кісткам, які крутять анімації, — старі
    # точки (як були, коли Fij робив анімації); решта (голова `golowabez`, ніс, …) — нові. Нові анімації на нових точках — прибрати.
    for b in bones:
        if b['name'] in ANIM_PIVOTS: b['pivot'] = ANIM_PIVOTS[b['name']]
    return bones + eyes


# старі точки оберту кісток, які рухають анімації падіння Fij (fall_2222/2223)
ANIM_PIVOTS = {'tilo': [-3, 0, -8], 'sija': [-3, -1, 2], 'vuho1': [2, 25, -21],
               'prawa_perednr_kopyto': [-1, 17, -12], 'liwa_peredne_kopyto': [4, 17, -13],
               'prawa_zadne_kopyto': [-3, 17, 9], 'liwe_zadne_kopyto': [3, 17, 8]}


def main():
    geo = json.load(open(os.path.join(SRC, 'calf.geo.json')))
    g = geo['minecraft:geometry'][0]
    g['description']['identifier'] = 'geometry.calf'
    bones = g['bones']
    by = {b['name']: b for b in bones}
    fix_pivots(by)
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
            knee = {'name': b['name'] + '_kolino', 'parent': b['name'], 'pivot': [ox + sx / 2, knee_y, oz + sz / 2],
                    'cubes': [{'origin': [ox, oy, oz], 'size': [sx, knee_y - oy, sz], 'uv': [u, v + upper_h]}]}
            out.append(knee)
            by[HOOVES[b['name']]]['parent'] = knee['name']
    y = EYE_Y
    for side, x0 in EYES.items():
        out.append({'name': 'oko_' + side, 'parent': 'morda', 'pivot': [x0 + 1, y + 0.5, FRONT_Z],
                    'cubes': [{'origin': [x0, y, FRONT_Z - 0.08], 'size': [2, 1, 0], 'uv': front(UV_WHITE, 2, 1)}]})
        out.append({'name': 'zinycja_' + side, 'parent': 'oko_' + side, 'pivot': [x0 + 1, y + 0.5, FRONT_Z],
                    'cubes': [{'origin': [x0 + 0.5, y, FRONT_Z - 0.14], 'size': [1, 1, 0], 'uv': front(UV_PUPIL, 1, 1)}]})
        out.append({'name': 'bilmo_' + side, 'parent': 'oko_' + side, 'pivot': [x0 + 1, y + 0.5, FRONT_Z],
                    'cubes': [{'origin': [x0 + 0.25, y, FRONT_Z - 0.16], 'size': [1.5, 1, 0], 'uv': front(UV_CLOUDY, 1.5, 1)}]})
        out.append({'name': 'povika_' + side, 'parent': 'morda', 'pivot': [x0 + 1, y + 1, FRONT_Z],
                    'cubes': [{'origin': [x0 - 0.05, y, FRONT_Z - 0.2], 'size': [2.1, 1.05, 0], 'uv': front(UV_SKIN, 2.1, 1.05)}]})
    g['bones'] = out
    json.dump(geo, open(os.path.join(RES, 'geo', 'calf.geo.json'), 'w'), indent=1)
    import copy
    fall = copy.deepcopy(geo)
    fall['minecraft:geometry'][0]['bones'] = fall_skeleton([b for b in out if b['name'].split('_')[0] in ('oko', 'zinycja', 'bilmo', 'povika')])
    fall['minecraft:geometry'][0]['description']['identifier'] = 'geometry.calf_fall'
    json.dump(fall, open(os.path.join(RES, 'geo', 'calf_fall.geo.json'), 'w'), indent=1)
    tex(os.path.join(SRC, 'calf.png'), os.path.join(RES, 'textures', 'entity', 'calf_model.png'))
    an = json.load(open(os.path.join(COW, 'cow.animation.json')))
    for a in an['animations'].values():
        for gone in ('veki', 'wyma'):
            a.get('bones', {}).pop(gone, None)
    an['animations']['slepp_2'] = calf_lie()   # теля лягає по-своєму
    for file, name, ours, t0, t1, speed, head_shift in FALL_CUTS:
        src = json.load(open(os.path.join(SRC, file)))['animations'][name]
        a = _cut(src, t0, t1, speed, head_shift)
        if ours.startswith('calf_lie'): a['loop'] = True
        an['animations'][ours] = a
    # Fij (03.12: «теля народжується стоячи, а повинно лежати»): нерухомі пози «лежить» — перший кадр лежання Fij (без руху).
    # Заморожувати саму анімацію (швидкість 0) не годиться: щойно народжене ще не грало нічого, і GeckoLib так і лишав стоячу позу.
    for ours in ('calf_lie_side', 'calf_lie_splay'):
        src = an['animations'][ours]['bones']
        still = {b: {c: {'0': k[sorted(k, key=float)[0]]} for c, k in ch.items()} for b, ch in src.items()}
        an['animations'][ours + '_still'] = {'loop': True, 'animation_length': 0.05, 'bones': still}
    json.dump(an, open(os.path.join(RES, 'animations', 'calf.animation.json'), 'w'), indent=1)
    print('ok:', len(out), 'кісток')


if __name__ == '__main__':
    main()
