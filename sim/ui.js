// Інтерфейс: карта з шарами, істоти, повзунок швидкості, графік, опис клітинки.
(function () {
  'use strict';
  const SCALE = 5; // пікселів на клітинку (карта 1500×1500)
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
    flora: { name: 'Види рослин', min: 'колір — група рослин (список праворуч)', max: 'блідіше — рідше',
      grad: [[0, [79, 154, 58]], [0.2, [31, 106, 69]], [0.4, [181, 213, 90]], [0.6, [42, 157, 143]], [0.8, [231, 111, 81]], [1, [201, 180, 88]]],
      color: (w, i) => {
        const base = w.land[i] ? [150, 135, 110] : SEA(w.elev[i]);
        const sp = Sim.Plants && w.flora ? Sim.Plants.dominant(w, i) : null;
        if (!sp) return base;
        if (!sp.rgb) { const n = parseInt(sp.color.slice(1), 16); sp.rgb = [(n >> 16) & 255, (n >> 8) & 255, n & 255]; }
        const f = Math.min(1, (w.land[i] ? w.plants[i] / Math.max(0.05, w.plantCap[i]) : 0.6) * 1.3);
        return base.map((v, k) => lerp(v, sp.rgb[k], 0.25 + 0.75 * f));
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
  // кожен новий світ — випадковий (номер видно на екрані: щоб повторити світ, введіть його номер)
  const randomSeed = () => 1 + Math.floor(Math.random() * 999999);
  const map = $('map'), ctx = map.getContext('2d');
  const chart = $('chart'), cctx = chart.getContext('2d');
  let bgLand, bgWater, landData, waterData, comp, nearLand, nearWater;
  // Детальні береги з мапи Fij (малюються поверх, тому краї чіткі)
  const landMask = new Image(); let maskReady = false;
  let detail = null;   // детальна тінь рельєфу + лінія берега (1500×1500), будується один раз
  landMask.onload = () => { maskReady = true; detail = buildDetail(); };

  function buildDetail() {
    const N = landMask.width, c = mkCanvas(N, N), x2 = c.getContext('2d');
    x2.drawImage(landMask, 0, 0);
    const alpha = x2.getImageData(0, 0, N, N).data;
    // горбки: кілька шарів плавного шуму
    const h = new Float32Array(N * N), rnd = World.mulberry32(7);
    for (const [cell, amp] of [[90, 1], [40, 0.55], [16, 0.3], [6, 0.15]]) {
      const gw = Math.ceil(N / cell) + 2, g = new Float32Array(gw * gw);
      for (let k = 0; k < g.length; k++) g[k] = rnd();
      for (let y = 0; y < N; y++) {
        const fy = y / cell, iy = fy | 0, ty = fy - iy, sy = ty * ty * (3 - 2 * ty);
        for (let x = 0; x < N; x++) {
          const fx = x / cell, ix = fx | 0, tx = fx - ix, sx = tx * tx * (3 - 2 * tx);
          const a = g[iy * gw + ix], b = g[iy * gw + ix + 1], cc = g[(iy + 1) * gw + ix], d = g[(iy + 1) * gw + ix + 1];
          h[y * N + x] += amp * ((a + (b - a) * sx) * (1 - sy) + (cc + (d - cc) * sx) * sy);
        }
      }
    }
    const img = x2.createImageData(N, N), o = img.data;
    for (let y = 1; y < N - 1; y++) for (let x = 1; x < N - 1; x++) {
      const i = y * N + x, A = alpha[i * 4 + 3];
      const shade = ((h[i - 1] - h[i + 1]) + (h[i - N] - h[i + N])) * 260;   // світло зліва-згори
      let v = 128 + shade, al = A > 127 ? 255 : 0;
      // лінія берега: суша поруч із водою
      if (A > 127 && (alpha[(i - 1) * 4 + 3] < 128 || alpha[(i + 1) * 4 + 3] < 128 || alpha[(i - N) * 4 + 3] < 128 || alpha[(i + N) * 4 + 3] < 128)) v = 40;
      o[i * 4] = o[i * 4 + 1] = o[i * 4 + 2] = Math.max(0, Math.min(255, v)); o[i * 4 + 3] = al;
    }
    x2.clearRect(0, 0, N, N); x2.putImageData(img, 0, 0);
    return c;
  }
  landMask.src = window.SADOCHOK_LAND_HD;

  // Для кожної клітинки — найближча клітинка суші і найближча клітинка води.
  // Потрібно, щоб кольори суші й моря не «розтікались» одне в одне біля берега.
  function nearestOf(w, wantLand) {
    const near = new Int32Array(w.N).fill(-1), q = [];
    for (let i = 0; i < w.N; i++) if ((w.land[i] === 1) === wantLand) { near[i] = i; q.push(i); }
    for (let h = 0; h < q.length; h++) {
      const i = q[h], x = i % w.W, y = (i - x) / w.W;
      for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) {
        const ny = y + dy; if (ny < 0 || ny >= w.H) continue;
        const j = ny * w.W + ((x + dx + w.W) % w.W);
        if (near[j] < 0) { near[j] = near[i]; q.push(j); }
      }
    }
    return near;
  }
  const mkCanvas = (w, h) => { const c = document.createElement('canvas'); c.width = w; c.height = h; return c; };

  function newWorld(fixed) {
    seed = fixed > 0 ? Math.floor(fixed) : randomSeed();
    setWorld(Sim.createWorld({ seed, evolutionSpeed: +document.getElementById('evo').value }));
    saveNow();   // одразу запам'ятати новий світ (щоб після перезавантаження не повернувся старий)
  }
  function setWorld(w) {
    world = w; seed = w.simCfg.seed;
    document.getElementById('seedNow').textContent = seed;
    window.simWorld = world;   // для перевірок з консолі браузера
    map.width = world.W * SCALE; map.height = world.H * SCALE;
    bgLand = mkCanvas(world.W, world.H); bgWater = mkCanvas(world.W, world.H); comp = mkCanvas(map.width, map.height);
    landData = bgLand.getContext('2d').createImageData(world.W, world.H);
    waterData = bgWater.getContext('2d').createImageData(world.W, world.H);
    if (!nearLand) { nearLand = nearestOf(world, true); nearWater = nearestOf(world, false); }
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

  // Річки й озера: малюються один раз для світу (вони не змінюються)
  let hydroLayer = null, hydroWorld = null;
  function buildHydro() {
    const c = mkCanvas(map.width, map.height), x = c.getContext('2d'), W = world.W, S = SCALE;
    if (!world.river) return c;
    // центр клітинки трохи зсунутий (стало для кожної клітинки) — щоб річки звивались, а не йшли по сітці
    const jit = (i, k) => { let h = (i * 374761393 + k * 668265263) | 0; h = Math.imul(h ^ (h >>> 13), 1274126177); return ((h ^ (h >>> 16)) >>> 0) / 4294967296 - 0.5; };
    const P = (i) => [(i % W + 0.5 + 0.55 * jit(i, 1)) * S, (Math.floor(i / W) + 0.5 + 0.55 * jit(i, 2)) * S];
    const mid = (a, b) => [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2];
    const near = (a, b) => Math.abs((a % W) - (b % W)) <= 1;
    x.fillStyle = '#2f6fb3';                                // озера — округлі плями
    for (let i = 0; i < world.N; i++) if (!world.land[i] && world.ocean[i] === 9) {
      const [cx, cy] = P(i);
      x.beginPath(); x.ellipse(cx, cy, S * (0.75 + 0.2 * jit(i, 3)), S * (0.75 + 0.2 * jit(i, 4)), jit(i, 5) * 3, 0, Math.PI * 2); x.fill();
    }
    const show = (i) => world.river[i] && world.riverFlow[i] >= 9;   // (клітинки-«містки» на діагоналях не малюємо окремо)
    const hasUp = new Uint8Array(world.N);
    for (let i = 0; i < world.N; i++) if (show(i) && world.riverDown[i] >= 0) hasUp[world.riverDown[i]] = 1;
    let maxF = 1; for (let i = 0; i < world.N; i++) if (show(i)) maxF = Math.max(maxF, world.riverFlow[i]);
    x.strokeStyle = '#3f8fd8'; x.lineCap = 'round'; x.lineJoin = 'round';
    for (let i = 0; i < world.N; i++) {
      if (!show(i)) continue;
      const d = world.riverDown[i]; if (d < 0 || !near(i, d)) continue;
      const pi = P(i), pd = world.land[d] ? P(d) : [(d % W + 0.5) * S, (Math.floor(d / W) + 0.5) * S], m1 = mid(pi, pd);
      x.lineWidth = 0.8 + 2.8 * Math.sqrt(world.riverFlow[i] / maxF);
      x.beginPath();
      if (!hasUp[i]) { x.moveTo(pi[0], pi[1]); x.lineTo(m1[0], m1[1]); }   // витік
      else x.moveTo(m1[0], m1[1]);
      const dd = world.land[d] ? world.riverDown[d] : -1;
      if (dd >= 0 && show(d) && near(d, dd)) { const m2 = mid(pd, world.land[dd] ? P(dd) : [(dd % W + 0.5) * S, (Math.floor(dd / W) + 0.5) * S]); x.quadraticCurveTo(pd[0], pd[1], m2[0], m2[1]); }
      else x.lineTo(pd[0], pd[1]);                          // гирло: у море чи озеро
      x.stroke();
    }
    return c;
  }

  function drawMap() {
    const colorFn = VIEWS[view].color, dl = landData.data, dw = waterData.data;
    for (let i = 0; i < world.N; i++) {
      const cl = colorFn(world, nearLand[i]), cw = colorFn(world, nearWater[i]);
      dl[i * 4] = cl[0]; dl[i * 4 + 1] = cl[1]; dl[i * 4 + 2] = cl[2]; dl[i * 4 + 3] = 255;
      dw[i * 4] = cw[0]; dw[i * 4 + 1] = cw[1]; dw[i * 4 + 2] = cw[2]; dw[i * 4 + 3] = 255;
    }
    bgLand.getContext('2d').putImageData(landData, 0, 0);
    bgWater.getContext('2d').putImageData(waterData, 0, 0);
    // плавні кольори всередині + чіткі береги
    ctx.imageSmoothingEnabled = true; ctx.imageSmoothingQuality = 'high';
    ctx.drawImage(bgWater, 0, 0, map.width, map.height);
    if (maskReady) {
      const c = comp.getContext('2d');
      c.globalCompositeOperation = 'source-over'; c.clearRect(0, 0, comp.width, comp.height);
      c.imageSmoothingEnabled = true; c.imageSmoothingQuality = 'high';
      c.drawImage(bgLand, 0, 0, comp.width, comp.height);
      c.globalCompositeOperation = 'destination-in';
      c.drawImage(landMask, 0, 0, comp.width, comp.height);
      c.globalCompositeOperation = 'source-over';
      ctx.drawImage(comp, 0, 0);
      if (detail) {
        ctx.globalCompositeOperation = 'overlay'; ctx.globalAlpha = 0.55;
        ctx.drawImage(detail, 0, 0, map.width, map.height);
        ctx.globalCompositeOperation = 'source-over'; ctx.globalAlpha = 1;
      }
    } else {
      ctx.imageSmoothingEnabled = false;
      ctx.drawImage(bgLand, 0, 0, map.width, map.height);
    }
    if (hydroWorld !== world) { hydroLayer = buildHydro(); hydroWorld = world; }
    ctx.drawImage(hydroLayer, 0, 0);
    if ($('showAgents').checked) {
      for (const a of world.agents) {
        ctx.fillStyle = world.species[a.species].color;
        const r = a.g.mass > 30 ? 4 : a.g.mass > 5 ? 3.2 : 2.5;
        ctx.fillRect(a.x * SCALE - r, a.y * SCALE - r, r * 2, r * 2);
      }
    }
    if (selected && selected.alive) {
      ctx.strokeStyle = '#fff'; ctx.lineWidth = 2;
      ctx.beginPath(); ctx.arc(selected.x * SCALE, selected.y * SCALE, 14, 0, Math.PI * 2); ctx.stroke();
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
    // лише найчисленніші живі види, щоб графік читався
    const last = hist[hist.length - 1].pop;
    world.species.filter((sp) => (last[sp.id] || 0) > 0).sort((a, b) => last[b.id] - last[a.id]).slice(0, 10)
      .forEach((sp) => line(sp.id, sp.color));
    cctx.fillStyle = '#9aa3ad'; cctx.font = '11px system-ui';
    const y0 = Math.floor(hist[0].tick / 360) + 1, y1 = Math.floor(hist[hist.length - 1].tick / 360) + 1;
    cctx.fillText(`рік ${y0}`, 4, h - 4);
    cctx.textAlign = 'right'; cctx.fillText(`рік ${y1} · шкала істот до ${max}`, w - 4, h - 4); cctx.textAlign = 'left';
  }

  function renderStats() {
    const c = Sim.counts(world), d = Sim.dateOf(world), pct = (v) => Math.round(v * 100) + '%';
    const h = world.history[world.history.length - 1] || {};
    const alive = world.species.filter((sp) => c[sp.id] > 0).sort((a, b) => c[b.id] - c[a.id]);
    const dead = world.species.length - alive.length, TOP = 14;
    $('speciesList').innerHTML = alive.slice(0, TOP).map((sp) => {
      const from = sp.parent === null ? '' : `<div class="muted" style="font-size:11px;margin-left:16px">від: ${world.species[sp.parent].name}, рік ${Math.floor(sp.born / 360) + 1}</div>`;
      const dv = sp.divergence ? `<span class="muted" title="Наскільки гурти цього виду розійшлися між собою (100% — розділяться на два види)"> · ${Math.round(Math.min(1, sp.divergence) * 100)}%</span>` : '';
      return `<div class="row"><a href="#" data-enc="a:${sp.id}"><i class="dot" style="background:${sp.color}"></i>${sp.name}</a><span>${c[sp.id]}${dv}</span></div>${from}`;
    }).join('') + (alive.length > TOP ? `<div class="muted">… і ще ${alive.length - TOP} видів</div>` : '') +
      `<div class="muted" style="font-size:11px">% — наскільки вид близький до розділення на два</div>` +
      `<div class="muted" style="margin-top:6px">Видів живих: ${alive.length} · вимерлих: ${dead} · істот: ${world.agents.length}</div>`;
    if (world.flora) {
      const F = world.flora, fc = h.flora || Sim.Plants.counts(world), land = world.landCells || (world.landCells = world.land.reduce((s, v) => s + v, 0));
      const live = F.species.filter((sp) => fc[sp.id] > 0).sort((a, b) => fc[b.id] - fc[a.id]), PT = 10;
      const POLL = Sim.Plants.POLL;
      $('plantList').innerHTML = live.slice(0, PT).map((sp) => {
        const from = sp.parent === null ? '' : `<div class="muted" style="font-size:11px;margin-left:16px">від: ${F.species[sp.parent].name}, рік ${Math.floor(sp.born / 360) + 1}</div>`;
        return `<div class="row"><a href="#" data-enc="p:${sp.id}" title="${sp.latin} · ${sp.groupName} · запилення: ${POLL[sp.poll]}"><i class="dot" style="background:${sp.color}"></i>${sp.name}</a><span>${(100 * fc[sp.id] / land).toFixed(1)}%</span></div>${from}`;
      }).join('') + (live.length > PT ? `<div class="muted">… і ще ${live.length - PT} видів</div>` : '') +
        `<div class="muted" style="font-size:11px">% — яку частку суші займає (може рости разом з іншими)</div>` +
        `<div class="muted" style="margin-top:6px">Видів рослин живих: ${live.length} · вимерлих: ${F.species.length - live.length} · сортів: ${F.vars.filter((x) => x).length}</div>`;
    }
    const ev = (world.events || []).slice(-8).reverse();
    $('events').innerHTML = ev.length ? ev.map((e) => {
      const yr = Math.floor(e.tick / 360) + 1;
      if (e.plant !== undefined) {
        const P = world.flora.species, ps = P[e.plant];
        const txt = e.type === 'нова рослина' ? `з'явилась рослина <a href="#" data-enc="p:${ps.id}"><b>${ps.name}</b></a> (${e.cells} клітинок) від «${P[e.parent].name}»: ${ps.why}` : `вимерла рослина <a href="#" data-enc="p:${ps.id}">${ps.name}</a>`;
        return `<div style="padding:2px 0"><span class="muted">рік ${yr}:</span> 🌿 <i class="dot" style="background:${ps.color}"></i>${txt}</div>`;
      }
      const sp = world.species[e.species];
      if (e.type === 'переселенці') return `<div style="padding:2px 0"><span class="muted">рік ${yr}:</span> 🧳 <i class="dot" style="background:${sp.color}"></i>${e.count} гуртів <a href="#" data-enc="a:${sp.id}">${sp.name}</a> закинуто в ${e.band.replace(/а$/, 'у')} смугу (${e.why})</div>`;
      if (e.type === 'винахід' || e.type === 'звичка зникла') {
        const k = (Sim.SKILLS || []).find((x) => x.key === e.skill), nm = k ? k.name : e.skill;
        return `<div style="padding:2px 0"><span class="muted">рік ${yr}:</span> ${e.type === 'винахід' ? '💡' : '🕳️'} <i class="dot" style="background:${sp.color}"></i><a href="#" data-enc="a:${sp.id}">${sp.name}</a>: ${e.type === 'винахід' ? (e.again ? 'знову вигадали' : 'хтось уперше вигадав') + ' — ' + nm : 'усі забули звичку — ' + nm}</div>`;
      }
      const txt = e.type === 'новий вид' ? `з'явився вид <a href="#" data-enc="a:${sp.id}"><b>${sp.name}</b></a> (${e.size} істот) від «${world.species[e.parent].name}»` : `вимер вид ${sp.name}`;
      return `<div style="padding:2px 0"><span class="muted">рік ${yr}:</span> <i class="dot" style="background:${sp.color}"></i>${txt}</div>`;
    }).join('') : '<div class="muted">Поки нічого — нові види з\'являються, коли гурти одного виду довго живуть окремо і їхні геноми розходяться.</div>';
    const ms = Sim.migrantStats ? Sim.migrantStats(world) : [];
    $('migPanel').hidden = !ms.length;
    if (ms.length) $('migrants').innerHTML = ms.map((m) => {
      const sp = world.species[m.species];
      const state = m.now ? `живих гуртів: <b>${m.now}</b> із ${m.start} (найбільше було ${m.peak})` : `<b style="color:#e88">вимерли</b> у рік ${Math.floor(m.gone / 360) + 1} (найбільше було ${m.peak})`;
      const became = m.kinds.some((x) => x.id !== m.species)
        ? '<br><span class="muted">тепер це:</span> ' + m.kinds.map((x) => `<a href="#" data-enc="a:${x.id}">${world.species[x.id].name}</a> (${x.n})`).join(', ') : '';
      return `<div style="padding:3px 0;border-bottom:1px solid #2a3140"><i class="dot" style="background:${sp.color}"></i><a href="#" data-enc="a:${sp.id}"><b>${sp.name}</b></a> → ${m.band} смуга<br><span class="muted">${m.why}</span><br>${state}${became}</div>`;
    }).join('');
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
    world.watch = best ? best.id : null;
    renderInfo();
  });
  const row = (k, v) => `<div class="row"><span class="muted">${k}</span><span>${v}</span></div>`;
  const OCEAN = { 1: 'океан 1', 2: 'океан 2', 3: 'океан 3', 9: 'озеро (прісна вода)' };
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
      html += row('Тип', world.river && world.river[i] ? 'суша, тече річка (прісна вода)' : 'суша') + row('Висота', Math.round(world.elev[i]) + ' м');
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
      html += row('Рослини (їстівна зелень)', Math.round(world.plants[i] * 100) + '%');
      html += row('Комахи / дощові черв\'яки', `${Math.round(world.insects[i] * 100)}% / ${Math.round(world.worms[i] * 100)}%`);
    } else html += row('Планктон', Math.round(world.plankton[i] * 100) + '%');
    if (world.land[i] && world.river && world.river[i]) html += row('У річці: рачки й рибка', Math.round(world.plankton[i] * 100) + '%');
    if (world.carrion[i] > 0.5) html += row('Падаль', world.carrion[i].toFixed(0));
    const flora = Sim.Plants && world.flora ? Sim.Plants.cellInfo(world, i) : [];
    if (flora.length) {
      html += '<h2 style="margin-top:12px">Що тут росте</h2>';
      if (world.nectar) html += row('Нектар квітів / джмелі поруч', `${Math.round(world.nectar[i] * 100)}% / ${world.flora.bee[i] > 0 ? 'так' : 'ні'}`);
      for (const c of flora) {
        const sp = c.species;
        const poll = sp.poll === 'insect' ? (c.vigor >= 0.97 ? 'запилена джмелем' : c.vigor > 0 ? `чекає джмеля (сил ${Math.round(c.vigor * 100)}%)` : 'вичерпалась без джмеля') : 'запилення: ' + Sim.Plants.POLL[sp.poll];
        html += `<div class="row"><span title="${sp.latin}"><i class="dot" style="background:${sp.color}"></i>${sp.name}</span><span>${Math.round(c.cover * 100)}%</span></div>`;
        html += `<div class="muted" style="font-size:11px;margin-left:16px">${sp.groupName} · ${Sim.Plants.FORMS[sp.form].name} · ${poll}</div>`;
      }
    }
    if (selected) {
      const a = selected, sp = world.species[a.species], g = a.g, ph = a.ph;
      const f1 = (v) => (Math.abs(v) >= 100 ? Math.round(v) : Math.abs(v) >= 10 ? v.toFixed(1) : v.toFixed(2));
      html += `<h2 style="margin-top:12px">Істота №${a.id}</h2>`;
      html += row('Вид', `<a href="#" data-enc="a:${sp.id}" title="Відкрити картку виду в енциклопедії"><i class="dot" style="background:${sp.color}"></i>${sp.name} 📖</a>`);
      // скільки тварин у цій крапці (гурті) — одразу під видом, щоб було видно
      { const n = ph.herdSize, kg = n * g.mass, kgs = kg >= 10 ? Math.round(kg) : kg.toFixed(1);
        html += row('🐾 У крапці', n >= 1.5 ? `<b>≈ ${n >= 1000 ? Math.round(n).toLocaleString('uk-UA') : Math.round(n)} тварин</b> <span class="muted">(разом ~${kgs} кг)</span>`
          : n >= 0.75 ? '<b>1 тварина</b>'
          : `<b>частка стада</b> <span class="muted">(тварина велика: крапка рахується як ~${kgs} кг, тобто ~${Math.round(100 * n)}% однієї тварини)</span>`); }
      if (sp.groupName) html += row('Група', sp.groupName);
      if (sp.parent !== null) html += row('Вид походить від', `<a href="#" data-enc="a:${sp.parent}">${world.species[sp.parent].name}</a> (рік ${Math.floor(sp.born / 360) + 1})`);
      html += row('Тіло', Genome.BODIES[g.body].name) + row('Стать', a.sex === 'F' ? 'самка' : 'самець');
      html += row('Стан', a.alive ? 'жива' : `загинула (${a.cause})`);
      html += row('Вік', `${Math.floor(a.age / 360)} р. ${a.age % 360} дн. (живуть ~${Math.round(g.lifespan / 360)} р.)`);
      const ef = a.energy / ph.maxEnergy;
      html += row('Енергія', `${Math.round(100 * ef)}%`);
      html += row('Голод', ef < 0.25 ? '<b style="color:#e88">дуже голодна</b>' : ef < 0.5 ? 'голодна' : ef < 0.8 ? 'трохи голодна' : 'сита');
      html += row('Що робить', a.action);
      if (a.taste) { const t = Object.entries(a.taste), nm = (k) => { const o = world.species.find((x) => x.key === k); return o ? o.name : k; };
        const like = t.filter(([, v]) => v >= 0.3).map(([k]) => nm(k)), hate = t.filter(([, v]) => v <= -0.3).map(([k]) => nm(k));
        if (like.length) html += row('Досвід: ловить', like.join(', '));
        if (hate.length) html += row('Досвід: не чіпає', hate.join(', ')); }
      if (a.avoid && a.avoid.size && world.flora) html += row('Уникає рослин (отруїлась)', [...a.avoid].map((id) => world.flora.species[id].name).join(', '));
      if (a.skills) html += row('Звички (навчилась)', (Sim.SKILLS || []).filter((k, n) => a.skills & (1 << n)).map((k) => k.name).join('; '));
      if (a.pregnant) html += row('Вагітна', `ще ${a.pregnant.left} дн.`);
      const who = (id) => { if (!id) return '—'; const b = world.agents.find((x) => x.id === id); return b ? `<a href="#" data-agent="${id}">№${id}</a>` : `№${id} <span class="muted">(вже нема)</span>`; };
      html += row('Мама / тато', `${who(a.mom)} / ${who(a.dad)}`) + row('Дітей', a.children);
      if (a.kids && a.kids.length) {
        const alive = new Set(world.agents.map((x) => x.id)), ks = a.kids.slice(-12);
        html += row('Діти', ks.map((id) => alive.has(id) ? `<a href="#" data-agent="${id}">№${id}</a>` : `<span class="muted">№${id}</span>`).join(', ') + (a.kids.length > 12 ? ' …' : ''));
      }
      html += '<h2 style="margin-top:12px">Тіло з генома</h2>';
      html += row('Швидкість', Math.round(ph.kmPerDay) + ' км/день') + row('Зір', f1(ph.sight * world.cellKm / 1) + ' км');
      html += row('Їсть на день', f1(ph.metab) + ' порц.') + row('Запас енергії', `~${Math.round(ph.maxEnergy / ph.metab)} дн.`);
      html += row('Перетравлює', `рослини ${Math.round(ph.plantEff * 100)}%, м'ясо ${Math.round(ph.meatEff * 100)}%`);
      html += row('Мозок', Math.round(g.brain) + ' нейронів');
      html += '<h2 style="margin-top:12px">Геном</h2>';
      for (const d of Genome.GENES) html += row((d.human ? '★ ' : '') + d.name, f1(g[d.key]) + (d.unit ? ' ' + d.unit : ''));
      html += '<div class="muted" style="font-size:11px">★ — «людські» риси</div>';
      html += brainHtml(a);
    }
    el.innerHTML = html;
    if (selected && selected.G) drawBrain(selected);
    const ex = document.getElementById('exportBtn');
    if (ex) ex.onclick = () => {
      saveJson(`istota_${world.species[selected.species].key}_${selected.id}.json`, JSON.stringify(Sim.exportCreature(world, selected), null, 1));
    };
  }

  // ---------- Мозок істоти ----------
  const B = Sim.Brain;
  function brainHtml(a) {
    let h = '<h2 style="margin-top:12px">Мозок</h2>';
    if (!a.G) return h + '<div class="muted">Поводиться за старим скриптом.</div>';
    h += row('Нейронів', `${a.H} у голові + ${B.NIN} чуттів + ${B.NOUT} рішень`);
    h += row('Зв\'язків', B.connections(a.G));
    h += row('Здатність учитися', Math.round(a.g.learning * 100) + '%');
    let changed = 0;
    if (a.W !== a.G) for (let i = 0; i < a.W.length; i++) if (Math.abs(a.W[i] - a.G[i]) > 0.02) changed++;
    h += row('Навчилася за життя', changed ? `змінила ${changed} зв'язків` : 'ще нічого');
    h += '<canvas id="brainCanvas" style="width:100%;height:240px;background:#14171c;border-radius:6px;margin-top:6px"></canvas>';
    h += '<div class="muted" style="font-size:11px">ліворуч — чуття, посередині — нейрони, праворуч — рішення; зелене — підсилює, червоне — гальмує</div>';
    if (a.lastIn) {
      const feel = B.INPUTS.map(([k, n], i) => [n, a.lastIn[i]]).slice(1).filter(([, v]) => Math.abs(v) > 0.05);
      h += '<div style="margin-top:6px"><b>Відчуває:</b> ' + (feel.filter(([n]) => !n.startsWith('пам')).map(([n, v]) => `${n.split(':')[0]} ${Math.round(v * 100)}%`).join(', ') || 'нічого особливого') + '</div>';
      const o = a.lastOut, dec = [];
      B.VECTORS.forEach(([k, n], i) => { if (Math.abs(o[i]) > 0.3 && a.lastVec && a.lastVec[i]) dec.push(`${o[i] < 0 ? 'геть від: ' + n.replace('до ', '') : n} (${Math.round(Math.abs(o[i]) * 100)}%)`); });
      dec.push(o[B.OUT.effort] > 0 ? 'бігти' : o[B.OUT.effort] > -0.85 ? 'йти' : 'стояти');
      if (o[B.OUT.attack] > 0) dec.push('нападати');
      if (o[B.OUT.court] > 0) dec.push('паруватися');
      h += `<div><b>Вирішила:</b> ${dec.join(', ')}</div>`;
    }
    h += '<button id="exportBtn" style="margin-top:8px">⬇ Експорт для Minecraft (геном + мозок)</button>';
    return h;
  }
  function drawBrain(a) {
    const c = document.getElementById('brainCanvas'); if (!c) return;
    const dpr = window.devicePixelRatio || 1, w = c.clientWidth, h = c.clientHeight;
    c.width = w * dpr; c.height = h * dpr;
    const g = c.getContext('2d'); g.setTransform(dpr, 0, 0, dpr, 0, 0);
    const H = a.H, W = a.W, NI = B.NIN, NO = B.NOUT;
    const ys = (n, k) => 8 + (k + 0.5) * (h - 16) / n;
    const X0 = 14, X1 = w / 2, X2 = w - 14;
    g.lineWidth = 1;
    const base = H * NI;
    let m1 = 0.01, m2 = 0.01;
    for (let i = 0; i < base; i++) m1 = Math.max(m1, Math.abs(W[i]));
    for (let i = base; i < W.length; i++) m2 = Math.max(m2, Math.abs(W[i]));
    let mx = m1;
    const line = (x0, y0, x1, y1, wt) => {
      if (Math.abs(wt) < mx * 0.15) return;
      g.strokeStyle = wt > 0 ? `rgba(80,200,120,${Math.min(0.8, Math.abs(wt) / mx)})` : `rgba(240,80,80,${Math.min(0.8, Math.abs(wt) / mx)})`;
      g.beginPath(); g.moveTo(x0, y0); g.lineTo(x1, y1); g.stroke();
    };
    for (let k = 0; k < H; k++) for (let i = 0; i < NI; i++) line(X0, ys(NI, i), X1, ys(H, k), W[k * NI + i]);
    mx = m2;
    for (let o = 0; o < NO; o++) for (let k = 0; k < H; k++) line(X1, ys(H, k), X2, ys(NO, o), W[base + o * (H + 1) + 1 + k]);
    const dot = (x, y, v, r) => { const t = Math.max(-1, Math.min(1, v || 0)); g.fillStyle = t >= 0 ? `rgb(${60 + 190 * t},${60 + 190 * t},90)` : `rgb(${60 - 30 * t},40,${90 - 60 * t})`; g.beginPath(); g.arc(x, y, r, 0, 7); g.fill(); g.strokeStyle = '#556'; g.stroke(); };
    for (let i = 0; i < NI; i++) dot(X0, ys(NI, i), a.lastIn ? a.lastIn[i] : 0, 3.5);
    for (let k = 0; k < H; k++) dot(X1, ys(H, k), a.lastHid ? a.lastHid[k] : 0, H > 40 ? 2.5 : 4);
    for (let o = 0; o < NO; o++) dot(X2, ys(NO, o), a.lastOut ? a.lastOut[o] : 0, 4.5);
  }

  // ---------- Керування ----------
  $('views').innerHTML = Object.entries(VIEWS).map(([k, v]) => `<button data-view="${k}">${v.name}</button>`).join('');
  document.querySelectorAll('#views button').forEach((b) => (b.onclick = () => { view = b.dataset.view; drawLegend(); }));
  $('pause').onclick = () => { paused = !paused; $('pause').textContent = paused ? '▶ Далі' : '⏸ Пауза'; };
  $('restart').onclick = () => newWorld();
  $('seedGo').onclick = () => { const v = +$('seedIn').value; if (v > 0) newWorld(v); };
  $('evo').onchange = () => { world.simCfg.evolutionSpeed = +$('evo').value; };
  const speedLabel = () => { const s = SPEEDS[+$('speed').value]; $('speedLabel').textContent = s < 1 ? `1 день за ${Math.round(1 / s)} кадри` : `${s} дн. за кадр`; };
  $('speed').oninput = speedLabel;

  // Турбо: рахуємо майже весь час, а карту малюємо лише раз на секунду
  let turbo = false, lastDraw = 0;
  $('turbo').onclick = () => { turbo = !turbo; $('turbo').classList.toggle('on', turbo); };

  let frameNo = 0, lastEnc = 0;
  // ---------- Вкладки: світ / енциклопедія ----------
  function showEnc() { $('enc').hidden = false; $('worldView').hidden = true; $('tabEnc').classList.add('on'); $('tabWorld').classList.remove('on'); lastEnc = 0; }
  function showWorld() { $('enc').hidden = true; $('worldView').hidden = false; $('tabWorld').classList.add('on'); $('tabEnc').classList.remove('on'); }
  function showAgent(a) {
    showWorld(); selected = a; lastCell = { x: a.x, y: a.y }; world.watch = a.id; renderInfo();
    $('info').scrollIntoView({ behavior: 'smooth', block: 'start' });
  }
  $('tabEnc').onclick = () => { showEnc(); Enc.render(); };
  $('tabWorld').onclick = showWorld;
  // Зберегти файл: пробуємо завантажити, а також показуємо текст із кнопкою «Копіювати»
  // (у деяких місцях, напр. на сторінці claude.ai, браузер не дає завантажувати файли).
  function saveJson(name, text) {
    try {
      const l = document.createElement('a');
      l.href = URL.createObjectURL(new Blob([text], { type: 'application/json' }));
      l.download = name; document.body.appendChild(l); l.click(); l.remove();
    } catch (e) { /* завантаження заборонене — лишається вікно нижче */ }
    let d = document.getElementById('saveBox');
    if (!d) {
      d = document.createElement('div'); d.id = 'saveBox';
      d.innerHTML = '<div class="saveIn"><b id="saveName"></b><p class="muted" style="font-size:12px;margin:4px 0">Якщо файл не завантажився — натисни «Копіювати» і встав текст у файл з цією назвою.</p>' +
        '<textarea id="saveText" readonly></textarea><div style="display:flex;gap:8px;justify-content:flex-end;margin-top:8px">' +
        '<button id="saveCopy">📋 Копіювати</button><button id="saveClose">Закрити</button></div></div>';
      document.body.appendChild(d);
      d.querySelector('#saveClose').onclick = () => { d.hidden = true; };
      d.querySelector('#saveCopy').onclick = async (e) => {
        const t = d.querySelector('#saveText');
        try { await navigator.clipboard.writeText(t.value); e.target.textContent = '✓ Скопійовано'; }
        catch (err) { t.select(); try { document.execCommand('copy'); e.target.textContent = '✓ Скопійовано'; } catch (e2) { e.target.textContent = 'Виділи текст і натисни Ctrl+C'; } }
      };
    }
    d.querySelector('#saveName').textContent = name;
    d.querySelector('#saveText').value = text;
    d.querySelector('#saveCopy').textContent = '📋 Копіювати';
    d.hidden = false;
  }

  window.simUI = { showEnc, showWorld, showAgent, saveJson, world: () => world };
  document.addEventListener('click', (e) => {
    const en = e.target.closest('[data-enc]');
    if (en) { e.preventDefault(); const [k, id] = en.dataset.enc.split(':'); Enc.open(k, +id); return; }
    const ag = e.target.closest('[data-agent]');
    if (ag) { e.preventDefault(); const a = world.agents.find((x) => x.id === +ag.dataset.agent); if (a) showAgent(a); }
  });
  Enc.init();
  function frame() {
    const now = performance.now();
    if (!paused) {
      if (turbo) { while (performance.now() - now < 200) Sim.step(world); carry = 0; }
      else {
        carry += SPEEDS[+$('speed').value];
        while (carry >= 1 && performance.now() - now < 45) { Sim.step(world); carry--; }
        if (carry > 5) carry = 0; // комп'ютер не встигає — не накопичуємо борг
      }
    }
    if (!$('enc').hidden) {   // відкрита енциклопедія: карту не малюємо, сторінку оновлюємо раз на 2 с
      if (now - lastEnc > 2000) { lastEnc = now; renderStats(); Enc.render(); }
      requestAnimationFrame(frame); return;
    }
    if (turbo && !paused && now - lastDraw < 1000) { renderStats(); requestAnimationFrame(frame); return; }
    lastDraw = now;
    drawMap(); drawChart(); renderStats();
    if (lastCell && frameNo++ % 10 === 0) renderInfo();
    requestAnimationFrame(frame);
  }

  // ---------- Автозбереження (save.js): світ не починається заново, коли сторінку закрили чи перейшли на іншу вкладку ----------
  let saving = false, savedTick = -1, lastSaveAt = 0, saveOk = typeof Save !== 'undefined';
  const saveMsg = (t) => { const el = $('saveState'); if (el) el.textContent = t; };
  async function saveNow() {
    if (!saveOk || saving || !world || world.tick === savedTick) return;
    saving = true;
    const tick = world.tick, d = Sim.dateOf(world);
    try {
      const size = await Save.saveLocal(world);
      savedTick = tick; lastSaveAt = performance.now();
      const now = new Date();
      saveMsg(`💾 збережено о ${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')} — рік ${d.year}, день ${d.day} (${(size / 1e6).toFixed(0)} МБ)`);
    } catch (e) {
      saveOk = false;
      saveMsg('⚠️ Браузер не дає зберігати світ (' + (e && e.message || e) + ') — після перезавантаження він почнеться заново.');
    }
    saving = false;
  }
  // раз на хвилину, а також щойно сторінку сховали (інша вкладка, згорнули, закривають)
  setInterval(() => { if (performance.now() - lastSaveAt > 60000) saveNow(); }, 5000);
  document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'hidden') saveNow(); });
  window.addEventListener('pagehide', () => saveNow());
  if ($('saveForget')) $('saveForget').onclick = async () => { if (saveOk) { try { await Save.clearLocal(); } catch (e) { /* нічого */ } } savedTick = -1; newWorld(); };

  async function start() {
    drawLegend(); speedLabel();
    let restored = null;
    if (saveOk) {
      saveMsg('⏳ шукаю збережений світ…');
      try { restored = await Save.loadLocal(); } catch (e) { restored = null; saveMsg('⚠️ збережений світ не відкрився (' + (e && e.message || e) + ') — починаю новий'); }
    }
    if (restored) {
      setWorld(restored.world); savedTick = world.tick; lastSaveAt = performance.now();
      const d = Sim.dateOf(world);
      saveMsg(`💾 продовжено збережений світ — рік ${d.year}, день ${d.day}`);
    } else newWorld();
    requestAnimationFrame(frame);
  }
  start();
})();
