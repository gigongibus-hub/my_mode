// «Еволюція-1» — мозок істоти (етап 4). Формат спільний для симулятора й (згодом) мода HungryCow.
//
// Мозок — маленька нейромережа: ЧУТТЯ (входи) → приховані нейрони → РІШЕННЯ (виходи).
// Кількість прихованих нейронів задає ген «brain». Ваги зв'язків — теж спадкові (від мами й тата) і мутують.
// Нульова вага = зв'язку немає; мутації можуть і створювати, і обривати зв'язки.
// Ген «learning» — здатність учитися за життя: мозок трохи підкручує ваги, коли поведінка дає їжу, а не біль.
// Вивчене не передається дітям (як у природі), але зберігається при експорті істоти.
//
// Щоб мозок, навчений тут, не розгубився в Minecraft, чуття й рішення означають там те саме (див. docs/brain_format.md).
(function (root) {
  'use strict';
  const BRAIN_FORMAT = 'evolution1-brain/1';

  // ---------- Чуття (усі числа від 0 до 1, крім пам'яті −1…1) ----------
  const INPUTS = [
    ['bias', 'завжди 1'],
    ['energy', 'ситість: запас енергії від 0 до 1'],
    ['hungry', 'голод: 1, якщо запас менше 70%'],
    ['adult', 'доросла: 1/0'],
    ['female', 'самка: 1/0'],
    ['pregnant', 'вагітна: 1/0'],
    ['withMom', 'малятко і мама поруч: 1/0'],
    ['danger', 'хижак поруч: 0 — немає, 1 — впритул'],
    ['prey', 'здобич видно: 0 — немає, 1 — впритул'],
    ['preyReach', 'здобич на відстані кидка: 1/0'],
    ['mate', 'пару видно (лише в готової до малят самки): 0…1'],
    ['mateReach', 'пара поруч: 1/0'],
    ['kin', 'скільки своїх видно (10 і більше = 1)'],
    ['kinFar', 'свої далеко розбрелися: 0…1'],
    ['crowd', 'тіснота на пасовищі: 0…1'],
    ['foodHere', 'їжі тут: 0…1'],
    ['foodSmell', 'чує краще пасовище: 1/0'],
    ['cold', 'холодно (нижче своєї межі): 0…1'],
    ['heat', 'спекотно: 0…1'],
    ['storm', 'буря: 0…1'],
    ['alert', 'насторожі після нападу: 1/0'],
    ['pain', 'боляче/страшно щойно було: 0…1'],
    ['mem0', 'пам\'ять 1 (власний вихід з минулого дня)'],
    ['mem1', 'пам\'ять 2'],
  ];
  // ---------- Напрямки, які мозок може змішувати (кожен — одиничний вектор або нуль) ----------
  const VECTORS = [
    ['mom', 'до мами'],
    ['danger', 'до хижака (від\'ємна сила = тікати)'],
    ['prey', 'до здобичі'],
    ['mate', 'до пари'],
    ['food', 'до кращого пасовища'],
    ['crowd', 'геть від тісноти'],
    ['kin', 'до гурту своїх'],
    ['wander', 'вперед, у своєму напрямку мандрів'],
  ];
  // ---------- Рішення (виходи, кожен −1…1) ----------
  const OUTPUTS = [
    ...VECTORS.map(([k, n]) => ['go_' + k, 'сила руху: ' + n]),
    ['effort', 'наскільки швидко йти (−1 стоїть, 1 — бігом)'],
    ['attack', 'нападати на здобич (> 0 — так)'],
    ['court', 'паруватися (> 0 — так)'],
    ['mem0', 'записати в пам\'ять 1'],
    ['mem1', 'записати в пам\'ять 2'],
  ];
  const NIN = INPUTS.length, NOUT = OUTPUTS.length, NVEC = VECTORS.length;
  const OUT = Object.fromEntries(OUTPUTS.map(([k], i) => [k, i]));
  const IN = Object.fromEntries(INPUTS.map(([k], i) => [k, i]));

  // Ваги в одному масиві: спершу [H × NIN] входи→приховані, потім [NOUT × (H+1)] приховані+зсув→рішення.
  const size = (H) => H * NIN + NOUT * (H + 1);
  const hiddenOf = (g) => Math.max(2, Math.round(g.brain));

  // Скільки зв'язків (ненульових ваг)
  function connections(W) { let n = 0; for (let i = 0; i < W.length; i++) if (W[i] !== 0) n++; return n; }

  // Пробіг мозку. hid і out — робочі масиви (щоб не створювати нові щодня).
  function think(W, H, inp, hid, out) {
    let k = 0;
    for (let h = 0; h < H; h++) {
      let s = 0;
      for (let i = 0; i < NIN; i++) s += W[k++] * inp[i];
      hid[h] = Math.tanh(s);
    }
    for (let o = 0; o < NOUT; o++) {
      let s = W[k++];
      for (let h = 0; h < H; h++) s += W[k++] * hid[h];
      out[o] = Math.tanh(s);
    }
    return out;
  }

  // Перебудувати мозок під інше число нейронів (нові нейрони — без зв'язків, тож поведінку не ламають)
  function resize(W, Hfrom, Hto) {
    if (Hfrom === Hto) return Float32Array.from(W);
    const R = new Float32Array(size(Hto)), m = Math.min(Hfrom, Hto);
    for (let h = 0; h < m; h++) for (let i = 0; i < NIN; i++) R[h * NIN + i] = W[h * NIN + i];
    const a = Hfrom * NIN, b = Hto * NIN;
    for (let o = 0; o < NOUT; o++) {
      R[b + o * (Hto + 1)] = W[a + o * (Hfrom + 1)];
      for (let h = 0; h < m; h++) R[b + o * (Hto + 1) + 1 + h] = W[a + o * (Hfrom + 1) + 1 + h];
    }
    return R;
  }

  function gauss(rng) { let u = 0; while (u === 0) u = rng(); return Math.sqrt(-2 * Math.log(u)) * Math.cos(2 * Math.PI * rng()); }
  const quickGauss = (rng) => (rng() + rng() + rng() - 1.5) * 2;   // майже нормальний шум, швидше

  // Мозок дитини: кожен прихований нейрон (з усіма його зв'язками) — від мами або від тата, потім мутації.
  // rate — імовірність мутації одного гена генома; для ваг беремо меншу частку, бо ваг багато.
  function mix(momW, Hm, dadW, Hd, Hc, rng, rate) {
    const A = resize(momW, Hm, Hc), B = resize(dadW, Hd, Hc), C = new Float32Array(size(Hc));
    const base = Hc * NIN;
    for (let h = 0; h < Hc; h++) {
      const src = rng() < 0.5 ? A : B;
      for (let i = 0; i < NIN; i++) C[h * NIN + i] = src[h * NIN + i];
      for (let o = 0; o < NOUT; o++) { const j = base + o * (Hc + 1) + 1 + h; C[j] = src[j]; }
    }
    for (let o = 0; o < NOUT; o++) { const j = base + o * (Hc + 1); C[j] = rng() < 0.5 ? A[j] : B[j]; }
    mutate(C, rng, rate);
    return C;
  }
  function mutate(W, rng, rate) {
    const p = rate * 0.05;                       // ≈ кілька ваг на дитину
    const n = W.length;
    let k = Math.floor(Math.log(1 - rng()) / Math.log(1 - p));   // перша змінена вага (пропуск без перебору всіх)
    while (k < n) {
      const r = rng();
      if (W[k] === 0) { if (r < 0.5) W[k] = gauss(rng) * 0.3; }         // новий зв'язок
      else if (r < 0.06) W[k] = 0;                                     // зв'язок обірвався
      else W[k] += gauss(rng) * 0.25;                                  // зв'язок став сильнішим/слабшим
      k += 1 + Math.floor(Math.log(1 - rng()) / Math.log(1 - p));
    }
  }

  // ---------- Навчання за життя ----------
  // Мозок трохи «пробує» (шум у рішеннях). Якщо день був кращий за звичайний (більше їжі, менше болю),
  // зв'язки, що дали цей шум, підсилюються; якщо гірший — слабшають. Учиться лише шар «приховані → рішення».
  const NOISE = 0.15;
  function explore(out, noise, rng, amount) {
    for (let o = 0; o < NOUT; o++) { noise[o] = quickGauss(rng) * NOISE * amount; out[o] = Math.max(-1, Math.min(1, out[o] + noise[o])); }
  }
  function learn(W, H, hid, noise, advantage, rate) {
    const base = H * NIN, a = Math.max(-2, Math.min(2, advantage)) * rate;
    for (let o = 0; o < NOUT; o++) {
      const z = noise[o] * a; if (z === 0) continue;
      const j = base + o * (H + 1);
      W[j] += z;
      for (let h = 0; h < H; h++) W[j + 1 + h] += z * hid[h];
    }
  }

  // Інстинкт предка (навчений повторювати поведінку етапу 2 — див. tools/train_instincts.js)
  function fromInstinct(inst, H, rng, jitter) {
    const W = resize(Float32Array.from(inst.w), inst.H, H);
    if (jitter) for (let i = 0; i < W.length; i++) if (W[i] !== 0) W[i] *= 1 + (rng() - 0.5) * jitter;
    return W;
  }

  const Brain = { BRAIN_FORMAT, INPUTS, OUTPUTS, VECTORS, NIN, NOUT, NVEC, IN, OUT, size, hiddenOf, connections,
    think, resize, mix, mutate, explore, learn, fromInstinct, NOISE };
  if (typeof module !== 'undefined' && module.exports) module.exports = Brain; else root.Brain = Brain;
})(typeof self !== 'undefined' ? self : this);
