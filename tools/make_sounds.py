#!/usr/bin/env python3
"""Ріже звуки Fij (25.12) на короткі шматки для гри: моно, OGG, потрібна гучність.
Запуск: python3 tools/make_sounds.py <тека з файлами Fij>   (потрібен ffmpeg)
Оригінали в репозиторій не кладемо (45 МБ): BigSoundBank.com, Mixkit, Pixabay — безкоштовні для ігор."""
import glob, os, re, subprocess, sys

SRC = sys.argv[1]
OUT = os.path.join(os.path.dirname(__file__), "../src/main/resources/assets/hungrycows/sounds")

# назва: (частина назви файла, початок с, кінець с, наростання с, згасання с, зріз низів Гц, середня гучність дБ[, додатковий фільтр])
# відлуння лісу для чистого запису: спів не обривається, а затихає
ECHO = ",apad=pad_dur=1.2,aecho=0.9:0.75:70|130|210|320:0.28|0.2|0.14|0.08"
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
    "wood/split1": ("log-split", 0.125, 1.21, .002, .15, 60, -20),         # удар, тріск і половинки падають
    "wood/crack1": ("wood-crack", 0.11, 0.95, .003, .25, 50, -14),
    "wood/crack2": ("wood-crack", 1.03, 1.70, .003, .20, 50, -14),
    "wood/creak1": ("breaking-wood", 0.80, 1.38, .01, .10, 80, -24),
    "wood/creak2": ("breaking-wood", 1.42, 1.96, .01, .12, 80, -24),
    "wood/creak3": ("breaking-wood", 2.66, 3.28, .01, .10, 80, -24),
    "wood/creak4": ("breaking-wood", 3.72, 4.66, .01, .12, 80, -24),
    "wood/creak5": ("breaking-wood", 5.58, 6.52, .01, .10, 80, -24),
    "wood/knock1": ("moving-wood", 0.93, 1.47, .005, .10, 60, -22),
    "wood/knock2": ("moving-wood", 1.985, 2.24, .003, .06, 60, -18),
    "wood/knock3": ("moving-wood", 2.23, 2.58, .003, .10, 60, -20),
    "wood/knock4": ("moving-wood", 4.07, 4.46, .005, .10, 60, -22),
    "nature/bird1": ("Wake_birds_3", 6.3, 12.3, .6, 2.3, 1300, -22),
    "nature/bird2": ("Wake_birds_3", 34.2, 40.2, .6, 2.4, 1300, -22),
    "nature/bird3": ("Wake_birds_3", 60.2, 66.6, .6, 2.2, 1300, -22),
    "nature/bird4": ("Wake_birds_3", 126.8, 132.3, .6, 2.2, 1300, -22),
    "nature/bird5": ("Birds_waking_4", 6.5, 12.2, .6, 2.2, 1300, -22),
    "nature/bird6": ("Birds_waking_4", 65.2, 70.0, .6, 2.2, 1300, -22),
    "nature/bird7": ("Birds_waking_4", 99.4, 104.7, .6, 2.3, 1300, -22),
    "nature/bird8": ("Birds_waking_4", 215.5, 222.0, .6, 2.3, 1300, -22),
    "nature/cricket1": ("Field_cricket", 0.10, 4.85, .3, 1.2, 1500, -22),
    "nature/cricket2": ("Field_cricket", 14.50, 18.2, .3, 1.2, 1500, -22),
    "nature/cricket3": ("Field_cricket", 23.45, 31.0, .3, 1.5, 1500, -22),
    # друга посилка Fij (25.12); стерео після зведення в моно гучніше на 3 дБ — тому числа тут на 3 менші
    "cow/moo4": ("moo-in-the-barn-1751", 0.14, 2.05, .04, .25, 50, -20),
    "cow/moo5": ("cow-single-moo", 0.12, 1.75, .03, .22, 50, -20),
    "cow/moo6": ("moo-indoors", 1.18, 3.05, .06, .20, 50, -20),
    "cow/moo7": ("multiple-moo", 0.14, 1.72, .04, .20, 50, -20),
    "cow/moo8": ("multiple-moo", 1.98, 3.45, .06, .25, 50, -20),
    "cow/sick1": ("cow-sick-moo", 0.14, 1.32, .03, .15, 50, -21),          # хрипке мукання: хвора або тужить
    "cow/rustle1": ("footsteps-on-tall-grass", 0.82, 1.18, .02, .08, 300, -29),
    "cow/rustle2": ("footsteps-on-tall-grass", 2.18, 2.62, .02, .08, 300, -29),
    "cow/rustle3": ("footsteps-on-tall-grass", 5.96, 6.34, .02, .08, 300, -29),
    "cow/rustle4": ("footsteps-on-tall-grass", 9.2, 9.66, .02, .08, 300, -29),
    "cow/rustle5": ("footsteps-on-tall-grass", 10.04, 10.4, .02, .08, 300, -29),
    "cow/rustle6": ("footsteps-on-tall-grass", 13.76, 14.16, .02, .08, 300, -29),
    "cow/rustle7": ("footsteps-on-tall-grass", 19.3, 19.64, .02, .08, 300, -29),
    "wood/chop7": ("freedom-chopping-wood", 0.57, 0.89, .003, .10, 60, -18),
    "wood/chop8": ("freedom-chopping-wood", 3.15, 3.47, .003, .10, 60, -18),
    "wood/chop9": ("freedom-chopping-wood", 4.41, 4.73, .003, .10, 60, -18),
    "wood/chop10": ("freedom-chopping-wood", 5.41, 5.73, .003, .10, 60, -18),
    "wood/chop11": ("freedom-chopping-wood", 6.47, 6.79, .003, .10, 60, -18),
    "wood/chop12": ("freedom-chopping-wood", 7.47, 7.79, .003, .10, 60, -18),
    "wood/chop13": ("freedom-chopping-wood", 8.49, 8.81, .003, .10, 60, -18),
    "wood/chop14": ("freedom-chopping-wood", 9.63, 9.95, .003, .10, 60, -18),
    "wood/creak6": ("wood-creaks", 0.08, 0.4, .005, .08, 80, -27),
    "wood/creak7": ("wood-creaks", 0.64, 1.14, .005, .08, 80, -27),
    "wood/creak8": ("wood-creaks", 1.55, 2.06, .005, .08, 80, -27),
    "wood/creak9": ("wood-creaks", 2.04, 2.6, .005, .08, 80, -27),
    "wood/creak10": ("wood-creaks", 2.66, 3.04, .005, .08, 80, -27),
    "wood/creak11": ("wood-creaks", 3.33, 4.28, .005, .08, 80, -27),
    "wood/creak12": ("wood-creaks", 4.67, 5.12, .005, .08, 80, -27),
    "wood/creak13": ("wood-creaks", 5.3, 5.84, .005, .08, 80, -27),
    "wood/creak14": ("wood-creaks", 6.43, 7.0, .005, .08, 80, -27),
    "nature/bird9": ("little-birds", 0.0, 3.70, .05, .9, 1300, -27, ECHO),
    "nature/bird10": ("little-birds", 3.70, 8.20, .03, 1.2, 1300, -27, ECHO),
    # пролітають над головою (Fij, 26.12)
    "nature/geese1": ("flock-of-wild-geese", 0.0, 5.1, .3, .6, 250, -21, ",asplit[a][b];[b]asetrate=41000,aresample=44100[c];[a][c]acrossfade=d=1:c1=hsin:c2=hsin"),
    "nature/ducks1": ("Farm_Ducks", 17.85, 20.75, .3, .8, 250, -21),
    "nature/ducks2": ("Farm_Ducks", 0.30, 2.62, .05, .6, 250, -21),
    "nature/chirp1": ("little-birds", 0.03, 0.64, .02, .10, 1300, -27, ECHO),
    "nature/chirp2": ("little-birds", 1.75, 2.42, .02, .10, 1300, -27, ECHO),
    "nature/chirp3": ("little-birds", 2.94, 3.68, .02, .10, 1300, -27, ECHO),
    "nature/howl1": ("wolf-howling", 0.15, 7.60, .05, 1.2, 60, -22),
    "nature/howl2": ("wolves-at-scary", 0.0, 9.50, .10, 1.5, 60, -22),      # виє зграя
    # дерево падає: 8 відео Fij (1.01), файли 1000051007…14.mp4 — звук із самих відео, без голосів і бензопили
    "fall/groan1": ("1000051007", 3.05, 6.25, .05, .30, 60, -20),          # волокна рвуться дедалі частіше
    "fall/groan2": ("1000051008", 0.55, 2.55, .04, .25, 60, -20),
    "fall/groan3": ("1000051008", 5.93, 8.50, .04, .30, 60, -20),
    "fall/big1": ("1000051014", 36.35, 41.50, .05, .15, 40, -18),          # велетень: окремі постріли → суцільний гул
    "fall/big2": ("1000051013", 3.60, 6.55, .03, .30, 40, -18),
    "fall/rush1": ("1000051007", 6.75, 8.00, .35, .35, 150, -27),          # крона летить
    "fall/crash1": ("1000051007", 8.22, 9.25, .03, .50, 35, -18),
    "fall/crash2": ("1000051008", 3.66, 4.85, .03, .60, 35, -18),
    "fall/crash_big1": ("1000051010", 4.34, 5.55, .04, .45, 30, -16),
    "fall/crash_big2": ("1000051011", 8.42, 10.1, .05, .70, 30, -16),
    "fall/crash_big3": ("1000051013", 11.48, 12.9, .05, .60, 30, -16),
    "fall/splash1": ("1000051012", 3.72, 7.85, .05, 1.6, 40, -17),
}

def level(args):
    err = subprocess.run(["ffmpeg", "-hide_banner", *args, "-f", "null", "-"], capture_output=True, text=True).stderr
    return float(re.search(r"mean_volume: (-?[\d.]+)", err).group(1))

ONLY = sys.argv[2:]   # лише ці звуки (початок назви), напр. cow/moo4; порожньо — усі

for name, (part, a, b, fin, fout, low, mean, *extra) in CUTS.items():
    if ONLY and not any(name.startswith(o) for o in ONLY): continue
    src = [f for f in glob.glob(SRC + "/*") if part in f][0]
    base = f"aformat=channel_layouts=mono,highpass=f={low},afade=t=in:d={fin},afade=t=out:st={b - a - fout}:d={fout}:curve=hsin" + "".join(extra)
    cut = ["-ss", str(a), "-t", str(b - a), "-i", src]
    gain = mean - level([*cut, "-af", base + ",volumedetect"])
    dst = f"{OUT}/{name}.ogg"
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    subprocess.run(["ffmpeg", "-y", "-v", "error", *cut, "-af", f"{base},volume={gain}dB,alimiter=limit=0.89:level=0:attack=1:release=30",
                    "-map_metadata", "-1", "-ar", "44100", "-ac", "1", "-c:a", "libvorbis", "-q:a", "3", dst], check=True)
