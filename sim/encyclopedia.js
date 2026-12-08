// «Еволюція-1» — енциклопедія (етап 6): список видів, картки виду (тварини й рослини), родовідне дерево, загальні графіки.
// Усі дані записує сам симулятор з першого дня (sim.js, plants.js): чисельність, хто кого їсть, чим харчується, де живе, риси.
(function () {
  'use strict';
  const $ = (id) => document.getElementById(id);
  const W = () => window.simWorld;
  const yr = (tick) => Math.floor(tick / 360) + 1;
  const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
  const fmt = (v) => (v === 0 ? '0' : Math.abs(v) >= 1000 ? Math.round(v).toLocaleString('uk-UA') : Math.abs(v) >= 100 ? Math.round(v) : Math.abs(v) >= 10 ? v.toFixed(1) : Math.abs(v) >= 0.01 ? v.toFixed(2) : v.toPrecision(2));
  const DIET = {
    plants: 'рослини (листя, трава, водорості)', seeds: 'насіння, плоди й квіти', nectar: 'нектар і пилок', insects: 'комахи',
    worms: 'дощові черв\'яки', micro: 'попелиці й дрібнота', carrion: 'падаль', prey: 'здобич (інші тварини)', plankton: 'планктон і водорості', smallfish: 'дрібна риба, кальмари й криль', nuts: 'горіхи, розколоті каменем (звичка)', fishing: 'риба з річки (звичка)',
    small: 'дрібні звірята (полівки, жаби, ящірки)',
  };
  let kind = 'a', showDead = true, query = '', cur = null, tab = 'species', treeAll = false;

  const animalLink = (w, id) => { const sp = w.species[id]; return `<a href="#" data-enc="a:${id}"><i class="dot" style="background:${sp.color}"></i>${esc(sp.name)}</a>`; };
  const plantLink = (w, id) => { const sp = w.flora.species[id]; return `<a href="#" data-enc="p:${id}"><i class="dot" style="background:${sp.color}"></i>${esc(sp.name)}</a>`; };
  const row = (k, v) => `<div class="row"><span class="muted">${k}</span><span>${v}</span></div>`;
  const bar = (label, frac, color) => `<div class="bar"><span>${label}</span><span class="track"><i style="width:${Math.max(1, frac * 100)}%;background:${color}"></i></span><span>${Math.round(frac * 100)}%</span></div>`;
  const rootOf = (list, sp) => { let r = sp; while (r.parent !== null && r.parent !== undefined) r = list[r.parent]; return r; };

  // ---------- Список видів ----------
  function liveCounts(w) {
    const h = w.history[w.history.length - 1] || {};
    return { a: h.pop || [], p: h.flora || [] };
  }
  function renderList() {
    const w = W(); if (!w) return;
    const c = liveCounts(w);
    const list = kind === 'a' ? w.species : (w.flora ? w.flora.species : []);
    const cnt = kind === 'a' ? c.a : c.p;
    const q = query.trim().toLowerCase();
    const items = list.filter((sp) => (showDead || (cnt[sp.id] || 0) > 0) && (!q || sp.name.toLowerCase().includes(q) || (sp.groupName || '').toLowerCase().includes(q) || (sp.latin || '').toLowerCase().includes(q)))
      .sort((a, b) => (cnt[b.id] || 0) - (cnt[a.id] || 0) || a.name.localeCompare(b.name, 'uk'));
    const alive = list.filter((sp) => (cnt[sp.id] || 0) > 0).length;
    $('encCount').textContent = `${kind === 'a' ? 'Тварин' : 'Рослин'}: живих ${alive}, вимерлих ${list.length - alive}`;
    $('encList').innerHTML = items.map((sp) => {
      const n = cnt[sp.id] || 0, on = cur && cur.kind === kind && cur.id === sp.id;
      const st = n > 0 ? (kind === 'a' ? n : n + ' кл.') : `<span class="muted">† рік ${yr(sp.extinct ?? w.tick)}</span>`;
      return `<div class="item${on ? ' on' : ''}${n ? '' : ' dead'}" data-enc="${kind}:${sp.id}"><span><i class="dot" style="background:${sp.color}"></i>${esc(sp.name)}${sp.parent !== null ? ' <span class="muted">· новий</span>' : ''}</span><span>${st}</span></div>`;
    }).join('') || '<div class="muted">Нічого не знайдено.</div>';
  }

  // ---------- Малюнки: графік і міні-карта ----------
  function lineChart(canvas, series, opts) {
    opts = opts || {};
    const w = W(), hist = w.history;
    const dpr = window.devicePixelRatio || 1, cw = canvas.clientWidth || 600, ch = canvas.clientHeight || 160;
    canvas.width = Math.round(cw * dpr); canvas.height = Math.round(ch * dpr);
    const g = canvas.getContext('2d'); g.setTransform(dpr, 0, 0, dpr, 0, 0);
    g.fillStyle = '#161a20'; g.fillRect(0, 0, cw, ch);
    if (hist.length < 2) { g.fillStyle = '#9aa3ad'; g.fillText('Ще мало даних', 8, 16); return; }
    let max = opts.max || 0;
    if (!max) for (const s of series) for (const v of s.vals) if (v > max) max = v;
    max = max || 1;
    const L = 40, R = 8, T = 8, B = 18, t0 = hist[0].tick, t1 = hist[hist.length - 1].tick;
    const X = (t) => L + (t - t0) / Math.max(1, t1 - t0) * (cw - L - R), Y = (v) => ch - B - v / max * (ch - T - B);
    g.strokeStyle = '#2c323b'; g.lineWidth = 1; g.fillStyle = '#9aa3ad'; g.font = '11px system-ui';
    for (let k = 0; k <= 2; k++) { const v = max * k / 2, y = Y(v); g.beginPath(); g.moveTo(L, y); g.lineTo(cw - R, y); g.stroke(); g.fillText(opts.pct ? Math.round(v * 100) + '%' : fmt(v), 2, y + 4); }
    const years = Math.max(1, Math.round((t1 - t0) / 360)), stepY = Math.ceil(years / 8);
    for (let y = 0; y <= years; y += stepY) { const x = X(t0 + y * 360); g.fillText('рік ' + (yr(t0) + y), x - 10, ch - 4); }
    for (const s of series) {
      g.strokeStyle = s.color; g.lineWidth = s.width || 1.6; g.beginPath();
      s.vals.forEach((v, k) => { const x = X(hist[k].tick), y = Y(v); k ? g.lineTo(x, y) : g.moveTo(x, y); });
      g.stroke();
    }
    if (opts.mark != null) { const x = X(opts.mark); g.strokeStyle = '#e66'; g.setLineDash([4, 3]); g.beginPath(); g.moveTo(x, T); g.lineTo(x, ch - B); g.stroke(); g.setLineDash([]); }
    if (series.length > 1) {
      let x = L + 6;
      for (const s of series) { g.fillStyle = s.color; g.fillRect(x, T + 2, 10, 3); g.fillStyle = '#c9ced4'; g.fillText(s.name, x + 14, T + 8); x += g.measureText(s.name).width + 30; }
    }
  }
  let silhouette = null;
  function miniMap(canvas, cells, color) {
    const w = W(), S = 2;
    canvas.width = w.W * S; canvas.height = w.H * S;
    const g = canvas.getContext('2d');
    if (!silhouette || silhouette.width !== w.W) {
      silhouette = document.createElement('canvas'); silhouette.width = w.W; silhouette.height = w.H;
      const sg = silhouette.getContext('2d'), img = sg.createImageData(w.W, w.H);
      for (let i = 0; i < w.N; i++) { const c = w.land[i] ? [64, 72, 60] : [22, 36, 58]; img.data.set([c[0], c[1], c[2], 255], i * 4); }
      sg.putImageData(img, 0, 0);
    }
    g.imageSmoothingEnabled = false; g.drawImage(silhouette, 0, 0, canvas.width, canvas.height);
    g.fillStyle = color;
    for (const i of cells) { const x = i % w.W, y = (i - x) / w.W; g.fillRect(x * S - 1, y * S - 1, S + 2, S + 2); }
  }

  // ---------- Картка тварини ----------
  function geneRows(G, a0, a1, now) {
    const changed = (d, x, y) => d.log ? Math.abs(Math.log(y / x)) > 0.15 : Math.abs(y - x) > 0.06 * (d.max - d.min);
    return G.map((d) => {
      const x = a0[d.key], y = a1 ? a1[d.key] : null, z = now[d.key];
      if (x == null || z == null) return '';
      const ch = changed(d, x, z), arrow = ch ? (z > x ? ' <b class="up">↑</b>' : ' <b class="down">↓</b>') : '';
      return `<tr class="${ch ? 'ch' : ''}"><td>${d.human ? '★ ' : ''}${d.name}</td><td>${fmt(x)}${d.unit ? ' ' + d.unit : ''}</td>${a1 ? `<td>${fmt(y)}</td>` : ''}<td>${fmt(z)}${arrow}</td></tr>`;
    }).join('');
  }
  function animalCard(w, sp) {
    const live = w.agents.filter((a) => a.alive && a.species === sp.id);
    const indiv = live.reduce((s, a) => s + Math.max(1, a.ph.herdSize), 0);
    const root = rootOf(w.species, sp);
    let h = `<h2 class="title"><i class="dot" style="background:${sp.color}"></i>${esc(sp.name)}</h2>`;
    h += `<div class="muted">${esc(sp.groupName || '')} · тіло: ${Genome.BODIES[sp.body].name}</div>`;
    h += '<div class="cols"><div>';
    h += row('Стан', live.length ? `живий: ${live.length} гуртів ≈ ${fmt(indiv)} особин` : `<b style="color:#e88">вимер у рік ${yr(sp.extinct)}</b>`);
    h += row('Найбільше було', sp.peak + ' гуртів');
    h += row('Виник', sp.parent === null ? 'на старті (переселений на Садочок)' : `рік ${yr(sp.born)}`);
    if (sp.parent !== null) {
      h += row('Походить від', animalLink(w, sp.parent));
      h += row('Чим відрізнився', esc(sp.why || '—'));
    }
    if (root !== sp) h += row('Предок на старті', animalLink(w, root.id));
    if (sp.children.length) h += row('Нащадки', sp.children.map((id) => animalLink(w, id)).join(', '));
    h += '</div><div><canvas id="encMap" class="mini"></canvas><div class="muted" style="font-size:11px">' + (live.length ? 'де живе зараз' : 'де жив востаннє') + '</div></div></div>';
    h += '<h3>Чисельність (гуртів)</h3><canvas id="encPop" class="chart"></canvas>';
    // де живе
    const r = sp.range;
    if (r) {
      h += '<h3>Де живе</h3>';
      const tot = Object.values(r.bands).reduce((s, v) => s + v, 0) || 1;
      for (const b of ['холодна', 'помірна', 'жарка']) if (r.bands[b]) h += bar(b + ' смуга', r.bands[b] / tot, b === 'жарка' ? '#d9822b' : b === 'помірна' ? '#6aa84f' : '#6fa8dc');
      h += row('Займає', `${r.cells} клітинок (≈ ${fmt(r.cells * w.cellKm * w.cellKm)} км²)`) + row('У воді', Math.round(r.water * 100) + '%');
      h += `<div class="muted" style="font-size:11px">перепис року ${yr(r.tick)}</div>`;
    }
    // чим харчується
    const dt = Object.entries(sp.diet).filter(([, v]) => v > 0), dsum = dt.reduce((s, [, v]) => s + v, 0);
    h += '<h3>Чим харчується</h3>';
    if (dsum > 0) h += dt.sort((a, b) => b[1] - a[1]).filter(([, v]) => v / dsum >= 0.005).map(([k, v]) => bar(DIET[k] || k, v / dsum, k === 'prey' || k === 'carrion' || k === 'small' || k === 'smallfish' ? '#c0504d' : k === 'plants' || k === 'seeds' || k === 'nectar' ? '#6aa84f' : '#c48a3a')).join('');
    else h += '<div class="muted">Ще нічого не з\'їв.</div>';
    const prey = Object.entries(sp.eats).sort((a, b) => b[1] - a[1]);
    if (prey.length) h += row('Полює на', prey.slice(0, 8).map(([id, n]) => `${animalLink(w, +id)} <span class="muted">(${n})</span>`).join(', '));
    if (w.flora && (sp.diet.plants || 0) > 0.03 * dsum) {   // список рослин — лише якщо рослини справді помітна їжа
      const top = w.flora.species.map((p) => [p.id, p.eatenBy[sp.id] || 0]).filter((x) => x[1] > 0).sort((a, b) => b[1] - a[1]), ps = top.reduce((s, x) => s + x[1], 0);
      if (top.length) h += row('Найбільше їсть рослин', top.slice(0, 6).map(([id, v]) => `${plantLink(w, id)} <span class="muted">${Math.round(100 * v / ps)}%</span>`).join(', '));
    }
    // хто його їсть
    const by = Object.entries(sp.eatenBy).sort((a, b) => b[1] - a[1]), bsum = by.reduce((s, [, n]) => s + n, 0);
    const deaths = Object.entries(w.deaths).filter(([k]) => k.startsWith(sp.name + ': ')).map(([k, n]) => [k.slice(sp.name.length + 2), n]).sort((a, b) => b[1] - a[1]);
    h += '<h3>Хто його їсть і від чого гине</h3>';
    h += by.length ? row('Хижаки', by.slice(0, 8).map(([id, n]) => `${animalLink(w, +id)} <span class="muted">${Math.round(100 * n / bsum)}%</span>`).join(', ')) : '<div class="muted">Ніхто ще не впіймав.</div>';
    if (deaths.length) h += row('Причини смерті', deaths.map(([k, n]) => `${esc(k)} ${n}`).join(', '));
    // меню й досвід: кого їсть у природі, що пробували нового і що кинули
    { const menu = (window.Animals && Animals.MENU && Animals.MENU[sp.key]) || null;
      const nameOf = (k) => { const o = w.species.find((x) => x.key === k && x.parent === null); return o ? animalLink(w, o.id) : esc(k); };
      const tried = sp.tried ? Object.entries(sp.tried).filter(([, e]) => !e.menu) : [];
      if ((menu && menu.length) || tried.length) {
        h += '<h3>Меню й досвід</h3>';
        if (menu && menu.length) h += row('У природі полює на', menu.map(nameOf).join(', '));
        if (tried.length) h += row('Пробували нове', tried.sort((p, q) => q[1].tries - p[1].tries).slice(0, 10).map(([k, e]) =>
          `${nameOf(k)} <span class="muted">(спроб ${e.tries}, вдалих ${e.kills}${e.quit ? `; <span style="color:#e88">${e.quit}× кинули: ${esc(e.why)}</span>` : e.kills ? '; сподобалось' : ''})</span>`).join(', '));
        else h += '<div class="muted">Нової здобичі ще не пробували.</div>';
      } }
    // культура: звички, яких навчились (не гени)
    const cult = sp.culture ? Object.entries(sp.culture) : [];
    if (cult.length) {
      const SK = Object.fromEntries((Sim.SKILLS || []).map((k) => [k.key, k]));
      h += '<h3>Звички й знання <span class="muted">(передаються навчанням, а не генами)</span></h3>';
      h += cult.map(([k, e]) => {
        const d = SK[k] || { name: k, ex: '' }, yr = Math.floor(e.first / 360) + 1;
        const state = e.now > 0 ? `знають гуртів: <b>${e.now}</b> (${Math.round(100 * (e.share || 0))}%)` : '<span style="color:#e88">зараз ніхто не знає — забули</span>';
        return row(esc(d.name), `${state}; <span class="muted">${e.how === 'від предка' ? 'від предка' : 'вперше ' + 'рік ' + yr}; винайшли ${e.invented}×, навчились від мами ${e.fromMom}, підгледіли в сусідів ${e.copied}, забули ${e.lost}. Так роблять: ${esc(d.ex)}</span>`);
      }).join('');
    }
    // риси
    const now = sp.mean || sp.founder, a0 = root.founder;
    h += '<h3>Середні риси і чим відрізняється від предків</h3>';
    h += `<table class="genes"><tr><th>Ген</th><th>${root === sp ? 'на старті' : 'предок на старті'}</th>${sp.parent !== null ? '<th>коли виник вид</th>' : ''}<th>зараз</th></tr>`;
    h += geneRows(Genome.GENES, a0, sp.parent !== null ? sp.founder : null, now) + '</table>';
    h += '<div class="muted" style="font-size:11px">↑↓ — помітно змінилось від предка · ★ — «людські» риси</div>';
    if (live.length) h += `<p><button data-show="${sp.id}">📍 Показати на карті одну з істот</button> <button data-export="${sp.id}" title="Файл evolution1-group/1: до 6 дорослих (порівну самок і самців) — щоб у Minecraft вони могли мати дітей">⬇ Експорт гурту для Minecraft</button></p>`;
    return { html: h, draw: () => {
      lineChart($('encPop'), [{ name: sp.name, color: sp.color, vals: w.history.map((p) => p.pop[sp.id] || 0) }], { mark: sp.extinct });
      miniMap($('encMap'), live.length ? live.map((a) => Sim.cellIndex(w, a.x, a.y)) : (r ? r.sample : []), sp.color);
    } };
  }

  // ---------- Картка рослини ----------
  function plantCard(w, sp) {
    const F = w.flora, P = Sim.Plants, list = F.species, root = rootOf(list, sp);
    const cells = (liveCounts(w).p[sp.id]) || 0, land = w.landCells || (w.landCells = w.land.reduce((s, v) => s + v, 0));
    let h = `<h2 class="title"><i class="dot" style="background:${sp.color}"></i>${esc(sp.name)}</h2>`;
    h += `<div class="muted"><i>${esc(sp.latin)}</i> · ${esc(sp.groupName)} · ${P.FORMS[sp.form].name}${sp.ann ? ', однорічна' : ''}${sp.aq === 1 ? ', водна' : sp.aq === 2 ? ', на березі й мілководді' : ''}</div>`;
    h += '<div class="cols"><div>';
    h += row('Стан', cells ? `росте: ${cells} клітинок (${(100 * cells / land).toFixed(1)}% суші)` : `<b style="color:#e88">вимерла в рік ${yr(sp.extinct)}</b>`);
    h += row('Найбільше було', sp.peak + ' клітинок');
    h += row('Запилення', sp.poll === 'insect' ? 'потрібен джміль' : P.POLL[sp.poll]);
    h += row('Виникла', sp.parent === null ? 'на старті (зі списку Fij)' : `рік ${yr(sp.born)}`);
    if (sp.parent !== null) { h += row('Походить від', plantLink(w, sp.parent)); h += row('Чим відрізнилась', esc(sp.why)); }
    if (root !== sp) h += row('Предок на старті', plantLink(w, root.id));
    if (sp.children.length) h += row('Нащадки', sp.children.map((id) => plantLink(w, id)).join(', '));
    h += '</div><div><canvas id="encMap" class="mini"></canvas><div class="muted" style="font-size:11px">де росте (перепис року ' + (sp.range ? yr(sp.range.tick) : '—') + ')</div></div></div>';
    h += '<h3>Поширення (клітинок)</h3><canvas id="encPop" class="chart"></canvas>';
    const r = sp.range;
    if (r) {
      h += '<h3>Де росте</h3>';
      const tot = Object.values(r.bands).reduce((s, v) => s + v, 0) || 1;
      for (const b of ['холодна', 'помірна', 'жарка']) if (r.bands[b]) h += bar(b + ' смуга', r.bands[b] / tot, b === 'жарка' ? '#d9822b' : b === 'помірна' ? '#6aa84f' : '#6fa8dc');
      if (r.water) h += row('На мілководді', Math.round(r.water * 100) + '%');
    }
    const by = Object.entries(sp.eatenBy).sort((a, b) => b[1] - a[1]), bsum = by.reduce((s, [, v]) => s + v, 0);
    h += '<h3>Хто її їсть</h3>';
    h += by.length ? by.slice(0, 10).map(([id, v]) => bar(animalLink(w, +id), v / bsum, w.species[+id].color)).join('') : '<div class="muted">Ще ніхто.</div>';
    if (sp.poll === 'insect') h += '<div class="muted" style="font-size:11px;margin-top:4px">Нектар цієї рослини їсть джміль — і за це запилює її.</div>';
    if (sp.poisoned) h += row('☠️ Отруїлись, скуштувавши', Object.entries(sp.poisoned).sort((a, b) => b[1] - a[1]).slice(0, 8).map(([id, n]) => `${animalLink(w, +id)} ${n}`).join(', ') + ' <span class="muted">(після цього уникають її)</span>');
    h += '<h3>Середні риси і чим відрізняється від предків</h3>';
    h += `<table class="genes"><tr><th>Риса</th><th>${root === sp ? 'на старті' : 'предок на старті'}</th>${sp.parent !== null ? '<th>коли виникла</th>' : ''}<th>зараз</th></tr>`;
    const G = P.GENES.map((d) => ({ key: d.key, name: d.name, unit: d.unit, min: d.lo, max: d.hi }));
    h += geneRows(G, root.founder, sp.parent !== null ? sp.founder : null, sp.mean || sp.founder) + '</table>';
    return { html: h, draw: () => {
      lineChart($('encPop'), [{ name: sp.name, color: sp.color, vals: w.history.map((p) => (p.flora && p.flora[sp.id]) || 0) }], { mark: sp.extinct });
      miniMap($('encMap'), r ? r.sample : [], sp.color);
    } };
  }

  function renderCard() {
    const w = W(), el = $('encCard');
    if (!cur) { el.innerHTML = '<div class="muted">Оберіть вид у списку ліворуч.</div>'; return; }
    const sp = cur.kind === 'a' ? w.species[cur.id] : w.flora && w.flora.species[cur.id];
    if (!sp) { el.innerHTML = ''; return; }
    const c = cur.kind === 'a' ? animalCard(w, sp) : plantCard(w, sp);
    el.innerHTML = c.html; c.draw();
  }

  // ---------- Родовідне дерево ----------
  function renderTree() {
    const w = W(), list = kind === 'a' ? w.species : (w.flora ? w.flora.species : []);
    const cnt = kind === 'a' ? liveCounts(w).a : liveCounts(w).p;
    const rows = [];
    const visit = (sp, depth) => { rows.push({ sp, depth }); for (const c of sp.children) visit(list[c], depth + 1); };
    for (const sp of list) if (sp.parent === null && (treeAll || sp.children.length)) visit(sp, 0);
    const box = $('encTree');
    if (!rows.length) { box.innerHTML = `<div class="muted">Нових видів ${kind === 'a' ? 'тварин' : 'рослин'} ще не було — дерево з'явиться, коли якийсь вид розділиться. Можна ввімкнути «усі види».</div>`; return; }
    const Wd = Math.max(600, box.clientWidth || 900), LBL = 260, RH = 20, Hd = rows.length * RH + 30;
    const t1 = Math.max(w.tick, 360), X = (t) => LBL + 10 + (t / t1) * (Wd - LBL - 30);
    const yOf = new Map(rows.map((r, k) => [r.sp.id, 20 + k * RH + RH / 2]));
    let s = `<svg width="${Wd}" height="${Hd}" class="tree">`;
    for (let y = 0; y <= Math.floor(t1 / 360); y += Math.max(1, Math.ceil(t1 / 360 / 10))) s += `<line x1="${X(y * 360)}" y1="12" x2="${X(y * 360)}" y2="${Hd}" stroke="#2c323b"/><text x="${X(y * 360) + 2}" y="10" class="tk">рік ${y + 1}</text>`;
    for (const { sp, depth } of rows) {
      const y = yOf.get(sp.id), end = sp.extinct != null && !(cnt[sp.id] > 0) ? sp.extinct : w.tick;
      if (sp.parent !== null && yOf.has(sp.parent)) s += `<path d="M${X(sp.born)},${yOf.get(sp.parent)} L${X(sp.born)},${y}" stroke="#7d8793" fill="none"/>`;
      s += `<line x1="${X(sp.born)}" y1="${y}" x2="${Math.max(X(end), X(sp.born) + 2)}" y2="${y}" stroke="${sp.color}" stroke-width="7" stroke-linecap="round" opacity="${cnt[sp.id] > 0 ? 1 : 0.45}"/>`;
      if (!(cnt[sp.id] > 0)) s += `<text x="${X(end) + 6}" y="${y + 4}" class="tk">†</text>`;
      s += `<text x="${4 + depth * 12}" y="${y + 4}" class="nm" data-enc="${kind}:${sp.id}">${esc(sp.name)}</text>`;
    }
    box.innerHTML = s + '</svg>';
  }

  // ---------- Загальні графіки ----------
  function renderCharts() {
    const w = W(), H = w.history;
    lineChart($('gDiet'), [
      { name: 'травоїдні', color: '#6aa84f', vals: H.map((p) => p.herb || 0) },
      { name: 'всеїдні', color: '#e0b84a', vals: H.map((p) => p.omni || 0) },
      { name: 'хижаки й комахоїдні', color: '#d9534f', vals: H.map((p) => p.pred || 0) }]);
    lineChart($('gRes'), [
      { name: 'зелень (усі рослини)', color: '#3fa34d', vals: H.map((p) => p.plants || 0) },
      { name: 'комахи', color: '#c48a3a', vals: H.map((p) => p.insects || 0) },
      { name: 'планктон, криль і дрібна риба', color: '#4fc3d9', vals: H.map((p) => p.plankton || 0) }], { pct: true, max: 1 });
    lineChart($('gSp'), [
      { name: 'видів тварин', color: '#c9a0dc', vals: H.map((p) => p.nAnimalSp || (p.pop || []).filter((c) => c > 0).length) },
      { name: 'видів рослин', color: '#7cb518', vals: H.map((p) => p.nPlantSp || 0) }]);
    // групи рослин
    if (w.flora) {
      const F = w.flora, groups = Sim.Plants.GROUPS, series = groups.map(([g, name, color]) => ({ name, color, vals: H.map((p) => {
        if (!p.flora) return 0; let s = 0; for (let k = 0; k < p.flora.length; k++) if (F.species[k] && F.species[k].group === g) s += p.flora[k]; return s; }) }))
        .filter((s) => s.vals.some((v) => v > 0)).sort((a, b) => b.vals[b.vals.length - 1] - a.vals[a.vals.length - 1]);
      lineChart($('gPl'), series.slice(0, 6));
    }
  }

  // ---------- Керування ----------
  function render() {
    if ($('enc').hidden) return;
    document.querySelectorAll('#encTabs button').forEach((b) => b.classList.toggle('on', b.dataset.tab === tab));
    document.querySelectorAll('#encKind button').forEach((b) => b.classList.toggle('on', b.dataset.kind === kind));
    $('encSpecies').hidden = tab !== 'species'; $('encTreeBox').hidden = tab !== 'tree'; $('encCharts').hidden = tab !== 'charts';
    $('encKind').style.visibility = tab === 'charts' ? 'hidden' : 'visible';
    if (tab === 'species') { renderList(); renderCard(); } else if (tab === 'tree') renderTree(); else renderCharts();
  }
  function open(k, id) {
    kind = k; cur = { kind: k, id }; tab = 'species';
    if (window.simUI) window.simUI.showEnc(); else $('enc').hidden = false;
    render(); window.scrollTo({ top: 0 });
  }
  function init() {
    $('encTabs').onclick = (e) => { const b = e.target.closest('button'); if (b) { tab = b.dataset.tab; render(); } };
    $('encKind').onclick = (e) => { const b = e.target.closest('button'); if (b) { kind = b.dataset.kind; if (!cur || cur.kind !== kind) cur = null; render(); } };
    $('encSearch').oninput = (e) => { query = e.target.value; renderList(); };
    $('encDead').onchange = (e) => { showDead = e.target.checked; renderList(); };
    $('encTreeAll').onchange = (e) => { treeAll = e.target.checked; renderTree(); };
    $('enc').addEventListener('click', (e) => {
      const ex = e.target.closest('[data-export]');
      if (ex) {
        const w = W(), id = +ex.dataset.export, grp = Sim.exportGroup(w, id, 6);
        window.simUI.saveJson(`gurt_${w.species[id].key}_${id}.json`, JSON.stringify(grp));
        return;
      }
      const s = e.target.closest('[data-show]');
      if (s && window.simUI) { const w = W(), id = +s.dataset.show, a = w.agents.find((x) => x.alive && x.species === id); if (a) window.simUI.showAgent(a); }
    });
  }
  window.Enc = { init, render, open, renderCharts };
})();
