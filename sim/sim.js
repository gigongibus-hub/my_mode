// «Еволюція-1» — істоти: геном, тіло, енергія, рух, їжа, розмноження двох батьків (етап 2)
// і еволюція (етап 3): мутації, добір, поява нових видів.
// Поведінка поки — простий скрипт, що читає геном. Мозок замість скрипта — етап 4.
(function (root) {
  'use strict';
  const isNode = typeof module !== 'undefined' && module.exports;
  const World = isNode ? require('./world.js') : root.World;
  const MAP = isNode ? require('./map_data.js') : root.SADOCHOK_MAP;
  const Genome = isNode ? require('./genome.js') : root.Genome;
  const Brain = isNode ? require('./brain.js') : root.Brain;
  const Animals = isNode ? require('./animals.js') : root.Animals;
  const Plants = isNode ? require('./plants.js') : root.Plants;
  const Export = isNode ? require('./export.js') : root.Export;
  let INSTINCTS = null;
  try { INSTINCTS = isNode ? require('./instincts.js') : root.SADOCHOK_INSTINCTS || null; } catch (e) { INSTINCTS = null; }
  const clamp = (v, lo, hi) => (v < lo ? lo : v > hi ? hi : v);

  const DEFAULTS = {
    plantUnits: 20,       // порцій їжі в повністю зарослій клітинці (≈ 111 000 км²)
    insectUnits: 15,      // порцій комах і червів у клітинці
    smallUnits: 6,        // порцій дрібних звірят (полівки, жаби, ящірки) у клітинці — здобич хижаків
    planktonUnits: 3,     // порцій планктону й крилю в клітинці води
    microUnits: 8,        // порцій попелиць і дрібноти (лише для крихітних, до 10 г)
    seedUnits: 8,
    nectarUnits: 20,       // порцій нектару в клітинці, де все квітне (лише для крихітних, до 10 г)         // порцій квітів і насіння (лише для дрібних, до 1 кг)
    crowdLimit: 6,        // якщо в клітинці вже стільки істот свого виду — не розмножуються (бракує місця)
    brain: true,
    animals: true,
    flora: true,          // 85 видів рослин зі списку Fij (false — рослини одним ресурсом, як раніше)        // справжні тварини зі списку Fij (етап 5); false — лише прості предки
    migrants: 3,          // експеримент «Переселенці»: стільки видів отримують групу, закинуту туди, де їм не місце (0 — вимкнено)
    migrantCount: 30,     // гуртів у кожній такій групі
    maxPerSpecies: 600,  // запобіжник: найбільше крапок одного виду (щоб дрібнота не забрала все місце)          // поведінку вирішує мозок (false — старий скрипт етапу 2, для порівняння)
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
    const cfg = Object.assign({}, DEFAULTS, opts);
    if (cfg.flora && Plants) Plants.init(t, opts.plants);
    // відновлення збереженого світу (save.js): лише карта й порожні масиви — решту допише Save.restore
    if (opts.restore) return Object.assign(t, { simCfg: cfg, agents: [], nextId: 1, history: [], deaths: {}, species: [], skillKeys: SKILLS.map((k) => k.key) });
    for (let d = 0; d < 90; d++) { World.stepTerrain(t); if (t.flora) Plants.step(t, cfg.evolutionSpeed); }   // світ «прокидається» до весни, потім з'являються істоти
    const world = Object.assign(t, { simCfg: cfg, agents: [], nextId: 1, history: [], deaths: {}, species: [], skillKeys: SKILLS.map((k) => k.key) });

    // Справжні тварини зі списку Fij (етап 5). Прості предки (етапи 0–4) — лише коли тварин вимкнено (для перевірок):
    // Fij попросив прибрати їх зі світу, бо вони тільки заважають
    const useAnimals = cfg.animals && Animals;
    const starters = (useAnimals ? Animals.ANIMALS : Genome.ANCESTORS.map((a) => Object.assign({ group: 'ancestor', groupName: 'Прості предки' }, a)))
      // спершу розселяємо тих, кого їдять, потім хижаків — щоб хижаки стартували біля здобичі
      .map((a, k) => [a, k]).sort((p, q) => (p[0].genome.diet >= 0.7) - (q[0].genome.diet >= 0.7) || p[1] - q[1]).map((p) => p[0]);
    for (const anc of starters) {
      const g0 = Genome.normalize(Object.assign({}, anc.genome));
      const sp = addSpecies(world, { key: anc.id, name: anc.name, base: anc.base, fem: anc.fem, color: anc.color,
        body: anc.genome.body, parent: null, founder: g0, why: 'предок', group: anc.group, groupName: anc.groupName,
        herdMass: g0.mass, herdKg: anc.herdKg || Genome.herdKgOf(g0.mass) });
      // де цей вид може жити на старті
      const water = Genome.BODIES[g0.body].habitat === 'water';
      if (water) sp.salt = SALT[anc.id] || 'sea';
      const sc = water ? SALT_CODE[sp.salt] : 0;
      const nectarEater = g0.mass < 0.01 && g0.diet < 0.3;
      // одинаки й стадні розселяються по-різному (див. нижче). Лише звірі й птахи від 1 кг:
      // комахи, слимаки й мишачі гурти розселяються, як і раніше
      const big = g0.mass >= 1 && g0.body !== 'insect' && g0.body !== 'snail';
      const pack = big && anc.herdKg && anc.herdKg / g0.mass >= 2;   // крапка — уже ціла зграя: кожна зграя на своїй ділянці
      const solo = big && (g0.social < 0.3 || pack) && !anc.scatter && anc.group !== 'ancestor';
      const herdy = big && !pack && g0.social >= 0.6 && !anc.scatter && anc.group !== 'ancestor';   // джміль: стартує там, де квітнуть квіти
      let cells = [];
      // спершу — де комфортно; якщо такого місця немає, послаблюємо вимоги
      for (const slack of [0, 4, 8, 15]) {
        for (let i = 0; i < t.N; i++) {
          if (water ? !wetFor(t, sc, i) : !t.land[i]) continue;
          const mean = (t.tWinter[i] + t.tSummer[i]) / 2;
          if (t.tWinter[i] > g0.tMin + 3 - slack && t.tSummer[i] < g0.tMax - 2 + slack && mean > -5 && (water || (t.flora ? t.plantCap[i] > 0.45 && (!nectarEater || t.nectar[i] > 0.1) : t.plants[i] > 0.3))) cells.push(i);
        }
        if (anc.band) { const inBand = cells.filter((i) => World.bandName(((i % t.W) + 0.5) / t.W) === anc.band); if (inBand.length >= 20) cells = inBand; }   // рись — у помірній смузі
        if (cells.length >= 20) break;
        cells = [];
      }
      if (!cells.length) { console.warn('немає місця для', anc.name); continue; }
      // вид стартує гуртом у своїй зоні (а не розкиданий по всій планеті), щоб знаходити пару
      let home = cells, spacing = 0;
      if (anc.group !== 'ancestor' && !anc.scatter) {   // scatter — розкидати по всьому світу, де можна жити (прохання Fij)
        const near = (i, cx, cy, R) => { const dx = Math.abs((i % t.W) - cx), ddx = Math.min(dx, t.W - dx), dy = Math.floor(i / t.W) - cy; return ddx * ddx + dy * dy < R * R; };
        // Види стартують у різних куточках (а не всі купою): з кількох можливих місць беремо найвіддаленіше від уже заселених.
        // Хижак ще й шукає, де багато його звичної здобичі (не більшої за себе; зграя — до утричі; мавп не вважаємо здобиччю).
        const dist2 = (ci, h) => { let dx = Math.abs((ci % t.W) - h.x); dx = Math.min(dx, t.W - dx); const dy = Math.floor(ci / t.W) - h.y; return dx * dx + dy * dy; };
        const homes = world.homes || (world.homes = []);
        const ok = new Uint8Array(t.N); for (const i of cells) ok[i] = 1;
        // 0…1: скільки довкола придатних місць, і наскільки там багато їжі (зелені чи планктону)
        const food = water ? t.plankton : t.plantCap;
        const dens = (ci) => { const cx = ci % t.W, cy = Math.floor(ci / t.W); let n = 0, f = 0;
          for (let dy = -6; dy <= 6; dy++) { const y = cy + dy; if (y < 0 || y >= t.H) continue;
            for (let dx = -6; dx <= 6; dx++) { const j = y * t.W + ((cx + dx + t.W) % t.W); if (ok[j]) { n++; f += food[j]; } } }
          return n ? (n / 169) * (0.4 + 0.6 * f / n) : 0; };
        let c = cells[Math.floor(t.rng() * cells.length)], best = -1;
        for (let k = 0; k < (g0.diet >= 0.7 ? 40 : 12); k++) {
          const ci = cells[Math.floor(t.rng() * cells.length)], cx = ci % t.W, cy = Math.floor(ci / t.W);
          let far = 40 * 40;
          for (const h of homes) if (h.water === water) far = Math.min(far, dist2(ci, h));
          // дрібним звірам (до 1 кг) — м'якша зима: у них замалий запас жиру, щоб пережити довгий мороз
          const d0 = dens(ci) * (g0.mass < 1 && !water ? clamp((t.tWinter[ci] - g0.tMin) / 30, 0.15, 1) : 1);
          let score = (0.4 * Math.sqrt(far) / 40 + 0.6 * d0) * (d0 < 0.25 ? 0.3 : 1);   // далеко від інших, але в самому серці своїх місць
          if (g0.diet >= 0.7) {
            const maxM = g0.mass * (g0.social > 0.6 ? 4 : 2);
            let n = 0;
            for (const b of world.agents) {
              const myMenu = MENU[anc.id];
              if (myMenu && myMenu.length && !myMenu.includes(keyOf(world, b))) continue;   // стартує там, де є його справжня здобич
              if ((b.ph.habitat === 'water') !== water || b.g.mass > maxM || b.g.body === 'biped' || b.g.mass < g0.mass * (b.g.body === 'insect' || b.g.body === 'snail' ? 0.002 : 0.0002) || b.g.mass * b.ph.herdSize < g0.mass * 0.01) continue;
              let dx = Math.abs(b.x - cx); dx = Math.min(dx, t.W - dx);
              if (dx < 20 && Math.abs(b.y - cy) < 20) n++;
            }
            // поруч зі здобиччю, але не просто посеред чужої домівки (інакше за рік виїсть увесь вид)
            score = n * (0.5 + 0.5 * score) * (d0 < 0.25 ? 0.3 : 1) * (far < 12 * 12 ? 0.2 : 1);
          }
          if (score > best) { best = score; c = ci; }
        }
        homes.push({ x: c % t.W, y: Math.floor(c / t.W), water });
        const cx = c % t.W, cy = Math.floor(c / t.W);
        // Вид займає свою територію, а гурти в ній стоять на відстані один від одного — як у природі,
        // де в кожного гурту своя ділянка (прохання Fij: не впритул). Відстань між сусідніми крапками:
        //  • одинаки (рись, росомаха, фоса) — ~3.5 клітинки: своя велика ділянка, але самка ще чує самця (~7 клітинок);
        //  • стадні (імпали, слони, шимпанзе) — купки по 3–6 гуртів, а самі купки — за ~4 клітинки одна від одної;
        //  • інші звірі від 1 кг — ~2.5 клітинки; дрібнота (комахи, слимаки, щури) — ~1.8.
        spacing = solo ? 3.5 : herdy ? 4 : big ? 2.5 : 1.8;
        const dots = herdy ? Math.ceil(anc.count / 4.5) : anc.count;   // скільки окремих «ділянок» потрібно
        for (let R = 10; R <= 200; R *= 1.25) {
          home = cells.filter((i) => near(i, cx, cy, R));
          if (home.length >= dots * spacing * spacing * 1.6) break;   // місця вистачає, щоб усі стали на відстані
        }
      }
      const inst = INSTINCTS && (INSTINCTS[anc.id] || INSTINCTS[archetype(g0)]);
      const placed = [], minD2 = spacing * spacing;
      const dist2xy = (i, p) => { let dx = Math.abs((i % t.W) + 0.5 - p.x); dx = Math.min(dx, t.W - dx); const dy = Math.floor(i / t.W) + 0.5 - p.y; return dx * dx + dy * dy; };
      // місце, далеке від уже поставлених (кілька спроб; якщо тісно — найвільніше з перепробуваних)
      const freeCell = (list) => {
        let best = home[Math.floor(t.rng() * home.length)], bd = -1;
        for (let tr = 0; tr < 30; tr++) {
          const i = home[Math.floor(t.rng() * home.length)];
          let d = Infinity; for (const p of list) d = Math.min(d, dist2xy(i, p));
          if (d >= minD2) return i;
          if (d > bd) { bd = d; best = i; }
        }
        return best;
      };
      const centers = [];
      let clusterAt = -1, clusterLeft = 0;
      const pickCell = () => {
        if (!spacing) return home[Math.floor(t.rng() * home.length)];   // розкидані по всьому світу (scatter)
        if (herdy) {   // купка з 3–6 гуртів біля одного місця; нова купка — подалі від інших
          if (clusterLeft <= 0) {
            // зграя хижаків (гієнові собаки) — рівно по 5; стадо травоїдних — 3–6 гуртів
            clusterAt = freeCell(centers); clusterLeft = g0.diet >= 0.7 ? 5 : 3 + Math.floor(t.rng() * 4);
            centers.push({ x: (clusterAt % t.W) + 0.5, y: Math.floor(clusterAt / t.W) + 0.5 });
          }
          clusterLeft--;
          const cx0 = clusterAt % t.W, cy0 = Math.floor(clusterAt / t.W);
          for (let tr = 0; tr < 8; tr++) {
            const x = (cx0 + Math.floor(t.rng() * 3) - 1 + t.W) % t.W, y = cy0 + Math.floor(t.rng() * 3) - 1;
            if (y >= 0 && y < t.H && (water ? wetFor(t, sc, y * t.W + x) : t.land[y * t.W + x])) return y * t.W + x;
          }
          return clusterAt;
        }
        return freeCell(placed);
      };
      for (let k = 0; k < anc.count; k++) {
        const i = pickCell();
        // невелика різноманітність усередині виду, щоб було з чого обирати
        const g = Object.assign({}, g0);
        for (const d of Genome.GENES) {
          const jj = 1 + (t.rng() - 0.5) * 0.12;
          g[d.key] = d.log ? g[d.key] * jj : g[d.key] + (d.max - d.min) * (jj - 1) * 0.5;
        }
        const gg = Genome.normalize(g);
        const W = inst ? Brain.fromInstinct(inst, Brain.hiddenOf(gg), t.rng, 0.1) : null;
        const a = spawn(world, sp.id, gg, (i % t.W) + t.rng(), Math.floor(i / t.W) + t.rng(), null, null, W);
        placed.push({ x: a.x, y: a.y });
        a.age = Math.floor(t.rng() * Math.min(a.g.lifespan * 0.6, a.ph.adultAge * 3));
        a.energy = a.ph.maxEnergy * (0.7 + t.rng() * 0.2);
      }
    }
    if (cfg.migrants > 0 && cfg.animals && Animals) placeMigrants(world, cfg.migrants, cfg.migrantCount || 30);
    census(world);
    record(world);
    return world;
  }

  // ---------- Експеримент «Переселенці» (ідея Fij) ----------
  // Кілька випадкових видів отримують ще одну групу, закинуту далеко від дому — туди, де їм не місце:
  // занадто холодно чи спекотно (але не смертельно одразу). Чи вимруть? Чи пристосуються й стануть новим видом?
  function placeMigrants(world, groups, count) {
    const t = world, rng = t.rng;
    const pool = world.species.filter((sp) => sp.parent === null && sp.group !== 'ancestor' && world.agents.some((a) => a.species === sp.id));
    for (let k = pool.length - 1; k > 0; k--) { const j = Math.floor(rng() * (k + 1)); [pool[k], pool[j]] = [pool[j], pool[k]]; }
    world.migrants = [];
    const wdist = (i, x, y) => { let dx = Math.abs((i % t.W) - x); dx = Math.min(dx, t.W - dx); const dy = Math.floor(i / t.W) - y; return Math.sqrt(dx * dx + dy * dy); };
    for (const sp of pool) {
      if (world.migrants.length >= groups) break;
      const g0 = sp.founder, water = Genome.BODIES[g0.body].habitat === 'water', sc = water ? SALT_CODE[sp.salt || 'sea'] : 0;
      const own = world.agents.filter((a) => a.species === sp.id);
      // «дім» виду — середина його гуртів (з урахуванням того, що карта замкнена по горизонталі)
      let sx = 0, sy = 0, cyx = 0;
      for (const a of own) { const ang = a.x / t.W * 2 * Math.PI; sx += Math.cos(ang); cyx += Math.sin(ang); sy += a.y; }
      const hx = ((Math.atan2(cyx, sx) / (2 * Math.PI) + 1) % 1) * t.W, hy = sy / own.length;
      const cells = [];
      for (let i = 0; i < t.N; i++) {
        if (water ? !wetFor(t, sc, i) : t.land[i] !== 1) continue;
        if (wdist(i, hx, hy) < 60) continue;                                   // далеко від свого дому
        const cold = t.tWinter[i] < g0.tMin + 3, hot = t.tSummer[i] > g0.tMax - 2;
        if (!cold && !hot) continue;                                           // там, де йому НЕ місце
        if (t.tWinter[i] < g0.tMin - 15 || t.tSummer[i] > g0.tMax + 10) continue;   // але не смерть за тиждень
        cells.push(i);
      }
      if (cells.length < 20) continue;
      const c = cells[Math.floor(rng() * cells.length)], cx = c % t.W, cy = Math.floor(c / t.W);
      let home = cells;
      for (let R = 6; R <= 60; R *= 1.4) { home = cells.filter((i) => wdist(i, cx, cy) < R); if (home.length >= count / 2) break; }
      const n = world.migrants.length + 1, inst = INSTINCTS && (INSTINCTS[sp.key] || INSTINCTS[archetype(g0)]);
      for (let k = 0; k < count; k++) {
        const i = home[Math.floor(rng() * home.length)];
        const g = Object.assign({}, g0);
        for (const d of Genome.GENES) { const jj = 1 + (rng() - 0.5) * 0.12; g[d.key] = d.log ? g[d.key] * jj : g[d.key] + (d.max - d.min) * (jj - 1) * 0.5; }
        const gg = Genome.normalize(g);
        const W = inst ? Brain.fromInstinct(inst, Brain.hiddenOf(gg), rng, 0.1) : null;
        const a = spawn(world, sp.id, gg, (i % t.W) + rng(), Math.floor(i / t.W) + rng(), null, null, W);
        a.age = Math.floor(rng() * Math.min(a.g.lifespan * 0.6, a.ph.adultAge * 3));
        a.energy = a.ph.maxEnergy * (0.7 + rng() * 0.2);
        a.migrant = n;
      }
      const why = t.tWinter[c] < g0.tMin + 3 ? `холодно: зима ${Math.round(t.tWinter[c])}°, а виду комфортно від ${Math.round(g0.tMin + 3)}°`
        : `спекотно: літо ${Math.round(t.tSummer[c])}°, а виду комфортно до ${Math.round(g0.tMax - 2)}°`;
      const band = World.bandName((cx + 0.5) / t.W);
      world.migrants.push({ n, species: sp.id, name: sp.name, x: cx, y: cy, band, why, start: count, peak: count, gone: null });
      if (!world.events) world.events = [];
      world.events.push({ tick: world.tick, type: 'переселенці', species: sp.id, n, count, band, why });
    }
  }
  // Скільки зараз живе переселенців кожної групи (і в які види вони вже перетворились)
  function migrantStats(world) {
    if (!world.migrants) return [];
    return world.migrants.map((m) => {
      const live = world.agents.filter((a) => a.alive && a.migrant === m.n), sp = {};
      for (const a of live) sp[a.species] = (sp[a.species] || 0) + 1;
      m.peak = Math.max(m.peak, live.length);
      if (!live.length && m.gone === null) m.gone = world.tick;
      return Object.assign({}, m, { now: live.length, kinds: Object.entries(sp).map(([id, k]) => ({ id: +id, n: k })) });   // kinds — у які види вже перетворились
    });
  }

  // До якого «типу поведінки» належить геном (для запасного інстинкту)
  function archetype(g) {
    if (Genome.BODIES[g.body].habitat === 'water') return g.diet >= 0.5 ? 'fishpred' : 'fish';
    return g.diet >= 0.7 ? 'pred' : g.diet >= 0.3 ? 'omni' : 'herb';
  }
  function addSpecies(world, o) {
    const sp = Object.assign({ id: world.species.length, born: world.tick || 0, extinct: null, count: 0, peak: 0,
      mean: o.founder, children: [], diet: {}, eats: {}, eatenBy: {}, range: null, lastCells: [] }, o);
    world.species.push(sp);
    if (sp.parent !== null) world.species[sp.parent].children.push(sp.id);
    return sp;
  }

  function spawn(world, speciesId, g, x, y, mom, dad, W) {
    const sp = world.species[speciesId], ph = Genome.phenotype(g, sp.herdMass, sp.herdKg);
    const a = {
      id: world.nextId++, species: speciesId, g, ph, v: Genome.vector(g), x, y,
      sex: world.rng() < 0.5 ? 'F' : 'M',
      energy: ph.maxEnergy * 0.4, age: 0,
      born: world.tick, mom: mom ? mom.id : 0, dad: dad ? dad.id : 0, momRef: mom || null,
      children: 0, pregnant: null, alive: true, action: 'народилась',
      H: Brain.hiddenOf(g), G: W || null, W: W || null, mem: W ? [0, 0] : null,
    };
    if (mom && mom.migrant) a.migrant = mom.migrant;   // нащадки переселенців теж позначені (щоб стежити за експериментом)
    if (mom && mom.skills) inheritSkills(world, a, mom);   // звички — від мами, навчанням (не генами)
    // що їсти, а чого уникати — теж від мами (дивиться, що вона ловить і чого не чіпає)
    if (mom && mom.taste) { a.taste = {}; for (const k in mom.taste) { const v = mom.taste[k]; if (Math.abs(v) >= 0.3) a.taste[k] = v * 0.8; } }
    if (mom && mom.avoid) a.avoid = new Set(mom.avoid);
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
  // Солоність води: які риби де живуть. Море — солоне; річки й озера — прісні.
  // 'sea' — лише море, 'fresh' — лише річки й озера, 'both' — і там, і там (вугор іде з річок на нерест у море).
  const SALT = { herring: 'sea', squid: 'sea', octopus: 'sea', dolphin: 'sea', manta: 'sea', seahorse: 'sea', swordfish: 'sea', carp: 'fresh', pike: 'fresh', eel: 'both', fish: 'both' };
  const SALT_CODE = { both: 0, sea: 1, fresh: 2 };
  function saltOf(world, a) { if (a.sc === undefined) a.sc = SALT_CODE[world.species[a.species].salt || 'sea']; return a.sc; }
  // Чи підходить вода в клітинці i рибі з такою солоністю
  function wetFor(world, sc, i) {
    if (world.land[i] && !(world.river && world.river[i])) return false;   // суша без річки
    if (sc === 0) return true;
    const fr = world.fresh ? world.fresh[i] : 0;
    return sc === 2 ? fr === 1 : fr === 0;
  }
  function canStand(world, a, i) {
    if (i < 0) return false;
    if (a.ph.habitat === 'water') return wetFor(world, saltOf(world, a), i);
    if (a.ph.habitat === 'air') return true;
    return world.land[i] === 1;
  }

  const BUCKET = 3;
  // Дві окремі сітки: вода і суша/повітря. Риба не бачить звірів, звір — риби (а пошук удвічі швидший).
  function buildGrid(world) {
    const bw = Math.ceil(world.W / BUCKET), bh = Math.ceil(world.H / BUCKET);
    const mk = () => { const g = new Array(bw * bh); for (let i = 0; i < g.length; i++) g[i] = []; return g; };
    const water = mk(), dry = mk();
    const cellCount = new Map();
    let nWater = 0, nDry = 0;
    const spCount = [];
    for (const a of world.agents) {
      if (!a.alive) continue;
      if (a.ph.habitat === 'water') nWater++; else nDry++;
      spCount[a.species] = (spCount[a.species] || 0) + 1;
      (a.ph.habitat === 'water' ? water : dry)[Math.floor(a.y / BUCKET) * bw + Math.floor(a.x / BUCKET)].push(a);
      const key = cellIndex(world, a.x, a.y) * MAX_SPECIES + a.species;
      cellCount.set(key, (cellCount.get(key) || 0) + 1);
    }
    return { water, dry, bw, bh, cellCount, nWater, nDry, spCount };
  }
  // Перебрати сусідів у радіусі — спершу найближчі комірки сітки. Якщо fn поверне true — зупинитись.
  function forNear(world, G, a, radius, fn, maxSeen) {
    let seen = 0; maxSeen = maxSeen || 1e9;
    const grid = a.ph.habitat === 'water' ? G.water : G.dry;
    const cbx = Math.floor(a.x / BUCKET), cby = Math.floor(a.y / BUCKET);
    const R = Math.ceil(radius / BUCKET) + 1, r2 = radius * radius, W = world.W, halfW = W / 2;
    for (let ring = 0; ring <= R; ring++) {
      for (let oy = -ring; oy <= ring; oy++) {
        const by = cby + oy; if (by < 0 || by >= G.bh) continue;
        const edge = Math.abs(oy) === ring;
        for (let ox = -ring; ox <= ring; ox += edge ? 1 : 2 * ring) {
          const bx = (((cbx + ox) % G.bw) + G.bw) % G.bw;
          const cell = grid[by * G.bw + bx];
          for (let k = 0; k < cell.length; k++) {
            const b = cell[k];
            if (++seen > maxSeen) return;
            const dy = b.y - a.y;
            if (dy * dy >= r2 || b === a || !b.alive) continue;
            let dx = b.x - a.x;
            if (dx > halfW) dx -= W; else if (dx < -halfW) dx += W;
            const d2 = dx * dx + dy * dy;
            if (d2 < r2 && fn(b, dx, dy, d2) === true) return;
          }
          if (ring === 0) break;
        }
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
  // Хто може жити з комах і червів: дрібні (землерийка, ящірка, дрібні птахи) — добре, середні — трохи,
  // великі хижаки (рись, дикий собака) — ні. Руки й спритність допомагають (єнот, мавпи).
  const insectSkillOf = (a) => { const m = a.g.mass;
    // птахи й ківі (нюхає черв'яків дзьобом) дістають комах і червів краще за звірів того ж розміру
    return clamp(a.g.dexterity * 0.8 + (m < 0.5 ? 0.6 : m < 3 ? 0.35 : m < 15 ? 0.1 : 0) + ((a.g.body === 'bird' || a.g.body === 'biped') && m < 5 ? 0.3 : 0), 0, 1); };
  // Хто ловить дрібних звірят (полівок, жаб, ящірок): хижаки від ~0.2 до ~150 кг; швидкість і зір допомагають.
  const smallPreySkill = (a) => { const m = a.g.mass;
    if (m < 0.15 || m > 150) return 0;
    return clamp(0.35 + 0.35 * a.g.speed + 0.3 * a.g.vision, 0, 1) * (m > 60 ? 0.5 : 1); };
  // Рослини перетравлює лише той, хто справді може (вовк з голоду траву не їсть)
  const plantEffOf = (ph) => (ph.plantEff < 0.12 ? 0 : ph.plantEff);
  // Птахи, що бродять мілководдям (фламінго), годуються й біля берега у воді
  const WADERS = new Set(['flamingo']);
  // Чи може істота годуватися в клітинці j (птахи літають над морем, але їдять на суші)
  function feedsAt(world, a, j) {
    if (a.ph.habitat !== 'air' || world.land[j] === 1) return true;
    return world.coast[j] <= 1.5 && WADERS.has(world.species[a.species].key);
  }
  // Джерела їжі: [масив, мінімум що лишається, порцій на одиницю, ефективність, назва (для енциклопедії)]
  function foodSources(world, a) {
    const c = world.simCfg, ph = a.ph, pe = plantEffOf(ph);
    // фонова їжа води: рослиноїдні фільтрують планктон і водорості; м'ясоїдні ловлять дрібну рибу, кальмарів і криль
    // (дрібна риба — фоном, не окремими крапками)
    if (ph.habitat === 'water') return [[world.plankton, 0, c.planktonUnits, pe, 'plankton'],
      [world.plankton, 0, c.planktonUnits, ph.meatEff * (hasSkill(a, SK.herding) ? 0.85 : 0.6), 'smallfish'],   // косяк, загнаний гуртом, ловити легше
      [world.plants, 0.03, c.plantUnits * 0.5, pe, 'plants']];   // водні рослини на мілководді
    const ins = ph.meatEff * Math.min(1, insectSkillOf(a) + (hasSkill(a, SK.termites) ? 0.35 : 0)), m = a.g.mass;
    // крихітні рослиноїдні (джміль) живуть з квітів: нектар і пилок, а не листя
    if (world.nectar && m < 0.01 && a.g.diet < 0.3) return [[world.nectar, 0, c.nectarUnits, pe, 'nectar'], [world.seeds, 0, c.seedUnits, pe * 0.5, 'seeds'],
      [world.micro, 0, c.microUnits, ph.meatEff, 'micro']];
    const src = [[world.plants, 0.03, c.plantUnits, hasSkill(a, SK.clay) ? Math.min(1, pe * 1.15) : pe, 'plants'], [world.insects, 0, c.insectUnits, ins, 'insects'],
      [world.worms, 0, c.insectUnits, ins, 'worms'], [world.carrion, 0, 0.15, ph.meatEff, 'carrion']];
    if (world.small && ph.meatEff >= 0.4) src.push([world.small, 0, c.smallUnits, ph.meatEff * smallPreySkill(a), 'small']);
    // своя їжа за розміром рота: великим вона недоступна (ніша дрібних)
    if (m < 0.01) src.push([world.micro, 0, c.microUnits, ph.meatEff, 'micro']);
    if (m < 0.01 && world.nectar) src.push([world.nectar, 0, c.nectarUnits, pe, 'nectar']);   // нектар квітів (джміль)
    if (m < 1) src.push([world.seeds, 0, c.seedUnits, pe, 'seeds']);
    // звички (культура): горіхи, розколоті каменем, і риба з річки — їжа, недоступна без уміння
    if (m >= 1 && hasSkill(a, SK.nuts)) src.push([world.seeds, 0.05, c.seedUnits * 0.5, Math.max(pe, 0.3) * 0.9, 'nuts']);
    if (hasSkill(a, SK.fishing) && world.river) src.push([world.plankton, 0.1, c.planktonUnits * 0.3, ph.meatEff * 0.5, 'fishing']);
    return src;
  }
  // Скільки їжі на ділянці 3×3 навколо клітинки i (швидкий варіант: без створення масивів)
  function foodValueAt(world, a, i) {
    if (i < 0 || !canStand(world, a, i)) return -1;
    let src = a.src;
    if (!src) src = a.src = foodSources(world, a).filter((f) => f[3] > 0);
    const W = world.W, x = i % W, y = (i - x) / W, hab = a.ph.habitat, land = world.land;
    let v = 0;
    for (let oy = -1; oy <= 1; oy++) {
      const yy = y + oy; if (yy < 0 || yy >= world.H) continue;
      for (let ox = -1; ox <= 1; ox++) {
        let xx = x + ox; if (xx < 0) xx += W; else if (xx >= W) xx -= W;
        const j = yy * W + xx;
        if (hab === 'water' ? !canStand(world, a, j) : hab === 'land' ? land[j] !== 1 : !feedsAt(world, a, j)) continue;
        const riverFish = hab === 'water' && land[j] === 1;   // у річці риба не гризе наземну траву й дерева
        for (let k = 0; k < src.length; k++) { const f = src[k]; if (riverFish && f[4] === 'plants') continue; const r = f[0][j] - f[1]; if (r > 0) v += r * f[2] * f[3]; }
      }
    }
    return v;
  }
  const homeCells = new Int32Array(9);
  function eatHere(world, a) {
    const i = cellIndex(world, a.x, a.y), ph = a.ph;
    let want = ph.maxEnergy - a.energy, limit = ph.metab * 2;   // за день — не більше, ніж удвічі від потреби
    if (want <= 0 || i < 0) return 0;
    // ділянка 3×3 (без масивів-сміття)
    const W = world.W, x = i % W, y = (i - x) / W;
    let nc = 0;
    for (let oy = -1; oy <= 1; oy++) {
      const yy = y + oy; if (yy < 0 || yy >= world.H) continue;
      for (let ox = -1; ox <= 1; ox++) { const j = yy * W + ((x + ox + W) % W); if (canStand(world, a, j) && feedsAt(world, a, j)) homeCells[nc++] = j; }
    }
    let got = 0;
    // спершу те, що найкраще перетравлює (список запам'ятовується один раз на життя)
    let src = a.srcEat;
    if (!src) src = a.srcEat = foodSources(world, a).filter((f) => f[3] > 0.05).sort((p, q) => q[3] - p[3]);
    for (let s = 0; s < src.length; s++) {
      if (want <= 0 || limit <= 0) break;
      const arr = src[s][0], keep = src[s][1], units = src[s][2], eff = src[s][3];
      const skipLand = ph.habitat === 'water' && src[s][4] === 'plants';   // риба в річці: лише водні рослини озер, не наземні
      let avail = 0;
      for (let c = 0; c < nc; c++) { if (skipLand && world.land[homeCells[c]]) continue; const r = arr[homeCells[c]] - keep; if (r > 0) avail += r; }
      if (avail <= 0) continue;
      // отруйні рослини: досвідчена тварина їх оминає (їсть лише решту), незнайома — може скуштувати й отруїтися
      if (src[s][4] === 'plants' && world.flora) { avail *= 1 - plantDanger(world, a, i, true); if (avail <= 0) continue; }
      const eat = Math.min(avail * units, Math.min(want, limit) / eff);   // порцій
      const frac = eat / (avail * units);
      for (let c = 0; c < nc; c++) { const j = homeCells[c]; if (skipLand && world.land[j]) continue; const r = arr[j] - keep; if (r > 0) arr[j] -= r * frac; }   // з кожної клітинки порівну
      got += eat * eff; want -= eat * eff; limit -= eat * eff;
      // енциклопедія: чим харчується вид (і які саме рослини їсть)
      const sp = world.species[a.species], lab = src[s][4];
      sp.diet[lab] = (sp.diet[lab] || 0) + eat * eff;
      if (lab === 'plants' && world.flora) Plants.creditEaters(world, i, a.species, eat * eff);
    }
    a.energy += got;
    return got;
  }


  // ---------- КУЛЬТУРА: звички, яких навчаються, а не успадковують генами ----------
  // Як у справжньому світі: окрема тямуща тварина іноді випадково пробує щось нове (шимпанзе — розколоти горіх каменем,
  // єнот — виловити рибу з річки). Якщо вийшло — звичка лишається. Далі її переймають малята від мами і сусіди по гурту,
  // які бачать, що в того виходить. А може й загубитися: носії загинули, нагоди довго немає — забули.
  // (птахи теж: ворони кидають горіхи на камінь, дістають личинок паличкою, чаплі й ворони ловлять рибу)
  // Звичка — не ген: вона не змінює тіло, лише те, що тварина вміє робити. Тіло має дозволяти (без спритних лап — без каменя).
  const SKILLS = [
    { key: 'nuts', name: 'розколює горіхи й тверде насіння каменем', ex: 'шимпанзе, капуцини, ворони',
      can: (a) => a.ph.habitat !== 'water' && a.g.dexterity >= 0.3 && a.g.mass >= 0.5 && a.g.mass <= 200 && plantEffOf(a.ph) > 0,   // камінь тримають руками чи дзьобом, не хоботом
      chance: (w, a, i, S) => w.seeds && w.seeds[i] > 0.2 },
    { key: 'termites', name: 'дістає комах паличкою з нір і термітників', ex: 'шимпанзе, орангутани, новокаледонські ворони',
      can: (a) => a.ph.habitat !== 'water' && a.g.dexterity >= 0.3 && a.ph.meatEff >= 0.1,
      chance: (w, a, i, S) => w.insects[i] > 0.3 || w.worms[i] > 0.3 },
    { key: 'fishing', name: 'ловить рибу й раків у річці', ex: 'єноти, ведмеді, щури, ворони',
      can: (a) => a.ph.habitat !== 'water' && a.ph.meatEff >= 0.3 && a.g.mass >= 0.2 && a.g.mass <= 600,
      chance: (w, a, i, S) => w.river && w.river[i] === 1 },
    { key: 'together', name: 'полює разом, злагоджено, як зграя', ex: 'шимпанзе, дельфіни, леви, ворони',
      can: (a) => a.ph.meatEff >= 0.4 && a.g.social >= 0.3 && a.g.brain >= 20,
      chance: (w, a, i, S) => S && S.allies >= 1 && S.prey },
    { key: 'herding', name: 'заганяє косяк риби гуртом (кільцем, бульбашками)', ex: 'дельфіни, горбаті кити',
      can: (a) => a.ph.habitat === 'water' && a.ph.meatEff >= 0.4 && a.g.social >= 0.5,
      chance: (w, a, i, S) => w.plankton[i] > 0.3 && S && S.allies >= 1 },
    { key: 'clay', name: 'їсть глину, щоб легше перетравити гірке листя', ex: 'слони, горили, папуги',
      can: (a) => a.ph.habitat === 'land' && plantEffOf(a.ph) >= 0.3 && a.g.mass >= 3,
      chance: (w, a, i, S) => w.plants[i] > 0.3 },
  ];
  const SK = {}; SKILLS.forEach((k, n) => { SK[k.key] = n; });
  const hasSkill = (a, n) => !!(a.skills && (a.skills & (1 << n)));
  // Наскільки тварина здатна вигадати нове: тямущість і розмір мозку (у ворона й шимпанзе — так, у слимака — ні)
  const inventiveness = (a) => a.g.learning * Math.min(1, a.g.brain / 80);
  function learnSkill(world, a, n, how) {
    a.skills = (a.skills || 0) | (1 << n);
    a.src = a.srcEat = null;                          // список їжі зміниться
    const sp = world.species[a.species];
    const c = sp.culture || (sp.culture = {}), k = SKILLS[n].key;
    const e = c[k] || (c[k] = { first: world.tick, how, now: 0, peak: 0, invented: 0, copied: 0, fromMom: 0, lost: 0 });
    e[how === 'винайшла' ? 'invented' : how === 'від мами' ? 'fromMom' : 'copied']++;
    if (how === 'винайшла' && e.now === 0) {          // нова для виду (або вигадана вдруге, після того як забули)
      if (!world.events) world.events = [];
      world.events.push({ tick: world.tick, type: 'винахід', species: sp.id, skill: k, again: e.first !== world.tick });
      e.now = 1; e.peak = Math.max(e.peak, 1);
    }
  }
  // Раз на місяць: спробувати нове, перейняти від сусідів, забути непотрібне
  function cultureMonth(world, a, G, S) {
    const g = a.g, rng = world.rng, i = cellIndex(world, a.x, a.y);
    if (i < 0 || g.learning < 0.08) return;
    const sp = world.species[a.species];
    // забування: якщо нагоди немає, звичка потроху згасає (тямущі пам'ятають довше)
    if (a.skills) for (let n = 0; n < SKILLS.length; n++) {
      if (!hasSkill(a, n) || SKILLS[n].chance(world, a, i, S)) continue;
      if (rng() < 0.12 * (1 - g.learning)) { a.skills &= ~(1 << n); a.src = a.srcEat = null; const e = sp.culture && sp.culture[SKILLS[n].key]; if (e) e.lost++; }
    }
    // перейняти від сусіда свого виду, у якого справи йдуть добре (дивиться і повторює)
    if (g.social > 0.05) {
      let teacher = null;
      forNear(world, G, a, 1.5, (b) => {
        if (!teacher && b.species === a.species && b.skills && (b.skills & ~(a.skills || 0)) && b.energy > b.ph.maxEnergy * 0.4) teacher = b;
      }, 12);
      if (teacher) {
        const news = teacher.skills & ~(a.skills || 0);
        for (let n = 0; n < SKILLS.length; n++) if ((news & (1 << n)) && SKILLS[n].can(a) && rng() < g.social * g.learning * 0.6) learnSkill(world, a, n, 'перейняла');
      }
    }
    // винайти: рідко, лише тямущим і лише там, де є нагода (горіхи під ногами, річка поруч)
    const inv = inventiveness(a);
    if (inv > 0.05 && rng() < 0.004 * inv) {
      const opts = [];
      for (let n = 0; n < SKILLS.length; n++) if (!hasSkill(a, n) && SKILLS[n].can(a) && SKILLS[n].chance(world, a, i, S)) opts.push(n);
      if (opts.length) {
        const n = opts[Math.floor(rng() * opts.length)];
        sp.cultureTries = (sp.cultureTries || 0) + 1;
        // не кожна спроба вдається: половина — «не вийшло», тварина просто витратила сили й закинула
        if (rng() < 0.5 + 0.4 * inv) learnSkill(world, a, n, 'винайшла');
        else a.energy -= a.ph.metab * 0.5;
      }
    }
  }
  // Малятко вчиться в мами: дивиться, що вона робить (що тямущіше малятко — то певніше навчиться)
  function inheritSkills(world, child, mom) {
    if (!mom.skills || child.g.learning < 0.08) return;
    for (let n = 0; n < SKILLS.length; n++)
      if (hasSkill(mom, n) && SKILLS[n].can(child) && world.rng() < 0.3 + 0.6 * child.g.learning) learnSkill(world, child, n, 'від мами');
  }

  // ---------- ДОСВІД У ЇЖІ: справжнє меню + спроби нового ----------
  // Як у природі: хижак змалку знає свою звичну здобич (меню з animals.js — інстинкт і мамина наука).
  // Незнайому тварину він може СПРОБУВАТИ, коли голодний (тямущі — частіше). Далі вирішує досвід:
  //  • вполював і наївся — «смачно», ловитиме ще;
  //  • раз у раз не вдається вполювати — кидає (не витрачає сили);
  //  • здобич крихітна, не варта погоні — кидає;
  //  • отруйна (божа корівка) — одразу стійка відраза, як у справжніх тварин після отруєння.
  // Досвід кожної тварини свій; малята переймають мамин (що їсти, а що — ні).
  const MENU = (Animals && Animals.MENU) || {};
  const keyOf = (world, a) => world.species[a.species].key;
  function tasteOf(world, a, b) {
    const k = keyOf(world, b);
    if (a.taste && a.taste[k] !== undefined) return a.taste[k];
    const m = MENU[keyOf(world, a)];
    return m && m.includes(k) ? 0.6 : 0;   // своє меню — «знає», решта — незнайоме
  }
  // Чи захоче a полювати на b (фізично може — перевіряє isPrey)
  // Яку здобич взагалі має сенс пробувати: того ж типу тіла (звір, птах, комаха, риба…), що й звична,
  // і схожого розміру (від третини найменшої до вдвічі більшої за найбільшу). Сова пробує нову дрібну звірину,
  // а не рибу; фламінго й оселедець (порожнє меню — фільтратори) не полюють узагалі.
  const menuShape = {};
  function shapeOf(world, key) {
    if (menuShape[key] !== undefined) return menuShape[key];
    const m = MENU[key];
    if (!m || !m.length || !Animals) return (menuShape[key] = null);
    const bodies = new Set(), byId = Object.fromEntries(Animals.ANIMALS.map((x) => [x.id, x.genome]));
    let lo = Infinity, hi = 0;
    for (const k of m) { const g = byId[k]; if (!g) continue; bodies.add(g.body); lo = Math.min(lo, g.mass); hi = Math.max(hi, g.mass); }
    return (menuShape[key] = { bodies, lo: lo / 3, hi: hi * 2 });
  }
  function wantsPrey(world, a, b, hungry) {
    const key = keyOf(world, a);
    if (Animals && world.simCfg.animals && !MENU[key]) return false;   // не мисливець (рослиноїдні)
    const t = tasteOf(world, a, b);
    if (t >= 0.3) return true;
    if (t <= -0.3 || !hungry) return false;
    const sh = shapeOf(world, key);
    if (!sh || !sh.bodies.has(b.g.body) || b.g.mass < sh.lo || b.g.mass > sh.hi) return false;
    // незнайоме, але схоже на звичну здобич: спробувати? (цікавість — від тямущості)
    return world.rng() < 0.03 + 0.25 * a.g.learning;
  }
  function tasteStat(world, a, b) {
    const sp = world.species[a.species], k = keyOf(world, b);
    const T = sp.tried || (sp.tried = {});
    return T[k] || (T[k] = { menu: !!(MENU[sp.key] && MENU[sp.key].includes(k)), tries: 0, kills: 0, quit: 0, why: null });
  }
  // Після полювання: kill — вполював; gain — скільки їжі дала; poison — отруйна
  function learnTaste(world, a, b, kill, gain, poison) {
    const k = keyOf(world, b), before = tasteOf(world, a, b), st = tasteStat(world, a, b);
    let t = before, why = null;
    st.tries++; if (kill) st.kills++;
    if (kill && poison) { t = -1; why = 'отруйна'; }
    else if (kill && gain < a.ph.metab * 0.5) { t -= 0.15; why = 'не варта зусиль (замала)'; }
    else if (kill) t = Math.min(1, t + 0.25);
    else { t -= st.menu ? 0.03 : 0.1; why = 'не вдається вполювати'; }
    (a.taste || (a.taste = {}))[k] = t;
    if (before > -0.3 && t <= -0.3) { st.quit++; st.why = why; }
  }
  // Отруйні рослини (захист ≥ 0.65: конвалія, плющ, гліцинія, агава; кропива лише пече — не отруйна): незнайома тварина може скуштувати,
  // отруїтися — і далі її уникає. Повертає частку отруйного в клітинці, яку тварина пропускає.
  function plantDanger(world, a, i, ate) {
    if (!world.flora || !Plants.toxicIn || a.g.body === 'insect' || a.g.body === 'snail') return 0;   // комахи й слимаки пристосовані до своїх рослин
    const tox = Plants.toxicIn(world, i);   // [{id, share, def}]
    if (!tox.length) return 0;
    const av = a.avoid || null;
    let skip = 0;
    for (const p of tox) {
      if (av && av.has(p.id)) { skip += p.share; continue; }
      if (ate && world.rng() < p.share * 0.5) {   // скуштувала незнайому отруйну рослину
        a.energy -= a.ph.metab * 3 * p.def; a.pain = Math.max(a.pain || 0, 0.6);
        (a.avoid || (a.avoid = new Set())).add(p.id);
        const ps = world.flora.species[p.id];
        ps.poisoned = ps.poisoned || {}; ps.poisoned[a.species] = (ps.poisoned[a.species] || 0) + 1;
      }
    }
    return Math.min(0.9, skip);
  }

  // Чи може a полювати на b?
  // Крапка-зграя (гієнові собаки): усі в ній полюють разом — це вже «союзники» (до 4)
  const packOf = (a) => (a.g.social >= 0.5 && a.ph.herdSize >= 2 && a.ph.meatEff >= 0.4 ? Math.min(4, Math.round(a.ph.herdSize - 1)) : 0);
  function isPrey(a, b, allies) {
    allies = (allies || 0) + packOf(a);
    if (b.species === a.species || a.ph.meatEff < 0.4) return false;
    if (a.ph.habitat === 'water' ? b.ph.habitat !== 'water' : b.ph.habitat === 'water') return false;
    // наскільки це справжній хижак: 0 — ледь їсть м'ясо (фламінго, хамелеон), 1 — вовк, лев
    const pk = clamp((a.ph.meatEff - 0.4) / 0.5, 0, 1);
    // сам хижак бере здобич до двох своїх мас (рись — козулю); зграя справжніх хижаків — до ~4 своїх мас; знаряддя ще більше.
    // Той, хто ледь їсть м'ясо, ловить лише дрібноту (до десятої частини своєї маси).
    // Інший хижак відбивається зубами й кігтями — його можна взяти, лише якщо він удвічі менший.
    const fierce = b.ph.meatEff >= 0.6;   // здобич — сама хижак (зграя проти неї не допомагає: риба-меч, рись)
    // звичка «полювати разом» (культура): навіть не дуже компанійські звірі діють злагоджено, як зграя
    const social = hasSkill(a, SK.together) ? Math.max(a.g.social, 0.8) : a.g.social;
    // справжній хижак-одинак із засідки бере й удвічі більшу за себе (рись — козулю, росомаха — оленятко)
    const maxMass = a.g.mass * (0.1 + 0.9 * pk) * (fierce ? 0.5 : 1 + pk + 2.5 * pk * social * Math.min(allies, 4) / 4) * (1 + a.g.tools);
    // окрема здобич — не більша за межу вище, а дрібнота — цілим косяком/гуртом
    // і не надто дрібна: рись не ловить сонечок, сова — мурах (комахи й слимаки — щонайменше 1/500 маси мисливця).
    // Рибу ж ловлять косяками: дельфін їсть оселедців (0.3 кг) сотнями, тож для риби межа в 10 разів менша.
    const tiny = b.g.body === 'insect' || b.g.body === 'snail' ? 0.002 : 0.0002;
    return b.g.mass <= maxMass && b.g.mass >= a.g.mass * tiny && b.g.mass * b.ph.herdSize >= a.g.mass * 0.01;
  }

  // ---------- Один день істоти: відчути → вирішити (мозок) → зробити ----------
  const NIN = Brain.NIN, NOUT = Brain.NOUT, NVEC = Brain.NVEC, I = Brain.IN, O = Brain.OUT;
  const V = { mom: 0, danger: 1, prey: 2, mate: 3, food: 4, crowd: 5, kin: 6, wander: 7 };
  // робочі масиви (одні на всіх, щоб не смітити пам'ять)
  const inp = new Float32Array(NIN), out = new Float32Array(NOUT), noise = new Float32Array(NOUT);
  let hid = new Float32Array(64);
  const vx = new Float32Array(NVEC), vy = new Float32Array(NVEC);
  function setVec(k, dx, dy) { const l = Math.hypot(dx, dy); if (l > 1e-6) { vx[k] = dx / l; vy[k] = dy / l; } else { vx[k] = 0; vy[k] = 0; } }
  // до цілі: довжина не більша за відстань (щоб не проскакувати повз маму чи пару)
  function setTarget(k, dx, dy) { const l = Math.hypot(dx, dy); if (l > 1e-6) { const s = Math.min(1, l) / l; vx[k] = dx * s; vy[k] = dy * s; } else { vx[k] = 0; vy[k] = 0; } }

  // ЧУТТЯ: що істота знає про світ. Ті самі правила мають бути і в моді.
  function sense(world, a, G) {
    const g = a.g, ph = a.ph;
    const adult = a.age >= ph.adultAge, hungry = a.energy < ph.maxEnergy * 0.7;
    let danger = null, prey = null, mate = null, kin = 0, cx = 0, cy = 0, nx = 0, ny = 0, close = 0, allies = 0;
    let dB = null, dX = 0, dY = 0, dD = Infinity, pB = null, pX = 0, pY = 0, pD = Infinity, mB = null, mX = 0, mY = 0, mD = Infinity;
    const mateD2 = world.simCfg.mateDistance ** 2;
    const ready = adult && a.sex === 'F' && !a.pregnant;
    const isMate = (b) => ready && b.sex === 'M' && b.age >= b.ph.adultAge && vecD2(a.v, b.v) < mateD2;
    const hunter = ph.meatEff >= 0.4;
    let seenN = 0;
    forNear(world, G, a, ph.sight, (b, dx, dy, d2) => {
      // увага обмежена: за день істота помічає щонайбільше ~50 найближчих сусідів
      if (++seenN > 50) return true;
      if (b.species === a.species) {
        if (ready && d2 < mD && isMate(b)) { mB = b; mX = dx; mY = dy; mD = d2; }
        kin++; cx += dx; cy += dy;
        if (d2 < 4) allies++;
        if (d2 < 1) { close++; nx += dx; ny += dy; }
        return;
      }
      if (d2 < dD && b.ph.meatEff >= 0.4 && b.energy < b.ph.maxEnergy * 0.7 && isPrey(b, a, 1)) { dB = b; dX = dx; dY = dy; dD = d2; }
      // риба полює лише там, де сама може плавати (щука з річки не ловить морського кальмара)
      if (hunter && d2 < pD && isPrey(a, b, allies) && (ph.habitat !== 'water' || canStand(world, a, cellIndex(world, b.x, b.y))) && wantsPrey(world, a, b, hungry)) { pB = b; pX = dx; pY = dy; pD = d2; }
    }, 150);
    // Самка, що готова до малят, чує запах пари далі, ніж бачить (до ~2300 км)
    if (!mB && ready && !hungry && ph.sight < 7)
      // (пошук від ближчих до дальших; зупиняється на першій знайденій парі)
      forNear(world, G, a, Math.min(7, ph.sight * 2.5), (b, dx, dy, d2) => {
        if (b.species === a.species && isMate(b)) { mB = b; mX = dx; mY = dy; mD = d2; return true; }
        return false;
      }, 400);
    if (dB) danger = { b: dB, dx: dX, dy: dY, d2: dD };
    if (pB) prey = { b: pB, dx: pX, dy: pY, d2: pD };
    if (mB) mate = { b: mB, dx: mX, dy: mY, d2: mD };

    const mom = a.momRef;
    const withMom = !adult && mom && mom.alive && a.age < g.childhood;
    // Нюх на їжу: тут бідно — перевіряє кілька місць у межах зору і пам'ятає найкраще
    const here = cellIndex(world, a.x, a.y), vHere = foodValueAt(world, a, here), need = ph.metab * 15;
    if (vHere > need) a.target = null;
    else if (hungry) {
      if (a.target) {
        const dx = wdx(world, a.target.x - a.x), dy = a.target.y - a.y;
        if (dx * dx + dy * dy < 0.2 || foodValueAt(world, a, cellIndex(world, a.target.x, a.target.y)) <= vHere) a.target = null;
      }
      if (!a.target) {
        let bv = vHere;
        for (let k = 0; k < 6; k++) {
          const ang = world.rng() * Math.PI * 2, r = 0.8 + world.rng() * ph.sight;
          const tx = a.x + Math.cos(ang) * r, ty = a.y + Math.sin(ang) * r;
          const v = foodValueAt(world, a, cellIndex(world, tx, ty));
          if (v > bv) { bv = v; a.target = { x: wrapX(world, tx), y: ty }; }
        }
      }
    }
    let T = here >= 0 ? world.temp[here] : 0;
    if (here >= 0 && ph.habitat === 'water' && world.fresh && world.fresh[here]) T = clamp(T, 2, 28);   // у річці й озері під кригою вода ~+2°
    const prox = (o) => (o ? clamp(1 - Math.sqrt(o.d2) / (ph.sight + 1), 0.05, 1) : 0);

    inp[I.bias] = 1;
    inp[I.energy] = clamp(a.energy / ph.maxEnergy, 0, 1);
    inp[I.hungry] = hungry ? 1 : 0;
    inp[I.adult] = adult ? 1 : 0;
    inp[I.female] = a.sex === 'F' ? 1 : 0;
    inp[I.pregnant] = a.pregnant ? 1 : 0;
    inp[I.withMom] = withMom ? 1 : 0;
    inp[I.danger] = danger && danger.d2 < 1.7 * 1.7 ? Math.max(0.5, prox(danger)) : prox(danger) * 0.4;
    inp[I.prey] = prox(prey);
    inp[I.preyReach] = prey && prey.d2 < 2.25 ? 1 : 0;
    inp[I.mate] = prox(mate);
    inp[I.mateReach] = mate && mate.d2 < 1 ? 1 : 0;
    inp[I.kin] = Math.min(1, kin / 10);
    inp[I.kinFar] = kin ? clamp(Math.sqrt(cx * cx + cy * cy) / kin / 5, 0, 1) : 0;
    inp[I.crowd] = Math.min(1, close / 4);
    inp[I.foodHere] = clamp(vHere / (need * 2), 0, 1);
    inp[I.foodSmell] = a.target ? 1 : 0;
    inp[I.cold] = clamp((g.tMin - T) / 10, 0, 1);
    inp[I.heat] = clamp((T - g.tMax) / 10, 0, 1);
    inp[I.storm] = here >= 0 ? clamp(world.storm[here], 0, 1) : 0;
    inp[I.alert] = a.alert > 0 ? 1 : 0;
    inp[I.pain] = clamp(a.pain || 0, 0, 1);
    inp[I.mem0] = a.mem ? a.mem[0] : 0;
    inp[I.mem1] = a.mem ? a.mem[1] : 0;

    if (withMom) setTarget(V.mom, wdx(world, mom.x - a.x), mom.y - a.y); else setVec(V.mom, 0, 0);
    if (danger) setVec(V.danger, danger.dx, danger.dy); else setVec(V.danger, 0, 0);
    if (prey) setTarget(V.prey, prey.dx, prey.dy); else setVec(V.prey, 0, 0);
    if (mate) setTarget(V.mate, mate.dx, mate.dy); else setVec(V.mate, 0, 0);
    if (a.target) setTarget(V.food, wdx(world, a.target.x - a.x), a.target.y - a.y); else setVec(V.food, 0, 0);
    setVec(V.crowd, -nx, -ny);
    if (close >= 2 && vx[V.crowd] === 0 && vy[V.crowd] === 0) setVec(V.crowd, world.rng() - 0.5, world.rng() - 0.5);
    setVec(V.kin, cx, cy);
    if (a.wander == null || world.rng() < 0.04) a.wander = world.rng() * Math.PI * 2;
    setVec(V.wander, Math.cos(a.wander), Math.sin(a.wander));
    return { adult, hungry, danger, prey, mate, allies, withMom, mom, kin, close, cx, cy, vHere, need, T };
  }

  // СТАРИЙ СКРИПТ етапу 2, записаний мовою рішень мозку. Тепер це лише «вчитель» інстинктів предків
  // (tools/train_instincts.js) і запасний режим { brain: false }.
  function scriptDecide(a, S) {
    out.fill(0);
    out[O.effort] = -1; out[O.attack] = -1; out[O.court] = -1;
    const go = (k, frac) => { out[O['go_' + Brain.VECTORS[k][0]]] = k === V.danger ? -1 : 1; out[O.effort] = (2 * frac) / 1.3 - 1; };
    const g = a.g, ph = a.ph;
    if (S.withMom) { go(V.mom, 1); return 'з мамою'; }
    if (S.danger && S.danger.d2 < 1.7 * 1.7) { go(V.danger, 1.3); return 'тікає від хижака'; }
    if (S.prey && S.hungry) {
      if (S.prey.d2 < 2.25) { out[O.attack] = 1; return 'полює'; }
      go(V.prey, 1.2); return 'переслідує здобич';
    }
    if (S.adult && a.sex === 'F' && !a.pregnant && S.mate && a.energy > ph.maxEnergy * 0.5) {
      if (S.mate.d2 < 1) { out[O.court] = 1; return 'чекає малят'; }
      go(V.mate, 1); return 'шукає пару';
    }
    if (S.hungry) {
      if (S.vHere > S.need) return 'пасеться / їсть';
      if (a.target) { go(V.food, 1); return 'йде на краще пасовище'; }
      go(V.wander, 1); return 'шукає їжу';
    }
    if (S.close >= 2 && ph.habitat !== 'water') { go(V.crowd, 0.7); return 'шукає вільне пасовище'; }
    if (S.kin > 0 && g.social > 0.4 && (S.cx * S.cx + S.cy * S.cy) / (S.kin * S.kin) > 2.5 * 2.5) { go(V.kin, 0.5); return 'тримається своїх'; }
    if (S.adult && !a.pregnant && S.kin === 0 && !(a.sex === 'F' && S.mate)) { go(V.wander, 0.8); return 'мандрує, шукає своїх'; }
    return a.pregnant ? 'чекає малят' : 'відпочиває';
  }

  const LABEL = ['йде до мами', 'хижак', 'переслідує здобич', 'йде до пари', 'йде на краще пасовище',
    'шукає вільне пасовище', 'тримається своїх', 'мандрує'];

  function stepAgent(world, a, G) {
    const g = a.g, ph = a.ph, rng = world.rng;
    a.age++;
    if (a.alert > 0) a.alert--;
    if (a.pain) a.pain *= 0.5;
    let cost = ph.metab;
    const e0 = a.energy;
    const S = sense(world, a, G);

    // ВИРІШИТИ
    let label = null;
    const useBrain = world.simCfg.brain && a.W;
    // день навчання: що тямущіша істота, то частіше пробує нове і запам'ятовує, що вийшло
    const learnDay = useBrain && !world.simCfg.noLearn && g.learning > 0.01 && rng() < Math.min(1, 4 * g.learning);
    if (useBrain) {
      const H = a.H;
      if (hid.length < H) hid = new Float32Array(H * 2);
      Brain.think(a.W, H, inp, hid, out);
      if (learnDay) Brain.explore(out, noise, rng, 1);
    } else label = scriptDecide(a, S);
    if (world.recorder) world.recorder(a, inp, out, label);
    if (world.watch === a.id) {   // за цією істотою стежать на сторінці — запам'ятати її думки
      a.lastIn = Float32Array.from(inp); a.lastOut = Float32Array.from(out);
      a.lastHid = useBrain ? Float32Array.from(hid.subarray(0, a.H)) : null;
      a.lastVec = Array.from(vx, (x, k) => x !== 0 || vy[k] !== 0);
    }

    // ЗРОБИТИ
    let moved = 0, ate = false, fled = false;
    // Холоднокровні в холод заціпенівають (зимують): не рухаються і майже не витрачають енергії
    const warm = g.endothermy == null ? 1 : g.endothermy;
    // крихітні холоднокровні, що живуть з нектару (джміль), зимують, коли квіти відцвітають (холодніше +12°)
    const torpid = warm < 0.5 && (S.T < g.tMin + 5 || (g.mass < 0.01 && g.diet < 0.3 && S.T < 12));
    if (torpid && rng() < 0.8) a.age--;   // у сплячці майже не старіє (так зимують джмелиці й плазуни)
    const frac = torpid ? 0 : (out[O.effort] + 1) / 2 * 1.3;
    let dx = 0, dy = 0, best = -1, bestW = 0.15;
    for (let k = 0; k < NVEC; k++) {
      const w = out[k];
      dx += w * vx[k]; dy += w * vy[k];
      if ((vx[k] || vy[k]) && Math.abs(w) > bestW) { bestW = Math.abs(w); best = k; }
    }
    if (best === V.danger && out[V.danger] < 0) fled = true;
    // Зграйні хижаки (гієнові собаки, social ≥ 0.9) тримаються зграї: хто відстав далі ніж на ~2.5 клітинки (~800 км) — повертається до своїх
    if (g.social >= 0.9 && ph.meatEff >= 0.6 && S.kin > 0 && !fled) {
      const kx = S.cx / S.kin, ky = S.cy / S.kin, kd = Math.hypot(kx, ky);
      if (kd > 2.5) { dx += kx / kd; dy += ky / kd; }
    }
    if (frac > 0.08 && (dx * dx + dy * dy) > 1e-4) {
      let jx = 0, jy = 0;
      if (fled) { jx = rng() - 0.5; jy = rng() - 0.5; }
      moved = moveToward(world, a, dx + jx, dy + jy, frac);
      if (!moved && best === V.wander) a.wander = null;
    }
    if (fled) { a.alert = 3; cost += ph.metab * 0.3; }

    // Напад: лише якщо здобич поруч і мозок вирішив нападати
    // Косяк дрібної риби поруч (оселедці, сардини) — морський мисливець ловить його і ситим: дельфіни й кальмари
    // їдять щодня, а косяк — найлегша їжа (це не «напад» на сильного звіра, тож мозок тут не питаємо)
    const school = ph.habitat === 'water' && S.prey && S.prey.d2 < 1 && S.prey.b.ph.herdSize >= 5 && S.prey.b.g.mass <= g.mass * 0.05 && a.energy < ph.maxEnergy;
    // Голодний справжній хижак (рись, вовк, росомаха) нападає на здобич поруч завжди — це інстинкт, а не рішення
    const hungryHunter = S.hungry && ph.meatEff >= 0.6 && S.prey && S.prey.d2 < 2.25;
    if (!torpid && (out[O.attack] > 0 || school || hungryHunter) && S.prey && S.prey.d2 < 2.25) {
      const b = S.prey.b;
      const speedRatio = clamp(ph.kmPerDay / (b.ph.kmPerDay + 1), 0.3, 2);
      // гурт захищає своїх: скільки ще крапок цього виду в клітинці жертви
      const bc = cellIndex(world, b.x, b.y);
      const groupDefense = 0.12 * b.g.social * Math.max(0, (G.cellCount.get(bc * MAX_SPECIES + b.species) || 1) - 1);
      const chance = (b.alert > 0 ? 0.6 : 1) * 0.25 * speedRatio * (1 - 0.7 * b.g.spines) * (1 + 0.5 * g.tools) * (1 + 0.15 * (S.allies + packOf(a))) / (1 + groupDefense);
      if (rng() < chance && b.alive) {
        // Хижак ловить із гурту стільки тварин, скільки може з'їсти (сова — кілька мишей, а не 200 разом;
        // зграя собак — одну-дві імпали зі стада). Решта гурту живе далі, лише слабшає й лякається.
        const per = b.g.mass * 0.15 * ph.meatEff + Math.max(0, b.energy) * 0.5 / b.ph.herdSize;   // їжі з однієї тварини
        // зграя (гієнові собаки, social ≥ 0.9) ділить здобич: їдять усі свої поруч, тож і ловлять на всіх
        const mates = [];
        if (g.social >= 0.9 && ph.meatEff >= 0.6) forNear(world, G, a, 1.5, (m) => { if (m !== a && m.species === a.species && m.alive && mates.length < 5) mates.push(m); }, 20);
        let want = Math.max(ph.metab, ph.maxEnergy - a.energy);
        for (const m of mates) want += Math.max(0, m.ph.maxEnergy - m.energy);
        const nKill = Math.min(b.ph.herdSize, Math.max(1, Math.ceil(want / per)));
        const gain = per * nKill, whole = nKill >= b.ph.herdSize - 0.5;
        if (whole) { b.alive = false; b.cause = 'з\'їдена'; b.eaten = true; }
        else {
          b.energy -= b.ph.maxEnergy * nKill / b.ph.herdSize; b.alert = 3; b.pain = 1;
          if (b.energy <= 0) { b.alive = false; b.cause = 'з\'їдена'; b.eaten = true; }
        }
        { const A = world.species[a.species], Bs = world.species[b.species];   // енциклопедія: хто кого їсть
          A.eats[b.species] = (A.eats[b.species] || 0) + 1; Bs.eatenBy[a.species] = (Bs.eatenBy[a.species] || 0) + 1;
          A.diet.prey = (A.diet.prey || 0) + gain; }
        { let left = gain;   // спершу мисливець, потім зграя — порівну, поки є
          const mine = Math.min(left, Math.max(0, ph.maxEnergy - a.energy) || ph.metab); a.energy = Math.min(ph.maxEnergy, a.energy + mine); left -= mine;
          for (const m of mates) { if (left <= 0) break; const t = Math.min(left, Math.max(0, m.ph.maxEnergy - m.energy)); m.energy += t; left -= t; } }
        if (b.g.poison > 0.05) { a.energy -= ph.maxEnergy * b.g.poison * 0.8; a.pain = 1; }      // отрута
        learnTaste(world, a, b, true, per * b.ph.herdSize, b.g.poison > 0.15);
        ate = true; label = 'їсть здобич';
      } else { b.alert = 3; b.pain = 1; if (!label) label = 'полює (промах)'; learnTaste(world, a, b, false, 0, false); }
      cost += ph.metab * 0.3;
    }
    // Парування: самка поруч із парою і мозок «за»
    // Дрібні теплокровні (миші, білки, зайці — до 5 кг) розмножуються лише в теплу пору: у природі з березня по жовтень,
    // а восени перестають (інакше малята народжуються якраз тоді, коли зелень відмирає, і весь гурт гине з голоду)
    const offSeason = g.mass < 5 && warm >= 0.5 && ph.habitat !== 'water' && S.T < 12;
    if (out[O.court] > 0 && !offSeason && S.mate && S.mate.d2 < 1 && S.adult && a.sex === 'F' && !a.pregnant && a.energy > ph.maxEnergy * 0.5) {
      a.pregnant = { dad: S.mate.b, dadG: S.mate.b.g, dadW: S.mate.b.G, dadH: S.mate.b.H, left: Math.round(ph.gestation) };
      label = 'парується';
    }
    // Крапка-гурт із десятків тварин (миші, полівки, мурахи) або зграя (гієнові собаки) — це вже ціла родина: самці й самиці є всередині,
    // тож якщо іншого гурту поруч немає, гурт розмножується сам (не мусить шукати чужу крапку за сотні кілометрів)
    else if (!a.pregnant && !S.mate && (ph.herdSize >= 10 || (ph.herdSize >= 4 && g.social >= 0.8)) && !offSeason && S.adult && a.sex === 'F' && a.energy > ph.maxEnergy * 0.6 && rng() < 0.03) {
      a.pregnant = { dad: null, dadG: g, dadW: a.G, dadH: a.H, left: Math.round(ph.gestation) };
      label = 'гурт плодиться';
    }
    // Малятко біля мами — мама підгодовує (це тіло, а не рішення)
    if (S.withMom) {
      const mdx = wdx(world, S.mom.x - a.x), mdy = S.mom.y - a.y;
      if (mdx * mdx + mdy * mdy < 1 && a.energy < ph.maxEnergy * 0.6 && S.mom.energy > S.mom.ph.maxEnergy * 0.3) {
        const give = Math.min(ph.metab * 1.5, S.mom.energy * 0.05);
        S.mom.energy -= give; a.energy += give * 0.9;
      }
    }
    if (!fled && !ate && !torpid) eatHere(world, a);   // пасеться на ходу
    if (frac <= 0.08 || !moved) cost *= 0.85;   // відпочинок дешевший
    if (torpid) label = 'зимує (заціпеніла від холоду)';
    if (!label) label = fled ? 'тікає від хижака' : moved ? LABEL[best] || 'йде' : a.pregnant ? 'чекає малят' : S.vHere > S.need * 0.3 ? 'пасеться / їсть' : 'відпочиває';
    a.action = label;
    if (a.mem) { a.mem[0] = out[O.mem0]; a.mem[1] = out[O.mem1]; }

    // Вагітність і народження
    if (a.pregnant) {
      cost += ph.metab * 0.3;
      if (--a.pregnant.left <= 0) giveBirth(world, a, G);
    }

    // Витрати: рух, холод/спека
    cost += moved * ph.metab * 1.5;
    const T = S.T;
    // у холоднокровних витрати залежать від тепла: у теплі вищі, в холоді нижчі
    if (warm < 1) cost *= warm + (1 - warm) * clamp((T + 5) / 25, 0.2, 1.4) / 0.85;
    if (torpid) cost = ph.metab * (g.body === 'insect' || g.body === 'snail' ? 0.02 : 0.05);   // у сплячці майже не витрачає енергії (комахи — у діапаузі — ще менше)
    // Дрібні теплокровні (миші, полівки, до 100 г) у мороз сидять у гнізді під снігом, гріються купкою
    // й на ніч впадають в оціпеніння — витрачають удвічі менше (так справжні миші переживають зиму).
    if (!torpid && warm >= 0.5 && g.mass < 0.1 && T < 0 && ph.habitat === 'land') cost *= 0.5;
    // Запаси на зиму: лісові миші, полівки, білки, щури восени зносять насіння й жолуді в нори, а в холод (до +8°)
    // живуть з них — шукати їжу треба менше (витрати −40%)
    else if (!torpid && warm >= 0.5 && g.mass < 1 && T < 8 && plantEffOf(ph) >= 0.3 && ph.habitat === 'land' && g.body === 'quad') cost *= 0.6;
    // ...а коли голодно (восени зелень відмирає), миші й полівки щодня на кілька годин впадають в оціпеніння —
    // так справжні лісові миші переживають неврожай (витрачають удвічі менше)
    else if (!torpid && warm >= 0.5 && g.mass < 0.1 && T < 15 && a.energy < ph.maxEnergy * 0.4 && ph.habitat === 'land') cost *= 0.5;
    const coldLimit = torpid ? g.tMin - 12 : g.tMin;
    if (T < coldLimit) { cost += ph.metab * 0.06 * (coldLimit - T); a.cold = true; } else a.cold = false;
    if (T > g.tMax) cost += ph.metab * 0.08 * (T - g.tMax);
    a.energy -= cost;

    // НАВЧАННЯ: день вдався краще за звичайний — підсилити те, що мозок «спробував»
    if (learnDay) {
      const r = (a.energy - e0) / ph.metab - 3 * (a.pain || 0) - 2 * (inp[I.cold] + inp[I.heat]);
      a.rAvg = a.rAvg == null ? r : a.rAvg * 0.95 + r * 0.05;
      if (a.W === a.G) a.W = Float32Array.from(a.G);      // власна копія — вивчене не псує спадкове
      Brain.learn(a.W, a.H, hid, noise, r - a.rAvg, 0.01 + 0.03 * g.learning);
    }

    // раз на місяць (кожна тварина — у свій день): нові звички, переймання, забування
    if (!torpid && (a.id + world.tick) % 30 === 0) cultureMonth(world, a, G, S);

    if (a.energy <= 0) { a.alive = false; a.cause = T < coldLimit - 3 ? 'холод' : T > g.tMax + 3 ? 'спека' : 'голод'; }
    else if (a.age >= g.lifespan) { a.alive = false; a.cause = 'старість'; }
  }

  // Розселення молоді: у повільних дрібних звірів (миші, щури, равлики…) крапка — це гурт, і новий гурт
  // відходить шукати свою ділянку за кілька клітинок (як підрослі мишенята), а не лишається на об'їденому місці.
  // Пробує кілька місць і обирає, де найбільше їжі й найменше своїх.
  function disperse(world, mom, G) {
    const ph = mom.ph;
    if (ph.herdSize < 1.5 || ph.kmPerDay > 120) return null;   // великі звірі й швидкі розходяться самі
    const R = clamp(3.5 - ph.kmPerDay / 40, 1, 3.5), rng = world.rng;
    let best = null, bv = -Infinity;
    for (let k = 0; k < 6; k++) {
      const ang = rng() * Math.PI * 2, r = R * (0.4 + 0.6 * rng());
      const x = ((mom.x + Math.cos(ang) * r) % world.W + world.W) % world.W, y = mom.y + Math.sin(ang) * r;
      if (y < 0 || y >= world.H) continue;
      const i = cellIndex(world, x, y);
      if (!canStand(world, mom, i)) continue;
      const v = foodValueAt(world, mom, i) / (1 + (G.cellCount.get(i * MAX_SPECIES + mom.species) || 0));
      if (v > bv) { bv = v; best = { x, y, v }; }
    }
    return best;
  }

  function giveBirth(world, mom, G) {
    const p = mom.pregnant; mom.pregnant = null;
    const ci = cellIndex(world, mom.x, mom.y);
    if ((G.cellCount.get(ci * MAX_SPECIES + mom.species) || 0) >= world.simCfg.crowdLimit || (mom.ph.habitat === 'water' ? G.nWater >= world.simCfg.maxWater : G.nDry >= world.simCfg.maxLand) || (G.spCount[mom.species] || 0) >= world.simCfg.maxPerSpecies) {
      mom.action = 'малята не вижили (тісно)'; return;
    }
    // Крапка — це гурт: у великих гуртах і колоніях «народження» — це відділення нового гурту,
    // тому нових крапок менше, ніж малят (мураха з 20 яйцями не дає 20 нових мурашників)
    let n = Math.max(1, Math.round(mom.g.litter * (0.6 + world.rng() * 0.8) / Math.pow(Math.max(1, mom.ph.herdSize), 0.3)));
    // гурти дрібних звірів: якщо навколо голо (їжі менше ніж на ~10 днів), новий гурт не вижив би — у голодний рік малят мало
    const herd = mom.ph.herdSize >= 1.5 && mom.ph.kmPerDay <= 120;
    if (herd) {
      const probe = disperse(world, mom, G), here = foodValueAt(world, mom, ci);
      if (Math.max(probe ? probe.v : 0, here / (1 + (G.cellCount.get(ci * MAX_SPECIES + mom.species) || 0))) < mom.ph.metab * 10) {
        mom.action = 'малята не вижили (голодно)'; mom.energy -= mom.ph.metab * 2; return;
      }
    }
    const share = Math.min(mom.energy * 0.4, mom.ph.maxEnergy * 0.5);
    mom.energy -= share;
    // Нова крапка — це гурт мальків, що вже вижив. Якщо маминого запасу не вистачає, щоб кожен гурт мав хоч ~15% «шлунка»,
    // зайві малята гинуть одразу (як ікра й мальки щуки — 99% з них не доростають), а не з'являються на мапі, щоб за тиждень
    // померти з голоду (через це на початку здавалося, що тварини масово вимирають)
    const nMax = Math.max(1, Math.floor(share / (mom.ph.maxEnergy * 0.15)));
    if (n > nMax) { (world.babyLoss || (world.babyLoss = {}))[mom.species] = ((world.babyLoss[mom.species]) || 0) + n - nMax; n = nMax; }
    for (let k = 0; k < n; k++) {
      const rate = Math.min(0.6, Genome.MUTATION_RATE * world.simCfg.evolutionSpeed);
      const cg = Genome.mix(mom.g, p.dadG, world.rng, rate);
      const cw = mom.G && p.dadW ? Brain.mix(mom.G, mom.H, p.dadW, p.dadH, Brain.hiddenOf(cg), world.rng, rate) : null;
      const spot = disperse(world, mom, G);
      const child = spawn(world, mom.species, cg, spot ? spot.x : mom.x, spot ? spot.y : mom.y, mom, p.dad, cw);
      if (spot) child.momRef = null;   // новий гурт живе сам, до мами не повертається
      child.energy = Math.min(child.ph.maxEnergy * 0.8, share / n);
      mom.children++; if (p.dad) p.dad.children++;
      (mom.kids || (mom.kids = [])).push(child.id); if (p.dad) (p.dad.kids || (p.dad.kids = [])).push(child.id);
    }
    mom.action = `народила ${n}`;
  }

  // ---------- Один день світу ----------
  function step(world) {
    World.stepTerrain(world);
    if (world.flora) {
      if (world.tick % 5 === 0) {   // де зараз джмелі (і їхні нащадки) — там запилюються квіти
        const spots = [];
        for (const a of world.agents) if (a.alive && world.species[a.species].key === 'bumblebee') spots.push(cellIndex(world, a.x, a.y));
        Plants.setBees(world, spots);
      }
      Plants.step(world, world.simCfg.evolutionSpeed);
    }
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
    if (world.flora) {
      Plants.census(world);
      if (!world.events) world.events = [];
      world.events.push(...world.flora.events); world.flora.events.length = 0;
    }
    const by = world.species.map(() => []);
    for (const a of world.agents) if (a.alive) by[a.species].push(a);
    cultureCensus(world, by);
    const nOld = world.species.length;
    for (let id = 0; id < nOld; id++) {
      const sp = world.species[id], list = by[id];
      sp.count = list.length; sp.peak = Math.max(sp.peak, list.length);
      if (!list.length) continue;
      sp.mean = meanGenome(list);
      sp.range = rangeOf(world, list.map((a) => cellIndex(world, a.x, a.y)));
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
      const ns = addSpecies(world, { parentMean: gOld, salt: sp.salt, key: sp.key, name, base: sp.base, fem: sp.fem, color: shiftColor(sp.color, rng),
        body: sp.body, parent: sp.id, founder: gNew, why: Genome.mainDifference(gNew, gOld), herdMass: sp.herdMass, herdKg: sp.herdKg, group: sp.group, groupName: sp.groupName });
      for (const a of go) a.species = ns.id;
      ns.count = ns.peak = go.length; ns.mean = gNew;
      ns.range = rangeOf(world, go.map((a) => cellIndex(world, a.x, a.y)));
      sp.range = rangeOf(world, stay.map((a) => cellIndex(world, a.x, a.y)));
      sp.count = stay.length; sp.mean = gOld;
      if (!world.events) world.events = [];
      world.events.push({ tick: world.tick, type: 'новий вид', species: ns.id, parent: sp.id, size: go.length, distance: +sep.toFixed(3) });
    }
  }

  // Скільки тварин кожного виду знають кожну звичку; звичка, яку всі забули, — подія в літописі
  function cultureCensus(world, by) {
    for (let id = 0; id < world.species.length; id++) {
      const sp = world.species[id], list = by[id];
      const cnt = new Array(SKILLS.length).fill(0);
      for (const a of list) if (a.skills) for (let n = 0; n < SKILLS.length; n++) if (a.skills & (1 << n)) cnt[n]++;
      for (let n = 0; n < SKILLS.length; n++) {
        const k = SKILLS[n].key;
        let e = sp.culture && sp.culture[k];
        if (!e && !cnt[n]) continue;
        // новий вид успадкував звичку від предка разом із тваринами, що відділились
        if (!e) e = (sp.culture || (sp.culture = {}))[k] = { first: world.tick, how: 'від предка', now: 0, peak: 0, invented: 0, copied: 0, fromMom: 0, lost: 0 };
        if (e.now > 0 && cnt[n] === 0 && list.length) {
          if (!world.events) world.events = [];
          world.events.push({ tick: world.tick, type: 'звичка зникла', species: id, skill: k });
        }
        e.now = cnt[n]; e.peak = Math.max(e.peak, cnt[n]); e.share = list.length ? cnt[n] / list.length : 0;
      }
    }
  }

  // Де живе вид: скільки клітинок, у яких смугах, суша/вода, і зразок місць (щоб показати на карті навіть після вимирання)
  function rangeOf(world, cells) {
    const set = new Set(cells), bands = {}, sample = [];
    let water = 0;
    for (const i of set) {
      const b = World.bandName(((i % world.W) + 0.5) / world.W); bands[b] = (bands[b] || 0) + 1;
      if (!world.land[i]) water++;
      if (sample.length < 400) sample.push(i);
    }
    return { cells: set.size, bands, water: set.size ? water / set.size : 0, sample, tick: world.tick };
  }

  function counts(world) {
    const by = world.species.map(() => 0);
    for (const a of world.agents) if (a.alive) by[a.species]++;
    return by;
  }
  function record(world) {
    const s = World.terrainStats(world);
    let herb = 0, omni = 0, pred = 0;
    for (const a of world.agents) if (a.alive) { if (a.g.diet < 0.35) herb++; else if (a.g.diet < 0.7) omni++; else pred++; }
    const flora = world.flora ? Array.from(Plants.quickCounts(world)) : null;
    const pop = counts(world);
    world.history.push({ tick: world.tick, pop, plants: s.plants, insects: s.insects, plankton: s.plankton, flora,
      herb, omni, pred, nAnimalSp: pop.filter((c) => c > 0).length, nPlantSp: flora ? flora.filter((c) => c > 0).length : 0 });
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

  // Експорт істоти для Minecraft — sim/export.js (етап 7), формат evolution1-creature/1
  const exportCreature = (world, a) => Export.exportCreature(world, a);
  const exportGroup = (world, speciesId, n) => Export.exportGroup(world, speciesId, n);

  const Sim = { Plants, createWorld, step, counts, census, shiftColor, Brain, archetype, dateOf: World.dateOf, cellIndex, bandName: World.bandName, migrantStats, SKILLS, isPrey, exportCreature, exportGroup, Export, DEFAULTS };
  if (isNode) module.exports = Sim; else root.Sim = Sim;
})(typeof self !== 'undefined' ? self : this);
