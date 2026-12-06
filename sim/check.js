// Перевірка без браузера: чи живуть види і не вимирають.
// Запуск: node sim/check.js [днів] [зерно...]
const Sim = require('./sim.js');
const days = Number(process.argv[2] || 3600);
const seeds = process.argv.slice(3).map(Number);
if (!seeds.length) seeds.push(1, 2, 3, 4, 5);

let ok = true;
for (const seed of seeds) {
  const w = Sim.createWorld({ seed });
  let minH = Infinity, minP = Infinity, maxH = 0, maxP = 0, died = null;
  const t0 = Date.now();
  for (let d = 0; d < days; d++) {
    Sim.step(w);
    const c = Sim.counts(w);
    minH = Math.min(minH, c.herb); minP = Math.min(minP, c.pred);
    maxH = Math.max(maxH, c.herb); maxP = Math.max(maxP, c.pred);
    if (!died && (c.herb === 0 || c.pred === 0)) died = `день ${w.tick}: ${c.herb === 0 ? 'травоїдні' : 'хижаки'} вимерли`;
  }
  const c = Sim.counts(w);
  const ms = Date.now() - t0;
  console.log(`зерно ${seed}: ${days} днів (${(days / 360).toFixed(0)} р.) за ${ms} мс | ` +
    `травоїдні ${c.herb} [${minH}–${maxH}], хижаки ${c.pred} [${minP}–${maxP}], рослини ${(c.plants * 100).toFixed(0)}%` +
    (died ? ` | ✗ ${died}` : ' | ✓'));
  if (died) ok = false;
}
process.exit(ok ? 0 : 1);
