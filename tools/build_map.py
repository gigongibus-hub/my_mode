"""Мапа Fij -> sim/map_data.js для симулятора.
Світ — квадрат 100 000 × 100 000 км, тож мапа розтягується до квадрата N×N клітинок.
Кожна клітинка: '0' = суша, '1'/'2'/'3' = номер океану, '9' = вода без номера."""
import cv2, numpy as np, os, sys
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
N = int(sys.argv[1]) if len(sys.argv) > 1 else 300
mask = cv2.imread(os.path.join(ROOT, 'docs/map/ocean_mask.png'), 0)
ids = [0, 1, 2, 3, 9]
# для кожної клітинки — що займає найбільшу частину її площі
frac = np.stack([cv2.resize((mask == k).astype(np.float32), (N, N), interpolation=cv2.INTER_AREA) for k in ids])
grid = np.array(ids, np.uint8)[frac.argmax(0)]
rows = [''.join(str(v) for v in r) for r in grid]
js = ('// Згенеровано tools/build_map.py з мапи Fij. Не редагувати вручну.\n'
      '(function (root) {\n'
      '  var MAP = { size: %d, worldKm: 100000, wrapX: true, rows: [\n' % N +
      ',\n'.join('    "%s"' % r for r in rows) +
      '\n  ] };\n'
      "  if (typeof module !== 'undefined' && module.exports) module.exports = MAP; else root.SADOCHOK_MAP = MAP;\n"
      "})(typeof self !== 'undefined' ? self : this);\n")
open(os.path.join(ROOT, 'sim/map_data.js'), 'w').write(js)
print('клітинок %d×%d, клітинка %.0f км, суша %.0f%%' % (N, N, 100000 / N, 100 * (grid == 0).mean()))

# ---------- Детальні береги для малювання (окремо від клітинок симуляції) ----------
import base64
HD = 1500
land = (mask == 0).astype(np.float32)
hd = cv2.resize(land, (HD, HD), interpolation=cv2.INTER_CUBIC)
hd = cv2.GaussianBlur(hd, (0, 0), 1.2)                       # згладжуємо «сходинки» від розтягування
alpha = np.clip((hd - 0.5) * 6 + 0.5, 0, 1)                  # чіткий край з легким згладжуванням
rgba = np.zeros((HD, HD, 4), np.uint8); rgba[..., 3] = (alpha * 255).astype(np.uint8); rgba[..., :3] = 255
ok, png = cv2.imencode('.png', rgba, [cv2.IMWRITE_PNG_COMPRESSION, 9])
open(os.path.join(ROOT, 'sim/map_hd.js'), 'w').write(
    '// Згенеровано tools/build_map.py: детальна маска суші для малювання (%dx%d).\n' % (HD, HD) +
    "(function (root) { root.SADOCHOK_LAND_HD = 'data:image/png;base64," + base64.b64encode(png.tobytes()).decode() + "'; })(typeof self !== 'undefined' ? self : this);\n")
print('детальна маска %dx%d, %.0f КБ' % (HD, HD, len(png) / 1024))
