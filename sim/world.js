// «Еволюція-1» — світ планети Садочок (етап 1): мапа Fij, рельєф, клімат, рослини, фонові ресурси.
// Світ — квадрат 100 000 × 100 000 км. Правий край переходить у лівий; верх і низ — край світу.
(function (root) {
  'use strict';

  function mulberry32(seed) {
    let a = seed >>> 0;
    return function () {
      a = (a + 0x6d2b79f5) | 0;
      let t = Math.imul(a ^ (a >>> 15), 1 | a);
      t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  }
  const clamp = (v, lo, hi) => (v < lo ? lo : v > hi ? hi : v);
  const smooth = (t) => t * t * (3 - 2 * t);

  // Плавний шум, що «зшивається» зліва направо (бо світ замкнений по x).
  function wrapNoise(rng, w, h, cell) {
    const gw = Math.max(1, Math.round(w / cell)), gh = Math.ceil(h / cell) + 2;
    const g = new Float32Array(gw * gh);
    for (let i = 0; i < g.length; i++) g[i] = rng();
    const out = new Float32Array(w * h);
    for (let y = 0; y < h; y++) {
      const fy = y / cell, iy = Math.floor(fy), ty = smooth(fy - iy);
      for (let x = 0; x < w; x++) {
        const fx = (x / w) * gw, ix = Math.floor(fx), tx = smooth(fx - ix);
        const x0 = ix % gw, x1 = (ix + 1) % gw;
        const a = g[iy * gw + x0], b = g[iy * gw + x1], c = g[(iy + 1) * gw + x0], d = g[(iy + 1) * gw + x1];
        const top = a + (b - a) * tx, bot = c + (d - c) * tx;
        out[y * w + x] = top + (bot - top) * ty;
      }
    }
    return out;
  }
  function fractal(rng, w, h) {
    const a = wrapNoise(rng, w, h, 40), b = wrapNoise(rng, w, h, 16), c = wrapNoise(rng, w, h, 6);
    const out = new Float32Array(w * h);
    for (let i = 0; i < out.length; i++) out[i] = a[i] * 0.55 + b[i] * 0.3 + c[i] * 0.15;
    return out;
  }

  // ---------- Кліматичні смуги (з мапи Fij) ----------
  // Межі смуг як частка ширини мапи: холодна | помірна | жарка | помірна | холодна
  const BANDS = { coldL: 0.089, hotL: 0.386, hotR: 0.607, coldR: 0.911 };
  const HOT_CENTER = (BANDS.hotL + BANDS.hotR) / 2;
  // u: 0 = середина жаркої смуги, 0.22 = межа жаркої/помірної, 0.82 = межа помірної/холодної, 1 = край.
  // Точки: [u, середня зимова °C, середня літня °C] — з плану Fij, переходи плавні.
  const PROFILE = [
    [0.00, 25, 45], [0.18, 21, 42], [0.30, 4, 33], [0.55, -6, 28],
    [0.76, -11, 20], [0.86, -22, 2], [1.00, -45, -12],
  ];
  function bandU(fx) {
    // переводимо x у «відстань від екватора» так, щоб межі смуг лягли точно, як на мапі
    const left = fx < HOT_CENTER;
    const hot = left ? HOT_CENTER - BANDS.hotL : BANDS.hotR - HOT_CENTER;
    const cold = left ? HOT_CENTER - BANDS.coldL : BANDS.coldR - HOT_CENTER;
    const edge = left ? HOT_CENTER : 1 - HOT_CENTER;
    const d = Math.abs(fx - HOT_CENTER);
    if (d < hot) return 0.22 * d / hot;
    if (d < cold) return 0.22 + 0.6 * (d - hot) / (cold - hot);
    return 0.82 + 0.18 * (d - cold) / (edge - cold);
  }
  function profileAt(u) {
    for (let k = 1; k < PROFILE.length; k++) {
      if (u <= PROFILE[k][0]) {
        const [u0, w0, s0] = PROFILE[k - 1], [u1, w1, s1] = PROFILE[k];
        const t = smooth((u - u0) / (u1 - u0));
        return [w0 + (w1 - w0) * t, s0 + (s1 - s0) * t];
      }
    }
    return [PROFILE[PROFILE.length - 1][1], PROFILE[PROFILE.length - 1][2]];
  }
  function bandName(fx) {
    if (fx < BANDS.coldL || fx >= BANDS.coldR) return 'холодна';
    if (fx < BANDS.hotL || fx >= BANDS.hotR) return 'помірна';
    return 'жарка';
  }

  // ---------- Відстань до берега (з урахуванням замкненості по x) ----------
  function coastDistance(W, H, land) {
    const N = W * H, dist = new Float32Array(N).fill(1e9);
    // джерела: клітинки, сусідні з клітинкою іншого типу
    const q = [];
    for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) {
      const i = y * W + x;
      const nb = [[1, 0], [-1, 0], [0, 1], [0, -1]];
      for (const [dx, dy] of nb) {
        const ny = y + dy; if (ny < 0 || ny >= H) continue;
        const nx = (x + dx + W) % W;
        if (land[ny * W + nx] !== land[i]) { dist[i] = 0.5; q.push(i); break; }
      }
    }
    // два проходи «шахової» відстані (швидко й достатньо точно)
    const D1 = 1, D2 = Math.SQRT2;
    for (let pass = 0; pass < 2; pass++) {
      for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) {
        const i = y * W + x; let d = dist[i];
        const xl = (x - 1 + W) % W, xr = (x + 1) % W;
        if (land[y * W + xl] === land[i]) d = Math.min(d, dist[y * W + xl] + D1);
        if (y > 0) {
          if (land[(y - 1) * W + x] === land[i]) d = Math.min(d, dist[(y - 1) * W + x] + D1);
          if (land[(y - 1) * W + xl] === land[i]) d = Math.min(d, dist[(y - 1) * W + xl] + D2);
          if (land[(y - 1) * W + xr] === land[i]) d = Math.min(d, dist[(y - 1) * W + xr] + D2);
        }
        dist[i] = d;
      }
      for (let y = H - 1; y >= 0; y--) for (let x = W - 1; x >= 0; x--) {
        const i = y * W + x; let d = dist[i];
        const xl = (x - 1 + W) % W, xr = (x + 1) % W;
        if (land[y * W + xr] === land[i]) d = Math.min(d, dist[y * W + xr] + D1);
        if (y < H - 1) {
          if (land[(y + 1) * W + x] === land[i]) d = Math.min(d, dist[(y + 1) * W + x] + D1);
          if (land[(y + 1) * W + xr] === land[i]) d = Math.min(d, dist[(y + 1) * W + xr] + D2);
          if (land[(y + 1) * W + xl] === land[i]) d = Math.min(d, dist[(y + 1) * W + xl] + D2);
        }
        dist[i] = d;
      }
    }
    return dist;
  }

  // ---------- Створення світу ----------
  const WORLD_DEFAULTS = {
    yearLength: 360,          // 1 тік = 1 день
    plantGrowth: 0.03,
    plantSeed: 0.0004,
  };

  function createTerrain(map, opts) {
    const cfg = Object.assign({}, WORLD_DEFAULTS, opts || {});
    const rng = mulberry32((opts && opts.seed) || 12345);
    const W = map.size, H = map.size, N = W * H;
    const cellKm = map.worldKm / W;
    const ocean = new Uint8Array(N), land = new Uint8Array(N);
    for (let y = 0; y < H; y++) {
      const row = map.rows[y];
      for (let x = 0; x < W; x++) {
        const v = row.charCodeAt(x) - 48;
        ocean[y * W + x] = v; land[y * W + x] = v === 0 ? 1 : 0;
      }
    }
    const coast = coastDistance(W, H, land);

    // Рельєф (Fij гір не малювала — генеруємо: вглиб суші вище, вглиб моря глибше; потім можна намалювати свої).
    const n1 = fractal(rng, W, H), n2 = fractal(rng, W, H);
    const elev = new Float32Array(N);    // метри; < 0 — глибина води
    for (let i = 0; i < N; i++) {
      if (land[i]) {
        const inland = 1 - Math.exp(-coast[i] / 10);
        const ridges = Math.pow(n1[i], 3) * 3;                // гірські хребти лише там, де шум високий
        elev[i] = 10 + 900 * inland * (0.2 + ridges) + 150 * n2[i];
      } else {
        elev[i] = -(30 + 4800 * (1 - Math.exp(-coast[i] / 5)) * (0.6 + 0.6 * n2[i]));
      }
    }

    // Клімат кожної клітинки: середня зима й середнє літо.
    const tWinter = new Float32Array(N), tSummer = new Float32Array(N), moisture = new Float32Array(N);
    const bandOf = new Uint8Array(W);
    for (let x = 0; x < W; x++) { const n = bandName((x + 0.5) / W); bandOf[x] = n === 'холодна' ? 0 : n === 'помірна' ? 1 : 2; }
    for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) {
      const i = y * W + x;
      let [w, s] = profileAt(bandU((x + 0.5) / W));
      const jitter = (n2[i] - 0.5) * 4;                       // невеликі місцеві відмінності
      w += jitter; s += jitter;
      if (land[i]) {
        const lapse = 6.5 * Math.max(0, elev[i]) / 1000;       // −6,5° на кожен кілометр висоти
        const sea = Math.exp(-coast[i] / 3);                   // біля моря — м'якший клімат
        const mean = (w + s) / 2 - lapse, amp = ((s - w) / 2) * (1 - 0.35 * sea);
        w = mean - amp; s = mean + amp;
        // Вологість: біля води вологіше, в глибині материка й у жарі — сухіше.
        moisture[i] = clamp(0.2 + 0.8 * Math.exp(-coast[i] / 9) + (n1[i] - 0.5) * 0.4 - (s > 38 ? (s - 38) * 0.03 : 0), 0.05, 1);
      } else {
        // Вода змінюється повільно, а поверхня не холодніша за −2° (далі лід).
        const mean = (w + s) / 2, amp = ((s - w) / 2) * 0.5;
        w = Math.max(-2, mean - amp); s = Math.max(-1, mean + amp);
        moisture[i] = 1;
      }
      tWinter[i] = w; tSummer[i] = s;
    }

    return {
      cfg, rng, W, H, N, cellKm, ocean, land, coast, elev, tWinter, tSummer, moisture, bandOf,
      temp: new Float32Array(N),
      plants: new Float32Array(N),     // 0..1 частка від найбільшого можливого
      plantCap: new Float32Array(N),
      plankton: new Float32Array(N),   // вода: планктон і криль
      insects: new Float32Array(N),    // суша: дрібні комахи (зокрема попелиці)
      worms: new Float32Array(N),      // суша: черви в ґрунті
      carrion: new Float32Array(N),    // падаль (енергія загиблих)
      tick: 0,
    };
  }

  function initResources(t) {
    const { N, land, rng } = t;
    updateTemperature(t);
    for (let i = 0; i < N; i++) {
      if (land[i]) {
        t.plantCap[i] = t.moisture[i];
        t.plants[i] = t.plantCap[i] * (0.3 + rng() * 0.5);
        t.insects[i] = 0.3; t.worms[i] = 0.3;
      } else {
        t.plankton[i] = 0.4;
      }
    }
  }

  // ---------- Пори року й температура ----------
  function seasonPhase(t) { return (t.tick % t.cfg.yearLength) / t.cfg.yearLength; } // 0 — середина зими
  function updateTemperature(t) {
    const s = (1 - Math.cos(seasonPhase(t) * Math.PI * 2)) / 2;  // 0 зима … 1 літо
    const { tWinter, tSummer, temp, N } = t;
    for (let i = 0; i < N; i++) temp[i] = tWinter[i] + (tSummer[i] - tWinter[i]) * s;
  }

  // Наскільки температура підходить для росту (0..1).
  const growthAt = (T, best, width) => clamp(1 - Math.abs(T - best) / width, 0, 1);

  // ---------- Один день для світу ----------
  function stepTerrain(t) {
    t.tick++;
    updateTemperature(t);
    const { N, land, temp, plants, plantCap, plankton, insects, worms, carrion, coast, cfg } = t;
    for (let i = 0; i < N; i++) {
      const T = temp[i];
      if (land[i]) {
        // Рослини: ростуть від коріння, найкраще ~22°, у мороз стоять.
        const cap = plantCap[i], p = plants[i];
        const g = T <= 0 ? 0 : growthAt(T, 22, 28);
        plants[i] = clamp(p + cfg.plantGrowth * g * (cap - p) * (0.25 + p / (cap + 1e-6)) + cfg.plantSeed * g, 0, cap);
        if (T < 0 && plants[i] > cap * 0.25) plants[i] *= 0.996;    // взимку надземна частина в'яне
        // Комахи: там, де тепло й є рослини; взимку зникають.
        const gi = T <= 2 ? -0.05 : 0.06 * growthAt(T, 26, 24);
        insects[i] = clamp(insects[i] + gi * (plants[i] - insects[i] * 0.5) - (T <= 2 ? 0.02 : 0), 0, 1);
        // Черви: вологий ґрунт, не мерзлий, повільно.
        const gw = T <= 0 ? -0.004 : 0.01 * growthAt(T, 15, 20);
        worms[i] = clamp(worms[i] + gw * (t.moisture[i] - worms[i]), 0, 1);
      } else {
        // Планктон (разом з крилем): більше біля берегів, де багато поживних речовин.
        const cap = 0.35 + 0.65 * Math.exp(-coast[i] / 6);
        const gp = 0.03 * growthAt(T, 12, 22) + 0.004;          // криль любить холодну воду теж
        plankton[i] = clamp(plankton[i] + gp * (cap - plankton[i]), 0, 1);
      }
      if (carrion[i] > 0) carrion[i] *= T > 5 ? 0.96 : 0.99;  // падаль гниє, у теплі швидше
    }
  }

  function terrainStats(t) {
    let pl = 0, ins = 0, wr = 0, pk = 0, nl = 0, nw = 0;
    for (let i = 0; i < t.N; i++) {
      if (t.land[i]) { pl += t.plants[i]; ins += t.insects[i]; wr += t.worms[i]; nl++; }
      else { pk += t.plankton[i]; nw++; }
    }
    return { plants: pl / nl, insects: ins / nl, worms: wr / nl, plankton: pk / nw };
  }

  function dateOf(t) {
    const names = ['зима', 'весна', 'літо', 'осінь'];
    const s = seasonPhase(t);
    return { year: Math.floor(t.tick / t.cfg.yearLength) + 1, day: (t.tick % t.cfg.yearLength) + 1,
      season: names[Math.floor(((s + 0.125) % 1) * 4)] };
  }

  const World = { createTerrain, initResources, stepTerrain, terrainStats, dateOf, bandName, mulberry32, clamp, BANDS };
  if (typeof module !== 'undefined' && module.exports) module.exports = World; else root.World = World;
})(typeof self !== 'undefined' ? self : this);
