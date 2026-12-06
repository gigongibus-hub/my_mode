"""Оцифрування мапи Fij (версія з лініями ручкою): docs/map/fij_map_photo2.jpg -> маска.
Результат: docs/map/ocean_mask.png (0 = суша, 1/2/3 = океан) і картинка для перевірки."""
import cv2, numpy as np, os, sys
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
W, H = 1400, 580
CORNERS = [(410, 674), (2124, 679), (2181, 1400), (362, 1399)]   # кути рамки на фото
# Ручні виправлення там, де лінії зливаються (за відповідями Fij):
# овал між океанами 2 і 3 — частина моря 2, всередині острів.
FIX_WATER = {2: [[(705,212),(725,225),(731,250),(726,280),(729,300),(726,320),(712,334),(699,330),(697,310),(694,290),(682,276),(670,265),(674,248),(688,230)]]}
FIX_LAND = [[(692,240),(705,235),(715,245),(712,265),(715,285),(718,305),(708,312),(700,295),(698,272),(688,262)]]
SEEDS = {1: [(395, 240), (1385, 250)], 2: [(620, 170)], 3: [(895, 190)]}  # де стоять цифри океанів

def flatten():
    im = cv2.imread(os.path.join(ROOT, 'docs/map/fij_map_photo2.jpg'))
    M = cv2.getPerspectiveTransform(np.float32(CORNERS), np.float32([(0, 0), (W, 0), (W, H), (0, H)]))
    return cv2.warpPerspective(im, M, (W, H))

def ink_lines(flat, T=12, K=5):
    w = flat.astype(np.float32)
    blu = w[..., 0] - (w[..., 1] + w[..., 2]) / 2            # синє/фіолетове чорнило
    g = cv2.cvtColor(flat, cv2.COLOR_BGR2GRAY)
    dark = cv2.morphologyEx(255 - g, cv2.MORPH_TOPHAT, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (11, 11))).astype(np.float32)
    score = blu + 0.35 * dark                                 # синє і темне = чорнило; сірий олівець рамки слабший
    lines = (score > T).astype(np.uint8)
    n, lab, st, _ = cv2.connectedComponentsWithStats(lines, 8)
    keep = np.zeros(n, bool); keep[1:] = st[1:, cv2.CC_STAT_AREA] >= 8
    lines = keep[lab].astype(np.uint8)
    lines = cv2.morphologyEx(lines, cv2.MORPH_CLOSE, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (K, K)))
    # берегові лінії, що підходять до лівого/правого краю, доводимо до самого краю
    for edge in ('L', 'R'):
        band = range(0, 40) if edge == 'L' else range(W - 40, W)
        rows = np.where(lines[:, list(band)].any(1))[0]
        groups = []
        for y in rows:
            if groups and y - groups[-1][-1] <= 3: groups[-1].append(y)
            else: groups.append([y])
        for g in groups:
            if len(g) < 4: continue
            best = None
            for y in g:
                xs = np.where(lines[y, list(band)])[0]
                if not len(xs): continue
                x = band[xs.min()] if edge == 'L' else band[xs.max()]
                d = x if edge == 'L' else W - 1 - x
                if best is None or d < best[0]: best = (d, x, y)
            d, x, y = best
            if d > 14: continue                                # це острів біля краю, а не берег
            cv2.line(lines, (x, y), (0 if edge == 'L' else W - 1, y), 1, 3)
    return lines

def classify(lines):
    n, lab = cv2.connectedComponents(1 - lines, connectivity=4)
    lab[lines > 0] = 0
    # Сусідні області через лінію чергуються: суша / вода.
    adj = [set() for _ in range(n)]
    k = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (11, 11))
    for i in range(1, n):
        m = (lab == i).astype(np.uint8)
        ring = cv2.dilate(m, k) & (1 - m)
        for j in np.unique(lab[ring > 0]):
            if j and j != i: adj[i].add(int(j))
    water = {}
    start = int(lab[5, W // 2])                               # край угорі посередині = суша
    water[start] = False
    queue = [start]
    for pts in SEEDS.values():                                # де цифри океанів = точно вода
        for x, y in pts:
            if lab[y, x] and int(lab[y, x]) not in water:
                water[int(lab[y, x])] = True; queue.append(int(lab[y, x]))
    queue.sort(key=lambda i: 0 if water[i] else 1)            # спершу від океанів
    while queue:
        i = queue.pop(0)
        for j in adj[i]:
            if j not in water: water[j] = not water[i]; queue.append(j)
    ocean = np.zeros(lines.shape, np.uint8)
    for i, isw in water.items():
        if isw: ocean[lab == i] = 255
    # лінії самі віддаємо тій стороні, якої більше поруч
    near = cv2.dilate(ocean, np.ones((5, 5), np.uint8))
    blur = cv2.blur((ocean > 0).astype(np.float32), (7, 7))
    ocean[(lines > 0) & (blur > 0.5)] = 255
    # номери океанів
    n2, lab2 = cv2.connectedComponents((ocean > 0).astype(np.uint8), connectivity=4)
    out = np.zeros(lines.shape, np.uint8)
    for k_, pts in SEEDS.items():
        for x, y in pts:
            if lab2[y, x]: out[lab2 == lab2[y, x]] = k_
    out[(ocean > 0) & (out == 0)] = 9                          # вода без номера (озера, затоки)
    for k_, polys in FIX_WATER.items():
        cv2.fillPoly(out, [np.array(p, np.int32) for p in polys], k_)
    cv2.fillPoly(out, [np.array(p, np.int32) for p in FIX_LAND], 0)
    return out, lab, water

if __name__ == '__main__':
    flat = flatten()
    cv2.imwrite(os.path.join(ROOT, 'docs/map/fij_map2_flat.png'), flat)
    lines = ink_lines(flat)
    mask, lab, water = classify(lines)
    cv2.imwrite(os.path.join(ROOT, 'docs/map/ocean_mask.png'), mask)
    vis = flat.copy()
    col = {1: (225, 140, 40), 2: (225, 140, 40), 3: (225, 140, 40), 9: (220, 60, 200)}
    for k_, c in col.items():
        m = mask == k_; vis[m] = (0.35 * vis[m] + 0.65 * np.array(c)).astype(np.uint8)
    L = mask == 0; vis[L] = (0.6 * vis[L] + 0.4 * np.array((90, 190, 110))).astype(np.uint8)
    cv2.imwrite(sys.argv[1] if len(sys.argv) > 1 else os.path.join(ROOT, 'docs/map/map_v3.png'), vis)
    print('вода %.0f%%, океани:' % (100 * (mask > 0).mean()), {k_: round(100 * (mask == k_).mean(), 1) for k_ in (1, 2, 3, 9)})
