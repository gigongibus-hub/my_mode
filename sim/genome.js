// «Еволюція-1» — геном істоти. Цей формат спільний для симулятора й (згодом) мода HungryCow.
// Геном — це набір чисел (генів) + тип тіла. Із генома обчислюється тіло: швидкість, апетит, зір тощо.
// Кожна риса має ціну: швидший = голодніший, більший = потребує більше їжі, більший мозок = більше енергії.
(function (root) {
  'use strict';
  const GENOME_FORMAT = 'evolution1-genome/1';

  // log: true — ген змінюється «в рази» (маса, тривалість життя), а не «на стільки-то».
  const GENES = [
    { key: 'mass',      name: 'Розмір (маса)',             unit: 'кг',  min: 0.005, max: 8000, log: true },
    { key: 'speed',     name: 'М\'язи (швидкість)',         unit: '',    min: 0, max: 1 },
    { key: 'legs',      name: 'Довжина ніг',               unit: '×',   min: 0.2, max: 2 },
    { key: 'vision',    name: 'Зір',                       unit: '',    min: 0, max: 1 },
    { key: 'diet',      name: 'Раціон (0 рослини … 1 м\'ясо)', unit: '', min: 0, max: 1 },
    { key: 'tMin',      name: 'Витримує холод до',         unit: '°C',  min: -60, max: 30 },
    { key: 'tMax',      name: 'Витримує спеку до',         unit: '°C',  min: 0, max: 60 },
    { key: 'spines',    name: 'Шипи / панцир',             unit: '',    min: 0, max: 1 },
    { key: 'poison',    name: 'Отрута',                    unit: '',    min: 0, max: 1 },
    { key: 'social',    name: 'Життя в групі',             unit: '',    min: 0, max: 1 },
    { key: 'lifespan',  name: 'Тривалість життя',          unit: 'дн.', min: 60, max: 40000, log: true },
    { key: 'gestation', name: 'Вагітність',                unit: 'дн.', min: 5, max: 700, log: true },
    { key: 'litter',    name: 'Дітей за раз',              unit: '',    min: 1, max: 20, log: true },
    { key: 'brain',     name: 'Розмір мозку',              unit: 'нейронів', min: 8, max: 300, log: true },
    // П'ять «людських» рис
    { key: 'upright',   name: 'Прямоходіння',              unit: '',    min: 0, max: 1, human: true },
    { key: 'dexterity', name: 'Спритність рук',            unit: '',    min: 0, max: 1, human: true },
    { key: 'tools',     name: 'Користування інструментами', unit: '',  min: 0, max: 1, human: true },
    { key: 'language',  name: 'Мова / спілкування',        unit: '',    min: 0, max: 1, human: true },
    { key: 'childhood', name: 'Довжина дитинства',         unit: 'дн.', min: 3, max: 6000, log: true, human: true },
  ];
  const BODIES = {
    quad:  { name: 'чотириногий', habitat: 'land' },
    biped: { name: 'двоногий',    habitat: 'land' },
    bird:  { name: 'птах',        habitat: 'air' },
    fish:  { name: 'риба',        habitat: 'water' },
  };
  const GENE = Object.fromEntries(GENES.map((g) => [g.key, g]));
  const clamp = (v, lo, hi) => (v < lo ? lo : v > hi ? hi : v);

  function normalize(g) {
    for (const d of GENES) g[d.key] = clamp(g[d.key], d.min, d.max);
    if (g.tMax < g.tMin + 5) g.tMax = g.tMin + 5;
    return g;
  }

  // Дитина отримує кожен ген від мами, від тата або щось посередині.
  // (Мутації — нові випадкові зміни — додаються на етапі 3.)
  function mix(mom, dad, rng) {
    const child = { body: mom.body };
    for (const d of GENES) {
      const a = mom[d.key], b = dad[d.key], r = rng();
      let v;
      if (r < 0.35) v = a; else if (r < 0.7) v = b;
      else {
        const t = rng();
        v = d.log ? Math.exp(Math.log(a) + (Math.log(b) - Math.log(a)) * t) : a + (b - a) * t;
      }
      child[d.key] = v;
    }
    return normalize(child);
  }

  // ---------- Тіло з генома ----------
  // Одиниця енергії — «порція їжі». Середня травоїдна 40 кг з'їдає ~0,3 порції на день.
  const CELL_KM = 100000 / 300;
  function phenotype(g) {
    const m = g.mass;
    const brainCost = g.brain / 100;
    const tolerance = Math.max(0, (g.tMax - g.tMin) - 35) * 0.01;   // широкий діапазон температур коштує
    const defense = 0.25 * g.spines + 0.2 * g.poison;
    const human = 0.1 * g.dexterity + 0.15 * g.tools + 0.1 * g.language;
    const metab = 0.02 * Math.pow(m, 0.75) * (1 + 0.6 * g.speed + 0.35 * brainCost + tolerance + defense + human);
    const body = BODIES[g.body];
    let km = 30 * Math.pow(m / 30, 0.12) * (0.4 + 1.2 * g.speed) * (0.6 + 0.4 * g.legs);
    if (g.body === 'biped') km *= 0.9 + 0.2 * g.upright;
    if (g.body === 'bird') km *= 3;
    if (g.spines > 0.5) km *= 1.15 - 0.3 * g.spines;              // важкий панцир сповільнює
    const reserveDays = 12 + 50 * clamp((Math.log10(m) + 2) / 6, 0, 1);   // скільки днів може голодувати
    return {
      metab,                                                     // порцій на день
      kmPerDay: km,
      cellsPerDay: km / CELL_KM,
      sight: 1 + 4 * g.vision + (g.body === 'biped' ? g.upright : 0) + (g.body === 'bird' ? 1.5 : 0), // клітинок
      maxEnergy: metab * reserveDays,
      adultAge: g.childhood * 1.5 + 20,
      habitat: body.habitat,
      plantEff: clamp(1.15 - 1.2 * g.diet, 0, 1),                // наскільки добре перетравлює рослини
      meatEff: clamp(1.2 * g.diet - 0.1, 0, 1),                  // наскільки добре перетравлює м'ясо
    };
  }

  // ---------- Прості предки (етап 2). Реальні тварини — на етапі 5. ----------
  const ANCESTORS = [
    { id: 'herb', name: 'Травоїдна істота', color: '#ffd84a', count: 1500, start: 'land',
      genome: { body: 'quad', mass: 40, speed: 0.45, legs: 1, vision: 0.5, diet: 0.05, tMin: -20, tMax: 38,
        spines: 0.1, poison: 0, social: 0.7, lifespan: 5400, gestation: 150, litter: 1.5, brain: 30,
        upright: 0, dexterity: 0, tools: 0, language: 0.05, childhood: 180 } },
    { id: 'pred', name: 'Дрібний хижак', color: '#ff4040', count: 120, start: 'land',
      genome: { body: 'quad', mass: 18, speed: 0.7, legs: 1.1, vision: 0.7, diet: 0.92, tMin: -25, tMax: 36,
        spines: 0, poison: 0, social: 0.3, lifespan: 4000, gestation: 60, litter: 3, brain: 45,
        upright: 0, dexterity: 0.05, tools: 0, language: 0.05, childhood: 150 } },
    { id: 'omni', name: 'Всеїдна істота з руками', color: '#c77dff', count: 300, start: 'land',
      genome: { body: 'biped', mass: 25, speed: 0.45, legs: 0.9, vision: 0.6, diet: 0.35, tMin: -10, tMax: 40,
        spines: 0, poison: 0, social: 0.6, lifespan: 7000, gestation: 180, litter: 1.2, brain: 60,
        upright: 0.3, dexterity: 0.4, tools: 0.05, language: 0.1, childhood: 500 } },
    { id: 'fish', name: 'Проста риба', color: '#5ad1ff', count: 1200, start: 'water',
      genome: { body: 'fish', mass: 1.5, speed: 0.5, legs: 0.2, vision: 0.4, diet: 0.08, tMin: -2, tMax: 30,
        spines: 0, poison: 0, social: 0.8, lifespan: 1800, gestation: 20, litter: 8, brain: 12,
        upright: 0, dexterity: 0, tools: 0, language: 0, childhood: 10 } },
  ];

  const Genome = { GENOME_FORMAT, GENES, GENE, BODIES, ANCESTORS, mix, normalize, phenotype, CELL_KM };
  if (typeof module !== 'undefined' && module.exports) module.exports = Genome; else root.Genome = Genome;
})(typeof self !== 'undefined' ? self : this);
