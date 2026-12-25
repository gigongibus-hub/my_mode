#!/usr/bin/env python3
"""Ріже звуки Fij (25.12) на короткі шматки для гри: моно, OGG, потрібна гучність.
Запуск: python3 tools/make_sounds.py <тека з файлами Fij>   (потрібен ffmpeg)
Оригінали в репозиторій не кладемо (45 МБ): BigSoundBank.com, Mixkit, Pixabay — безкоштовні для ігор."""
import glob, os, re, subprocess, sys

SRC = sys.argv[1]
OUT = os.path.join(os.path.dirname(__file__), "../src/main/resources/assets/hungrycows/sounds")

# назва: (частина назви файла, початок с, кінець с, наростання с, згасання с, зріз низів Гц, середня гучність дБ)
CUTS = {
    "cow/moo1": ("cow-moo-1744", 0.17, 2.45, .03, .25, 50, -17),
    "cow/moo2": ("cow-dry-moo", 0.10, 1.53, .02, .15, 50, -17),
    "cow/moo3": ("Cow_moos_6", 0.31, 2.28, .04, .25, 50, -17),
    "cow/hum1": ("cow-eating-close", 1.72, 2.42, .10, .20, 70, -19),       # тихе «м-м-м» закритим ротом
    "cow/breath1": ("cow-animal-breath", 0.70, 1.46, .10, .20, 80, -20),
    "cow/breath2": ("cow-animal-breath", 2.28, 2.97, .10, .20, 80, -20),
    "cow/bite1": ("cow-eating-close", 0.76, 1.05, .02, .08, 350, -23),
    "cow/bite2": ("cow-eating-close", 1.24, 1.52, .03, .08, 350, -23),
    "cow/bite3": ("cow-eating-close", 1.58, 1.80, .005, .08, 500, -23),
    "cow/bite4": ("cow-eating-close", 5.95, 6.24, .03, .08, 350, -23),
    "wood/chop1": ("log-split", 0.125, 0.208, .002, .02, 60, -14),
    "wood/chop2": ("log-split", 0.205, 0.42, .002, .10, 60, -17),
    "wood/split1": ("log-split", 0.125, 1.21, .002, .15, 60, -20),         # удар, тріск і половинки падають
    "wood/crack1": ("wood-crack", 0.11, 0.95, .003, .25, 50, -14),
    "wood/crack2": ("wood-crack", 1.03, 1.70, .003, .20, 50, -14),
    "wood/creak1": ("breaking-wood", 0.80, 1.38, .01, .10, 80, -24),
    "wood/creak2": ("breaking-wood", 1.42, 2.12, .01, .10, 80, -24),
    "wood/creak3": ("breaking-wood", 2.66, 3.28, .01, .10, 80, -24),
    "wood/creak4": ("breaking-wood", 3.72, 4.52, .01, .10, 80, -24),
    "wood/creak5": ("breaking-wood", 5.58, 6.52, .01, .10, 80, -24),
    "wood/knock1": ("moving-wood", 0.93, 1.47, .005, .10, 60, -22),
    "wood/knock2": ("moving-wood", 1.985, 2.24, .003, .06, 60, -18),
    "wood/knock3": ("moving-wood", 2.23, 2.58, .003, .10, 60, -20),
    "wood/knock4": ("moving-wood", 4.07, 4.46, .005, .10, 60, -22),
    "nature/bird1": ("Wake_birds_3", 6.5, 11.2, .4, .5, 1300, -22),
    "nature/bird2": ("Wake_birds_3", 34.5, 38.8, .4, .5, 1300, -22),
    "nature/bird3": ("Wake_birds_3", 60.2, 65.2, .4, .5, 1300, -22),
    "nature/bird4": ("Wake_birds_3", 127.2, 131.6, .4, .5, 1300, -22),
    "nature/bird5": ("Birds_waking_4", 6.5, 10.8, .4, .5, 1300, -22),
    "nature/bird6": ("Birds_waking_4", 65.2, 69.0, .4, .5, 1300, -22),
    "nature/bird7": ("Birds_waking_4", 99.4, 103.8, .4, .5, 1300, -22),
    "nature/bird8": ("Birds_waking_4", 213.5, 218.2, .4, .5, 1300, -22),
    "nature/cricket1": ("Field_cricket", 0.10, 5.0, .02, .05, 1500, -22),
    "nature/cricket2": ("Field_cricket", 14.50, 18.2, .02, .05, 1500, -22),
    "nature/cricket3": ("Field_cricket", 23.45, 31.0, .02, .05, 1500, -22),
}

def level(args):
    err = subprocess.run(["ffmpeg", "-hide_banner", *args, "-f", "null", "-"], capture_output=True, text=True).stderr
    return float(re.search(r"mean_volume: (-?[\d.]+)", err).group(1))

for name, (part, a, b, fin, fout, low, mean) in CUTS.items():
    src = [f for f in glob.glob(SRC + "/*") if part in f][0]
    base = f"aformat=channel_layouts=mono,highpass=f={low},afade=t=in:d={fin},afade=t=out:st={b - a - fout}:d={fout}"
    cut = ["-ss", str(a), "-t", str(b - a), "-i", src]
    gain = mean - level([*cut, "-af", base + ",volumedetect"])
    dst = f"{OUT}/{name}.ogg"
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    subprocess.run(["ffmpeg", "-y", "-v", "error", *cut, "-af", f"{base},volume={gain}dB,alimiter=limit=0.89:level=0:attack=1:release=30",
                    "-map_metadata", "-1", "-ar", "44100", "-ac", "1", "-c:a", "libvorbis", "-q:a", "3", dst], check=True)
