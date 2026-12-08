// «Еволюція-1» — світ планети Садочок (етап 1): мапа Fij, рельєф, клімат, рослини, фонові ресурси.
// Світ — квадрат 100 000 × 100 000 км. Правий край переходить у лівий; верх і низ — край світу.
(function (root) {
  'use strict';

  function mulberry32(seed) {
    let a = seed >>> 0;
    const rng = function () {
      a = (a + 0x6d2b79f5) | 0;
      let t = Math.imul(a ^ (a >>> 15), 1 | a);
      t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
    // стан генератора — щоб зберегти світ і продовжити точно з того самого місця (save.js)
    rng.state = () => a;
    rng.setState = (v) => { a = v | 0; };
    return rng;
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


  // ---------- Річки й озера ----------
  // Fij річок не малювала — прокладаємо самі, як у природі:
  //  1) дощ: біля моря й у горах більше, у глибині материка й у пустелях менше;
  //  2) вода тече вниз схилом (з кожної клітинки — до найнижчого сусіда) аж до моря;
  //  3) де води збирається багато — річка (у пустелі вона частково випаровується, як Ніл);
  //  4) западини без стоку, куди стікає досить води, — озера (прісні).
  // Річка — це суша з річкою (звірі переходять її вбрід, риби плавають нею), озеро — вода.
  const HYDRO = { river: 13, lakeDepth: 140, relief: 350 };
  function makeRivers(W, H, N, land, ocean, coast, elev, moisture, seed) {
    const rnd = mulberry32(seed * 7 + 1);
    // великі пагорби й улоговини (щоб притоки зливались у великі річки, а не текли паралельно до берега)
    const waves = Array.from({ length: 6 }, (_, k) => ({ fx: (1 + rnd() * 3) * (k < 3 ? 1 : 2.5), fy: (1 + rnd() * 3) * (k < 3 ? 1 : 2.5),
      p: rnd() * 6.283, q: rnd() * 6.283, a: k < 3 ? 1 : 0.4 }));
    const route = new Float32Array(N);
    for (let i = 0; i < N; i++) {
      if (!land[i]) continue;
      const x = i % W, y = (i - x) / W;
      let b = 0; for (const w of waves) b += w.a * Math.sin(w.fx * 6.283 * x / W + w.p) * Math.sin(w.fy * 6.283 * y / H + w.q);
      route[i] = elev[i] + HYDRO.relief * b * (1 - Math.exp(-coast[i] / 4));
    }
    const nb = [[1, 0], [-1, 0], [0, 1], [0, -1], [1, 1], [1, -1], [-1, 1], [-1, -1]];
    const at = (x, y) => (y < 0 || y >= H ? -1 : y * W + ((x + W) % W));
    // заповнюємо западини від моря (priority-flood): fill — рівень, до якого стоїть вода
    const fill = new Float32Array(N), done = new Uint8Array(N), heap = [];
    const push = (i, v) => { heap.push([v, i]); let k = heap.length - 1; while (k) { const q = (k - 1) >> 1; if (heap[q][0] <= heap[k][0]) break; const t = heap[q]; heap[q] = heap[k]; heap[k] = t; k = q; } };
    const pop = () => { const top = heap[0], last = heap.pop(); if (heap.length) { heap[0] = last; let k = 0;
      for (;;) { const l = 2 * k + 1, r = l + 1; let m = k; if (l < heap.length && heap[l][0] < heap[m][0]) m = l; if (r < heap.length && heap[r][0] < heap[m][0]) m = r; if (m === k) break; const t = heap[m]; heap[m] = heap[k]; heap[k] = t; k = m; } } return top; };
    for (let i = 0; i < N; i++) if (!land[i]) done[i] = 1;
    for (let i = 0; i < N; i++) if (!land[i]) { const x = i % W, y = (i - x) / W;
      for (const [dx, dy] of nb) { const j = at(x + dx, y + dy); if (j >= 0 && land[j] && !done[j]) { done[j] = 1; fill[j] = route[j]; push(j, fill[j]); } } }
    const order = [];
    while (heap.length) { const [v, i] = pop(); order.push(i); const x = i % W, y = (i - x) / W;
      for (const [dx, dy] of nb) { const j = at(x + dx, y + dy); if (j < 0 || done[j]) continue; done[j] = 1; fill[j] = Math.max(route[j], v + 0.01); push(j, fill[j]); } }
    // куди тече вода з кожної клітинки
    const down = new Int32Array(N).fill(-1);
    for (const i of order) { const x = i % W, y = (i - x) / W; let best = -1, bv = fill[i];
      for (const [dx, dy] of nb) { const j = at(x + dx, y + dy); if (j < 0) continue; const v = land[j] ? fill[j] : -1; if (v < bv) { bv = v; best = j; } }
      down[i] = best; }
    // скільки води збирається (від верхів'їв до гирла)
    const flow = new Float32Array(N);
    for (let k = order.length - 1; k >= 0; k--) { const i = order[k];
      const rain = Math.min(1, moisture[i] + Math.max(0, elev[i] - 500) / 1500);   // у горах дощить більше
      flow[i] += Math.max(0, rain - 0.25) ** 1.5;
      const d = down[i]; if (d >= 0 && land[d]) flow[d] += flow[i] * (moisture[i] < 0.3 ? 0.9 : 1); }
    const river = new Uint8Array(N), fresh = new Uint8Array(N);
    for (let i = 0; i < N; i++) if (!land[i] && ocean[i] === 9) fresh[i] = 1;          // озера з мапи Fij
    for (let i = 0; i < N; i++) {
      if (!land[i]) continue;
      if (fill[i] - route[i] > HYDRO.lakeDepth && flow[i] > HYDRO.river * 0.3) {        // западина з водою — озеро
        land[i] = 0; ocean[i] = 9; fresh[i] = 1; elev[i] = -Math.min(400, fill[i] - route[i]); moisture[i] = 1; coast[i] = 0.5;
      } else if (flow[i] > HYDRO.river) river[i] = 1;
    }
    // річка має бути суцільною і для риб: діагональний крок доповнюємо сусідньою клітинкою
    for (let i = 0; i < N; i++) {
      if (!river[i]) continue;
      const d = down[i]; if (d < 0) continue;
      const x = i % W, y = (i - x) / W, dx = d % W, dy = (d - dx) / W;
      if (dx !== x && dy !== y) { const j = y * W + dx; if (land[j] && !river[j]) river[j] = 1; }
    }
    for (let i = 0; i < N; i++) if (river[i]) { fresh[i] = 1; moisture[i] = Math.min(1, moisture[i] + 0.15); }   // у долинах річок вологіше
    return { river, fresh, riverDown: down, riverFlow: flow };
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
    const hydro = makeRivers(W, H, N, land, ocean, coast, elev, moisture, (opts && opts.seed) || 12345);

    return {
      cfg, rng, W, H, N, cellKm, ocean, land, coast, elev, tWinter, tSummer, moisture, bandOf,
      river: hydro.river,              // 1 — у клітинці тече річка (це суша: звірі переходять вбрід, риби плавають)
      fresh: hydro.fresh,              // 1 — прісна вода (річка чи озеро), 0 — море
      riverDown: hydro.riverDown,      // куди тече вода з клітинки (для малювання річок)
      riverFlow: hydro.riverFlow,      // скільки води несе (товщина річки на карті)
      temp: new Float32Array(N),
      plants: new Float32Array(N),     // 0..1 частка від найбільшого можливого
      plantCap: new Float32Array(N),
      plankton: new Float32Array(N),   // вода: планктон і криль
      insects: new Float32Array(N),    // суша: дрібні комахи (зокрема попелиці)
      worms: new Float32Array(N),      // суша: черви в ґрунті (дощовий черв'як)
      micro: new Float32Array(N),      // суша: попелиці й дрібнота — їжа лише для крихітних (до 10 г)
      seeds: new Float32Array(N),      // суша: квіти (нектар) і насіння — їжа лише для дрібних (до 1 кг)
      carrion: new Float32Array(N),    // падаль (енергія загиблих)
      small: new Float32Array(N),      // суша: дрібні звірята фоном — полівки, жаби, ящірки, пташенята (здобич хижаків, не окремі крапки)
      soil: new Float32Array(N),       // вода в ґрунті 0..1 (дощ додає, спека й посуха забирають)
      wTemp: new Float32Array(N),      // погода: зміна температури сьогодні, °C
      rain: new Float32Array(N),       // погода: дощ/сніг сьогодні 0..1
      storm: new Float32Array(N),      // погода: буря 0..1 (рухатися важче)
      dry: new Float32Array(N),        // погода: посуха 0..1
      weather: [],                     // активні погодні плями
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
        t.insects[i] = 0.3; t.worms[i] = 0.3; t.micro[i] = 0.3; t.seeds[i] = 0.3; t.small[i] = 0.3; t.soil[i] = t.moisture[i];
        if (t.river && t.river[i]) t.plankton[i] = 0.4;   // у річці — дрібні рачки й рибка
      } else {
        t.plankton[i] = 0.4;
      }
    }
  }

  // ---------- Пори року й температура ----------
  function seasonPhase(t) { return (t.tick % t.cfg.yearLength) / t.cfg.yearLength; } // 0 — середина зими
  function updateTemperature(t) {
    const s = (1 - Math.cos(seasonPhase(t) * Math.PI * 2)) / 2;  // 0 зима … 1 літо
    const { tWinter, tSummer, temp, wTemp, N } = t;
    for (let i = 0; i < N; i++) temp[i] = tWinter[i] + (tSummer[i] - tWinter[i]) * s + wTemp[i];
  }

  // ---------- Погода: плями, що з'являються, пливуть і зникають ----------
  // Де і як часто — залежить від місця: біля моря й у жаркій смузі дощить частіше,
  // у сухій глибині материка майже ніколи; посухи — у сухих жарких місцях; морози — взимку.
  const WEATHER = {
    rain:    { name: 'дощ',          life: [2, 6],    r: [2, 6] },
    snow:    { name: 'снігопад',     life: [2, 7],    r: [3, 7] },
    storm:   { name: 'гроза / шторм', life: [1, 3],   r: [2, 4] },
    drought: { name: 'посуха',       life: [40, 120], r: [5, 12] },
    heat:    { name: 'спека',        life: [5, 15],   r: [5, 11] },
    cold:    { name: 'мороз',        life: [3, 10],   r: [6, 13] },
  };
  function spawnWeather(t) {
    const { rng, W, H, N, land, moisture, tWinter, tSummer } = t;
    const ph = seasonPhase(t), summer = (1 - Math.cos(ph * Math.PI * 2)) / 2;
    for (let k = 0; k < 400; k++) {
      const i = Math.floor(rng() * N), T = tWinter[i] + (tSummer[i] - tWinter[i]) * summer;
      const wet = land[i] ? moisture[i] : 1, r = rng();
      let type = null;
      const pr = 0.5 * Math.pow(wet, 2.5), ps = 0.06 * wet * (T > 22 ? 1 : 0);
      if (r < pr) type = T > 0 ? 'rain' : 'snow';
      else if (r < pr + ps) type = 'storm';
      else if (land[i] && rng() < 0.003 * Math.pow(1 - wet, 2) * (T > 15 ? 1 : 0)) type = 'drought';
      else if (land[i] && rng() < 0.002 * (T > 24 && summer > 0.6 ? 1 : 0)) type = 'heat';
      else if (rng() < 0.0025 * (T < 6 && summer < 0.4 ? 1 : 0)) type = 'cold';
      if (!type) continue;
      const d = WEATHER[type], L = d.life, R = d.r;
      const ang = rng() * Math.PI * 2, sp = type === 'drought' ? 0.05 : 0.3 + rng() * 1.2; // клітинок/день
      t.weather.push({ type, x: i % W + 0.5, y: Math.floor(i / W) + 0.5,
        r: R[0] + rng() * (R[1] - R[0]), life: Math.round(L[0] + rng() * (L[1] - L[0])), age: 0,
        dx: Math.cos(ang) * sp, dy: Math.sin(ang) * sp * 0.5, power: 0.6 + rng() * 0.4 });
    }
  }
  function stepWeather(t) {
    const { W, H, wTemp, rain, storm, dry } = t;
    wTemp.fill(0); rain.fill(0); storm.fill(0); dry.fill(0);
    spawnWeather(t);
    t.weather = t.weather.filter((e) => e.age < e.life);
    for (const e of t.weather) {
      e.age++; e.x = ((e.x + e.dx) % W + W) % W; e.y += e.dy;
      if (e.y < 0 || e.y >= H) { e.dy = -e.dy; e.y = clamp(e.y, 0, H - 1); }
      // плавно наростає і згасає
      const life = Math.min(1, e.age / 2, (e.life - e.age + 1) / 2) * e.power;
      const R = Math.ceil(e.r);
      for (let oy = -R; oy <= R; oy++) {
        const y = Math.floor(e.y) + oy; if (y < 0 || y >= H) continue;
        for (let ox = -R; ox <= R; ox++) {
          const dist = Math.hypot(ox, oy); if (dist > e.r) continue;
          const f = (1 - dist / e.r) * life, i = y * W + ((Math.floor(e.x) + ox) % W + W) % W;
          switch (e.type) {
            case 'rain': rain[i] = Math.max(rain[i], f); wTemp[i] -= 2 * f; break;
            case 'snow': rain[i] = Math.max(rain[i], f); wTemp[i] -= 4 * f; break;
            case 'storm': rain[i] = Math.max(rain[i], f); storm[i] = Math.max(storm[i], f); wTemp[i] -= 3 * f; break;
            case 'drought': dry[i] = Math.max(dry[i], f); wTemp[i] += 3 * f; break;
            case 'heat': wTemp[i] += 9 * f; break;
            case 'cold': wTemp[i] -= 11 * f; break;
          }
        }
      }
    }
  }
  function weatherAt(t, i) {
    const out = [];
    if (t.storm[i] > 0.05) out.push('гроза / шторм');
    else if (t.rain[i] > 0.05) out.push(t.temp[i] - t.wTemp[i] > 0 ? 'дощ' : 'снігопад');
    if (t.dry[i] > 0.05) out.push('посуха');
    if (t.wTemp[i] > 2.5 && t.dry[i] < 0.05) out.push('спека');
    if (t.wTemp[i] < -5 && t.rain[i] < 0.05) out.push('мороз');
    return out.length ? out.join(', ') : 'ясно';
  }

  // Наскільки температура підходить для росту (0..1).
  const growthAt = (T, best, width) => clamp(1 - Math.abs(T - best) / width, 0, 1);

  // ---------- Один день для світу ----------
  function stepTerrain(t) {
    t.tick++;
    stepWeather(t);
    updateTemperature(t);
    const { N, land, temp, plants, plantCap, plankton, insects, worms, carrion, coast, cfg, soil, rain, dry, moisture } = t;
    for (let i = 0; i < N; i++) {
      const T = temp[i];
      if (land[i]) {
        // Вода в ґрунті: дощ наповнює, тепло й посуха висушують, з часом повертається до звичного.
        soil[i] = clamp(soil[i] + rain[i] * 0.12 - (T > 0 ? 0.001 + T * 0.0002 : 0) * (1 + 4 * dry[i]) + (moisture[i] - soil[i]) * 0.03, 0, 1);
        // Рослини: ростуть від коріння, найкраще ~22°, у мороз стоять; без води не ростуть і сохнуть.
        // (коли є окремі види рослин — sim/plants.js — ростуть там; тут лише простий запасний варіант)
        if (!t.flora) {
          const cap = plantCap[i], p = plants[i];
          const water = clamp(soil[i] / 0.35, 0, 1);
          const g = T <= 0 ? 0 : growthAt(T, 22, 28) * water;
          if (soil[i] < 0.08 && p > 0.05) plants[i] *= 0.99;
          plants[i] = clamp(plants[i] + cfg.plantGrowth * g * (cap - plants[i]) * 0.6 + cfg.plantSeed * g, 0, cap);   // відростає від коріння
          if (T < 0 && plants[i] > cap * 0.25) plants[i] *= 0.996;    // взимку надземна частина в'яне
        }
        // Комахи: там, де тепло й є рослини; взимку зникають.
        const gi = T <= 2 ? -0.05 : 0.06 * growthAt(T, 26, 24);
        insects[i] = clamp(insects[i] + gi * (plants[i] - insects[i] * 0.5) - (T <= 2 ? 0.02 : 0), 0, 1);
        // Черви: вологий ґрунт, не мерзлий, повільно.
        const gw = T <= 0 ? -0.004 : 0.01 * growthAt(T, 15, 20);
        worms[i] = clamp(worms[i] + gw * (t.moisture[i] - worms[i]), 0, 1);
        // Попелиці й дрібнота: швидко плодяться на рослинах у теплі, взимку зникають.
        const gm = T <= 2 ? -0.05 : 0.08 * growthAt(T, 24, 22);
        t.micro[i] = clamp(t.micro[i] + gm * (plants[i] - t.micro[i] * 0.5), 0, 1);
        // Дрібні звірята (полівки, жаби, ящірки): живуть там, де є що їсти (рослини й комахи), плодяться повільніше за комах.
        const gs = T <= 0 ? -0.002 : 0.03 * growthAt(T, 18, 24);   // полівки й жаби плодяться швидко (за місяць — удвічі): виїдене місце відновлюється за кілька тижнів
        t.small[i] = clamp(t.small[i] + gs * ((plants[i] + insects[i]) * 0.5 - t.small[i]), 0, 1);
        // Квіти й насіння: квітнуть у теплу пору, насіння лежить і взимку (повільно пропадає).
        if (T > 3) t.seeds[i] = clamp(t.seeds[i] + 0.05 * growthAt(T, 20, 24) * ((t.seedTarget ? t.seedTarget[i] : plants[i] * 0.8) - t.seeds[i]), 0, 1);
        else t.seeds[i] *= 0.998;
        // У річці: дрібні рачки, личинки й рибка (їжа риб, що живуть у річці); узимку під кригою їх менше.
        if (t.river && t.river[i]) plankton[i] = clamp(plankton[i] + (0.02 * growthAt(T, 16, 22) + 0.003) * (0.6 - plankton[i]), 0, 1);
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

  const World = { WEATHER, weatherAt, createTerrain, initResources, stepTerrain, terrainStats, dateOf, bandName, mulberry32, clamp, BANDS };
  if (typeof module !== 'undefined' && module.exports) module.exports = World; else root.World = World;
})(typeof self !== 'undefined' ? self : this);
