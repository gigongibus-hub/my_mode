#!/usr/bin/env python3
"""Ріже малюнок Fij `models_todo/splinter/finger.png` на шари міні-гри «витягнути скалку» (`client/SplinterScreen`):
finger (палець), splinter (скалка; кінчика, що сидить у пальці, на малюнку не видно — домальовано), blood (рана — поверх скалки).
Усі шари — той самий виріз 168×86, тож лягають один на одного піксель у піксель."""
import os
from PIL import Image

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
OUT = os.path.join(ROOT, 'src/main/resources/assets/hungrycows/textures/gui/splinter')
CROP = (48, 78, 216, 164)
RED, BLACK, WOOD, WET = (168, 31, 11, 255), (0, 0, 0, 255), (70, 49, 28, 255), (110, 30, 14, 255)
SKIN = 41          # нижче цього рядка вирізу — палець, вище — скалка й зубці рани
TIP, TIP_END = 38, 60   # кінчик скалки: звідки домальовано й де він сходить на вістря
MID = 28           # середина скалки

src = Image.open(os.path.join(ROOT, 'models_todo/splinter/finger.png')).convert('RGBA').crop(CROP)
w, h = src.size
finger, splinter, blood = (Image.new('RGBA', src.size) for _ in range(3))
at = src.getpixel
for y in range(h):
    for x in range(w):
        p = at((x, y))
        if p[3] == 0:
            continue
        if y >= SKIN or x > 45:
            finger.putpixel((x, y), p)
        elif y < TIP:
            splinter.putpixel((x, y), WOOD if p == RED else p)
        # рана: червоне до рядка 56 і його обвідка
        if 36 <= y <= 56 and 20 <= x <= 37 and (p == RED or p == BLACK and any(
                at((x + i, y + j)) == RED for i in (-1, 0, 1) for j in (-1, 0, 1))):
            blood.putpixel((x, y), p)
for y in range(TIP, TIP_END + 1):
    half = 4.4 * (1 - (y - TIP) / (TIP_END - TIP)) ** 0.8
    a, b = round(MID - half), round(MID + half)
    for x in range(a, b + 1):
        edge = x in (a, b) or y == TIP_END
        grain = (x == MID - 1 and y < 50) or (x == MID + 2 and y < 45)
        wet = (x * 7 + y * 3) % 11 < 4 + (y - TIP) // 4     # що ближче до вістря, то більше крові
        splinter.putpixel((x, y), BLACK if edge or grain else WET if wet else WOOD)
os.makedirs(OUT, exist_ok=True)
for name, im in (('finger', finger), ('splinter', splinter), ('blood', blood)):
    im.save(os.path.join(OUT, name + '.png'))
