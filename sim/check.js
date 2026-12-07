// Перевірка без браузера: чи живуть лінії предків, які види з'явилися і вимерли.
// Запуск: node sim/check.js [днів] [зерно...]
// TRACE=1 — друкувати чисельність кожні пів року; DEATHS=1 — причини смертей.
const Sim = require('./sim.js');
const days = Number(process.argv[2] || 3600);
const seeds = process.argv.slice(3).map(Number);
if (!seeds.length) seeds.push(1, 2, 3);

let ok = true;
for (const seed of seeds) {
  const w = Sim.createWorld({ seed });
  const t0 = Date.now();
  for (let d = 0; d < days; d++) {
    Sim.step(w);
    if (process.env.TRACE && d % 180 === 0) {
      const c = Sim.counts(w);
      console.log('  день', d, w.species.filter((s) => c[s.id]).map((s) => `${s.name}:${c[s.id]}`).join(', '));
    }
  }
  const c = Sim.counts(w);
  const ms = Date.now() - t0;
  console.log(`зерно ${seed}: ${days} днів (${(days / 360).toFixed(0)} р.) за ${(ms / 1000).toFixed(0)} с, ${(ms / days).toFixed(1)} мс/день`);
  const lines = {};
  for (const sp of w.species) (lines[sp.key] = lines[sp.key] || []).push(sp);
  for (const [key, list] of Object.entries(lines)) {
    const alive = list.filter((s) => c[s.id] > 0), total = alive.reduce((n, s) => n + c[s.id], 0);
    if (!alive.length) ok = false;
    console.log(`   ${alive.length ? '✓' : '✗'} лінія «${list[0].name}»: ${total} істот, видів живих ${alive.length} / всього ${list.length}`);
    for (const s of list) {
      if (s.parent === null && list.length === 1) continue;
      const from = s.parent === null ? 'предок' : `від «${w.species[s.parent].name}», рік ${Math.floor(s.born / 360) + 1}`;
      console.log(`       ${c[s.id] ? '•' : '✗'} ${s.name} (${from}): ${c[s.id]}` + (s.extinct !== null ? `, вимер у рік ${Math.floor(s.extinct / 360) + 1}` : ''));
    }
  }
  if (process.env.DEATHS) console.log('   смерті:', w.deaths);
}
process.exit(ok ? 0 : 1);
