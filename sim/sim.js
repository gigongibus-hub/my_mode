// «Еволюція-1» — істоти на планеті Садочок.
// Етап 1: прості істоти з етапу 0 (травоїдна + дрібний хижак) живуть на повній мапі Fij.
// Справжні геноми, статі й мозок — на етапах 2–4.
(function (root) {
  'use strict';
  const World = typeof module !== 'undefined' && module.exports ? require('./world.js') : root.World;
  const MAP = typeof module !== 'undefined' && module.exports ? require('./map_data.js') : root.SADOCHOK_MAP;

  const DEFAULTS = {
    startHerbivores: 2500,
    startPredators: 120,
    herbivore: {
      maxEnergy: 100, startEnergy: 50,
      baseCost: 0.35, moveCost: 0.15,
      bite: 0.25, foodValue: 12,
      birthEnergy: 70, childEnergy: 30, birthCost: 40, matureAge: 30,
      maxAge: 720, comfort: [-15, 38],
      speed: 1, fear: 3, fleeSpeed: 1.3,
    },
    predator: {
      maxEnergy: 100, startEnergy: 60,
      baseCost: 0.6, moveCost: 0.2,
      sight: 6, catchChance: 0.2, foodValue: 30, carrionValue: 20,
      hungerHunt: 0.7,
      birthEnergy: 95, childEnergy: 35, birthCost: 70, matureAge: 120,
      territory: 8, crowdLimit: 2,
      maxAge: 1100, comfort: [-25, 36],
      speed: 1.6,
    },
  };
  const HERB = 0, PRED = 1;

  function createWorld(opts) {
    opts = opts || {};
    const t = World.createTerrain(MAP, opts);
    World.initResources(t);
    const cfg = Object.assign({}, DEFAULTS, opts);
    cfg.herbivore = Object.assign({}, DEFAULTS.herbivore, opts.herbivore || {});
    cfg.predator = Object.assign({}, DEFAULTS.predator, opts.predator || {});
    const world = Object.assign(t, { simCfg: cfg, agents: [], nextId: 1, history: [], deaths: {} });

    // Стартуємо там, де комфортно (у помірній і жаркій смугах), далі розселяються самі.
    const ok = [];
    for (let i = 0; i < t.N; i++) {
      if (!t.land[i]) continue;
      const mean = (t.tWinter[i] + t.tSummer[i]) / 2;
      if (mean > 2 && mean < 30) ok.push(i);
    }
    const place = (type, count) => {
      for (let k = 0; k < count; k++) {
        const i = ok[Math.floor(t.rng() * ok.length)];
        spawn(world, type, (i % t.W) + t.rng(), Math.floor(i / t.W) + t.rng(), null);
      }
    };
    place(HERB, cfg.startHerbivores);
    place(PRED, cfg.startPredators);
    record(world);
    return world;
  }

  function params(world, a) { return a.type === HERB ? world.simCfg.herbivore : world.simCfg.predator; }

  function spawn(world, type, x, y, parent) {
    const p = type === HERB ? world.simCfg.herbivore : world.simCfg.predator;
    const r = world.rng;
    const a = {
      id: world.nextId++, type, x, y,
      energy: parent ? p.childEnergy : p.startEnergy * (0.7 + r() * 0.6),
      age: parent ? 0 : Math.floor(r() * p.maxAge * 0.5),
      maxAge: Math.round(p.maxAge * (0.8 + r() * 0.4)),
      born: world.tick, parent: parent ? parent.id : 0,
      alive: true, action: 'народилась',
    };
    world.agents.push(a);
    return a;
  }

  // ---------- Геометрія: світ замкнений по x ----------
  const wrapX = (world, x) => ((x % world.W) + world.W) % world.W;
  const wdx = (world, dx) => { const W = world.W; dx = ((dx % W) + W) % W; return dx > W / 2 ? dx - W : dx; };
  function cellIndex(world, x, y) {
    const cy = Math.floor(y);
    if (cy < 0 || cy >= world.H) return -1;
    return cy * world.W + Math.floor(wrapX(world, x));
  }

  const BUCKET = 10;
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
  function forNear(world, g, a, radius, fn) {
    const by0 = Math.max(0, Math.floor((a.y - radius) / BUCKET)), by1 = Math.min(g.bh - 1, Math.floor((a.y + radius) / BUCKET));
    const bx0 = Math.floor((a.x - radius) / BUCKET), bx1 = Math.floor((a.x + radius) / BUCKET);
    for (let by = by0; by <= by1; by++)
      for (let bxr = bx0; bxr <= bx1; bxr++) {
        const bx = ((bxr % g.bw) + g.bw) % g.bw;
        for (const b of g.grid[by * g.bw + bx]) {
          if (b === a || !b.alive) continue;
          const dx = wdx(world, b.x - a.x), dy = b.y - a.y, d2 = dx * dx + dy * dy;
          if (d2 < radius * radius) fn(b, dx, dy, d2);
        }
      }
  }
  function nearest(world, g, a, radius) {
    let best = null, bd = Infinity, bdx = 0, bdy = 0;
    forNear(world, g, a, radius, (b, dx, dy, d2) => { if (d2 < bd) { bd = d2; best = b; bdx = dx; bdy = dy; } });
    return best ? { b: best, dx: bdx, dy: bdy, d2: bd } : null;
  }
  function countNear(world, g, a, radius) { let n = 0; forNear(world, g, a, radius, () => n++); return n; }

  function tryMove(world, a, dx, dy, speed) {
    const len = Math.hypot(dx, dy);
    if (len < 1e-6) return 0;
    const step = Math.min(speed, len);
    const nx = wrapX(world, a.x + (dx / len) * step), ny = a.y + (dy / len) * step;
    const i = cellIndex(world, nx, ny);
    if (i < 0 || !world.land[i]) return 0;   // вода поки непрохідна (риби й птахи — етап 2)
    a.x = nx; a.y = ny;
    return step;
  }

  // ---------- Поведінка (простий скрипт; мозок — етап 4) ----------
  function stepHerbivore(world, a, predGrid) {
    const p = world.simCfg.herbivore, rng = world.rng;
    let moved = 0;
    const danger = nearest(world, predGrid, a, p.fear);
    if (danger) {
      moved = tryMove(world, a, -danger.dx + rng() - 0.5, -danger.dy + rng() - 0.5, p.fleeSpeed);
      a.action = 'тікає від хижака';
      a.energy -= p.baseCost + moved * p.moveCost;
      return;
    }
    const here = cellIndex(world, a.x, a.y);
    if (world.plants[here] < 0.15) {
      let bx = 0, by = 0, bv = world.plants[here];
      for (let k = 0; k < 6; k++) {
        const ox = Math.floor(rng() * 5) - 2, oy = Math.floor(rng() * 5) - 2;
        const i = cellIndex(world, a.x + ox, a.y + oy);
        if (i >= 0 && world.land[i] && world.plants[i] > bv) { bv = world.plants[i]; bx = ox; by = oy; }
      }
      if (bx === 0 && by === 0) { bx = rng() * 2 - 1; by = rng() * 2 - 1; }
      moved = tryMove(world, a, bx, by, p.speed);
      a.action = 'шукає їжу';
    } else {
      const eat = Math.min(world.plants[here] - 0.05, p.bite);
      world.plants[here] -= eat;
      a.energy = Math.min(p.maxEnergy, a.energy + eat * p.foodValue);
      a.action = 'їсть рослини';
    }
    a.energy -= p.baseCost + moved * p.moveCost;
    reproduceIfReady(world, a, p);
  }

  function stepPredator(world, a, herbGrid, predGrid) {
    const p = world.simCfg.predator;
    const hungry = a.energy < p.maxEnergy * p.hungerHunt;
    const prey = hungry ? nearest(world, herbGrid, a, p.sight) : null;
    const here = cellIndex(world, a.x, a.y);
    let moved = 0;
    if (prey) {
      if (prey.d2 <= 1.5 * 1.5) {
        if (world.rng() < p.catchChance) {
          prey.b.alive = false; prey.b.cause = "з'їдена хижаком"; prey.b.eaten = true;
          a.energy = Math.min(p.maxEnergy, a.energy + p.foodValue);
          a.action = 'їсть здобич';
        } else a.action = 'полює (промах)';
      } else {
        moved = tryMove(world, a, prey.dx, prey.dy, p.speed);
        a.action = 'переслідує здобич';
      }
    } else if (hungry && world.carrion[here] > 0.5) {
      const eat = Math.min(world.carrion[here], p.carrionValue);
      world.carrion[here] -= eat; a.energy = Math.min(p.maxEnergy, a.energy + eat);
      a.action = 'їсть падаль';
    } else {
      moved = tryMove(world, a, world.rng() * 2 - 1, world.rng() * 2 - 1, p.speed * 0.6);
      a.action = hungry ? 'шукає здобич' : 'відпочиває (ситий)';
    }
    a.energy -= p.baseCost + moved * p.moveCost;
    if (a.energy >= p.birthEnergy && countNear(world, predGrid, a, p.territory) >= p.crowdLimit) return;
    reproduceIfReady(world, a, p);
  }

  function reproduceIfReady(world, a, p) {
    if (a.energy >= p.birthEnergy && a.age > p.matureAge) {
      a.energy -= p.birthCost;
      let x = wrapX(world, a.x + world.rng() - 0.5), y = a.y + world.rng() - 0.5;
      const i = cellIndex(world, x, y);
      if (i < 0 || !world.land[i]) { x = a.x; y = a.y; }
      spawn(world, a.type, x, y, a);
    }
  }

  // ---------- Один день ----------
  function step(world) {
    World.stepTerrain(world);
    const herbGrid = buildGrid(world, HERB), predGrid = buildGrid(world, PRED);
    const n = world.agents.length;
    for (let k = 0; k < n; k++) {
      const a = world.agents[k];
      if (!a.alive) continue;
      a.age++;
      const p = params(world, a);
      if (a.type === HERB) stepHerbivore(world, a, predGrid); else stepPredator(world, a, herbGrid, predGrid);
      const T = world.temp[cellIndex(world, a.x, a.y)];
      if (T < p.comfort[0]) a.energy -= (p.comfort[0] - T) * 0.04;
      else if (T > p.comfort[1]) a.energy -= (T - p.comfort[1]) * 0.06;
      if (a.energy <= 0) { a.alive = false; a.cause = T < p.comfort[0] ? 'холод' : 'голод'; }
      else if (a.age >= a.maxAge) { a.alive = false; a.cause = 'старість'; }
    }
    for (const a of world.agents) if (!a.alive) {
      const key = (a.type === HERB ? 'травоїдні: ' : 'хижаки: ') + a.cause;
      world.deaths[key] = (world.deaths[key] || 0) + 1;
      if (!a.eaten) { const i = cellIndex(world, a.x, a.y); if (i >= 0) world.carrion[i] += a.type === HERB ? 25 : 35; }
    }
    world.agents = world.agents.filter((a) => a.alive);
    if (world.tick % 5 === 0) record(world);
  }

  function record(world) {
    let herb = 0, pred = 0;
    for (const a of world.agents) a.type === HERB ? herb++ : pred++;
    const s = World.terrainStats(world);
    world.history.push({ tick: world.tick, herb, pred, plants: s.plants, insects: s.insects, plankton: s.plankton });
  }

  function counts(world) {
    let herb = 0, pred = 0;
    for (const a of world.agents) a.type === HERB ? herb++ : pred++;
    const h = world.history[world.history.length - 1] || {};
    return { herb, pred, plants: h.plants || 0, insects: h.insects || 0, plankton: h.plankton || 0 };
  }

  const Sim = { createWorld, step, counts, dateOf: World.dateOf, cellIndex, bandName: World.bandName, HERB, PRED, DEFAULTS };
  if (typeof module !== 'undefined' && module.exports) module.exports = Sim; else root.Sim = Sim;
})(typeof self !== 'undefined' ? self : this);
