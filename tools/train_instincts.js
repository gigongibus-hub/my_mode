// Навчання інстинктів предків (етап 4).
// 1) Світ живе на старому скрипті етапу 2; записуємо, що істоти відчували і що робили.
// 2) Мозок кожного предка вчиться робити те саме (звичайне навчання з учителем).
// 3) Результат — sim/instincts.js. Далі ці мізки живуть, спадкуються, мутують і вчаться самі.
// Запуск: node tools/train_instincts.js [днів запису=540]
const fs = require('fs');
const path = require('path');
const Sim = require('../sim/sim.js');
const Brain = require('../sim/brain.js');
const Genome = require('../sim/genome.js');
const Animals = require('../sim/animals.js');

const DAYS = Number(process.argv[2] || 540);
const PER_LABEL = 2500;          // найбільше прикладів однієї дії одного виду (рідкісні дії не губляться серед частих)
const TARGET = 24000;            // стільки прикладів на вид; бракує своїх — доповнюємо схожими видами
const NIN = Brain.NIN, NOUT = Brain.NOUT;

// ---------- 1. Запис ----------
const data = {};   // key -> label -> [{x, y}]
let seen = {};
const founders = {};   // key -> геном предка
for (const seed of [11, 12, 13]) {
  const w = Sim.createWorld({ seed, brain: false });
  for (const sp of w.species) founders[sp.key] = founders[sp.key] || sp.founder;
  w.recorder = (a, inp, out, label) => {
    const key = w.species[a.species].key;
    const L = (data[key] = data[key] || {});
    const arr = (L[label] = L[label] || []);
    const n = (seen[key + label] = (seen[key + label] || 0) + 1);
    const ex = { x: Float32Array.from(inp), y: Float32Array.from(out) };
    if (arr.length < PER_LABEL) arr.push(ex);
    else { const j = Math.floor(Math.random() * n); if (j < PER_LABEL) arr[j] = ex; }   // рівномірна вибірка
  };
  for (let d = 0; d < DAYS; d++) Sim.step(w);
  console.log('світ', seed, 'записано', DAYS, 'днів');
}

// ---------- 2. Навчання ----------
function train(samples, H, epochs) {
  const rng = Genome.ANCESTORS && Math.random;
  const W = new Float32Array(Brain.size(H));
  for (let h = 0; h < H; h++) for (let i = 0; i < NIN; i++) W[h * NIN + i] = (rng() * 2 - 1) * Math.sqrt(3 / NIN);
  const base = H * NIN;
  for (let o = 0; o < NOUT; o++) for (let h = 0; h < H; h++) W[base + o * (H + 1) + 1 + h] = (rng() * 2 - 1) * Math.sqrt(3 / H);
  const m = new Float32Array(W.length), v = new Float32Array(W.length), gr = new Float32Array(W.length);
  const hid = new Float32Array(H), out = new Float32Array(NOUT), dOut = new Float32Array(NOUT), dHid = new Float32Array(H);
  const B = 64, lr0 = 0.01, b1 = 0.9, b2 = 0.999;
  let t = 0;
  for (let ep = 0; ep < epochs; ep++) {
    for (let i = samples.length - 1; i > 0; i--) { const j = Math.floor(rng() * (i + 1)); [samples[i], samples[j]] = [samples[j], samples[i]]; }
    const lr = lr0 * (ep < epochs * 0.7 ? 1 : 0.2);
    let loss = 0;
    for (let s0 = 0; s0 < samples.length; s0 += B) {
      gr.fill(0);
      const s1 = Math.min(samples.length, s0 + B);
      for (let s = s0; s < s1; s++) {
        const { x, y } = samples[s];
        Brain.think(W, H, x, hid, out);
        for (let o = 0; o < NOUT; o++) {
          // дії «так/ні» і вибір напрямку важливіші за пам'ять
          const wgt = o >= NOUT - 2 ? 0.05 : 1;
          const e = out[o] - y[o]; loss += wgt * e * e;
          dOut[o] = wgt * e * (1 - out[o] * out[o]);
        }
        dHid.fill(0);
        for (let o = 0; o < NOUT; o++) {
          const j = base + o * (H + 1);
          gr[j] += dOut[o];
          for (let h = 0; h < H; h++) { gr[j + 1 + h] += dOut[o] * hid[h]; dHid[h] += dOut[o] * W[j + 1 + h]; }
        }
        for (let h = 0; h < H; h++) {
          const d = dHid[h] * (1 - hid[h] * hid[h]);
          for (let i = 0; i < NIN; i++) gr[h * NIN + i] += d * x[i];
        }
      }
      t++;
      const n = s1 - s0, c1 = 1 - Math.pow(b1, t), c2 = 1 - Math.pow(b2, t);
      for (let k = 0; k < W.length; k++) {
        const g = gr[k] / n;
        m[k] = b1 * m[k] + (1 - b1) * g; v[k] = b2 * v[k] + (1 - b2) * g * g;
        W[k] -= lr * (m[k] / c1) / (Math.sqrt(v[k] / c2) + 1e-8);
      }
    }
    if (process.env.VERBOSE && (ep % 10 === 9 || ep === epochs - 1)) console.log(`   епоха ${ep + 1}: помилка ${(loss / samples.length).toFixed(4)}`);
  }
  return W;
}

// Чи збігається головне рішення мозку з учителем
const decision = (y) => {
  let best = -1, bw = 0.5;
  for (let k = 0; k < Brain.NVEC; k++) if (Math.abs(y[k]) > bw) { bw = Math.abs(y[k]); best = k; }
  const eff = y[Brain.OUT.effort] > -0.85 ? 1 : 0;
  return [eff ? best : -1, y[Brain.OUT.attack] > 0 ? 1 : 0, y[Brain.OUT.court] > 0 ? 1 : 0].join(',');
};

const result = {};
const pool = {};   // тип поведінки -> приклади
for (const [key, L] of Object.entries(data)) {
  const arch = Sim.archetype(founders[key]);
  (pool[arch] = pool[arch] || []).push(...[].concat(...Object.values(L)));
}
const H_OF = {};
for (const a of Genome.ANCESTORS.concat(Animals.ANIMALS)) H_OF[a.id] = { name: a.name, H: Brain.hiddenOf(a.genome), genome: a.genome };
const shuffle = (arr) => { for (let i = arr.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [arr[i], arr[j]] = [arr[j], arr[i]]; } return arr; };

function trainFor(key, H, own, arch) {
  let samples = own.slice();
  const extra = pool[arch] || [];
  if (samples.length < TARGET && extra.length) samples = samples.concat(shuffle(extra.slice()).slice(0, TARGET - samples.length));
  const W = train(samples, H, 30);
  const hid = new Float32Array(H), out = new Float32Array(NOUT);
  let ok = 0;
  for (const { x, y } of own) { Brain.think(W, H, x, hid, out); if (decision(out) === decision(y)) ok++; }
  return { W, match: own.length ? Math.round(100 * ok / own.length) : null, n: samples.length };
}
// запасні інстинкти для кожного типу поведінки (для нових видів без власного)
const ARCH_H = { herb: 16, pred: 20, omni: 32, fish: 10, fishpred: 12 };
for (const arch of Object.keys(pool)) {
  if (data[arch]) continue;   // прості предки herb/pred/omni/fish мають власний (нижче)
  const r = trainFor(arch, ARCH_H[arch] || 16, [], arch);
  result[arch] = { H: ARCH_H[arch] || 16, w: Array.from(r.W, (x) => Math.round(x * 1000) / 1000) };
  console.log(`тип «${arch}»: ${r.n} прикладів`);
}
for (const key of Object.keys(H_OF)) {
  const L = data[key] || {};
  const own = [].concat(...Object.values(L));
  const { H, name, genome } = H_OF[key];
  const r = trainFor(key, H, own, Sim.archetype(founders[key] || genome));
  result[key] = { H, w: Array.from(r.W, (x) => Math.round(x * 1000) / 1000) };
  console.log(`${name}: ${H} нейронів, своїх прикладів ${own.length}, збіг з учителем ${r.match === null ? '—' : r.match + '%'}`);
}

const file = path.join(__dirname, '..', 'sim', 'instincts.js');
fs.writeFileSync(file, `// Інстинкти предків: стартові мізки, навчені повторювати поведінку етапу 2 (tools/train_instincts.js).
// Формат: ${Brain.BRAIN_FORMAT}. Далі мізки спадкуються, мутують і вчаться самі.
(function (root) {
  const INSTINCTS = ${JSON.stringify(result)};
  if (typeof module !== 'undefined' && module.exports) module.exports = INSTINCTS; else root.SADOCHOK_INSTINCTS = INSTINCTS;
})(typeof self !== 'undefined' ? self : this);
`);
console.log('\nзаписано', file);
