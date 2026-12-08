// Перевірка файлу експорту (одна істота або гурт): формат, межі генів, розмір мозку, контрольні приклади мозку.
// Запуск: node tools/check_export.js файл.json [ще файли…]
const fs = require('fs');
const Export = require('../sim/export.js');
let bad = 0;
for (const f of process.argv.slice(2)) {
  const j = JSON.parse(fs.readFileSync(f, 'utf8'));
  const list = j.format === Export.GROUP_FORMAT ? j.creatures : [j];
  list.forEach((c, k) => {
    const err = Export.validate(c);
    const tag = `${f}${list.length > 1 ? ' #' + k : ''} (${c.species && c.species.name}, ${c.sex})`;
    if (err.length) { bad++; console.log('✗', tag); for (const e of err) console.log('   ', e); }
    else console.log('✓', tag, `— мозок ${c.brain ? c.brain.hidden + ' нейронів, ' + c.brain.selfTest.length + ' контрольних прикладів збіглися' : 'немає'}`);
  });
}
process.exit(bad ? 1 : 0);
