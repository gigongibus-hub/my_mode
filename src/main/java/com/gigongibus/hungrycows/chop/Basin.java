package com.gigongibus.hungrycows.chop;

import it.unimi.dsi.fastutil.ints.Int2IntRBTreeMap;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;

import java.util.ArrayList;
import java.util.List;

/**
 * ДЕ ЗАТРИМАЄТЬСЯ ВОДА (Fij, 1.01: «посудина може бути абсолютно випадкової форми, навіть на чотири блоки»). Чиста геометрія, без світу: налите стікає вниз,
 * доки є куди, наповнює ямку, через найнижчий край перетікає в сусідню, а крізь дірку чи через вінця — витікає. Клітинка — піксель (1/16 блока).
 */
public final class Basin {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float LITRES = 1000F / 4096;      // літрів в одному пікселі порожнини: блок = 1 м³ (Fij: «рахувати реалістично»)
    public static final int MAX_CELLS = 250_000;          // більшої порожнини не рахує (≈ 60 повних блоків)
    public static final float EPS = 0.005F;               // літрів — менше не рахується

    public static final int AIR = 0, WOOD = 1, LOOSE = 2, OUT = 3;      // порожньо; дерево цієї посудини; чужий шматок (вода проходить щілинами); назовні

    /** Форма: що в клітинці to, якщо йти з сусідньої from (from == to — сама клітинка). І вода, що в ній уже є */
    public interface Shape {
        int at(int from, int to);
        List<Pool> pools();
        void add(Pool p);
        void remove(Pool p);
    }

    /** Вода (чи молоко) в одній ямці: клітинка на дні, скільки літрів, і видима поверхня */
    public static final class Pool {
        public final int cell;
        public final String kind;
        public final float litres;
        public int top;                                   // верхній шар води (y клітинки) …
        public float part;                                // … і наскільки він повний, 0…1
        public IntArrayList surface = new IntArrayList(); // клітинки верхнього шару
        IntOpenHashSet region;                            // уся ямка до країв

        public Pool(int cell, String kind, float litres) { this.cell = cell; this.kind = kind; this.litres = litres; }
    }

    // клітинка одним числом: по 10 біт на вісь, −512…511
    public static final int R = 512;
    public static int cell(int x, int y, int z) { return y + R << 20 | z + R << 10 | x + R; }
    public static int x(int c) { return (c & 1023) - R; }
    public static int y(int c) { return (c >> 20) - R; }
    public static int z(int c) { return (c >> 10 & 1023) - R; }
    private static final int[] STEP = { 1, -1, 1 << 10, -(1 << 10), 1 << 20, -(1 << 20) };

    private static boolean edge(int c) {
        int a = c & 1023, b = c >> 10 & 1023, d = c >> 20;
        return a < 2 || b < 2 || d < 2 || a > 1021 || b > 1021 || d > 1021;
    }

    private static int look(Shape s, int from, int to) { return edge(to) ? OUT : s.at(from, to); }

    private final Shape shape;
    final IntOpenHashSet known;                           // клітинки, які заллє, поки не перетече
    private int level;                                    // до якого шару піднялась
    private boolean drain;                                // далі — витікає назовні
    private int spill = -1;                               // … або перетікає сюди
    private final int sink;
    private final Int2IntRBTreeMap layers = new Int2IntRBTreeMap();
    final float cap;                                      // літрів, доки не перетече

    /** Куди стече вода з клітинки: найнижче місце, звідки вже нікуди; −1 — витече назовні */
    static int descend(Shape s, int start) {
        int cur = start;
        int type = look(s, start, start);
        if (type == WOOD || type == OUT) return -1;
        again:
        while (true) {
            IntOpenHashSet seen = new IntOpenHashSet();
            IntArrayFIFOQueue q = new IntArrayFIFOQueue();
            seen.add(cur);
            q.enqueue(cur);
            int y = y(cur);
            while (!q.isEmpty()) {
                int c = q.dequeueInt();
                for (int i = 5; i >= 0; i--) {            // спершу вниз
                    int n = c + STEP[i];
                    if (i == 4 || seen.contains(n)) continue;
                    int t = look(s, c, n);
                    if (t == WOOD) continue;
                    if (t == OUT) return -1;
                    if (y(n) < y) { cur = n; continue again; }
                    seen.add(n);
                    q.enqueue(n);
                }
                if (seen.size() > MAX_CELLS) return -1;
            }
            return cur;
        }
    }

    private Basin(Shape s, int sink) {
        this(s, sink, flat(s, sink), y(sink));
    }

    private static IntOpenHashSet flat(Shape s, int sink) {
        IntOpenHashSet l = new IntOpenHashSet();
        IntArrayFIFOQueue q = new IntArrayFIFOQueue();
        l.add(sink);
        q.enqueue(sink);
        while (!q.isEmpty()) {
            int c = q.dequeueInt();
            for (int i = 0; i < 4; i++) if (!l.contains(c + STEP[i]) && look(s, c, c + STEP[i]) != WOOD) { l.add(c + STEP[i]); q.enqueue(c + STEP[i]); }
        }
        return l;
    }

    /** Піднімати воду шар за шаром, доки не перетече */
    private Basin(Shape s, int sink, IntOpenHashSet known, int from) {
        shape = s;
        this.sink = sink;
        this.known = known;
        level = from;
        IntArrayList a = new IntArrayList(), b = new IntArrayList();         // межа: звідки → куди
        for (int c : known) for (int d : STEP) if (!known.contains(c + d)) { a.add(c); b.add(c + d); }
        while (true) {
            int l = level + 1;
            IntOpenHashSet more = new IntOpenHashSet();
            IntArrayList a2 = new IntArrayList(), b2 = new IntArrayList();
            for (int i = 0; i < b.size() && !drain; i++) {                   // список росте, поки йде
                int c = a.getInt(i), n = b.getInt(i);
                if (known.contains(n) || more.contains(n)) continue;
                if (y(n) > l) { a2.add(c); b2.add(n); continue; }
                int t = look(s, c, n);
                if (t == WOOD) continue;
                if (t == OUT) { drain = true; break; }
                if (y(n) < l && spill < 0) spill = n;
                more.add(n);
                for (int d : STEP) if (!known.contains(n + d) && !more.contains(n + d)) { a.add(n); b.add(n + d); }
            }
            if (drain || spill >= 0) break;
            if (more.isEmpty() && a2.isEmpty() || known.size() > MAX_CELLS) { drain = true; break; }       // закрита з усіх боків
            known.addAll(more);
            level = l;
            a = a2;
            b = b2;
        }
        int n = 0;
        for (int c : known) if (look(s, c, c) == AIR) { layers.addTo(y(c), 1); n++; }
        cap = n * LITRES;
    }

    /** Скільки тут уже налито */
    private List<Pool> held() {
        List<Pool> l = new ArrayList<>();
        for (Pool p : shape.pools()) if (known.contains(p.cell)) l.add(p);
        return l;
    }

    private void store(String kind, float litres) {
        if (litres < EPS) return;
        Pool p = new Pool(sink, kind, litres);
        float px = litres / LITRES;
        for (var e : layers.int2IntEntrySet()) {
            p.top = e.getIntKey();
            p.part = Math.min(1, px / e.getIntValue());
            px -= e.getIntValue();
            if (px <= 0.001F) break;
        }
        for (int c : known) if (y(c) == p.top && look(shape, c, c) == AIR) p.surface.add(c);
        p.region = known;
        shape.add(p);
    }

    /**
     * Налити в клітинку start; повертає, скільки літрів не втрималось. strict — у посудину з іншою рідиною не ллється (молоко у воду); інакше змішується, і
     * лишається та, якої більше.
     */
    public static float pour(Shape s, int start, String kind, float litres, boolean strict) {
        int at = descend(s, start);
        if (at < 0) return litres;
        List<Basin> chain = new ArrayList<>();
        chain.add(new Basin(s, at));
        float rest = litres;
        for (int guard = 0; guard < 200; guard++) {
            Basin b = chain.get(chain.size() - 1);
            float have = 0, most = rest;
            String k = kind;
            List<Pool> held = b.held();
            for (Pool p : held) {
                if (strict && !p.kind.equals(kind)) return rest;
                have += p.litres;
                if (p.litres > most) { most = p.litres; k = p.kind; }
            }
            held.forEach(s::remove);
            if (have + rest <= b.cap + EPS) { b.store(k, Math.min(b.cap, have + rest)); return 0; }
            b.store(k, b.cap);
            rest = have + rest - b.cap;
            if (b.drain) return rest;
            int next = descend(s, b.spill), j = 0;
            if (next < 0) return rest;
            while (j < chain.size() && !chain.get(j).known.contains(next)) j++;
            if (j == chain.size()) { chain.add(new Basin(s, next)); continue; }
            // перетекло туди, звідки прийшло: обидві ямки повні до спільного краю — далі одна
            IntOpenHashSet both = new IntOpenHashSet();
            int l = Integer.MAX_VALUE;
            for (int i = j; i < chain.size(); i++) { both.addAll(chain.get(i).known); l = Math.min(l, chain.get(i).level); }
            Basin one = new Basin(s, chain.get(j).sink, both, l);
            while (chain.size() > j) chain.remove(chain.size() - 1);
            chain.add(one);
        }
        return rest;
    }

    /** Вода в ямці, куди стікає з цієї клітинки; null — порожньо */
    public static Pool poolAt(Shape s, int start) {
        int at = descend(s, start);
        if (at < 0) return null;
        List<Pool> l = new Basin(s, at).held();
        return l.isEmpty() ? null : l.get(0);
    }

    /** Найбільша ямка, у яку ллється згори в ці стовпчики (верхні клітинки); null — жодної. sum[0] — скільки влазить у всі разом */
    public static Pool best(Shape s, IntArrayList tops, float[] sum) {
        List<Pool> full = new ArrayList<>();
        Shape empty = new Shape() {
            @Override public int at(int from, int to) { return s.at(from, to); }
            @Override public List<Pool> pools() { return full; }
            @Override public void add(Pool p) { full.add(p); }
            @Override public void remove(Pool p) { full.remove(p); }
        };
        next:
        for (int c : tops) {
            if (look(s, c, c) != AIR) continue;
            int at = descend(s, c);
            if (at < 0) continue;
            for (Pool p : full) if (p.region.contains(at)) continue next;
            pour(empty, at, "", 1e9F, false);
        }
        Pool best = null;
        for (Pool p : full) {
            if (sum != null) sum[0] += p.litres;
            if (best == null || p.litres > best.litres) best = p;
        }
        return best;
    }
}
