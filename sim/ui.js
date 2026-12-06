// Інтерфейс етапу 0: карта, точки-істоти, повзунок швидкості, графік чисельності.
(function () {
  'use strict';
  const SCALE = 6; // пікселів на клітинку
  const SPEEDS = [0.25, 0.5, 1, 2, 5, 10, 20, 50, 100, 200, 500]; // днів за кадр
  const $ = (id) => document.getElementById(id);

  let world, paused = false, view = 'plants', selected = null, carry = 0, seed = 1;
  const map = $('map'), ctx = map.getContext('2d');
  const chart = $('chart'), cctx = chart.getContext('2d');
  let bg, bgData;

  function newWorld() {
    world = Sim.createWorld({ seed: seed++ });
    map.width = world.W * SCALE; map.height = world.H * SCALE;
    bg = document.createElement('canvas'); bg.width = world.W; bg.height = world.H;
    bgData = bg.getContext('2d').createImageData(world.W, world.H);
    selected = null;
    renderInfo(null);
  }

  // ---------- Кольори клітинок ----------
  function tempColor(t) {
    // −40 синій → 0 білий → +45 червоний
    if (t < 0) { const k = Math.min(1, -t / 40); return [255 - 200 * k, 255 - 140 * k, 255]; }
    const k = Math.min(1, t / 45); return [255, 255 - 200 * k, 255 - 230 * k];
  }
  function drawBackground() {
    const d = bgData.data, { land, plants, temp, height } = world;
    for (let i = 0; i < land.length; i++) {
      let r, g, b;
      if (!land[i]) { r = 22; g = 60; b = 110; }
      else if (view === 'temp') { [r, g, b] = tempColor(temp[i]); }
      else {
        const p = plants[i], h = height[i];
        r = 120 - 80 * p + h * 60; g = 95 + 80 * p + h * 40; b = 60 - 20 * p + h * 50;
        if (temp[i] < -5) { const s = Math.min(1, (-5 - temp[i]) / 20) * 0.7; r += (235 - r) * s; g += (240 - g) * s; b += (245 - b) * s; }
      }
      d[i * 4] = r; d[i * 4 + 1] = g; d[i * 4 + 2] = b; d[i * 4 + 3] = 255;
    }
    bg.getContext('2d').putImageData(bgData, 0, 0);
  }

  function drawMap() {
    drawBackground();
    ctx.imageSmoothingEnabled = false;
    ctx.drawImage(bg, 0, 0, map.width, map.height);
    for (const a of world.agents) {
      ctx.fillStyle = a.type === Sim.HERB ? '#ffd84a' : '#ff4040';
      const r = a.type === Sim.HERB ? 2 : 3;
      ctx.fillRect(a.x * SCALE - r, a.y * SCALE - r, r * 2, r * 2);
    }
    if (selected && selected.alive) {
      ctx.strokeStyle = '#fff'; ctx.lineWidth = 2;
      ctx.beginPath(); ctx.arc(selected.x * SCALE, selected.y * SCALE, 8, 0, Math.PI * 2); ctx.stroke();
    }
  }

  function drawChart() {
    const dpr = window.devicePixelRatio || 1;
    const w = chart.clientWidth, h = chart.clientHeight;
    if (chart.width !== w * dpr) { chart.width = w * dpr; chart.height = h * dpr; }
    cctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    cctx.fillStyle = '#1d2128'; cctx.fillRect(0, 0, w, h);
    const hist = world.history.slice(-600);
    if (hist.length < 2) return;
    let max = 1;
    for (const p of hist) max = Math.max(max, p.herb, p.pred);
    const line = (key, color, scale) => {
      cctx.strokeStyle = color; cctx.lineWidth = 1.5; cctx.beginPath();
      hist.forEach((p, k) => {
        const x = (k / (hist.length - 1)) * (w - 8) + 4;
        const y = h - 18 - (scale ? p[key] * (h - 28) : (p[key] / max) * (h - 28));
        k ? cctx.lineTo(x, y) : cctx.moveTo(x, y);
      });
      cctx.stroke();
    };
    line('plants', '#3fa34d', true);
    line('herb', '#ffd84a');
    line('pred', '#ff4040');
    cctx.fillStyle = '#9aa3ad'; cctx.font = '11px system-ui';
    const y0 = Math.floor(hist[0].tick / 360) + 1, y1 = Math.floor(hist[hist.length - 1].tick / 360) + 1;
    cctx.fillText(`рік ${y0}`, 4, h - 4);
    cctx.textAlign = 'right'; cctx.fillText(`рік ${y1} · макс ${max} істот`, w - 4, h - 4); cctx.textAlign = 'left';
  }

  function renderStats() {
    const c = Sim.counts(world), d = Sim.dateOf(world);
    $('cHerb').textContent = c.herb; $('cPred').textContent = c.pred;
    $('cPlants').textContent = Math.round(c.plants * 100) + '%';
    $('date').textContent = `рік ${d.year}, день ${d.day} · ${d.season}`;
  }

  // ---------- Клік по карті ----------
  map.addEventListener('click', (e) => {
    const r = map.getBoundingClientRect();
    const x = ((e.clientX - r.left) / r.width) * world.W, y = ((e.clientY - r.top) / r.height) * world.H;
    let best = null, bd = 2.5 * 2.5;
    for (const a of world.agents) {
      const d = (a.x - x) ** 2 + (a.y - y) ** 2;
      if (d < bd) { bd = d; best = a; }
    }
    selected = best;
    renderInfo({ x, y });
  });
  let lastCell = null;
  function renderInfo(cell) {
    if (cell) lastCell = cell;
    const el = $('info');
    if (!world || !lastCell) { el.innerHTML = '<h2>Клітинка / істота</h2><div class="muted">Клацніть на карту.</div>'; return; }
    const i = Sim.cellIndex(world, lastCell.x, lastCell.y);
    let html = '<h2>Клітинка</h2>';
    html += row('Місце', `${Math.floor(lastCell.x)}, ${Math.floor(lastCell.y)}`);
    html += row('Тип', world.land[i] ? 'суша' : 'вода');
    html += row('Температура', world.temp[i].toFixed(1) + '°');
    if (world.land[i]) html += row('Рослини', Math.round(world.plants[i] * 100) + '%');
    if (selected) {
      const a = selected, name = a.type === Sim.HERB ? 'Травоїдна істота' : 'Дрібний хижак';
      html += `<h2 style="margin-top:12px">Істота №${a.id}</h2>`;
      html += row('Вид', name);
      html += row('Стан', a.alive ? 'жива' : `загинула (${a.cause})`);
      html += row('Вік', `${a.age} дн. з ~${a.maxAge}`);
      html += row('Енергія', a.energy.toFixed(1));
      html += row('Що робить', a.action);
      html += row('Батько/мати', a.parent ? '№' + a.parent : 'перше покоління');
    }
    el.innerHTML = html;
  }
  const row = (k, v) => `<div class="row"><span class="muted">${k}</span><span>${v}</span></div>`;

  // ---------- Керування ----------
  $('pause').onclick = () => { paused = !paused; $('pause').textContent = paused ? '▶ Далі' : '⏸ Пауза'; };
  $('restart').onclick = newWorld;
  const speedLabel = () => { const s = SPEEDS[+$('speed').value]; $('speedLabel').textContent = s < 1 ? `1 день за ${Math.round(1 / s)} кадри` : `${s} дн. за кадр`; };
  $('speed').oninput = speedLabel;
  document.querySelectorAll('[data-view]').forEach((b) => (b.onclick = () => { view = b.dataset.view; }));

  function frame() {
    if (!paused) {
      carry += SPEEDS[+$('speed').value];
      const t0 = performance.now();
      while (carry >= 1 && performance.now() - t0 < 40) { Sim.step(world); carry--; }
      if (carry > 5) carry = 0; // комп'ютер не встигає — не накопичуємо борг
    }
    drawMap(); drawChart(); renderStats();
    if (selected && world.tick % 5 === 0) renderInfo();
    requestAnimationFrame(frame);
  }

  newWorld(); speedLabel(); requestAnimationFrame(frame);
})();
