// «Еволюція-1» — ядро симулятора, етап 0: маленький перший світ.
// Працює і в браузері (window.Sim), і в Node (require) — щоб перевіряти без екрана.
(function (root) {
  'use strict';

  // ---------- Випадковість з зерном (щоб світ можна було відтворити) ----------
  function mulberry32(seed) {
    let a = seed >>> 0;
    return function () {
      a = (a + 0x6d2b79f5) | 0;
      let t = Math.imul(a ^ (a >>> 15), 1 | a);
      t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  }

  // Плавний шум для карти (тимчасовий — поки немає карти Fij).
  function valueNoise(rng, w, h, cell) {
    const gw = Math.ceil(w / cell) + 2, gh = Math.ceil(h / cell) + 2;
    const g = new Float32Array(gw * gh);
    for (let i = 0; i < g.length; i++) g[i] = rng();
    const out = new Float32Array(w * h);
    const s = (t) => t * t * (3 - 2 * t);
    for (let y = 0; y < h; y++) {
      for (let x = 0; x < w; x++) {
        const fx = x / cell, fy = y / cell;
        const ix = Math.floor(fx), iy = Math.floor(fy);
        const tx = s(fx - ix), ty = s(fy - iy);
        const a = g[iy * gw + ix], b = g[iy * gw + ix + 1];
        const c = g[(iy + 1) * gw + ix], d = g[(iy + 1) * gw + ix + 1];
        out[y * w + x] = (a + (b - a) * tx) + ((c + (d - c) * tx) - (a + (b - a) * tx)) * ty;
      }
    }
    return out;
  }

  const clamp = (v, lo, hi) => (v < lo ? lo : v > hi ? hi : v);

  // ---------- Налаштування етапу 0 ----------
  const DEFAULTS = {
    width: 160,
    height: 100,
    landShare: 0.65,          // суші більше, ніж води
    yearLength: 360,          // 1 тік = 1 день
    plantGrowth: 0.035,       // швидкість росту трави
    plantSeed: 0.0004,        // трава потроху з'являється навіть на голій землі
    startHerbivores: 600,
    startPredators: 40,
    herbivore: {
      maxEnergy: 100, startEnergy: 50,
      baseCost: 0.35, moveCost: 0.15,
      bite: 0.25, foodValue: 12,          // скільки трави з'їдає за день і скільки це енергії
      birthEnergy: 70, childEnergy: 30, birthCost: 40,
      maxAge: 720, comfort: [-15, 38],    // поза цим діапазоном температур — додаткові витрати
      speed: 1, matureAge: 30,
      fear: 3, fleeSpeed: 1.3,            // помічає хижака за 3 клітинки й тікає
    },
    predator: {
      maxEnergy: 100, startEnergy: 60,
      baseCost: 0.6, moveCost: 0.2,
      sight: 6, catchChance: 0.2, foodValue: 30,
      hungerHunt: 0.7,                    // ситий хижак (енергія > 70% від макс.) не полює
      birthEnergy: 95, childEnergy: 35, birthCost: 70, matureAge: 120,
      territory: 8, crowdLimit: 2,        // не розмножується, якщо в радіусі 8 вже ≥2 інших хижаки
      maxAge: 1100, comfort: [-25, 36],
      speed: 1.6,
    },
  };

  const HERB = 0, PRED = 1;
  const SPECIES = [
    { id: HERB, name: 'Травоїдна істота', color: '#ffd84a' },
    { id: PRED, name: 'Дрібний хижак', color: '#ff4040' },
  ];

  // ---------- Створення світу ----------
  function createWorld(opts) {
    const cfg = Object.assign({}, DEFAULTS, opts || {});
    cfg.herbivore = Object.assign({}, DEFAULTS.herbivore, (opts && opts.herbivore) || {});
    cfg.predator = Object.assign({}, DEFAULTS.predator, (opts && opts.predator) || {});
    const seed = (opts && opts.seed) || 12345;
    const rng = mulberry32(seed);
    const W = cfg.width, H = cfg.height, N = W * H;

    // Висота: кілька шарів шуму; краї карти трохи опущені.
    const n1 = valueNoise(rng, W, H, 28), n2 = valueNoise(rng, W, H, 12), n3 = valueNoise(rng, W, H, 5);
    const elev = new Float32Array(N);
    for (let i = 0; i < N; i++) elev[i] = n1[i] * 0.6 + n2[i] * 0.3 + n3[i] * 0.1;
    // Поріг рівня моря так, щоб суші була потрібна частка.
    const sorted = Array.from(elev).sort((a, b) => a - b);
    const sea = sorted[Math.floor(N * (1 - cfg.landShare))];

    const land = new Uint8Array(N);
    const height = new Float32Array(N);   // 0 = берег, 1 = найвищі гори
    const top = sorted[N - 1];
    const baseTemp = new Float32Array(N); // середня річна температура клітинки
    const seasonAmp = new Float32Array(N);
    for (let y = 0; y < H; y++) {
      // d: 0 — середина (жарка смуга), 1 — край (холодна смуга)
      const d = Math.abs(y / (H - 1) - 0.5) * 2;
      for (let x = 0; x < W; x++) {
        const i = y * W + x;
        land[i] = elev[i] > sea ? 1 : 0;
        height[i] = land[i] ? (elev[i] - sea) / (top - sea) : 0;
        // Плавний градієнт: +33 у середині → ~−30 на краях; гори холодніші.
        baseTemp[i] = 33 - 63 * Math.pow(d, 2.2) - height[i] * 15;
        seasonAmp[i] = 5 + 15 * d; // на краях сезони різкіші
      }
    }

    const plants = new Float32Array(N);
    for (let i = 0; i < N; i++) plants[i] = land[i] ? 0.3 + rng() * 0.5 : 0;

    const world = {
      cfg, rng, W, H, land, height, baseTemp, seasonAmp, plants,
      temp: new Float32Array(N),
      tick: 0, nextId: 1, agents: [],
      history: [], // {tick, herb, pred, plants}
      species: SPECIES,
    };
    updateTemperature(world);

    const landCells = [];
    for (let i = 0; i < N; i++) if (land[i]) landCells.push(i);
    const place = (type, count) => {
      for (let k = 0; k < count; k++) {
        const i = landCells[Math.floor(rng() * landCells.length)];
        spawn(world, type, (i % W) + rng(), Math.floor(i / W) + rng(), null);
      }
    };
    place(HERB, cfg.startHerbivores);
    place(PRED, cfg.startPredators);
    record(world);
    return world;
  }

  function spawn(world, type, x, y, parent) {
    const p = type === HERB ? world.cfg.herbivore : world.cfg.predator;
    const a = {
      id: world.nextId++, type, x, y,
      energy: parent ? p.childEnergy : p.startEnergy * (0.7 + world.rng() * 0.6),
      age: parent ? 0 : Math.floor(world.rng() * p.maxAge * 0.5),
      maxAge: Math.round(p.maxAge * (0.8 + world.rng() * 0.4)),
      born: world.tick, parent: parent ? parent.id : 0,
      alive: true, action: 'народилась',
    };
    world.agents.push(a);
    return a;
  }

  // ---------- Температура ----------
  function season(world) {
    // 0 = середина зими, 0.5 = середина літа
    return (world.tick % world.cfg.yearLength) / world.cfg.yearLength;
  }
  function updateTemperature(world) {
    const s = -Math.cos(season(world) * Math.PI * 2); // −1 зима, +1 літо
    const { baseTemp, seasonAmp, temp } = world;
    for (let i = 0; i < temp.length; i++) temp[i] = baseTemp[i] + seasonAmp[i] * s;
  }

  // ---------- Рослини ----------
  function growPlants(world) {
    const { land, plants, temp, cfg } = world;
    for (let i = 0; i < plants.length; i++) {
      if (!land[i]) continue;
      const t = temp[i];
      // Найкраще ростуть при ~22°, при морозі не ростуть.
      const g = clamp(1 - Math.abs(t - 22) / 28, 0, 1);
      const p = plants[i];
      // Трава відростає від коріння: навіть об'їдена клітинка оживає, а густа росте повільніше.
      plants[i] = clamp(p + cfg.plantGrowth * g * (1 - p) * (0.25 + p) + cfg.plantSeed * g, 0, 1);
    }
  }

  // ---------- Просторова сітка для пошуку здобичі ----------
  const BUCKET = 8;
  function buildGrid(world, type) {
    const bw = Math.ceil(world.W / BUCKET), bh = Math.ceil(world.H / BUCKET);
    const grid = new Array(bw * bh);
    for (let i = 0; i < grid.length; i++) grid[i] = [];
    for (const a of world.agents) {
      if (a.type !== type || !a.alive) continue;
      grid[Math.floor(a.y / BUCKET) * bw + Math.floor(a.x / BUCKET)].push(a);
    }
    return { grid, bw, bh };
  }
  function countNear(g, a, radius) {
    let n = 0;
    const r2 = radius * radius;
    const bx0 = Math.max(0, Math.floor((a.x - radius) / BUCKET)), bx1 = Math.min(g.bw - 1, Math.floor((a.x + radius) / BUCKET));
    const by0 = Math.max(0, Math.floor((a.y - radius) / BUCKET)), by1 = Math.min(g.bh - 1, Math.floor((a.y + radius) / BUCKET));
    for (let by = by0; by <= by1; by++)
      for (let bx = bx0; bx <= bx1; bx++)
        for (const b of g.grid[by * g.bw + bx]) {
          if (b === a || !b.alive) continue;
          const dx = b.x - a.x, dy = b.y - a.y;
          if (dx * dx + dy * dy < r2) n++;
        }
    return n;
  }

  function nearest(g, a, radius) {
    const bx0 = Math.max(0, Math.floor((a.x - radius) / BUCKET));
    const bx1 = Math.min(g.bw - 1, Math.floor((a.x + radius) / BUCKET));
    const by0 = Math.max(0, Math.floor((a.y - radius) / BUCKET));
    const by1 = Math.min(g.bh - 1, Math.floor((a.y + radius) / BUCKET));
    let best = null, bd = radius * radius;
    for (let by = by0; by <= by1; by++)
      for (let bx = bx0; bx <= bx1; bx++)
        for (const b of g.grid[by * g.bw + bx]) {
          if (!b.alive) continue;
          const dx = b.x - a.x, dy = b.y - a.y, d = dx * dx + dy * dy;
          if (d < bd) { bd = d; best = b; }
        }
    return best;
  }

  // ---------- Рух ----------
  function cellIndex(world, x, y) {
    const cx = Math.floor(x), cy = Math.floor(y);
    if (cx < 0 || cy < 0 || cx >= world.W || cy >= world.H) return -1;
    return cy * world.W + cx;
  }
  function tryMove(world, a, dx, dy, speed) {
    const len = Math.hypot(dx, dy);
    if (len < 1e-6) return 0;
    const step = Math.min(speed, len);
    const nx = a.x + (dx / len) * step, ny = a.y + (dy / len) * step;
    const i = cellIndex(world, nx, ny);
    if (i < 0 || !world.land[i]) return 0; // вода й край світу поки непрохідні
    a.x = nx; a.y = ny;
    return step;
  }

  // ---------- Поведінка (етап 0: простий скрипт; мозок — етап 4) ----------
  function stepHerbivore(world, a, predGrid) {
    const p = world.cfg.herbivore, rng = world.rng;
    let moved = 0;
    const danger = nearest(predGrid, a, p.fear);
    if (danger) {
      moved = tryMove(world, a, a.x - danger.x + rng() - 0.5, a.y - danger.y + rng() - 0.5, p.fleeSpeed);
      a.action = 'тікає від хижака';
      a.energy -= p.baseCost + moved * p.moveCost;
      return;
    }
    const cx = Math.floor(a.x), cy = Math.floor(a.y);
    const here = cy * world.W + cx;
    if (world.plants[here] < 0.15) {
      // Шукаємо найзеленішу клітинку поруч (радіус 2).
      let bx = 0, by = 0, bv = world.plants[here];
      for (let k = 0; k < 6; k++) {
        const ox = Math.floor(rng() * 5) - 2, oy = Math.floor(rng() * 5) - 2;
        const i = cellIndex(world, cx + ox + 0.5, cy + oy + 0.5);
        if (i >= 0 && world.land[i] && world.plants[i] > bv) { bv = world.plants[i]; bx = ox; by = oy; }
      }
      if (bx === 0 && by === 0) { bx = rng() * 2 - 1; by = rng() * 2 - 1; }
      moved = tryMove(world, a, bx, by, p.speed);
      a.action = 'шукає їжу';
    } else {
      const eat = Math.min(world.plants[here] - 0.05, p.bite); // коріння лишається
      world.plants[here] -= eat;
      a.energy = Math.min(p.maxEnergy, a.energy + eat * p.foodValue);
      a.action = 'їсть траву';
    }
    a.energy -= p.baseCost + moved * p.moveCost;
    reproduceIfReady(world, a, p);
  }

  function stepPredator(world, a, herbGrid, predGrid) {
    const p = world.cfg.predator;
    const hungry = a.energy < p.maxEnergy * p.hungerHunt;
    const prey = hungry ? nearest(herbGrid, a, p.sight) : null;
    let moved = 0;
    if (prey) {
      const dx = prey.x - a.x, dy = prey.y - a.y;
      if (dx * dx + dy * dy <= 1.5 * 1.5) {
        if (world.rng() < p.catchChance) {
          prey.alive = false; prey.cause = 'з\'їдена хижаком';
          a.energy = Math.min(p.maxEnergy, a.energy + p.foodValue);
          a.action = 'їсть здобич';
        } else a.action = 'полює (промах)';
      } else {
        moved = tryMove(world, a, dx, dy, p.speed);
        a.action = 'переслідує здобич';
      }
    } else {
      moved = tryMove(world, a, world.rng() * 2 - 1, world.rng() * 2 - 1, p.speed * 0.6);
      a.action = hungry ? 'шукає здобич' : 'відпочиває (ситий)';
    }
    a.energy -= p.baseCost + moved * p.moveCost;
    if (a.energy >= p.birthEnergy && countNear(predGrid, a, p.territory) >= p.crowdLimit) return; // тісно
    reproduceIfReady(world, a, p);
  }

  function reproduceIfReady(world, a, p) {
    // Етап 0: розмноження поділом (без статі). Двоє батьків + гени — етап 2.
    if (a.energy >= p.birthEnergy && a.age > p.matureAge) {
      a.energy -= p.birthCost;
      let x = a.x + world.rng() - 0.5, y = a.y + world.rng() - 0.5;
      const i = cellIndex(world, x, y);
      if (i < 0 || !world.land[i]) { x = a.x; y = a.y; } // не народжуємо у воді чи за краєм
      spawn(world, a.type, x, y, a);
    }
  }

  // ---------- Один день ----------
  function step(world) {
    world.tick++;
    updateTemperature(world);
    growPlants(world);
    const herbGrid = buildGrid(world, HERB), predGrid = buildGrid(world, PRED);
    const n = world.agents.length; // новонароджені починають діяти з наступного дня
    for (let k = 0; k < n; k++) {
      const a = world.agents[k];
      if (!a.alive) continue;
      a.age++;
      const p = a.type === HERB ? world.cfg.herbivore : world.cfg.predator;
      if (a.type === HERB) stepHerbivore(world, a, predGrid); else stepPredator(world, a, herbGrid, predGrid);
      // Холод і спека коштують енергії.
      const t = world.temp[cellIndex(world, a.x, a.y)];
      if (t < p.comfort[0]) a.energy -= (p.comfort[0] - t) * 0.04;
      else if (t > p.comfort[1]) a.energy -= (t - p.comfort[1]) * 0.06;
      if (a.energy <= 0) { a.alive = false; a.cause = 'голод/холод'; }
      else if (a.age >= a.maxAge) { a.alive = false; a.cause = 'старість'; }
    }
    world.deaths = world.deaths || {};
    for (const a of world.agents) if (!a.alive) {
      const key = (a.type === HERB ? 'травоїдні: ' : 'хижаки: ') + a.cause;
      world.deaths[key] = (world.deaths[key] || 0) + 1;
    }
    world.agents = world.agents.filter((a) => a.alive);
    if (world.tick % 5 === 0) record(world);
  }

  function record(world) {
    let herb = 0, pred = 0, pl = 0, landN = 0;
    for (const a of world.agents) a.type === HERB ? herb++ : pred++;
    for (let i = 0; i < world.plants.length; i++) if (world.land[i]) { pl += world.plants[i]; landN++; }
    world.history.push({ tick: world.tick, herb, pred, plants: pl / landN });
  }

  function counts(world) {
    const h = world.history[world.history.length - 1];
    let herb = 0, pred = 0;
    for (const a of world.agents) a.type === HERB ? herb++ : pred++;
    return { herb, pred, plants: h ? h.plants : 0 };
  }

  function dateOf(world) {
    const y = Math.floor(world.tick / world.cfg.yearLength);
    const s = season(world);
    const names = ['зима', 'весна', 'літо', 'осінь'];
    return { year: y + 1, day: (world.tick % world.cfg.yearLength) + 1, season: names[Math.floor(((s + 0.125) % 1) * 4)] };
  }

  const Sim = { createWorld, step, counts, dateOf, cellIndex, HERB, PRED, DEFAULTS };
  if (typeof module !== 'undefined' && module.exports) module.exports = Sim;
  else root.Sim = Sim;
})(typeof self !== 'undefined' ? self : this);
