// Перевірка без браузера: чи живуть види і не вимирають.
// Запуск: node sim/check.js [днів] [зерно...]
const Sim = require('./sim.js');
const days = Number(process.argv[2] || 3600);
const seeds = process.argv.slice(3).map(Number);
if (!seeds.length) seeds.push(1, 2, 3);

let ok = true;
for (const seed of seeds) {
  const w = Sim.createWorld({ seed });
  const S = w.species.length, mn = Array(S).fill(Infinity), mx = Array(S).fill(0);
  const t0 = Date.now();
  for (let d = 0; d < days; d++) {
    Sim.step(w);
    if (d % 30 === 0 || d === days - 1) {
      const c = Sim.counts(w);
      c.forEach((v, k) => { mn[k] = Math.min(mn[k], v); mx[k] = Math.max(mx[k], v); });
      if (process.env.TRACE && d % 180 === 0) console.log('  день', d, c.join(' / '));
    }
  }
  const c = Sim.counts(w);
  const ms = Date.now() - t0;
  console.log(`зерно ${seed}: ${days} днів (${(days / 360).toFixed(0)} р.) за ${(ms / 1000).toFixed(0)} с`);
  w.species.forEach((sp, k) => {
    const dead = sp.extinct !== null;
    if (dead) ok = false;
    console.log(`   ${dead ? '✗' : '✓'} ${sp.name}: ${c[k]} [${mn[k]}–${mx[k]}]` + (dead ? ` — вимер на день ${sp.extinct}` : ''));
  });
  if (process.env.DEATHS) console.log('   смерті:', w.deaths);
}
process.exit(ok ? 0 : 1);
