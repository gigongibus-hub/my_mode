"""Значки відірваних частин корови й плями крові (Fij, 29.11, вибух). Тимчасові — Fij може намалювати свої.
Запуск: python3 tools/make_wound_textures.py (з кореня репозиторію)."""
import os, random
from PIL import Image

ROOT = os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'resources', 'assets', 'hungrycows', 'textures')
BROWN, DARK, HOOF, PINK, RED, HORN, BONE = (92, 52, 28, 255), (60, 32, 16, 255), (35, 30, 30, 255), (210, 120, 120, 255), \
    (150, 20, 20, 255), (170, 170, 160, 255), (235, 230, 215, 255)


def img():
    return Image.new('RGBA', (16, 16), (0, 0, 0, 0))


def leg():
    im = img(); p = im.load()
    for y in range(1, 15):
        for x in range(6, 10):
            p[x, y] = HOOF if y >= 12 else (DARK if x == 9 else BROWN)
    for x in range(6, 10):   # зріз: червоне м'ясо й кістка
        p[x, 1] = RED; p[x, 2] = RED
    p[7, 1] = BONE; p[8, 1] = BONE
    return im


def head():
    im = img(); p = im.load()
    for y in range(4, 14):
        for x in range(3, 13):
            p[x, y] = DARK if y >= 11 else BROWN
    for x in range(1, 4): p[x, 3] = HORN
    for x in range(12, 15): p[x, 3] = HORN
    p[5, 7] = (240, 240, 240, 255); p[10, 7] = (240, 240, 240, 255)
    p[5, 8] = (0, 0, 0, 255); p[10, 8] = (0, 0, 0, 255)
    for x in range(5, 11): p[x, 12] = PINK
    for x in range(4, 12): p[x, 13] = RED   # шия — зріз
    return im


def tail():
    im = img(); p = im.load()
    for i in range(2, 12):
        p[4 + i // 2, i] = BROWN
    for y in range(11, 15):
        for x in range(9, 12):
            p[x, y] = DARK
    p[5, 1] = RED
    return im


def ear():
    im = img(); p = im.load()
    for y in range(4, 12):
        for x in range(4, 12):
            if abs(x - 7.5) + abs(y - 7.5) * 0.7 < 4.2:
                p[x, y] = PINK if abs(x - 7.5) + abs(y - 7.5) * 0.7 < 2.3 else BROWN
    p[4, 7] = RED
    return im


def stain(seed):
    r = random.Random(seed)
    im = img(); p = im.load()
    blobs = [(r.uniform(3, 13), r.uniform(3, 13), r.uniform(1.5, 3.5)) for _ in range(r.randint(3, 6))]
    for y in range(16):
        for x in range(16):
            for bx, by, br in blobs:
                if (x - bx) ** 2 + (y - by) ** 2 < br * br:
                    d = r.random()
                    p[x, y] = (110 + int(40 * d), 8, 8, 230)
                    break
    for _ in range(8):   # бризки
        x, y = r.randrange(16), r.randrange(16)
        p[x, y] = (130, 10, 10, 220)
    return im


os.makedirs(os.path.join(ROOT, 'item', 'wounds'), exist_ok=True)
os.makedirs(os.path.join(ROOT, 'block', 'wounds'), exist_ok=True)
for name, f in (('cow_leg', leg), ('cow_head', head), ('cow_tail', tail), ('cow_ear', ear)):
    f().save(os.path.join(ROOT, 'item', 'wounds', name + '.png'))
for i in range(4):
    stain(1000 + i).save(os.path.join(ROOT, 'block', 'wounds', 'blood_stain_%d.png' % i))
print('ok')
