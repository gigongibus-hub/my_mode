// Збереження світу: щоб сторінка не починала заново, коли її закрили чи перейшли на іншу вкладку (прохання Fij).
// Світ → байти (JSON для звичайних даних + сирі числові масиви) → gzip → сховище браузера (IndexedDB).
// Відновлення дає ТОЙ САМИЙ світ: ті самі тварини, мозки, рослини, погода і навіть генератор випадковості.
(function (root) {
  'use strict';
  const isNode = typeof module !== 'undefined' && module.exports;
  const Sim = isNode ? require('./sim.js') : root.Sim;
  const Genome = isNode ? require('./genome.js') : root.Genome;
  const FORMAT = 'evolution1-save/1';
  // поля тварини, які не зберігаємо: їх легко перерахувати (тіло, вектор генів, кеш їжі) або вони лише для показу
  const SKIP = new Set(['src', 'srcEat', 'momRef', 'ph', 'v', 'lastIn', 'lastOut', 'lastHid', 'lastVec']);
  const TYPES = { Float32Array, Float64Array, Int32Array, Int16Array, Int8Array, Uint8Array, Uint16Array, Uint32Array, Uint8ClampedArray };

  // ---------- світ → знімок (звичайні об'єкти й числові масиви, без посилань між тваринами) ----------
  function snapshot(world) {
    const arrays = {}, plain = {};
    for (const k of Object.keys(world)) {
      const v = world[k];
      if (k === 'rng' || k === 'agents' || k === 'flora' || k === 'recorder' || k === 'watch' || typeof v === 'function') continue;
      (ArrayBuffer.isView(v) ? arrays : plain)[k] = v;
    }
    let flora = null;
    if (world.flora) {
      flora = { arrays: {}, plain: {} };
      for (const k of Object.keys(world.flora)) { const v = world.flora[k]; if (typeof v !== 'function') (ArrayBuffer.isView(v) ? flora.arrays : flora.plain)[k] = v; }
    }
    const agents = world.agents.map((a) => {
      const o = {};
      for (const k in a) {
        if (SKIP.has(k)) continue;
        const v = a[k];
        if (k === 'W') o.W = v && v === a.G ? 'G' : v;                          // своя (вивчена) копія мозку чи спадкова
        else if (k === 'avoid') o.avoid = v ? [...v] : null;
        else if (k === 'pregnant' && v) o.pregnant = Object.assign({}, v, { dad: v.dad ? v.dad.id : 0 });
        else o[k] = v;
      }
      o.momRefId = a.momRef ? a.momRef.id : 0;
      return o;
    });
    return { format: FORMAT, seed: world.simCfg.seed, tick: world.tick, rng: world.rng.state(), arrays, plain, flora, agents };
  }

  // ---------- знімок → байти ----------
  // Числові масиви йдуть окремо сирими байтами (швидко й компактно), а в JSON лишається посилання {"$a": номер}
  function pack(snap) {
    const bufs = [];
    const json = JSON.stringify(snap, (k, v) => {
      if (v && ArrayBuffer.isView(v)) { bufs.push(v); return { $a: bufs.length - 1, t: v.constructor.name, n: v.length }; }
      return v;
    });
    const jb = new TextEncoder().encode(json);
    let size = 8 + jb.length; const offs = [];
    for (const b of bufs) { size = (size + 7) & ~7; offs.push(size); size += b.byteLength; }
    const out = new Uint8Array(size), dv = new DataView(out.buffer);
    dv.setUint32(0, 0x45564f31); dv.setUint32(4, jb.length); out.set(jb, 8);
    bufs.forEach((b, i) => out.set(new Uint8Array(b.buffer, b.byteOffset, b.byteLength), offs[i]));
    return out;
  }
  function unpack(bytes) {
    const dv = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    if (dv.getUint32(0) !== 0x45564f31) throw new Error('це не збережений світ Еволюції-1');
    const jl = dv.getUint32(4);
    const json = new TextDecoder().decode(bytes.subarray(8, 8 + jl));
    let pos = 8 + jl;
    const metas = [];
    const snap = JSON.parse(json, (k, v) => { if (v && typeof v === 'object' && v.$a !== undefined && v.t) metas.push(v); return v; });
    // масиви лежать у тому ж порядку, у якому їх зустрів JSON.stringify — відновлюємо по черзі
    metas.sort((p, q) => p.$a - q.$a);
    const made = metas.map((m) => {
      const T = TYPES[m.t]; pos = (pos + 7) & ~7;
      const len = m.n * T.BYTES_PER_ELEMENT;
      const copy = new T(m.n); new Uint8Array(copy.buffer).set(bytes.subarray(pos, pos + len)); pos += len;
      return copy;
    });
    const fix = (o) => {
      if (!o || typeof o !== 'object') return o;
      if (o.$a !== undefined && o.t && TYPES[o.t]) return made[o.$a];
      if (Array.isArray(o)) { for (let i = 0; i < o.length; i++) o[i] = fix(o[i]); return o; }
      for (const k in o) o[k] = fix(o[k]);
      return o;
    };
    return fix(snap);
  }

  // ---------- знімок → живий світ ----------
  function restore(snap) {
    if (!snap || snap.format !== FORMAT) throw new Error('невідомий формат збереження');
    const world = Sim.createWorld(Object.assign({}, snap.plain.simCfg, { restore: true }));
    const put = (dst, k, v) => { if (ArrayBuffer.isView(dst[k]) && dst[k].length === v.length && dst[k].constructor === v.constructor) dst[k].set(v); else dst[k] = v; };
    for (const k in snap.arrays) put(world, k, snap.arrays[k]);
    for (const k in snap.plain) world[k] = snap.plain[k];
    if (snap.flora && world.flora) {
      for (const k in snap.flora.arrays) put(world.flora, k, snap.flora.arrays[k]);
      for (const k in snap.flora.plain) world.flora[k] = snap.flora.plain[k];
    }
    world.rng.setState(snap.rng);
    const byId = new Map();
    world.agents = snap.agents.map((o) => {
      const sp = world.species[o.species];
      const a = o;
      a.ph = Genome.phenotype(a.g, sp.herdMass, sp.herdKg);
      a.v = Genome.vector(a.g);
      if (a.W === 'G') a.W = a.G;
      if (a.avoid) a.avoid = new Set(a.avoid);
      byId.set(a.id, a);
      return a;
    });
    for (const a of world.agents) {
      a.momRef = a.momRefId ? byId.get(a.momRefId) || null : null; delete a.momRefId;
      if (a.pregnant) a.pregnant.dad = a.pregnant.dad ? byId.get(a.pregnant.dad) || null : null;
    }
    return world;
  }

  // ---------- gzip (у браузері — CompressionStream, у Node — zlib) ----------
  async function gzip(bytes) {
    if (isNode) return new Uint8Array(require('zlib').gzipSync(bytes, { level: 1 }));
    const s = new Blob([bytes]).stream().pipeThrough(new CompressionStream('gzip'));
    return new Uint8Array(await new Response(s).arrayBuffer());
  }
  async function gunzip(bytes) {
    if (isNode) return new Uint8Array(require('zlib').gunzipSync(bytes));
    const s = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip'));
    return new Uint8Array(await new Response(s).arrayBuffer());
  }
  const toBytes = async (world) => gzip(pack(snapshot(world)));
  const fromBytes = async (bytes) => restore(unpack(await gunzip(bytes)));

  // ---------- сховище браузера (IndexedDB): один запис «останній світ» ----------
  const DB = 'evolution1', STORE = 'saves', KEY = 'last';
  function idb() {
    return new Promise((res, rej) => {
      if (typeof indexedDB === 'undefined') return rej(new Error('немає IndexedDB'));
      const r = indexedDB.open(DB, 1);
      r.onupgradeneeded = () => r.result.createObjectStore(STORE);
      r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error);
    });
  }
  async function storePut(rec) {
    const db = await idb();
    return new Promise((res, rej) => { const tx = db.transaction(STORE, 'readwrite'); tx.objectStore(STORE).put(rec, KEY); tx.oncomplete = () => { db.close(); res(); }; tx.onerror = () => rej(tx.error); });
  }
  async function storeGet() {
    const db = await idb();
    return new Promise((res, rej) => { const tx = db.transaction(STORE, 'readonly'); const q = tx.objectStore(STORE).get(KEY); q.onsuccess = () => { db.close(); res(q.result || null); }; q.onerror = () => rej(q.error); });
  }
  async function storeClear() {
    const db = await idb();
    return new Promise((res) => { const tx = db.transaction(STORE, 'readwrite'); tx.objectStore(STORE).delete(KEY); tx.oncomplete = () => { db.close(); res(); }; });
  }
  async function saveLocal(world) {
    const bytes = await toBytes(world);
    await storePut({ bytes, seed: world.simCfg.seed, tick: world.tick, savedAt: Date.now(), size: bytes.length });
    return bytes.length;
  }
  async function loadLocal() {
    const rec = await storeGet();
    if (!rec) return null;
    return { world: await fromBytes(rec.bytes), rec };
  }

  const Save = { FORMAT, snapshot, pack, unpack, restore, toBytes, fromBytes, saveLocal, loadLocal, clearLocal: storeClear };
  if (isNode) module.exports = Save; else root.Save = Save;
})(typeof self !== 'undefined' ? self : this);
