// Інтерфейс: карта з шарами, істоти, повзунок швидкості, графік, опис клітинки.
(function () {
  'use strict';
  const SCALE = 3; // пікселів на клітинку
  const SPEEDS = [0.25, 0.5, 1, 2, 5, 10, 20, 50, 100, 200]; // днів за кадр
  const $ = (id) => document.getElementById(id);
  const lerp = (a, b, t) => a + (b - a) * t;
  const ramp = (stops, v) => {
    if (v <= stops[0][0]) return stops[0][1];
    for (let k = 1; k < stops.length; k++) if (v <= stops[k][0]) {
      const [v0, c0] = stops[k - 1], [v1, c1] = stops[k], t = (v - v0) / (v1 - v0);
      return [lerp(c0[0], c1[0], t), lerp(c0[1], c1[1], t), lerp(c0[2], c1[2], t)];
    }
    return stops[stops.length - 1][1];
  };
  const SEA = (d) => ramp([[-5000, [12, 30, 70]], [-1500, [20, 60, 120]], [0, [60, 120, 175]]], d);

  // Шари карти: колір клітинки + легенда
  const VIEWS = {
    terrain: { name: 'Рельєф', min: '0 м', max: '2 000+ м',
      grad: [[0, [70, 130, 70]], [0.35, [150, 160, 90]], [0.7, [140, 110, 80]], [1, [235, 235, 235]]],
      color: (w, i) => w.land[i] ? ramp(VIEWS.terrain.grad, w.elev[i] / 2000) : SEA(w.elev[i]) },
    temp: { name: 'Температура', min: '−40°', max: '+45°',
      grad: [[0, [60, 70, 200]], [0.35, [150, 200, 255]], [0.47, [245, 245, 245]], [0.7, [255, 200, 90]], [1, [200, 30, 30]]],
      color: (w, i) => { const c = ramp(VIEWS.temp.grad, (w.temp[i] + 40) / 85); return w.land[i] ? c : c.map((v) => v * 0.72); } },
    plants: { name: 'Рослини', min: 'голо', max: 'густо',
      grad: [[0, [150, 125, 95]], [0.5, [120, 170, 80]], [1, [30, 120, 40]]],
      color: (w, i) => {
        if (!w.land[i]) return SEA(w.elev[i]);
        const c = ramp(VIEWS.plants.grad, w.plants[i]);
        return w.temp[i] < -3 ? c.map((v) => lerp(v, 240, 0.55)) : c;   // сніг
      } },
    insects: { name: 'Комахи й черви', min: 'мало', max: 'багато',
      grad: [[0, [60, 50, 45]], [1, [230, 160, 60]]],
      color: (w, i) => w.land[i] ? ramp(VIEWS.insects.grad, (w.insects[i] + w.worms[i]) / 1.6) : SEA(w.elev[i]) },
    weather: { name: 'Погода', min: 'дощ · гроза · сніг · мороз', max: 'спека · посуха',
      grad: [[0, [60, 120, 255]], [0.2, [170, 90, 230]], [0.4, [245, 245, 255]], [0.6, [120, 230, 255]], [0.8, [255, 70, 40]], [1, [220, 150, 50]]],
      color: (w, i) => {
        let c = w.land[i] ? ramp(VIEWS.terrain.grad, w.elev[i] / 2000).map((v) => v * 0.55) : SEA(w.elev[i]).map((v) => v * 0.6);
        const mix = (col, f) => { c = c.map((v, k) => lerp(v, col[k], Math.min(1, f))); };
        if (w.dry[i] > 0.02) mix([220, 150, 50], w.dry[i] * 1.2);
        if (w.wTemp[i] > 2) mix([255, 70, 40], (w.wTemp[i] - 2) / 7);
        if (w.wTemp[i] < -5 && w.rain[i] < 0.05) mix([120, 230, 255], (-w.wTemp[i] - 5) / 6);
        if (w.rain[i] > 0.02) mix(w.storm[i] > 0.05 ? [170, 90, 230] : (w.temp[i] - w.wTemp[i] > 0 ? [60, 120, 255] : [245, 245, 255]), w.rain[i] * 1.3);
        return c;
      } },
    plankton: { name: 'Планктон', min: 'мало', max: 'багато',
      grad: [[0, [15, 25, 60]], [1, [80, 230, 230]]],
      color: (w, i) => w.land[i] ? [70, 70, 70] : ramp(VIEWS.plankton.grad, w.plankton[i]) },
  };

  let world, paused = false, view = 'terrain', selected = null, lastCell = null, carry = 0, seed = 1;
  const map = $('map'), ctx = map.getContext('2d');
  const chart = $('chart'), cctx = chart.getContext('2d');
  let bg, bgData;

  function newWorld() {
    world = Sim.createWorld({ seed: seed++ });
    window.simWorld = world;   // для перевірок з консолі браузера
    map.width = world.W * SCALE; map.height = world.H * SCALE;
    bg = document.createElement('canvas'); bg.width = world.W; bg.height = world.H;
    bgData = bg.getContext('2d').createImageData(world.W, world.H);
    selected = null; lastCell = null;
    renderInfo();
    drawBands();
  }

  function drawBands() {
    const B = World.BANDS, parts = [[0, B.coldL, 'холодна'], [B.coldL, B.hotL, 'помірна'], [B.hotL, B.hotR, 'жарка'], [B.hotR, B.coldR, 'помірна'], [B.coldR, 1, 'холодна']];
    $('bands').innerHTML = parts.map(([a, b, n]) => `<div style="width:${(b - a) * 100}%">${n}</div>`).join('');
  }

  function drawLegend() {
    const v = VIEWS[view], lg = $('legend'), c = lg.getContext('2d');
    lg.width = 200; lg.height = 1;
    const img = c.createImageData(200, 1);
    for (let x = 0; x < 200; x++) { const col = ramp(v.grad, x / 199); img.data.set([col[0], col[1], col[2], 255], x * 4); }
    c.putImageData(img, 0, 0);
    $('legendText').innerHTML = `<span>${v.min}</span><span>${v.max}</span>`;
    document.querySelectorAll('#views button').forEach((b) => b.classList.toggle('on', b.dataset.view === view));
  }

  function drawMap() {
    const d = bgData.data, colorFn = VIEWS[view].color;
    for (let i = 0; i < world.N; i++) {
      const c = colorFn(world, i);
      d[i * 4] = c[0]; d[i * 4 + 1] = c[1]; d[i * 4 + 2] = c[2]; d[i * 4 + 3] = 255;
    }
    bg.getContext('2d').putImageData(bgData, 0, 0);
    ctx.imageSmoothingEnabled = false;
    ctx.drawImage(bg, 0, 0, map.width, map.height);
    if ($('showAgents').checked) {
      for (const a of world.agents) {
        ctx.fillStyle = world.species[a.species].color;
        const r = a.g.mass > 30 ? 2.5 : a.g.mass > 5 ? 2 : 1.5;
        ctx.fillRect(a.x * SCALE - r, a.y * SCALE - r, r * 2, r * 2);
      }
    }
    if (selected && selected.alive) {
      ctx.strokeStyle = '#fff'; ctx.lineWidth = 2;
      ctx.beginPath(); ctx.arc(selected.x * SCALE, selected.y * SCALE, 9, 0, Math.PI * 2); ctx.stroke();
    }
  }

  function drawChart() {
    const dpr = window.devicePixelRatio || 1, w = chart.clientWidth, h = chart.clientHeight;
    if (chart.width !== Math.round(w * dpr)) { chart.width = Math.round(w * dpr); chart.height = Math.round(h * dpr); }
    cctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    cctx.fillStyle = '#1d2128'; cctx.fillRect(0, 0, w, h);
    const hist = world.history.slice(-720);
    if (hist.length < 2) return;
    let max = 1;
    for (const p of hist) for (const v of p.pop) max = Math.max(max, v);
    const line = (key, color, frac) => {
      cctx.strokeStyle = color; cctx.lineWidth = 1.5; cctx.beginPath();
      hist.forEach((p, k) => {
        const x = (k / (hist.length - 1)) * (w - 8) + 4;
        const v = typeof key === 'number' ? p.pop[key] || 0 : p[key];
        const y = h - 18 - (frac ? v : v / max) * (h - 28);
        k ? cctx.lineTo(x, y) : cctx.moveTo(x, y);
      });
      cctx.stroke();
    };
    line('plants', '#3fa34d', true); line('insects', '#c48a3a', true); line('plankton', '#4fc3d9', true);
    world.species.forEach((sp) => line(sp.id, sp.color));
    cctx.fillStyle = '#9aa3ad'; cctx.font = '11px system-ui';
    const y0 = Math.floor(hist[0].tick / 360) + 1, y1 = Math.floor(hist[hist.length - 1].tick / 360) + 1;
    cctx.fillText(`рік ${y0}`, 4, h - 4);
    cctx.textAlign = 'right'; cctx.fillText(`рік ${y1} · шкала істот до ${max}`, w - 4, h - 4); cctx.textAlign = 'left';
  }

  function renderStats() {
    const c = Sim.counts(world), d = Sim.dateOf(world), pct = (v) => Math.round(v * 100) + '%';
    const h = world.history[world.history.length - 1] || {};
    $('speciesList').innerHTML = world.species.map((sp) =>
      `<div class="row"><span><i class="dot" style="background:${sp.color}"></i>${sp.name}${sp.extinct !== null ? ' <span class="muted">(вимер)</span>' : ''}</span><span>${c[sp.id]}</span></div>`).join('');
    $('cPlants').textContent = pct(h.plants || 0); $('cInsects').textContent = pct(h.insects || 0); $('cPlankton').textContent = pct(h.plankton || 0);
    $('date').textContent = `рік ${d.year}, день ${d.day} · ${d.season}`;
  }

  // ---------- Клік по карті ----------
  map.addEventListener('click', (e) => {
    const r = map.getBoundingClientRect();
    const x = ((e.clientX - r.left) / r.width) * world.W, y = ((e.clientY - r.top) / r.height) * world.H;
    let best = null, bd = 2 * 2;
    for (const a of world.agents) { const d = (a.x - x) ** 2 + (a.y - y) ** 2; if (d < bd) { bd = d; best = a; } }
    selected = best; lastCell = { x, y };
    renderInfo();
  });
  const row = (k, v) => `<div class="row"><span class="muted">${k}</span><span>${v}</span></div>`;
  const OCEAN = { 1: 'океан 1', 2: 'океан 2', 3: 'океан 3', 9: 'озеро / затока' };
  function renderInfo() {
    const el = $('info');
    if (!world || !lastCell) { el.innerHTML = '<h2>Клітинка / істота</h2><div class="muted">Клацніть на карту.</div>'; return; }
    const i = Sim.cellIndex(world, lastCell.x, lastCell.y);
    if (i < 0) return;
    const km = (v) => Math.round(v * world.cellKm).toLocaleString('uk-UA');
    let html = '<h2>Клітинка</h2>';
    html += row('Місце', `${km(Math.floor(lastCell.x))} км, ${km(Math.floor(lastCell.y))} км`);
    html += row('Кліматична смуга', Sim.bandName((Math.floor(lastCell.x) + 0.5) / world.W));
    if (world.land[i]) {
      html += row('Тип', 'суша') + row('Висота', Math.round(world.elev[i]) + ' м');
      html += row('До моря', km(world.coast[i]) + ' км');
    } else {
      html += row('Тип', OCEAN[world.ocean[i]] || 'вода') + row('Глибина', Math.round(-world.elev[i]) + ' м');
    }
    html += row('Температура зараз', world.temp[i].toFixed(1) + '°');
    html += row('Погода', World.weatherAt(world, i));
    if (world.land[i]) html += row('Вода в ґрунті', Math.round(world.soil[i] * 100) + '%');
    html += row('Зима / літо', `${world.tWinter[i].toFixed(0)}° / ${world.tSummer[i].toFixed(0)}°`);
    if (world.land[i]) {
      html += row('Вологість', Math.round(world.moisture[i] * 100) + '%');
      html += row('Рослини', Math.round(world.plants[i] * 100) + '%');
      html += row('Комахи / черви', `${Math.round(world.insects[i] * 100)}% / ${Math.round(world.worms[i] * 100)}%`);
    } else html += row('Планктон', Math.round(world.plankton[i] * 100) + '%');
    if (world.carrion[i] > 0.5) html += row('Падаль', world.carrion[i].toFixed(0));
    if (selected) {
      const a = selected, sp = world.species[a.species], g = a.g, ph = a.ph;
      const f1 = (v) => (Math.abs(v) >= 100 ? Math.round(v) : Math.abs(v) >= 10 ? v.toFixed(1) : v.toFixed(2));
      html += `<h2 style="margin-top:12px">Істота №${a.id}</h2>`;
      html += row('Вид', `<i class="dot" style="background:${sp.color}"></i>${sp.name}`);
      html += row('Тіло', Genome.BODIES[g.body].name) + row('Стать', a.sex === 'F' ? 'самка' : 'самець');
      html += row('Стан', a.alive ? 'жива' : `загинула (${a.cause})`);
      html += row('Вік', `${Math.floor(a.age / 360)} р. ${a.age % 360} дн. (живуть ~${Math.round(g.lifespan / 360)} р.)`);
      html += row('Енергія', `${Math.round(100 * a.energy / ph.maxEnergy)}%` + (a.energy < ph.maxEnergy * 0.4 ? ' — голодна' : ''));
      html += row('Що робить', a.action);
      if (a.pregnant) html += row('Вагітна', `ще ${a.pregnant.left} дн.`);
      html += row('Мама / тато', `${a.mom ? '№' + a.mom : '—'} / ${a.dad ? '№' + a.dad : '—'}`) + row('Дітей', a.children);
      html += '<h2 style="margin-top:12px">Тіло з генома</h2>';
      html += row('Швидкість', Math.round(ph.kmPerDay) + ' км/день') + row('Зір', f1(ph.sight * world.cellKm / 1) + ' км');
      html += row('Їсть на день', f1(ph.metab) + ' порц.') + row('Запас енергії', `~${Math.round(ph.maxEnergy / ph.metab)} дн.`);
      html += row('Перетравлює', `рослини ${Math.round(ph.plantEff * 100)}%, м'ясо ${Math.round(ph.meatEff * 100)}%`);
      html += row('Мозок', Math.round(g.brain) + ' нейронів');
      html += '<h2 style="margin-top:12px">Геном</h2>';
      for (const d of Genome.GENES) html += row((d.human ? '★ ' : '') + d.name, f1(g[d.key]) + (d.unit ? ' ' + d.unit : ''));
      html += '<div class="muted" style="font-size:11px">★ — «людські» риси</div>';
    }
    el.innerHTML = html;
  }

  // ---------- Керування ----------
  $('views').innerHTML = Object.entries(VIEWS).map(([k, v]) => `<button data-view="${k}">${v.name}</button>`).join('');
  document.querySelectorAll('#views button').forEach((b) => (b.onclick = () => { view = b.dataset.view; drawLegend(); }));
  $('pause').onclick = () => { paused = !paused; $('pause').textContent = paused ? '▶ Далі' : '⏸ Пауза'; };
  $('restart').onclick = newWorld;
  const speedLabel = () => { const s = SPEEDS[+$('speed').value]; $('speedLabel').textContent = s < 1 ? `1 день за ${Math.round(1 / s)} кадри` : `${s} дн. за кадр`; };
  $('speed').oninput = speedLabel;

  let frameNo = 0;
  function frame() {
    if (!paused) {
      carry += SPEEDS[+$('speed').value];
      const t0 = performance.now();
      while (carry >= 1 && performance.now() - t0 < 45) { Sim.step(world); carry--; }
      if (carry > 5) carry = 0; // комп'ютер не встигає — не накопичуємо борг
    }
    drawMap(); drawChart(); renderStats();
    if (lastCell && frameNo++ % 10 === 0) renderInfo();
    requestAnimationFrame(frame);
  }

  newWorld(); drawLegend(); speedLabel(); requestAnimationFrame(frame);
})();
