// «Еволюція-1» — істоти: геном, тіло, енергія, рух, їжа, розмноження двох батьків (етап 2)
// і еволюція (етап 3): мутації, добір, поява нових видів.
// Поведінка поки — простий скрипт, що читає геном. Мозок замість скрипта — етап 4.
(function (root) {
  'use strict';
  const isNode = typeof module !== 'undefined' && module.exports;
  const World = isNode ? require('./world.js') : root.World;
  const MAP = isNode ? require('./map_data.js') : root.SADOCHOK_MAP;
  const Genome = isNode ? require('./genome.js') : root.Genome;
  const clamp = (v, lo, hi) => (v < lo ? lo : v > hi ? hi : v);

  const DEFAULTS = {
    plantUnits: 20,       // порцій їжі в повністю зарослій клітинці (≈ 111 000 км²)
    insectUnits: 6,       // порцій комах і червів у клітинці
    planktonUnits: 0.6,     // порцій планктону в клітинці води
    crowdLimit: 6,        // якщо в клітинці вже стільки істот свого виду — не розмножуються (бракує місця)
    maxLand: 12000,       // запобіжник швидкодії: найбільше крапок на суші/в повітрі
    maxWater: 8000,       // і у воді (окремо, щоб риба не забирала місце звірам)
    evolutionSpeed: 7,    // у скільки разів частіше мутації, ніж базово (щоб нові види з'являлися за десятки, а не тисячі років)
    mateDistance: 0.3,    // пару утворюють лише генетично близькі (відстань геномів менша за цю)
    censusDays: 120,      // як часто програма «перераховує» види і шукає нові
    splitDistance: 0.22,  // гурти всередині виду розійшлися настільки — це вже два види
    minNewSpecies: 12,    // найменше істот у новому виді
  };
  const MAX_SPECIES = 65536;

  // ---------- Створення світу з істотами ----------
  function createWorld(opts) {
    opts = opts || {};
    const t = World.createTerrain(MAP, opts);
    World.initResources(t);
    for (let d = 0; d < 90; d++) World.stepTerrain(t);   // світ «прокидається» до весни, потім з'являються істоти
    const cfg = Object.assign({}, DEFAULTS, opts);
    const world = Object.assign(t, { simCfg: cfg, agents: [], nextId: 1, history: [], deaths: {}, species: [] });

    for (const anc of Genome.ANCESTORS) {
      const g0 = Genome.normalize(Object.assign({}, anc.genome));
      const sp = addSpecies(world, { key: anc.id, name: anc.name, base: anc.base, fem: anc.fem, color: anc.color,
        body: anc.genome.body, parent: null, founder: g0, why: 'предок', herdMass: g0.mass });
      const cells = [];
      for (let i = 0; i < t.N; i++) {
        const okHabitat = anc.start === 'water' ? !t.land[i] : t.land[i];
        if (!okHabitat) continue;
        const mean = (t.tWinter[i] + t.tSummer[i]) / 2;
        if (t.tWinter[i] > g0.tMin + 3 && t.tSummer[i] < g0.tMax - 2 && mean > 0 && (anc.start === 'water' || t.plants[i] > 0.3)) cells.push(i);
      }
      for (let k = 0; k < anc.count; k++) {
        const i = cells[Math.floor(t.rng() * cells.length)];
        // невелика різноманітність усередині виду, щоб було з чого обирати
        const g = Object.assign({}, g0);
        for (const d of Genome.GENES) {
          const j = 1 + (t.rng() - 0.5) * 0.12;
          g[d.key] = d.log ? g[d.key] * j : g[d.key] + (d.max - d.min) * (j - 1) * 0.5;
        }
        const a = spawn(world, sp.id, Genome.normalize(g), (i % t.W) + t.rng(), Math.floor(i / t.W) + t.rng(), null, null);
        a.age = Math.floor(t.rng() * Math.min(a.g.lifespan * 0.6, a.ph.adultAge * 3));
        a.energy = a.ph.maxEnergy * (0.7 + t.rng() * 0.2);
      }
    }
    census(world);
    record(world);
    return world;
  }

  function addSpecies(world, o) {
    const sp = Object.assign({ id: world.species.length, born: world.tick || 0, extinct: null, count: 0, peak: 0,
      mean: o.founder, children: [] }, o);
    world.species.push(sp);
    if (sp.parent !== null) world.species[sp.parent].children.push(sp.id);
    return sp;
  }

  function spawn(world, speciesId, g, x, y, mom, dad) {
    const ph = Genome.phenotype(g, world.species[speciesId].herdMass);
    const a = {
      id: world.nextId++, species: speciesId, g, ph, v: Genome.vector(g), x, y,
      sex: world.rng() < 0.5 ? 'F' : 'M',
      energy: ph.maxEnergy * 0.4, age: 0,
      born: world.tick, mom: mom ? mom.id : 0, dad: dad ? dad.id : 0, momRef: mom || null,
      children: 0, pregnant: null, alive: true, action: 'народилась',
    };
    world.agents.push(a);
    return a;
  }

  // ---------- Геометрія (світ замкнений по x) ----------
  const wrapX = (world, x) => ((x % world.W) + world.W) % world.W;
  const wdx = (world, dx) => { const W = world.W; dx = ((dx % W) + W) % W; return dx > W / 2 ? dx - W : dx; };
  function cellIndex(world, x, y) {
    const cy = Math.floor(y);
    if (cy < 0 || cy >= world.H) return -1;
    return cy * world.W + Math.floor(wrapX(world, x));
  }
  function canStand(world, a, i) {
    if (i < 0) return false;
    if (a.ph.habitat === 'water') return !world.land[i];
    if (a.ph.habitat === 'air') return true;
    return world.land[i] === 1;
  }

  const BUCKET = 6;
  // Дві окремі сітки: вода і суша/повітря. Риба не бачить звірів, звір — риби (а пошук удвічі швидший).
  function buildGrid(world) {
    const bw = Math.ceil(world.W / BUCKET), bh = Math.ceil(world.H / BUCKET);
    const mk = () => { const g = new Array(bw * bh); for (let i = 0; i < g.length; i++) g[i] = []; return g; };
    const water = mk(), dry = mk();
    const cellCount = new Map();
    let nWater = 0, nDry = 0;
    for (const a of world.agents) {
      if (!a.alive) continue;
      if (a.ph.habitat === 'water') nWater++; else nDry++;
      (a.ph.habitat === 'water' ? water : dry)[Math.floor(a.y / BUCKET) * bw + Math.floor(a.x / BUCKET)].push(a);
      const key = cellIndex(world, a.x, a.y) * MAX_SPECIES + a.species;
      cellCount.set(key, (cellCount.get(key) || 0) + 1);
    }
    return { water, dry, bw, bh, cellCount, nWater, nDry };
  }
  function forNear(world, G, a, radius, fn) {
    const grid = a.ph.habitat === 'water' ? G.water : G.dry;
    const by0 = Math.max(0, Math.floor((a.y - radius) / BUCKET)), by1 = Math.min(G.bh - 1, Math.floor((a.y + radius) / BUCKET));
    const bx0 = Math.floor((a.x - radius) / BUCKET), bx1 = Math.floor((a.x + radius) / BUCKET);
    const r2 = radius * radius;
    for (let by = by0; by <= by1; by++)
      for (let bxr = bx0; bxr <= bx1; bxr++) {
        const bx = ((bxr % G.bw) + G.bw) % G.bw;
        for (const b of grid[by * G.bw + bx]) {
          if (b === a || !b.alive) continue;
          const dx = wdx(world, b.x - a.x), dy = b.y - a.y, d2 = dx * dx + dy * dy;
          if (d2 < r2) fn(b, dx, dy, d2);
        }
      }
  }

  function moveToward(world, a, dx, dy, frac) {
    const len = Math.hypot(dx, dy);
    if (len < 1e-6) return 0;
    let step = a.ph.cellsPerDay * (frac || 1);
    const ci = cellIndex(world, a.x, a.y);
    if (ci >= 0 && world.storm[ci] > 0.1) step *= 1 - 0.6 * world.storm[ci];   // у бурю йти важко
    step = Math.min(step, len);
    const nx = wrapX(world, a.x + (dx / len) * step), ny = a.y + (dy / len) * step;
    if (!canStand(world, a, cellIndex(world, nx, ny))) return 0;
    a.x = nx; a.y = ny;
    return step;
  }

  // ---------- Їжа ----------
  // Крапка — це гурт, і пасеться він на своїй ділянці: своя клітинка + 8 сусідніх (≈ 1000 × 1000 км).
  function homeRange(world, a, i) {
    const out = [], W = world.W, x = i % W, y = (i - x) / W;
    for (let oy = -1; oy <= 1; oy++) {
      const yy = y + oy; if (yy < 0 || yy >= world.H) continue;
      for (let ox = -1; ox <= 1; ox++) {
        const j = yy * W + ((x + ox + W) % W);
        if (canStand(world, a, j)) out.push(j);
      }
    }
    return out;
  }
  // дрібні звірі (до ~30 кг) теж риють червів і ловлять комах; руки допомагають ще більше
  const insectSkillOf = (a) => clamp(a.g.dexterity * 0.8 + (a.g.mass < 2 ? 0.6 : a.g.mass < 30 ? 0.25 : 0) + (a.g.body === 'bird' ? 0.5 : 0), 0, 1);
  // Джерела їжі: [масив, мінімум що лишається, порцій на одиницю, ефективність]
  function foodSources(world, a) {
    const c = world.simCfg, ph = a.ph;
    if (ph.habitat === 'water') return [[world.plankton, 0, c.planktonUnits, ph.plantEff]];
    const ins = ph.meatEff * insectSkillOf(a);
    return [[world.plants, 0.03, c.plantUnits, ph.plantEff], [world.insects, 0, c.insectUnits, ins],
      [world.worms, 0, c.insectUnits, ins], [world.carrion, 0, 0.15, ph.meatEff]];
  }
  function foodValueAt(world, a, i) {
    if (i < 0 || !canStand(world, a, i)) return -1;
    let v = 0;
    const src = foodSources(world, a);
    for (const j of homeRange(world, a, i))
      for (const [arr, keep, units, eff] of src) if (eff > 0) v += Math.max(0, arr[j] - keep) * units * eff;
    return v;
  }
  function eatHere(world, a) {
    const i = cellIndex(world, a.x, a.y), ph = a.ph;
    let want = ph.maxEnergy - a.energy, limit = ph.metab * 2;   // за день — не більше, ніж удвічі від потреби
    if (want <= 0 || i < 0) return 0;
    const cells = homeRange(world, a, i);
    let got = 0;
    // спершу те, що найкраще перетравлює
    const src = foodSources(world, a).filter((f) => f[3] > 0.05).sort((p, q) => q[3] - p[3]);
    for (const [arr, keep, units, eff] of src) {
      if (want <= 0 || limit <= 0) break;
      let avail = 0;
      for (const j of cells) avail += Math.max(0, arr[j] - keep);
      if (avail <= 0) continue;
      const eat = Math.min(avail * units, Math.min(want, limit) / eff);   // порцій
      const frac = eat / (avail * units);
      for (const j of cells) arr[j] -= Math.max(0, arr[j] - keep) * frac;   // з кожної клітинки порівну
      got += eat * eff; want -= eat * eff; limit -= eat * eff;
    }
    a.energy += got;
    return got;
  }

  // Чи може a полювати на b?
  function isPrey(a, b, allies) {
    if (b.species === a.species || a.ph.meatEff < 0.4) return false;
    if (a.ph.habitat === 'water' ? b.ph.habitat !== 'water' : b.ph.habitat === 'water') return false;
    const maxMass = a.g.mass * (3 + 3 * a.g.social * Math.min(allies, 4) * 0.5) * (1 + a.g.tools);
    return b.g.mass <= maxMass && b.g.mass >= a.g.mass * 0.01;
  }

  // ---------- Один день істоти ----------
  function stepAgent(world, a, G) {
    const g = a.g, ph = a.ph, rng = world.rng;
    a.age++;
    if (a.alert > 0) a.alert--;
    let cost = ph.metab;
    const adult = a.age >= ph.adultAge;
    const hungry = a.energy < ph.maxEnergy * 0.7;
    let moved = 0;

    // Що бачить навколо
    let danger = null, prey = null, mate = null, allies = 0, cx = 0, cy = 0, kin = 0, nx = 0, ny = 0, close = 0;
    const mateD2 = world.simCfg.mateDistance ** 2;
    const isMate = (b) => adult && a.sex === 'F' && b.sex === 'M' && b.age >= b.ph.adultAge && vecD2(a.v, b.v) < mateD2;
    forNear(world, G, a, ph.sight, (b, dx, dy, d2) => {
      if (b.species === a.species) {
        if (isMate(b) && (!mate || d2 < mate.d2)) mate = { b, dx, dy, d2 };
        kin++; cx += dx; cy += dy;
        if (d2 < 4) allies++;
        if (d2 < 1) { close++; nx += dx; ny += dy; }
        return;
      }
      if (b.ph.meatEff >= 0.4 && isPrey(b, a, 1) && b.energy < b.ph.maxEnergy * 0.7 && (!danger || d2 < danger.d2)) danger = { b, dx, dy, d2 };
      if (hungry && isPrey(a, b, allies) && (!prey || d2 < prey.d2)) prey = { b, dx, dy, d2 };
    });

    // Самка, що готова до малят, чує й чує запах пари далі, ніж бачить (до ~2300 км)
    if (!mate && adult && a.sex === 'F' && !a.pregnant && !hungry && ph.sight < 7)
      forNear(world, G, a, 7, (b, dx, dy, d2) => { if (b.species === a.species && isMate(b) && (!mate || d2 < mate.d2)) mate = { b, dx, dy, d2 }; });

    // Дитина тримається мами, мама підгодовує
    const mom = a.momRef;
    if (!adult && mom && mom.alive && a.age < g.childhood) {
      const dx = wdx(world, mom.x - a.x), dy = mom.y - a.y;
      if (dx * dx + dy * dy > 0.25) moved += moveToward(world, a, dx, dy);
      if (a.energy < ph.maxEnergy * 0.6 && mom.energy > mom.ph.maxEnergy * 0.3) {
        const give = Math.min(ph.metab * 1.5, mom.energy * 0.05);
        mom.energy -= give; a.energy += give * 0.9;
      }
      a.action = 'з мамою';
    } else if (danger && danger.d2 < 1.7 * 1.7) {
      moved += moveToward(world, a, -danger.dx + rng() - 0.5, -danger.dy + rng() - 0.5, 1.3);
      a.action = 'тікає від хижака';
      a.alert = 3;                                     // насторожі: важче впіймати кілька днів
      cost += ph.metab * 0.3;
    } else if (prey) {
      if (prey.d2 < 2.25) {   // здобич на ділянці хижака
        const b = prey.b;
        // шанс упіймати: швидкість, гурт, шипи, інструменти
        const speedRatio = clamp(ph.kmPerDay / (b.ph.kmPerDay + 1), 0.3, 2);
        let groupDefense = 0;
        forNear(world, G, b, 1.2, (c) => { if (c.species === b.species) groupDefense += 0.12 * b.g.social; });
        const chance = (b.alert > 0 ? 0.6 : 1) * 0.25 * speedRatio * (1 - 0.7 * b.g.spines) * (1 + 0.5 * g.tools) * (1 + 0.15 * allies) / (1 + groupDefense);
        if (rng() < chance) {
          b.alive = false; b.cause = 'з\'їдена'; b.eaten = true;
          a.energy = Math.min(ph.maxEnergy, a.energy + b.g.mass * b.ph.herdSize * 0.15 * ph.meatEff + Math.max(0, b.energy) * 0.5);
          if (b.g.poison > 0.05) a.energy -= ph.maxEnergy * b.g.poison * 0.8;     // отрута
          a.action = 'їсть здобич';
        } else a.action = 'полює (промах)';
        cost += ph.metab * 0.3;
      } else {
        moved += moveToward(world, a, prey.dx, prey.dy, 1.2);
        a.action = 'переслідує здобич';
      }
    } else if (adult && a.sex === 'F' && !a.pregnant && mate && a.energy > ph.maxEnergy * 0.5) {
      if (mate.d2 < 1) {
        a.pregnant = { dad: mate.b, dadG: mate.b.g, left: Math.round(ph.gestation) };
        a.action = 'чекає малят';
      } else { moved += moveToward(world, a, mate.dx, mate.dy); a.action = 'шукає пару'; }
    } else if (hungry) {
      // пасеться тут, а коли тут бідно — йде на краще пасовище (і пам'ятає, куди йде)
      const here = cellIndex(world, a.x, a.y), vHere = foodValueAt(world, a, here);
      if (vHere > ph.metab * 15) { a.target = null; a.action = 'пасеться / їсть'; }
      else {
        if (a.target) {
          const dx = wdx(world, a.target.x - a.x), dy = a.target.y - a.y;
          if (dx * dx + dy * dy < 0.2 || foodValueAt(world, a, cellIndex(world, a.target.x, a.target.y)) <= vHere) a.target = null;
        }
        if (!a.target) {
          let bv = vHere;
          for (let k = 0; k < 8; k++) {
            const ang = rng() * Math.PI * 2, r = 0.8 + rng() * ph.sight;
            const tx = a.x + Math.cos(ang) * r, ty = a.y + Math.sin(ang) * r;
            const v = foodValueAt(world, a, cellIndex(world, tx, ty));
            if (v > bv) { bv = v; a.target = { x: wrapX(world, tx), y: ty }; }
          }
        }
        if (a.target) { moved += moveToward(world, a, wdx(world, a.target.x - a.x), a.target.y - a.y); a.action = 'йде на краще пасовище'; }
        else {
          if (!a.wander || rng() < 0.05) a.wander = rng() * Math.PI * 2;
          moved += moveToward(world, a, Math.cos(a.wander), Math.sin(a.wander));
          if (!moved) a.wander = null;
          a.action = 'шукає їжу';
        }
      }
    } else if (close >= 2 && a.ph.habitat !== 'water') {
      // на одному пасовищі тісно — гурти розходяться
      moved += moveToward(world, a, -nx + rng() - 0.5, -ny + rng() - 0.5, 0.7); a.action = 'шукає вільне пасовище';
    } else if (kin > 0 && g.social > 0.4 && (cx * cx + cy * cy) / (kin * kin) > 2.5 * 2.5) {
      moved += moveToward(world, a, cx / kin, cy / kin, 0.5); a.action = 'тримається своїх';
    } else if (adult && !a.pregnant && kin === 0 && !(a.sex === 'F' && mate)) {
      // поруч жодного свого — мандрує, шукаючи пару (тримає напрямок)
      if (a.wander == null || rng() < 0.03) a.wander = rng() * Math.PI * 2;
      moved += moveToward(world, a, Math.cos(a.wander), Math.sin(a.wander), 0.8);
      if (!moved) a.wander = null;
      a.action = 'мандрує, шукає своїх';
    } else {
      a.action = a.pregnant ? 'чекає малят' : 'відпочиває';
      cost *= 0.85;
    }
    if (a.action !== 'тікає від хижака' && a.action !== 'їсть здобич') eatHere(world, a);   // пасеться на ходу

    // Вагітність і народження
    if (a.pregnant) {
      cost += ph.metab * 0.3;
      if (--a.pregnant.left <= 0) giveBirth(world, a, G);
    }

    // Витрати: рух, холод/спека, погода
    cost += moved * ph.metab * 1.5;
    const i = cellIndex(world, a.x, a.y), T = i >= 0 ? world.temp[i] : 0;
    if (T < g.tMin) { cost += ph.metab * 0.06 * (g.tMin - T); a.cold = true; } else a.cold = false;
    if (T > g.tMax) cost += ph.metab * 0.08 * (T - g.tMax);
    a.energy -= cost;

    if (a.energy <= 0) { a.alive = false; a.cause = T < g.tMin - 3 ? 'холод' : T > g.tMax + 3 ? 'спека' : 'голод'; }
    else if (a.age >= g.lifespan) { a.alive = false; a.cause = 'старість'; }
  }

  function giveBirth(world, mom, G) {
    const p = mom.pregnant; mom.pregnant = null;
    const ci = cellIndex(world, mom.x, mom.y);
    if ((G.cellCount.get(ci * MAX_SPECIES + mom.species) || 0) >= world.simCfg.crowdLimit || (mom.ph.habitat === 'water' ? G.nWater >= world.simCfg.maxWater : G.nDry >= world.simCfg.maxLand)) {
      mom.action = 'малята не вижили (тісно)'; return;
    }
    const n = Math.max(1, Math.round(mom.g.litter * (0.6 + world.rng() * 0.8)));
    const share = Math.min(mom.energy * 0.4, mom.ph.maxEnergy * 0.5);
    mom.energy -= share;
    for (let k = 0; k < n; k++) {
      const child = spawn(world, mom.species, Genome.mix(mom.g, p.dadG, world.rng, Math.min(0.6, Genome.MUTATION_RATE * world.simCfg.evolutionSpeed)), mom.x, mom.y, mom, p.dad);
      child.energy = Math.min(child.ph.maxEnergy * 0.8, share / n);
      mom.children++; if (p.dad) p.dad.children++;
    }
    mom.action = `народила ${n}`;
  }

  // ---------- Один день світу ----------
  function step(world) {
    World.stepTerrain(world);
    const G = buildGrid(world);
    const n = world.agents.length;
    for (let k = 0; k < n; k++) { const a = world.agents[k]; if (a.alive) stepAgent(world, a, G); }
    for (const a of world.agents) if (!a.alive) {
      const key = world.species[a.species].name + ': ' + a.cause;
      world.deaths[key] = (world.deaths[key] || 0) + 1;
      if (!a.eaten) { const i = cellIndex(world, a.x, a.y); if (i >= 0) world.carrion[i] += a.g.mass * a.ph.herdSize * 0.5; }
      a.momRef = null;
    }
    world.agents = world.agents.filter((a) => a.alive);
    if (world.tick % world.simCfg.censusDays === 0) census(world);
    if (world.tick % 5 === 0) record(world);
  }

  // ---------- Види: перепис і поява нових ----------
  function vecD2(p, q) { let s = 0; for (let k = 0; k < p.length; k++) { const x = p[k] - q[k]; s += x * x; } return s; }
  function meanVec(list) {
    const m = new Array(list[0].v.length).fill(0);
    for (const a of list) for (let k = 0; k < m.length; k++) m[k] += a.v[k];
    for (let k = 0; k < m.length; k++) m[k] /= list.length;
    return m;
  }
  function meanGenome(list) {
    const g = { body: list[0].g.body };
    for (const d of Genome.GENES) {
      let s = 0;
      for (const a of list) s += d.log ? Math.log(a.g[d.key]) : a.g[d.key];
      g[d.key] = d.log ? Math.exp(s / list.length) : s / list.length;
    }
    return g;
  }
  function spread(list, c) { let s = 0; for (const a of list) s += vecD2(a.v, c); return Math.sqrt(s / list.length); }
  // Колір нового виду — відтінок батьківського, зсунутий по колу
  function shiftColor(hex, rng) {
    const n = parseInt(hex.slice(1), 16);
    let r = (n >> 16) / 255, g = ((n >> 8) & 255) / 255, b = (n & 255) / 255;
    const mx = Math.max(r, g, b), mn = Math.min(r, g, b), l = (mx + mn) / 2, dd = mx - mn;
    let h = 0, s = dd === 0 ? 0 : dd / (1 - Math.abs(2 * l - 1));
    if (dd) h = mx === r ? ((g - b) / dd) % 6 : mx === g ? (b - r) / dd + 2 : (r - g) / dd + 4;
    h = (h * 60 + (rng() < 0.5 ? -1 : 1) * (25 + rng() * 40) + 360) % 360;
    s = clamp(s + (rng() - 0.5) * 0.3, 0.45, 1);
    const L = clamp(l + (rng() - 0.5) * 0.25, 0.4, 0.72);
    const C = (1 - Math.abs(2 * L - 1)) * s, X = C * (1 - Math.abs(((h / 60) % 2) - 1)), m = L - C / 2;
    const [r1, g1, b1] = h < 60 ? [C, X, 0] : h < 120 ? [X, C, 0] : h < 180 ? [0, C, X] : h < 240 ? [0, X, C] : h < 300 ? [X, 0, C] : [C, 0, X];
    const to = (v) => Math.round((v + m) * 255).toString(16).padStart(2, '0');
    return '#' + to(r1) + to(g1) + to(b1);
  }
  function uniqueName(world, name) {
    const used = new Set(world.species.map((s) => s.name));
    if (!used.has(name)) return name;
    const R = ['II', 'III', 'IV', 'V', 'VI', 'VII', 'VIII', 'IX', 'X'];
    for (const r of R) if (!used.has(name + ' ' + r)) return name + ' ' + r;
    let k = 11; while (used.has(name + ' ' + k)) k++;
    return name + ' ' + k;
  }
  // Раз на кілька місяців: для кожного виду шукаємо дві групи з різними геномами (2-середніх).
  // Якщо групи розійшлися далеко і всередині кожної істоти схожі між собою — менша група стає новим видом.
  function census(world) {
    const cfg = world.simCfg, rng = world.rng;
    const by = world.species.map(() => []);
    for (const a of world.agents) if (a.alive) by[a.species].push(a);
    const nOld = world.species.length;
    for (let id = 0; id < nOld; id++) {
      const sp = world.species[id], list = by[id];
      sp.count = list.length; sp.peak = Math.max(sp.peak, list.length);
      if (!list.length) continue;
      sp.mean = meanGenome(list);
      if (list.length < 2 * cfg.minNewSpecies + 10) continue;
      // 2-середніх: старт з двох далеких істот
      const sample = list.length > 600 ? list.filter(() => rng() < 600 / list.length) : list;
      let A = sample[Math.floor(rng() * sample.length)].v, B = A, bd = -1;
      for (const a of sample) { const d = vecD2(a.v, A); if (d > bd) { bd = d; B = a.v; } }
      bd = -1; for (const a of sample) { const d = vecD2(a.v, B); if (d > bd) { bd = d; A = a.v; } }
      let ga = [], gb = [];
      for (let it = 0; it < 6; it++) {
        ga = []; gb = [];
        for (const a of list) (vecD2(a.v, A) <= vecD2(a.v, B) ? ga : gb).push(a);
        if (!ga.length || !gb.length) break;
        A = meanVec(ga); B = meanVec(gb);
      }
      if (ga.length < cfg.minNewSpecies || gb.length < cfg.minNewSpecies) continue;
      const sep = Math.sqrt(vecD2(A, B)), within = Math.max(spread(ga, A), spread(gb, B));
      // наскільки вид близький до розділення (1 = ділиться)
      sp.divergence = Math.min(sep / cfg.splitDistance, sep / (1.3 * within));
      if (sep < cfg.splitDistance || sep < 1.3 * within) continue;
      // новий вид — менша група
      const [stay, go] = ga.length >= gb.length ? [ga, gb] : [gb, ga];
      const gNew = meanGenome(go), gOld = meanGenome(stay);
      const name = uniqueName(world, Genome.speciesName(sp.base, sp.fem, gNew, gOld));
      const ns = addSpecies(world, { key: sp.key, name, base: sp.base, fem: sp.fem, color: shiftColor(sp.color, rng),
        body: sp.body, parent: sp.id, founder: gNew, why: Genome.mainDifference(gNew, gOld), herdMass: sp.herdMass });
      for (const a of go) a.species = ns.id;
      ns.count = ns.peak = go.length; ns.mean = gNew;
      sp.count = stay.length; sp.mean = gOld;
      if (!world.events) world.events = [];
      world.events.push({ tick: world.tick, type: 'новий вид', species: ns.id, parent: sp.id, size: go.length, distance: +sep.toFixed(3) });
    }
  }

  function counts(world) {
    const by = world.species.map(() => 0);
    for (const a of world.agents) if (a.alive) by[a.species]++;
    return by;
  }
  function record(world) {
    const s = World.terrainStats(world);
    world.history.push({ tick: world.tick, pop: counts(world), plants: s.plants, insects: s.insects, plankton: s.plankton });
    for (const sp of world.species) {
      const c = world.history[world.history.length - 1].pop[sp.id];
      sp.count = c;
      if (c === 0 && sp.extinct === null) {
        sp.extinct = world.tick;
        if (!world.events) world.events = [];
        world.events.push({ tick: world.tick, type: 'вимер', species: sp.id });
      }
    }
  }

  // Експорт істоти (зачаток формату для мода; повністю — етап 7)
  function exportCreature(world, a) {
    return { format: Genome.GENOME_FORMAT, species: world.species[a.species].name, sex: a.sex, ageDays: a.age, genome: a.g };
  }

  const Sim = { createWorld, step, counts, census, shiftColor, dateOf: World.dateOf, cellIndex, bandName: World.bandName, exportCreature, DEFAULTS };
  if (isNode) module.exports = Sim; else root.Sim = Sim;
})(typeof self !== 'undefined' ? self : this);
