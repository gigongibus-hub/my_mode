package com.gigongibus.hungrycows.chop;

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
    public static final int MAX_CELLS = 600_000;          // більшої порожнини не рахує (≈ 150 повних блоків)
    public static final float EPS = 0.005F;               // літрів — менше не рахується

    public static final int AIR = 0, WOOD = 1, LOOSE = 2, OUT = 3;      // порожньо; дерево цієї посудини; чужий шматок (вода проходить щілинами); назовні

    /** Форма: що в клітинці to, якщо йти з сусідньої from (from == to — сама клітинка). І вода, що в ній уже є */
    public interface Shape {
        int at(int from, int to);
        List<Pool> pools();
        void add(Pool p);
        void remove(Pool p);
        /** Куди тут «вгору» */
        default Slope slope() { return UPRIGHT; }
        /** Номер клітинки 0…slots−1 (−1 — поза формою); slots 0 — без номерів, повільніше */
        default int slot(int cell) { return -1; }
        default int slots() { return 0; }
        /** Вода витікає назовні з цієї клітинки */
        default void drains(int cell) {}
    }

    /**
     * Куди «вгору» в клітинках форми (Fij, 2.01: «кривими посудинами»): посудина нахилена, а вода — рівна. Висота клітинки — її найнижчий ріг; E — скільки
     * від найнижчого рога до найвищого; part — яка частка клітинки під водою, якщо вода на t вище її найнижчого рога (куб, зрізаний площиною: Scardovelli, Zaleski 2000).
     */
    public static final class Slope {
        public static final double SNAP = 0.02;           // нахил до ~1° — рівно: інакше дно лежало б «сходинками»
        public final double ux, uy, uz, e;
        private final double a, b, c;                     // нахили осей від більшого
        private final int[] down, flat;                   // номери кроків: униз (найкрутіший перший), на тому самому рівні
        private final int[] type = new int[6];

        public Slope(double x, double y, double z) {
            if (Math.abs(x) < SNAP) x = 0;
            if (Math.abs(y) < SNAP) y = 0;
            if (Math.abs(z) < SNAP) z = 0;
            double n = Math.sqrt(x * x + y * y + z * z);
            ux = x / n; uy = y / n; uz = z / n;
            double[] s = { Math.abs(ux), Math.abs(uy), Math.abs(uz) };
            java.util.Arrays.sort(s);
            a = s[2]; b = s[1]; c = s[0];
            e = a + b + c;
            double[] by = { ux, -ux, uz, -uz, uy, -uy };
            List<Integer> d = new ArrayList<>(), f = new ArrayList<>();
            for (int i = 0; i < 6; i++) { type[i] = (int) Math.signum(by[i]); if (by[i] < 0) d.add(i); else if (by[i] == 0) f.add(i); }
            d.sort(java.util.Comparator.comparingDouble(i -> by[i]));
            down = d.stream().mapToInt(i -> i).toArray();
            flat = f.stream().mapToInt(i -> i).toArray();
        }

        public double h(int cell) { return x(cell) * ux + y(cell) * uy + z(cell) * uz; }

        private static double sq(double t) { return t > 0 ? t * t : 0; }
        private static double cube(double t) { return t > 0 ? t * t * t : 0; }

        public double part(double t) {
            if (t <= 0) return 0;
            if (t >= e) return 1;
            if (b == 0) return t / a;
            if (c == 0) return (sq(t) - sq(t - a) - sq(t - b)) / (2 * a * b);
            return (cube(t) - cube(t - a) - cube(t - b) - cube(t - c) + cube(t - a - b) + cube(t - a - c) + cube(t - b - c)) / (6 * a * b * c);
        }

        public boolean same(Slope o) { return ux * o.ux + uy * o.uy + uz * o.uz > 1 - 2e-5; }      // ближче ~0,4°
    }

    public static final Slope UPRIGHT = new Slope(0, 1, 0);

    /** Вода (чи молоко) в одній ямці: клітинка на дні, скільки літрів, і видима поверхня */
    public static final class Pool {
        public final int cell;
        public final String kind;
        public final float litres;
        public double level;                              // висота поверхні (`Slope.h`)
        public int top;                                   // посудина стоїть рівно: верхній шар води (y клітинки) …
        public float part;                                // … і наскільки він повний, 0…1
        public IntArrayList surface = new IntArrayList(); // клітинки верхнього шару
        public IntOpenHashSet region;                     // клітинки, у яких є вода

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
    private final Slope slope;
    private final Known queued;                           // … уже в черзі
    final Known known;                                    // клітинки, які заллє, поки не перетече

    /** Набір клітинок: де є номери — бітами (швидко), інакше — таблицею */
    private static final class Known {
        final Shape s;
        final long[] bits;
        final IntOpenHashSet set;
        final IntArrayList all = new IntArrayList();

        Known(Shape s) { this.s = s; bits = s.slots() > 0 ? new long[(s.slots() >> 6) + 1] : null; set = bits == null ? new IntOpenHashSet() : null; }

        boolean contains(int c) {
            if (set != null) return set.contains(c);
            int i = s.slot(c);
            return i >= 0 && (bits[i >> 6] >> i & 1) != 0;
        }

        boolean add(int c) {
            if (set != null) { if (!set.add(c)) return false; }
            else { int i = s.slot(c); if (i < 0 || (bits[i >> 6] >> i & 1) != 0) return false; bits[i >> 6] |= 1L << i; }
            return all.add(c);
        }
    }

    private double level;                                 // до якої висоти піднялась
    private boolean drain;                                // далі — витікає назовні …
    private int spill = -1, edge;                         // … або перетікає сюди; edge — з якої клітинки
    private final int sink;
    private final it.unimi.dsi.fastutil.longs.LongArrayList near = new it.unimi.dsi.fastutil.longs.LongArrayList();
    private final IntArrayList cells = new IntArrayList();                  // порожні клітинки за висотою
    private final it.unimi.dsi.fastutil.doubles.DoubleArrayList heights = new it.unimi.dsi.fastutil.doubles.DoubleArrayList();
    final float cap;                                      // літрів, доки не перетече

    /** Куди стече вода з клітинки: найнижче місце, звідки вже нікуди; −1 — витече назовні */
    static int descend(Shape s, int start) { return descend(s, start, null); }

    private static int descend(Shape s, int start, it.unimi.dsi.fastutil.ints.Int2IntMap memo) {
        Slope k = s.slope();
        int cur = start, type = look(s, start, start);
        if (type == WOOD || type == OUT) return -1;
        IntArrayList way = memo == null ? null : new IntArrayList();
        int end = -2;
        again:
        while (end == -2) {
            if (memo != null) { if (memo.containsKey(cur)) { end = memo.get(cur); break; } way.add(cur); }
            if (k.flat.length == 0) {
                for (int i : k.down) {
                    int t = look(s, cur, cur + STEP[i]);
                    if (t == OUT) { end = -1; break again; }
                    if (t != WOOD) { cur += STEP[i]; continue again; }
                }
                end = cur;
                break;
            }
            IntOpenHashSet seen = new IntOpenHashSet();
            IntArrayFIFOQueue q = new IntArrayFIFOQueue();
            seen.add(cur);
            q.enqueue(cur);
            while (!q.isEmpty()) {
                int c = q.dequeueInt();
                for (int i : k.down) {
                    int t = look(s, c, c + STEP[i]);
                    if (t == WOOD) continue;
                    if (way != null) way.addAll(seen);    // з усього цього рівня — туди ж
                    if (t == OUT) { end = -1; break again; }
                    cur = c + STEP[i];
                    continue again;
                }
                for (int i : k.flat) {
                    int n = c + STEP[i];
                    if (seen.contains(n)) continue;
                    int t = look(s, c, n);
                    if (t == WOOD) continue;
                    if (t == OUT) { if (way != null) way.addAll(seen); end = -1; break again; }
                    seen.add(n);
                    q.enqueue(n);
                }
                if (seen.size() > MAX_CELLS) { end = -1; break again; }
            }
            if (way != null) way.addAll(seen);
            end = cur;
        }
        if (memo != null) for (int c : way) memo.put(c, end);
        return end;
    }

    /** Звідки починає стікати кожна крапля (клітинки; −1 — повз) → скільки їх стікає в яку ямку */
    public static it.unimi.dsi.fastutil.ints.Int2IntMap drops(Shape s, IntArrayList starts) {
        var memo = new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap();
        var out = new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap();
        for (int c : starts) {
            int to = c < 0 ? -1 : descend(s, c, memo);
            if (to >= 0) out.addTo(to, 1);
        }
        return out;
    }

    private Basin(Shape s, int sink, float rest) {
        this(s, sink, List.of(), 0, rest);
    }

    /**
     * Піднімати воду, доки не перетече (або доки не вміститься rest разом з тим, що вже є). Щоразу — найнижчий прохід із залитого: «заповнити — перелити — злити»
     * (Barnes, Callaghan, Wickert 2021). Прохід між клітинками відкривається, коли вода доходить до найнижчої точки спільної грані.
     */
    private Basin(Shape s, int sink, List<Basin> merge, double from, float rest) {
        shape = s;
        known = new Known(s);
        queued = new Known(s);
        slope = s.slope();
        this.sink = sink;
        level = merge.isEmpty() ? slope.h(sink) : from;
        var q = new it.unimi.dsi.fastutil.longs.LongHeapPriorityQueue();
        if (merge.isEmpty()) enter(sink);
        else {
            int n = 0;
            for (Basin b : merge) n += b.known.all.size();
            long[] order = new long[n];
            n = 0;
            for (Basin b : merge) for (int c : b.known.all) order[n++] = (long) ((slope.h(c) + 2000) * 1024) << 30 | c;
            java.util.Arrays.sort(order);
            for (long o : order) enter((int) (o & 0x3FFFFFFF));
        }
        for (int i = 0, n = known.all.size(); i < n; i++) faces(q, known.all.getInt(i));
        int full = 0;
        while (true) {
            if (near.isEmpty() && q.isEmpty() || known.all.size() > MAX_CELLS) {                   // закрита з усіх боків
                drain = true;
                edge = sink;
                level = heights.isEmpty() ? level : heights.getDouble(heights.size() - 1) + slope.e;
                break;
            }
            long f = near.isEmpty() ? q.dequeueLong() : near.popLong();      // нижчі за воду — одразу, без черги (Barnes 2014)
            int to = (int) (f & 0x3FFFFFFF), d = (int) (f >> 30 & 7), c = to - STEP[d];
            if (known.contains(to)) continue;
            double key = Math.max(slope.h(c), slope.h(to));
            if (key > level && rest < 1e8F) {                                // уже вміщається — далі не дивитись
                while (full < cells.size() && heights.getDouble(full) + slope.e <= key) full++;
                if (full * LITRES >= rest) {
                    float all = rest;
                    for (Pool p : held()) all += p.litres;
                    if (full * LITRES >= all) { level = key; break; }
                }
            }
            int t = look(s, c, to);
            if (t == WOOD) continue;
            level = Math.max(level, key);
            if (t == OUT) { drain = true; edge = c; break; }
            if (slope.type[d] < 0) { spill = to; edge = c; break; }
            enter(to);
            faces(q, to);
        }
        cap = (float) (volume(level) * LITRES);
    }

    private void enter(int c) {
        if (!known.add(c)) return;
        if (look(shape, c, c) != AIR) return;
        cells.add(c);
        heights.add(slope.h(c));
    }

    private void faces(it.unimi.dsi.fastutil.longs.LongHeapPriorityQueue q, int c) {
        double h = slope.h(c);
        for (int i = 0; i < 6; i++) {
            int n = c + STEP[i];
            if (known.contains(n)) continue;
            boolean up = slope.type[i] >= 0;              // вища чи на тому ж рівні: звідки не прийти — черга та сама, досить разу
            if (up && queued.contains(n)) continue;
            int t = look(shape, c, n);
            if (t == WOOD) continue;
            if (up && t != OUT) queued.add(n);
            double key = Math.max(h, slope.h(n));
            long f = (long) ((key + 2000) * 1024) << 33 | (long) i << 30 | n;
            if (key <= level) near.push(f); else q.enqueue(f);
        }
    }

    /** Скільки клітинок води, якщо вона стоїть на висоті at */
    private double volume(double at) {
        int lo = 0, hi = heights.size();
        while (lo < hi) { int m = lo + hi >>> 1; if (heights.getDouble(m) + slope.e <= at - 0.01) lo = m + 1; else hi = m; }
        double v = lo;
        for (int i = lo; i < heights.size() && heights.getDouble(i) < at + 0.01; i++) v += slope.part(at - heights.getDouble(i));
        return v;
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
        double want = litres / LITRES, lo = heights.getDouble(0), hi = level;
        if (litres < cap - EPS) for (int i = 0; i < 32; i++) { double m = (lo + hi) / 2; if (volume(m) < want) lo = m; else hi = m; }
        p.level = hi;
        p.region = new IntOpenHashSet();
        for (int i = 0; i < cells.size() && heights.getDouble(i) < hi + 0.01; i++) if (heights.getDouble(i) < hi - 1e-4) p.region.add(cells.getInt(i));
        if (slope == UPRIGHT) {
            p.top = (int) Math.ceil(hi - 1e-4) - 1;
            p.part = (float) Math.min(1, hi - p.top);
            for (int c : p.region) if (y(c) == p.top) p.surface.add(c);
        }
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
        float rest = litres;
        chain.add(new Basin(s, at, rest));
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
            if (b.drain) { s.drains(b.edge); return rest; }
            int next = descend(s, b.spill), j = 0;
            if (next < 0) { s.drains(b.edge); return rest; }
            while (j < chain.size() && !chain.get(j).known.contains(next)) j++;
            if (j == chain.size()) { chain.add(new Basin(s, next, rest)); continue; }
            // перетекло туди, звідки прийшло: обидві ямки повні до спільного краю — далі одна
            List<Basin> both = new ArrayList<>(chain.subList(j, chain.size()));
            double l = Double.MAX_VALUE;
            for (Basin x : both) l = Math.min(l, x.level);
            Basin one = new Basin(s, chain.get(j).sink, both, l, rest);
            while (chain.size() > j) chain.remove(chain.size() - 1);
            chain.add(one);
        }
        return rest;
    }

    /** Вода в ямці, куди стікає з цієї клітинки; null — порожньо */
    public static Pool poolAt(Shape s, int start) {
        int at = descend(s, start);
        if (at < 0) return null;
        List<Pool> l = new Basin(s, at, 1e9F).held();
        return l.isEmpty() ? null : l.get(0);
    }

    /** Найбільша ямка, у яку ллється згори в ці стовпчики (верхні клітинки); null — жодної. sum[0] — скільки влазить у всі разом */
    public static Pool best(Shape s, IntArrayList tops, float[] sum) {
        List<Pool> full = new ArrayList<>();
        Shape empty = new Shape() {
            @Override public int at(int from, int to) { return s.at(from, to); }
            @Override public Slope slope() { return s.slope(); }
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
