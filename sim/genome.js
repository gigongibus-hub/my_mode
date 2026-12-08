// «Еволюція-1» — геном істоти. Цей формат спільний для симулятора й (згодом) мода HungryCow.
// Геном — це набір чисел (генів) + тип тіла. Із генома обчислюється тіло: швидкість, апетит, зір тощо.
// Кожна риса має ціну: швидший = голодніший, більший = потребує більше їжі, більший мозок = більше енергії.
(function (root) {
  'use strict';
  const GENOME_FORMAT = 'evolution1-genome/3';   // /2: додано ген learning; /3: endothermy

  // log: true — ген змінюється «в рази» (маса, тривалість життя), а не «на стільки-то».
  const GENES = [
    { key: 'mass',      name: 'Розмір (маса)',             unit: 'кг',  min: 0.000005, max: 8000, log: true },
    { key: 'speed',     name: 'М\'язи (швидкість)',         unit: '',    min: 0, max: 1 },
    { key: 'legs',      name: 'Довжина ніг',               unit: '×',   min: 0.2, max: 2 },
    { key: 'vision',    name: 'Зір',                       unit: '',    min: 0, max: 1 },
    { key: 'diet',      name: 'Раціон (0 рослини … 1 м\'ясо)', unit: '', min: 0, max: 1 },
    { key: 'tMin',      name: 'Витримує холод до',         unit: '°C',  min: -60, max: 30 },
    { key: 'tMax',      name: 'Витримує спеку до',         unit: '°C',  min: 0, max: 60 },
    { key: 'endothermy', name: 'Теплокровність',           unit: '',    min: 0, max: 1 },
    { key: 'spines',    name: 'Шипи / панцир',             unit: '',    min: 0, max: 1 },
    { key: 'poison',    name: 'Отрута',                    unit: '',    min: 0, max: 1 },
    { key: 'social',    name: 'Життя в групі',             unit: '',    min: 0, max: 1 },
    { key: 'lifespan',  name: 'Тривалість життя',          unit: 'дн.', min: 60, max: 40000, log: true },
    { key: 'gestation', name: 'Вагітність',                unit: 'дн.', min: 5, max: 700, log: true },
    { key: 'litter',    name: 'Дітей за раз',              unit: '',    min: 1, max: 20, log: true },
    { key: 'brain',     name: 'Розмір мозку',              unit: 'нейронів', min: 4, max: 300, log: true },
    { key: 'learning',  name: 'Здатність учитися',         unit: '',    min: 0, max: 1 },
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
    swimmer: { name: 'водний ссавець', habitat: 'water' },
    octopus: { name: 'восьминіг (щупальця)', habitat: 'water' },
    insect:  { name: 'комаха / безхребетне', habitat: 'land' },
    snail:   { name: 'молюск (слимак)', habitat: 'land' },
    snake:   { name: 'змія (без ніг)', habitat: 'land' },
  };
  const GENE = Object.fromEntries(GENES.map((g) => [g.key, g]));
  const clamp = (v, lo, hi) => (v < lo ? lo : v > hi ? hi : v);

  function normalize(g) {
    for (const d of GENES) g[d.key] = clamp(g[d.key], d.min, d.max);
    if (g.tMax < g.tMin + 5) g.tMax = g.tMin + 5;
    return g;
  }

  // Дитина отримує кожен ген від мами, від тата або щось посередині, а потім — мутації.
  function mix(mom, dad, rng, mutationRate) {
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
    mutate(child, rng, mutationRate == null ? MUTATION_RATE : mutationRate);
    return normalize(child);
  }

  // ---------- Мутації: випадкові невеликі зміни генів у дитини ----------
  const MUTATION_RATE = 0.08;     // імовірність, що окремий ген зміниться (≈ 1–2 гени на дитину)
  const MUTATION_SIZE = 0.05;     // середній розмір зміни (частка від діапазону гена)
  // Для генів «у рази» діапазон рахуємо не ширше за e^4 (≈55 разів): інакше маса (від комахи до слона)
  // стрибала б у 1.5–2 рази за одне покоління. Так один крок мутації — близько ±10%, як у природі.
  const LOG_RANGE_CAP = 4;
  function gauss(rng) { let u = 0, v = 0; while (u === 0) u = rng(); v = rng(); return Math.sqrt(-2 * Math.log(u)) * Math.cos(2 * Math.PI * v); }
  function mutate(g, rng, rate) {
    let n = 0;
    for (const d of GENES) {
      if (rng() >= rate) continue;
      n++;
      if (d.log) g[d.key] *= Math.exp(gauss(rng) * MUTATION_SIZE * Math.min(Math.log(d.max / d.min), LOG_RANGE_CAP) * 0.5);
      else g[d.key] += gauss(rng) * MUTATION_SIZE * (d.max - d.min);
    }
    return n;
  }

  // ---------- Наскільки різні два геноми (0 = однакові) ----------
  function norm(d, v) { return d.log ? Math.log(v / d.min) / Math.log(d.max / d.min) : (v - d.min) / (d.max - d.min); }
  function vector(g) { return GENES.map((d) => norm(d, g[d.key])); }
  function distance(a, b) {
    if (a.body !== b.body) return 1;
    let s = 0;
    for (const d of GENES) { const x = norm(d, a[d.key]) - norm(d, b[d.key]); s += x * x; }
    return Math.sqrt(s);
  }

  // ---------- Назви нових видів (за рисою, якою найбільше відрізняються від предків) ----------
  // [більше: жін., чол.], [менше: жін., чол.]
  const ADJ = {
    mass: [['Велика', 'Великий'], ['Мала', 'Малий']],
    speed: [['Прудка', 'Прудкий'], ['Повільна', 'Повільний']],
    legs: [['Довгонога', 'Довгоногий'], ['Коротконога', 'Коротконогий']],
    vision: [['Пильноока', 'Пильноокий'], ['Підсліпувата', 'Підсліпуватий']],
    diet: [['М\'ясоїдна', 'М\'ясоїдний'], ['Рослиноїдна', 'Рослиноїдний']],
    tMin: [['Теплолюбна', 'Теплолюбний'], ['Холодостійка', 'Холодостійкий']],
    tMax: [['Жаростійка', 'Жаростійкий'], ['Прохолодна', 'Прохолодний']],
    spines: [['Шипаста', 'Шипастий'], ['Гладенька', 'Гладенький']],
    poison: [['Отруйна', 'Отруйний'], ['Неотруйна', 'Неотруйний']],
    social: [['Стадна', 'Стадний'], ['Самотня', 'Самотній']],
    lifespan: [['Довговічна', 'Довговічний'], ['Короткожива', 'Короткоживий']],
    gestation: [['Виношувальна', 'Виношувальний'], ['Скоронароджена', 'Скоронароджений']],
    litter: [['Плодюча', 'Плодючий'], ['Малоплідна', 'Малоплідний']],
    brain: [['Кмітлива', 'Кмітливий'], ['Проста', 'Простий']],
    learning: [['Тямуща', 'Тямущий'], ['Недовчена', 'Недовчений']],
    endothermy: [['Теплокровна', 'Теплокровний'], ['Холоднокровна', 'Холоднокровний']],
    upright: [['Прямоходяча', 'Прямоходячий'], ['Пригнута', 'Пригнутий']],
    dexterity: [['Спритнорука', 'Спритнорукий'], ['Незграбна', 'Незграбний']],
    tools: [['Майстровита', 'Майстровитий'], ['Безрука', 'Безрукий']],
    language: [['Балакуча', 'Балакучий'], ['Мовчазна', 'Мовчазний']],
    childhood: [['Дбайлива', 'Дбайливий'], ['Ранньостигла', 'Ранньостиглий']],
  };
  // Головна відмінність нового виду від предка: [ключ гена, +1/−1]
  // «Людські» гени дають назву лише істотам з руками (двоногим) — у риби «спритні руки» нічого не значать
  function mainDifference(child, parent) {
    let best = null, bv = 0;
    for (const d of GENES) {
      if (d.human && child.body !== 'biped') continue;
      const x = norm(d, child[d.key]) - norm(d, parent[d.key]);
      if (Math.abs(x) > bv) { bv = Math.abs(x); best = [d.key, Math.sign(x)]; }
    }
    return best;
  }
  function speciesName(base, fem, child, parent) {
    const [key, sign] = mainDifference(child, parent);
    const adj = ADJ[key][sign > 0 ? 0 : 1][fem ? 0 : 1];
    return adj + ' ' + base;
  }

  // ---------- Тіло з генома ----------
  // Одиниця енергії — «порція їжі». Середня травоїдна 40 кг з'їдає ~0,3 порції на день.
  const CELL_KM = 100000 / 300;
  // Крапка = гурт сталої загальної ваги herdKg (у дрібних — рій чи колонія). Дрібніші тіла — більше особин
  // у гурті, і гурт їсть більше (у малих тварин обмін швидший на кілограм) та швидше росте; більші — навпаки.
  // m0 — маса особини в предка цієї лінії: від неї рахується темп життя.
  const herdKgOf = (m) => clamp(m, 5, 50);   // гурт важить від 5 до 50 кг
  function phenotype(g, m0, herdKg) {
    const m = g.mass;
    m0 = m0 || m; herdKg = herdKg || herdKgOf(m0);
    const n = herdKg / m;                        // особин у крапці-гурті
    const pace = Math.pow(m / m0, 0.25);         // темп життя: дозрівання і вагітність довші у великих
    const brainCost = g.brain / 250 + 0.3 * g.learning;   // мозок і навчання коштують енергії
    const tolerance = Math.max(0, (g.tMax - g.tMin) - 35) * 0.01;   // широкий діапазон температур коштує
    const defense = 0.25 * g.spines + 0.2 * g.poison;
    const human = 0.1 * g.dexterity + 0.15 * g.tools + 0.1 * g.language;
    // холоднокровні в середньому потребують ~10 разів менше енергії (а точніше — залежно від тепла, див. sim.js)
    const warm = g.endothermy == null ? 1 : g.endothermy;
    const metab = 0.02 * Math.pow(m, 0.75) * n * (warm + 0.1 * (1 - warm)) * (1 + 0.6 * g.speed + 0.35 * brainCost + tolerance + defense + human);
    const body = BODIES[g.body];
    let km = 30 * Math.pow(m / 30, 0.12) * (0.4 + 1.2 * g.speed) * (0.6 + 0.4 * g.legs);
    if (g.body === 'biped') km *= 0.9 + 0.2 * g.upright;
    if (g.body === 'bird') km *= 3;
    if (body.habitat === 'water') km *= 2;                        // у воді подорожувати легше (міграції)
    if (g.body === 'swimmer') km *= 1.5;                          // дельфін — до ~100 км на день
    if (g.body === 'octopus') km *= 0.25;
    if (g.body === 'snail') km *= 0.15;                            // слимак повзе дуже повільно
    if (g.spines > 0.5) km *= 1.15 - 0.3 * g.spines;              // важкий панцир сповільнює
    const reserveDays = 12 + 50 * clamp((Math.log10(m) + 2) / 6, 0, 1);   // скільки днів може голодувати
    return {
      metab,                                                     // порцій на день
      kmPerDay: km,
      cellsPerDay: km / CELL_KM,
      // клітинок; дрібні бачать (і чують) ближче за великих
      sight: (1 + 4 * g.vision + (g.body === 'biped' ? g.upright : 0) + (g.body === 'bird' ? 1.5 : 0)) * clamp(Math.pow(m / 40, 0.15), 0.35, 1),
      maxEnergy: metab * reserveDays,
      adultAge: (g.childhood * 1.5 + 20) * pace,
      gestation: g.gestation * pace,
      herdSize: n,                                                // особин у гурті (× маса = вага гурту)
      habitat: body.habitat,
      plantEff: clamp(1.15 - 1.2 * g.diet, 0, 1),                // наскільки добре перетравлює рослини
      meatEff: clamp(1.2 * g.diet - 0.1, 0, 1),                  // наскільки добре перетравлює м'ясо
    };
  }

  // ---------- Прості предки (етап 2). Реальні тварини — на етапі 5. ----------
  const ANCESTORS = [
    { id: 'herb', name: 'Травоїдна істота', base: 'травоїдна істота', fem: true, color: '#ffd84a', count: 300, start: 'land',
      genome: { body: 'quad', mass: 40, speed: 0.45, legs: 1, vision: 0.5, diet: 0.05, tMin: -20, tMax: 38,
        spines: 0.1, poison: 0, social: 0.7, lifespan: 5400, gestation: 150, litter: 1.5, brain: 16, learning: 0.05, endothermy: 1,
        upright: 0, dexterity: 0, tools: 0, language: 0.05, childhood: 180 } },
    { id: 'pred', name: 'Дрібний хижак', base: 'хижак', fem: false, color: '#ff4040', count: 30, start: 'land',
      genome: { body: 'quad', mass: 18, speed: 0.7, legs: 1.1, vision: 0.7, diet: 0.92, tMin: -25, tMax: 36,
        spines: 0, poison: 0, social: 0.3, lifespan: 4000, gestation: 60, litter: 3, brain: 20, learning: 0.1, endothermy: 1,
        upright: 0, dexterity: 0.05, tools: 0, language: 0.05, childhood: 150 } },
    { id: 'omni', name: 'Всеїдна істота з руками', base: 'всеїдна істота з руками', fem: true, color: '#c77dff', count: 60, start: 'land',
      genome: { body: 'biped', mass: 25, speed: 0.45, legs: 0.9, vision: 0.6, diet: 0.35, tMin: -10, tMax: 40,
        spines: 0, poison: 0, social: 0.6, lifespan: 7000, gestation: 180, litter: 1.2, brain: 32, learning: 0.2, endothermy: 1,
        upright: 0.3, dexterity: 0.4, tools: 0.05, language: 0.1, childhood: 500 } },
    { id: 'fish', name: 'Проста риба', base: 'риба', fem: true, color: '#5ad1ff', count: 300, start: 'water',
      genome: { body: 'fish', mass: 1.5, speed: 0.5, legs: 0.2, vision: 0.4, diet: 0.08, tMin: -2, tMax: 30,
        spines: 0, poison: 0, social: 0.8, lifespan: 1800, gestation: 20, litter: 8, brain: 10, learning: 0.02, endothermy: 0,
        upright: 0, dexterity: 0, tools: 0, language: 0, childhood: 10 } },
  ];

  const Genome = { herdKgOf, GENOME_FORMAT, GENES, GENE, BODIES, ANCESTORS, mix, mutate, normalize, phenotype, distance, vector, mainDifference, speciesName, ADJ, MUTATION_RATE, CELL_KM };
  if (typeof module !== 'undefined' && module.exports) module.exports = Genome; else root.Genome = Genome;
})(typeof self !== 'undefined' ? self : this);
