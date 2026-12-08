// Приклади файлів експорту для мода (docs/examples): світ живе рік, потім експортуємо кількох кандидатів на розум і джмеля.
// Запуск: node tools/make_examples.js [днів=360]
const fs = require('fs'), path = require('path');
const Sim = require('../sim/sim.js');
const days = +(process.argv[2] || 360);
const w = Sim.createWorld({ seed: 7 });
for (let d = 0; d < days; d++) Sim.step(w);
const dir = path.join(__dirname, '..', 'docs', 'examples');
fs.mkdirSync(dir, { recursive: true });
const now = '2026-12-08T00:00:00.000Z';
for (const key of ['chimp', 'raven', 'dolphin', 'octopus', 'bumblebee']) {
  const ids = new Set(w.species.filter((s) => s.key === key).map((s) => s.id));
  const a = w.agents.filter((x) => ids.has(x.species) && x.age >= x.ph.adultAge).sort((p, q) => (q.W !== q.G) - (p.W !== p.G))[0];
  if (!a) { console.log('немає', key); continue; }
  const c = Sim.Export.exportCreature(w, a, { now });
  const err = Sim.Export.validate(c);
  fs.writeFileSync(path.join(dir, `${key}.json`), JSON.stringify(c, null, 1));
  console.log(key, c.species.name, c.sex, 'нейронів', c.brain.hidden, 'вчилась', !!c.brain.learned, err.length ? err : 'OK');
}
const sid = w.species.find((s) => s.key === 'chimp').id;
const grp = Sim.Export.exportGroup(w, sid, 6);
fs.writeFileSync(path.join(dir, 'chimp_group.json'), JSON.stringify(grp));
console.log('гурт шимпанзе:', grp.creatures.map((c) => c.sex).join(', '));
