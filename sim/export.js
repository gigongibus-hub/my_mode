// «Еволюція-1» — експорт істот для Minecraft (етап 7). Мод HungryCow тут НЕ змінюється: це лише формат файлу.
// Повний опис: docs/export_format.md. Схема: docs/evolution1-creature.schema.json. Перевірка файлу: node tools/check_export.js файл.json
//
// Файл описує ОДНУ ОСОБИНУ (у симуляторі крапка — це гурт, а в Minecraft моб — одна тварина).
// У ньому все, щоб мод створив моба з тими самими рисами й тим самим мозком і щоб його діти мутували за тими самими правилами:
//   геном + опис генів (межі, як мутують) · тіло в одиницях симулятора · підказки для Minecraft · мозок (природжений і вивчений)
//   · правила спадковості · контрольні приклади для мозку (selfTest), щоб мод перевірив, що рахує так само.
(function (root) {
  'use strict';
  const isNode = typeof module !== 'undefined' && module.exports;
  const Genome = isNode ? require('./genome.js') : root.Genome;
  const Brain = isNode ? require('./brain.js') : root.Brain;

  const CREATURE_FORMAT = 'evolution1-creature/1';
  const GROUP_FORMAT = 'evolution1-group/1';
  const SENSES_FORMAT = 'evolution1-senses/1';   // значення чуттів і рішень (docs/export_format.md, розділ «Чуття»)
  const clamp = (v, lo, hi) => (v < lo ? lo : v > hi ? hi : v);
  const r4 = (x) => Math.round(x * 10000) / 10000;

  // Базові моделі в моді (план Fij: чотириногий, двоногий, птах, риба) + варіант для особливих тіл
  const MODEL = {
    quad: ['quadruped', null], biped: ['biped', null], bird: ['bird', null], fish: ['fish', null],
    swimmer: ['fish', 'swimmer'], octopus: ['fish', 'octopus'], insect: ['quadruped', 'insect'],
    snail: ['quadruped', 'snail'], snake: ['quadruped', 'snake'],
  };

  // Підказки для Minecraft (мод може рахувати по-своєму — формули в docs/export_format.md)
  const MC = {
    refMassKg: 600,          // корова Minecraft ≈ 600 кг → розмір 1.0
    blocksPerCell: 8,        // 1 клітинка симулятора (≈333 км) у чуттях = 8 блоків
    simDaysPerMcDay: 30,     // 1 день Minecraft (24000 тіків, 20 хв) = 30 днів симулятора (місяць); мод може змінити
    ticksPerDay: 24000,
  };
  // Комахи, що літають (у симуляторі це не окремий ген, а властивість виду)
  const FLYING_INSECTS = ['bumblebee', 'ladybug', 'dragonfly', 'stagbeetle'];
  function minecraftHints(g, ph, key) {
    const m = g.mass, size = Math.cbrt(m / MC.refMassKg);
    const [model, variant] = MODEL[g.body] || ['quadruped', null];
    const days = (d) => Math.round(d / MC.simDaysPerMcDay * MC.ticksPerDay);
    return {
      model, modelVariant: variant,
      scale: r4(clamp(size, 0.1, 4)),                          // розмір моделі (1 = як корова)
      legLength: r4(g.legs),                                   // довжина ніг ×
      upright: r4(g.upright),                                  // 0 — на чотирьох, 1 — рівно на двох
      maxHealth: Math.round(clamp(2 + 12 * Math.pow(m / MC.refMassKg, 0.3) * (1 + 0.5 * g.spines), 1, 100)),
      armor: r4(clamp(10 * g.spines, 0, 20)),
      attackDamage: r4(clamp(1 + 4 * ph.meatEff * Math.cbrt(m / 60), 0, 20)),
      movementSpeed: r4(clamp(0.25 * Math.pow(ph.kmPerDay / 30, 0.4), 0.05, 0.45)),   // атрибут generic.movement_speed
      followRangeBlocks: Math.round(clamp(ph.sight * MC.blocksPerCell, 6, 64)),
      canFly: g.body === 'bird' || FLYING_INSECTS.includes(key), livesInWater: ph.habitat === 'water', breathesAir: g.body !== 'fish' && g.body !== 'octopus',
      eatsPlants: ph.plantEff > 0.2, eatsMeat: ph.meatEff > 0.2,
      poisonOnHitSeconds: g.poison > 0.3 ? Math.round(g.poison * 10) : 0,
      // °C ↔ температура біому Minecraft: °C ≈ 25 · biomeTemp − 5
      biomeTempMin: r4((g.tMin + 5) / 25), biomeTempMax: r4((g.tMax + 5) / 25),
      adultAgeTicks: days(ph.adultAge), pregnancyTicks: days(ph.gestation), lifespanTicks: days(g.lifespan),
      babiesPerBirth: Math.max(1, Math.round(g.litter)),
    };
  }

  // Контрольні приклади: кілька наборів чуттів і що мозок на них відповідає (мод має отримати те саме до ±0.0005)
  function selfTest(W, H) {
    const cases = [
      { name: 'ситий, спокійно', set: { bias: 1, energy: 0.9, adult: 1, kin: 0.4, foodHere: 0.8 } },
      { name: 'голодний, їжі мало', set: { bias: 1, energy: 0.3, hungry: 1, adult: 1, foodHere: 0.05, foodSmell: 1 } },
      { name: 'хижак впритул', set: { bias: 1, energy: 0.7, adult: 1, danger: 1, pain: 0.5, alert: 1, kin: 0.2 } },
      { name: 'здобич поруч', set: { bias: 1, energy: 0.5, hungry: 1, adult: 1, prey: 0.9, preyReach: 1 } },
      { name: 'пара поруч, самка', set: { bias: 1, energy: 0.8, adult: 1, female: 1, mate: 0.9, mateReach: 1 } },
      { name: 'малятко біля мами, холодно', set: { bias: 1, energy: 0.6, withMom: 1, cold: 0.6, mem0: 0.3, mem1: -0.2 } },
    ];
    const hid = new Float32Array(H), out = new Float32Array(Brain.NOUT);
    return cases.map((c) => {
      const inp = new Float32Array(Brain.NIN);
      for (const [k, v] of Object.entries(c.set)) inp[Brain.IN[k]] = v;
      // рахуємо в подвійній точності з ваг, округлених так само, як у файлі
      Brain.think(W, H, inp, hid, out);
      return { name: c.name, inputs: Array.from(inp, r4), outputs: Array.from(out, r4) };
    });
  }

  function lineageOf(world, sp) {
    const names = [];
    for (let s = sp; s; s = s.parent !== null && s.parent !== undefined ? world.species[s.parent] : null) names.unshift(s.name);
    return names;
  }

  function exportCreature(world, a, opts) {
    opts = opts || {};
    const sp = world.species[a.species], g = a.g, ph = a.ph;
    const root = world.species.find((s) => s.key === sp.key && s.parent === null) || sp;
    const W = a.W ? Float64Array.from(a.W, r4) : null, G = a.G ? Float64Array.from(a.G, r4) : null;
    const d = world.tick != null ? { year: Math.floor(world.tick / 360) + 1, day: (world.tick % 360) + 1 } : null;
    const rate = Genome.MUTATION_RATE;
    return {
      format: CREATURE_FORMAT,
      exportedAt: opts.now || new Date().toISOString(),
      source: { simulator: 'Еволюція-1', planet: 'Садочок', worldSeed: world.simCfg && world.simCfg.seed != null ? world.simCfg.seed : null,
        tick: world.tick, date: d, evolutionSpeed: world.simCfg ? world.simCfg.evolutionSpeed : null },
      id: a.id, sex: a.sex === 'F' ? 'female' : 'male', ageDays: a.age, adult: a.age >= ph.adultAge,
      energy: r4(clamp(a.energy / ph.maxEnergy, 0, 1)), pregnant: !!a.pregnant,
      family: { mother: a.mom || null, father: a.dad || null, children: a.children || 0 },
      species: {
        name: sp.name, startedAs: root.name, key: sp.key, group: sp.group || null, groupName: sp.groupName || null,
        color: sp.color, bornTick: sp.born, lineage: lineageOf(world, sp), whyNew: sp.parent !== null ? sp.why : null,
      },
      genome: Object.assign({ format: Genome.GENOME_FORMAT, body: g.body }, Object.fromEntries(Genome.GENES.map((x) => [x.key, r4(g[x.key])]))),
      genes: Genome.GENES.map((x) => ({ key: x.key, name: x.name, unit: x.unit || '', min: x.min, max: x.max, log: !!x.log, human: !!x.human })),
      body: {   // тіло, як його рахує симулятор (одиниці симулятора)
        habitat: ph.habitat, kmPerDay: r4(ph.kmPerDay), sightCells: r4(ph.sight), foodPerDay: r4(ph.metab), energyReserveDays: r4(ph.maxEnergy / ph.metab),
        adultAgeDays: r4(ph.adultAge), gestationDays: r4(ph.gestation), plantDigestion: r4(ph.plantEff), meatDigestion: r4(ph.meatEff),
        herdInSimulator: r4(ph.herdSize),
      },
      // культура: звички, яких істота навчилась (від мами, від сусідів або вигадала сама). Це не гени:
      // мод передає їх малятам з імовірністю 0.3 + 0.6 × learning (див. export_format.md)
      culture: (world.skillKeys || []).filter((k, n) => a.skills & (1 << n)),
      minecraft: minecraftHints(g, ph, sp.key),
      brain: a.G ? {
        format: Brain.BRAIN_FORMAT, senses: SENSES_FORMAT, hidden: a.H,
        inputs: Brain.INPUTS.map((x) => x[0]), outputs: Brain.OUTPUTS.map((x) => x[0]),
        inherited: Array.from(G),                                  // природжене: передається дітям
        learned: a.W !== a.G ? Array.from(W) : null,               // усе, чого навчилась за життя (null — ще нічого)
        memory: a.mem ? a.mem.map(r4) : [0, 0],
        learning: { exploreNoise: Brain.NOISE, rate: r4(0.01 + 0.03 * g.learning), dayChance: r4(Math.min(1, 4 * g.learning)) },
        selfTest: selfTest(W || G, a.H),
      } : null,
      heredity: {   // як мод має робити дітей, щоб вони мутували так само, як у симуляторі
        geneFromMother: 0.35, geneFromFather: 0.35, geneBlend: 0.30,
        mutationRate: rate, mutationSize: 0.05, logRangeCap: 4, recommendedEvolutionSpeed: 1,
        brainWeightMutationShare: 0.05, brainNewLink: 0.5, brainCutLink: 0.06, brainNewLinkSigma: 0.3, brainChangeSigma: 0.25,
      },
    };
  }

  // Гурт для Minecraft: кілька дорослих особин виду (порівну самок і самців), щоб вони могли розмножуватися
  function exportGroup(world, speciesId, n) {
    n = n || 6;
    const all = world.agents.filter((a) => a.alive && a.species === speciesId);
    const pick = (sex) => all.filter((a) => a.sex === sex).sort((p, q) => (q.age >= q.ph.adultAge) - (p.age >= p.ph.adultAge) || q.energy / q.ph.maxEnergy - p.energy / p.ph.maxEnergy);
    const F = pick('F'), M = pick('M'), out = [];
    for (let k = 0; out.length < n && (k < F.length || k < M.length); k++) { if (F[k]) out.push(F[k]); if (out.length < n && M[k]) out.push(M[k]); }
    const now = new Date().toISOString();
    return { format: GROUP_FORMAT, exportedAt: now, species: world.species[speciesId].name, creatures: out.map((a) => exportCreature(world, a, { now })) };
  }

  // ---------- Перевірка файлу (те саме має вміти мод) ----------
  function validate(c) {
    const err = [];
    const need = (cond, msg) => { if (!cond) err.push(msg); };
    need(c && c.format === CREATURE_FORMAT, `format має бути ${CREATURE_FORMAT}`);
    if (!c || !c.genome) { err.push('немає genome'); return err; }
    need(Genome.BODIES[c.genome.body], `невідоме тіло ${c.genome.body}`);
    for (const d of Genome.GENES) {
      const v = c.genome[d.key];
      need(typeof v === 'number' && isFinite(v), `ген ${d.key}: немає числа`);
      if (typeof v === 'number') need(v >= d.min - 1e-6 && v <= d.max + 1e-6, `ген ${d.key}=${v} поза межами ${d.min}…${d.max}`);
    }
    need(c.sex === 'female' || c.sex === 'male', 'sex: female або male');
    const KNOWN = ['nuts', 'termites', 'fishing', 'together', 'herding', 'clay'];
    need(c.culture == null || (Array.isArray(c.culture) && c.culture.every((k) => KNOWN.includes(k))), 'culture: масив відомих звичок (' + KNOWN.join(', ') + ')');
    const b = c.brain;
    if (b) {
      need(b.format === Brain.BRAIN_FORMAT, `brain.format має бути ${Brain.BRAIN_FORMAT}`);
      need(JSON.stringify(b.inputs) === JSON.stringify(Brain.INPUTS.map((x) => x[0])), 'brain.inputs: інший набір чуттів');
      need(JSON.stringify(b.outputs) === JSON.stringify(Brain.OUTPUTS.map((x) => x[0])), 'brain.outputs: інший набір рішень');
      need(b.hidden === Brain.hiddenOf(c.genome), `brain.hidden=${b.hidden}, а за геном brain має бути ${Brain.hiddenOf(c.genome)}`);
      const L = Brain.size(b.hidden);
      need(Array.isArray(b.inherited) && b.inherited.length === L, `brain.inherited: має бути ${L} ваг`);
      need(b.learned === null || (Array.isArray(b.learned) && b.learned.length === L), `brain.learned: null або ${L} ваг`);
      if (Array.isArray(b.selfTest) && err.length === 0) {
        const W = Float64Array.from(b.learned || b.inherited), hid = new Float64Array(b.hidden), out = new Float64Array(Brain.NOUT);
        for (const t of b.selfTest) {
          Brain.think(W, b.hidden, t.inputs, hid, out);
          const worst = Math.max(...Array.from(out, (v, k) => Math.abs(v - t.outputs[k])));
          need(worst < 5e-4, `selfTest «${t.name}»: розбіжність ${worst.toFixed(5)}`);
        }
      }
    }
    return err;
  }

  const Export = { CREATURE_FORMAT, GROUP_FORMAT, SENSES_FORMAT, MC, MODEL, exportCreature, exportGroup, validate, minecraftHints };
  if (isNode) module.exports = Export; else root.Export = Export;
})(typeof self !== 'undefined' ? self : this);
