package com.gigongibus.hungrycows.fell;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec2;

/**
 * ЗАРУБКА на стовбурі (Fij, 25.12: «ходити вкруг дерева і довго його рубати»): переріз стовбура 16×16 клітинок — котрі вже вирубано.
 * Удар вибирає дерево там, куди дивився гравець, і з того боку, де він стоїть. Форма (клин, що розкривається до кори) рахується
 * з самого перерізу: далі від цілого дерева — ширше розкрито, тож зарубка з усіх боків виходить, як справжня.
 */
public final class Notch {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int N = 16;
    // Fij (25.12, після 1.0.8): «щоб було довше», «не подобається, як виглядає розруб» — удар вибирає менше, а зарубка тепер гладкий
    // широкий клин (дві навскісні площини, як від справжньої сокири), а не сходинки по пікселю
    public static final float CHIP = 8F;             // повний удар залізною сокирою вибирає стільки клітинок із 256 (дуб — близько 25 ударів; було 15)
    public static final float CHIP_WEAK = 0.15F;     // ледь замахнувся — лише 15% від повного удару
    public static final float ROUND = 24;            // дно зарубки майже рівне: клітинка на s пікс. убік «глибша» на s²/24 (було 8)
    public static final float RAGGED = 0.35F;        // край вирубаного трохи нерівний (пікс.; було 0,8)
    public static final float FREE_DEPTH = 5;        // до 5 пікс. углиб сокира йде вільно …
    public static final float JAM = 0.13F;           // … далі в вузькій зарубці застрягає: кожен піксель — на 13% довше (обійти — швидше)
    public static final float OPEN_BASE = 0.35F;     // клин: на самому дні щілина ±0,35 пікс. …
    public static final float OPEN_UP = 1.05F, OPEN_DOWN = 1.05F;      // … і на стільки ширше за кожен піксель до кори: вгору й униз однаково, середина — там, куди цілився (Fij, 26.12: «рубить вище мишки»; було 1,4 / 0,7)
    public static final float MAX_UP = 6, MAX_DOWN = 6;                // але не більше
    // Fij (26.12): «зроби види розрубу більш детальними, бо вони всі якісь однакові» — у кожної зарубки свій характер (від `seed`):
    public static final float WIDE_MIN = 0.75F, WIDE_MAX = 1.3F;       // вузька й крута … широка й полога
    public static final int FACETS_MIN = 6, FACETS_MAX = 18;           // скільки плескатих слідів сокири на кожному боці
    public static final float FACET_MIN = 0.7F, FACET_MAX = 2.4F;      // які вони глибокі (пікс.)
    public static final float TILT = 0.22F;                            // кожен слід ще й нахилений по-своєму (пікс. на піксель)
    // Fij (27.12): «частина, яка ламається у дерева, що падає, — плоска»: злам, де не дорубали, — порвані волокна. Поверхня одна на пень і на
    // стовбур (де на пні горб, там у стовбурі яма), тож поки дерево хилиться, вони розходяться точно по ній
    public static final float TEAR_BIG = 2.4F, TEAR_FINE = 1.3F;       // великі горби (± пікс.) і дрібні зубці
    public static final float TEAR_SPIKE = 2.6F, TEAR_SPIKES = 0.14F;  // подекуди (14% місць) — довга скалка ще на стільки
    public static final float TEAR_MAX = 5F;                           // але не далі від лінії розрубу
    public static final int TEAR_BOX = 20;                             // на стільки злам може вийти за рівний край шматка (горби, скалки, нахил зрубу)
    // СКАЛКИ (Fij, 1.01: «дивно, якщо вони після розривання пропадають з пня і самого стовбура»; «якось реалістично»): злам — не гладкий горб, а
    // довгі гострі скалки вздовж волокон. Це саме дерево пня й стовбура: де на пні стирчить, там у стовбурі яма, тож дерево хилиться — вони
    // витягуються одна з одної й лишаються з обох боків назавжди
    public static final float PLATE = 2.8F, PLATE_WIDE = 5F;           // ламається пластами: сусідні скалки майже рівні (± пікс.; пласт — близько 5 пікс.)
    public static final float OWN = 1.3F;                              // і кожна трохи по-своєму (± пікс.)
    public static final float LONG = 0.16F, LONG_MIN = 2F, LONG_MAX = 4.5F;       // 16% — довгі: ще на 2…4,5 пікс.
    public static final float POINT_MIN = 1F, POINT_MAX = 3.5F;        // загострена: кінчик вищий за решту на стільки
    public static final float SHARD_GIANT = 1.5F;                      // у велетня все довше в стільки разів
    public static final float SHARD_ROOM = 0.5F;                       // яма не глибша за саму колоду: лишає пів пікселя
    // Fij (27.12): сокира в правій руці летить справа, у лівій — зліва: зруб глибший і скошений з того боку
    public static final float HAND_SIDE = 2.4F;      // починається рівно в прицілі, але в бік руки зруб іде у стільки разів охочіше
    public static final float HAND_FROM = 3F, HAND_FULL = 7F;   // …але лише далі від прицілу (пікс. убік): саме влучання — рівно в прицілі
    public static final float NEAR_FIRST = 3F;       // з усього, що вже можна вибрати (на стільки глибше за найближче), бере те, що ближче до прицілу
    public static final float HAND_TILT = 0.25F;     // зруб з боку руки вищий (пікс. на піксель убік)
    // …а на третьому блоці, над головою, б'є згори вниз — зруб вертикальний: вузький і високий, і рубати ним довше
    public static final float TALL_ROUND = 3F;       // дно вузьке (замість ROUND)
    public static final float TALL_OPEN = 5.5F;      // розкривається вздовж стовбура ушестеро швидше …
    public static final float TALL_MAX = 11F;        // … до 11 пікс. угору й униз
    public static final float TALL_FORCE = 0.6F;     // удар вибирає лише 60%
    public static final int ALONE = 1;               // клітинка, що тримається лише за одну сусідню, відлітає разом з ударом — не стирчить стовпчиком

    // Fij (30.12): «класичне рубання велетня сокирою — справжні 7–10 хвилин». Велетень — стовбур з 4 колод (велика ялина, темний дуб): переріз
    // один на всіх, 32×32, меж між колодами для сокири немає
    public static final float BIG_ROUND = 60;        // дно ширше, бо й стовбур ширший
    public static final float BIG_FREE = 8;          // до 8 пікс. углиб — вільно …
    public static final float BIG_JAM = 0.03F;       // … далі кожен піксель — на 3% довше
    public static final float BIG_MAX = 14F;         // клин розкривається до 14 пікс. угору й униз: видно, як зарубка росте з глибиною

    boolean[] air;                                   // яких клітинок тут уже немає — вирізано зубилом (null — нічого); на удар сокири не витрачається

    private long[] cut = new long[4];
    private int s = N, ox, oz;                       // бік перерізу (16 чи 32) і де в ньому ця колода
    private int removed;

    /** Переріз велетня — один на 4 колоди */
    public boolean big() { return s > N; }

    /** Котра з 4 колод велетня: 0…3 (x + 2z); звичайне дерево — −1 */
    public int quadrant() { return big() ? ox / N + oz / N * 2 : -1; }

    private int gone;                                // біт на кожну з 4 колод велетня, якої вже немає: з того боку — кора, а не зруб

    /** Котра з 4 колод (біти 0–1) і яких уже немає (біти 2–5) — для малювання; звичайне дерево — −1 */
    public int look() { return big() ? quadrant() | gone << 2 : -1; }

    /** Скільки вирубано, 0…16 */
    public float depth() { return removed * 16F / (s * s); }

    /** Колода стає четвертинкою q велетня; уже вирубане лишається на своєму місці */
    void grow(int q) {
        if (big()) return;
        long[] old = cut;
        cut = new long[16];
        s = 2 * N;
        ox = (q & 1) * N;
        oz = (q >> 1) * N;
        removed = 0;
        for (int i = 0; i < N * N; i++) if ((old[i >> 6] >>> (i & 63) & 1) != 0) setAt(ox + i % N, oz + i / N);
    }

    /** Однієї з 4 колод уже немає — її місце порожнє */
    void lose(int q) {
        gone |= 1 << q;
        for (int i = 0; i < N * N; i++) setAt((q & 1) * N + i % N, (q >> 1) * N + i / N);
    }

    /** Додати вирубане в іншій колоді того самого велетня */
    void add(Notch o) {
        gone |= o.gone;
        removed = 0;
        for (int i = 0; i < cut.length; i++) { cut[i] |= o.cut[i]; removed += Long.bitCount(cut[i]); }
    }

    /** Те саме, що в o; у велетня кожна колода й далі знає свою четвертинку */
    void copy(Notch o, int q) {
        cut = o.cut.clone();
        s = o.s;
        removed = o.removed;
        gone = o.gone;
        ox = q < 0 ? 0 : (q & 1) * N;
        oz = q < 0 ? 0 : (q >> 1) * N;
    }

    /** Клітинка цієї колоди */
    public boolean isCut(int x, int z) { return cutAt(ox + x, oz + z); }

    private boolean cutAt(int x, int z) {
        int i = z * s + x;
        return (cut[i >> 6] >>> (i & 63) & 1) != 0;
    }

    private void setAt(int x, int z) {
        if (cutAt(x, z)) return;
        int i = z * s + x;
        cut[i >> 6] |= 1L << (i & 63);
        removed++;
    }

    public int removed() { return removed; }

    /** Звідки летів останній удар: від середини стовбура до місця, куди влучив, і назустріч сокирі — порівну (без зсуву в бік руки) */
    public double hitX, hitZ;

    public long[] data() { return cut.clone(); }

    public void load(long[] d, int q) {
        if (q >= 0) { grow(q & 3); gone = q >> 2; }
        load(d);
    }

    public void load(long[] d) {
        removed = 0;
        for (int i = 0; i < cut.length; i++) {
            cut[i] = i < d.length ? d[i] : 0;
            removed += Long.bitCount(cut[i]);
        }
    }

    /** Рівний зріз з одного боку на px пікселів (команда; старі збереження, де зарубка була щілиною з одного боку) */
    public void slab(Direction side, float px) {
        for (int z = 0; z < s; z++) for (int x = 0; x < s; x++) {
            int d = switch (side) { case NORTH -> z; case SOUTH -> s - 1 - z; case WEST -> x; default -> s - 1 - x; };
            if (d < px * s / N) setAt(x, z);
        }
    }

    /**
     * Удар: (px, pz) — звідки летить сокира, (dx, dz) — куди (усе в пікселях перерізу, лише горизонтально); force — скільки клітинок
     * вибрав би удар по цілій корі. Повертає середину вирубаного (для трісок) або null, коли рубати вже нічого.
     */
    public Vec2 strike(double px, double pz, double dx, double dz, float force, net.minecraft.util.RandomSource rnd) { return strike(px, pz, dx, dz, force, 0, false, rnd); }

    /** hand — сокира летить справа (1), зліва (−1) чи прямо (0); tall — удар згори вниз: вузька щілина вздовж стовбура */
    public Vec2 strike(double px, double pz, double dx, double dz, float force, int hand, boolean tall, net.minecraft.util.RandomSource rnd) {
        double l = Math.sqrt(dx * dx + dz * dz);
        double[] in = l < 1e-6 ? null : enter(px, pz, dx / l, dz / l);
        if (in == null) {                                        // дивився трохи повз — у середину стовбура
            dx = s / 2.0 - px;
            dz = s / 2.0 - pz;
            l = Math.max(1e-6, Math.sqrt(dx * dx + dz * dz));
            in = enter(px, pz, dx / l, dz / l);
            if (in == null) in = new double[]{ s / 2.0, 0 };
        }
        dx /= l;
        dz /= l;
        double ix = in[0] - s / 2.0, iz = in[1] - s / 2.0, il = Math.max(1e-6, Math.sqrt(ix * ix + iz * iz));
        inX = (float) ix;
        inZ = (float) iz;
        hitX = (ix / il - dx) / 2;
        hitZ = (iz / il - dz) / 2;
        float round = tall ? TALL_ROUND : big() ? BIG_ROUND : ROUND;
        if (tall) force *= TALL_FORCE;
        float[] cost = new float[s * s], side = new float[s * s];
        float first = Float.MAX_VALUE;
        for (int i = 0; i < cost.length; i++) {
            if (cutAt(i % s, i / s) || air != null && !big() && air[i]) { cost[i] = Float.MAX_VALUE; continue; }
            double x = i % s + 0.5 - in[0], z = i / s + 0.5 - in[1], off = x * dz - z * dx;
            // глибина — від кори, крізь яку сокира йде саме до цієї клітинки. Раніше рахувалась від прицілу вздовж погляду, і навскіс
            // «найближчим» був ріг стовбура, а не місце під прицілом: удар ліг до 13 пікс. убік (Fij, 30.12: «б'є не точно по курсору»)
            double t = into(i % s + 0.5, i / s + 0.5, dx, dz);
            double k = hand == 0 ? 0 : Math.max(0, Math.min(1, (Math.abs(off) - HAND_FROM) / (HAND_FULL - HAND_FROM))), lean = 1 + (HAND_SIDE - 1) * k;
            cost[i] = (float) (t + off * off / (off * hand < 0 ? round * lean : round / lean)) + rnd.nextFloat() * RAGGED;
            side[i] = (float) Math.abs(off) + 0.5F * cost[i];
            first = Math.min(first, cost[i]);
        }
        if (first == Float.MAX_VALUE) return null;
        first = cost[nearest(cost, side)];                       // вузько й глибоко там, куди влучить саме цей удар
        // стовбур велетня великий, а удар вибирає 2–3 клітинки: дробове — шансом
        int n = big() ? (int) (force / (1 + BIG_JAM * Math.max(0, first - BIG_FREE)) + rnd.nextFloat())
                : Math.max(1, Math.round(force / (1 + JAM * Math.max(0, first - FREE_DEPTH))));
        boolean only = n == 0;                                   // цього разу лише подзьобав
        if (only) n = 1;
        float mx = 0, mz = 0;
        int got = 0;
        for (; got < n; got++) {
            int best = nearest(cost, side);
            if (best < 0) break;
            cost[best] = Float.MAX_VALUE;
            if (!only) setAt(best % s, best / s);
            mx += best % s + 0.5F;
            mz += best / s + 0.5F;
        }
        trim();
        return got == 0 ? null : new Vec2(mx / got, mz / got);
    }

    /** Тоненьке, що лишилось стирчати, відламується */
    private void trim() {
        for (boolean more = true; more && removed < s * s; ) {
            more = false;
            for (int z = 0; z < s; z++) for (int x = 0; x < s; x++) if (!cutAt(x, z)) {
                int near = 0;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    int nx = x + d.getStepX(), nz = z + d.getStepZ();
                    if (nx >= 0 && nz >= 0 && nx < s && nz < s && !cutAt(nx, nz)) near++;
                }
                if (near <= ALONE) { setAt(x, z); more = true; }
            }
        }
    }

    /** З того, що вже можна вибрати, — клітинка, найближча до прицілу; −1 — нічого */
    private static int nearest(float[] cost, float[] side) {
        float least = Float.MAX_VALUE;
        for (float c : cost) least = Math.min(least, c);
        int best = -1;
        for (int i = 0; i < cost.length; i++) if (cost[i] < Float.MAX_VALUE && cost[i] <= least + NEAR_FIRST && (best < 0 || side[i] < side[best])) best = i;
        return best;
    }

    private float inX, inZ;                          // куди влучив останній удар — від середини стовбура

    /** На скільки площина з нахилом (tx, tz) вища за потрібне там, куди влучив останній удар */
    float over(float tx, float tz) { return tx * inX + tz * inZ; }

    /** Скільки дерева на шляху сокири від кори до точки (x, z) */
    private double into(double x, double z, double dx, double dz) {
        double t = 1e9;
        if (Math.abs(dx) > 1e-9) t = Math.min(t, (dx > 0 ? x : x - s) / dx);
        if (Math.abs(dz) > 1e-9) t = Math.min(t, (dz > 0 ? z : z - s) / dz);
        return t;
    }

    /** Де промінь входить у квадрат стовбура; null — повз */
    private double[] enter(double px, double pz, double dx, double dz) {
        double t0 = 0, t1 = 1e9;
        for (int a = 0; a < 2; a++) {
            double p = a == 0 ? px : pz, d = a == 0 ? dx : dz;
            if (Math.abs(d) < 1e-9) { if (p < 0 || p > s) return null; continue; }
            double u = -p / d, v = (s - p) / d;
            t0 = Math.max(t0, Math.min(u, v));
            t1 = Math.min(t1, Math.max(u, v));
        }
        return t0 > t1 ? null : new double[]{ px + dx * t0, pz + dz * t0 };
    }

    /** Кутів сітки 17×17, далі — чи ціла кожна з 16×16 клітинок (1 — ціла) */
    public static final int CORNERS = 17 * 17, PROFILE = CORNERS + N * N;

    public static boolean whole(float[] profile, int x, int z) { return profile[CORNERS + z * N + x] > 0.5F; }

    /**
     * Форма зарубки: висоти (пікс. від низу колоди) у кутах клітинок — [0] верх нижньої частини, [1] низ верхньої. Площини гладкі:
     * що далі від цілого дерева, то ширше розкрито.
     */
    public float[][] profile(int at) { return profile(at, upTo(at, false), downTo(at, false), 0); }

    /** Наскільки клин може розкритись угору / вниз: open — далі той самий стовбур, край блока не заважає (Fij, 26.12) */
    public static float upTo(int at, boolean open, boolean tall) { return upTo(at, open, tall, false); }
    public static float downTo(int at, boolean open, boolean tall) { return downTo(at, open, tall, false); }
    public static float upTo(int at, boolean open, boolean tall, boolean big) { float m = tall ? TALL_MAX : big ? BIG_MAX : MAX_UP; return open ? m : Math.min(m, 15 - at); }
    public static float downTo(int at, boolean open, boolean tall, boolean big) { float m = tall ? TALL_MAX : big ? BIG_MAX : MAX_UP; return open ? m : at - 1; }
    public static float upTo(int at, boolean open) { return upTo(at, open, false); }
    public static float downTo(int at, boolean open) { return downTo(at, open, false); }

    /** Те саме; seed — сліди сокири в кожної зарубки свої. Висоти можуть вийти за 0…16 — там клин уже в сусідній колоді */
    public float[][] profile(int at, float up, float room, int seed) { return profile(at, up, room, seed, false, 0, 0); }

    /** tall — вертикальний зруб; (tx, tz) — нахил зрубу (пікс. висоти на піксель по x і z) */
    public float[][] profile(int at, float up, float room, int seed, boolean tall, float tx, float tz) { return profile(at, up, room, seed, tall, tx, tz, 0); }

    /** lift — нахил рахується від середини стовбура, а висота мусить бути точна там, де влучив: на стільки (пікс.) посунути */
    public float[][] profile(int at, float up, float room, int seed, boolean tall, float tx, float tz, float lift) {
        float[] lo = new float[PROFILE], hi = new float[PROFILE];
        // угорі колоди клину нема куди розкритись догори — розкривається донизу: зарубка скрізь однаково широка, стику колод не видно (Fij, 26.12)
        float most = tall ? TALL_MAX : big() ? BIG_MAX : MAX_UP, lack = 1 - up / most, down = Math.min(tall || big() ? most : MAX_DOWN + (MAX_UP - MAX_DOWN) * lack, room);
        float rise = tall ? TALL_OPEN : OPEN_UP, slope = tall ? TALL_OPEN : OPEN_DOWN + (OPEN_UP - OPEN_DOWN) * lack;
        java.util.Random rnd = new java.util.Random(seed * 0x9E3779B97F4A7C15L);
        float wide = seed == 0 ? 1 : lerp(rnd, WIDE_MIN, WIDE_MAX), deep = lerp(rnd, FACET_MIN, FACET_MAX);
        float[][] low = facets(rnd, s), high = facets(rnd, s);
        float lim = big() ? 30 : 18;                          // ±18 — стільки влазить у збереження; у велетня стик колод мусить збігатися точно
        for (int z = 0; z <= N; z++) for (int x = 0; x <= N; x++) {
            int gx = ox + x, gz = oz + z;
            float d2 = near(gx, gz, false, 24 * 24);          // до найближчої цілої клітинки (до її краю)
            float d = (float) Math.sqrt(d2), f = Math.min(1, d / 2) * deep;
            float h = Math.min(up, OPEN_BASE + open(rise * wide * d, up)), l = Math.min(down, OPEN_BASE + open(slope * wide * d, down));
            float tilt = lift + tx * (gx - s / 2) + tz * (gz - s / 2), torn = d2 > 0 ? -1 : (float) Math.sqrt(near(gx, gz, true, 64));
            if (torn > 0) h = -(l = -tear(gx, gz, seed) * Math.min(1, torn / 1.5F));       // посеред цілого дерева: злам — той самий для пня й стовбура
            hi[z * 17 + x] = Math.max(-lim, Math.min(lim, at + tilt + h - (torn > 0 ? 0 : Math.min(h * 0.7F, f * facet(high, gx, gz)))));
            lo[z * 17 + x] = Math.max(-lim, Math.min(lim, at + tilt - l + (torn > 0 ? 0 : Math.min(l * 0.7F, f * facet(low, gx, gz)))));
        }
        for (int i = 0; i < N * N; i++) lo[CORNERS + i] = hi[CORNERS + i] = isCut(i % N, i / N) ? 0 : 1;
        return new float[][]{ lo, hi };
    }

    /** Від кута сітки до найближчої вирубаної (what) чи цілої клітинки — квадрат відстані до її краю, не більше max */
    private int near(int x, int z, boolean what, int max) {
        int best = max;
        for (int r = 0; r <= s && r * r < best; r++)                 // кільцями довкола кута
            for (int cz = Math.max(0, z - 1 - r); cz <= Math.min(s - 1, z + r); cz++) {
                boolean row = cz == z - 1 - r || cz == z + r;
                for (int cx = x - 1 - r; cx <= x + r; cx += row ? 1 : 2 * r + 1) {
                    if (cx < 0 || cx >= s || cutAt(cx, cz) != what) continue;
                    int ex = Math.max(0, Math.max(cx - x, x - cx - 1)), ez = Math.max(0, Math.max(cz - z, z - cz - 1));
                    best = Math.min(best, ex * ex + ez * ez);
                }
            }
        return best;
    }

    /** Порвані волокна: на скільки злам вище (+) чи нижче лінії розрубу в куті сітки */
    private static float tear(int x, int z, int seed) {
        float gx = x / 3.5F, gz = z / 3.5F, fx = gx - (int) gx, fz = gz - (int) gz;
        int ix = (int) gx, iz = (int) gz, s = 71 + seed;
        float a = noise(ix, iz, s), b = noise(ix + 1, iz, s), c = noise(ix, iz + 1, s), d = noise(ix + 1, iz + 1, s);
        float big = (a + (b - a) * fx) * (1 - fz) + (c + (d - c) * fx) * fz;
        float h = (big * 2 - 1) * TEAR_BIG + (noise(x, z, s + 1) * 2 - 1) * TEAR_FINE, n = noise(x, z, s + 2);
        if (n < TEAR_SPIKES) h += TEAR_SPIKE * (n < TEAR_SPIKES / 2 ? 1 : -1);
        return Math.max(-TEAR_MAX, Math.min(TEAR_MAX, h));
    }

    /**
     * Скалки зламу: на скільки кожна ціла клітинка вища (+) чи нижча за поверхню `profile` у своїх кутах 00, 01, 11, 10; null — клітинку вирубано.
     * Однакові для пня й для стовбура (p — їхня форма, look — котра колода велетня).
     */
    public static float[][] shards(float[] p, int look, int at) {
        boolean big = look >= 0;
        int ox = big ? (look & 1) * N : 0, oz = big ? (look >> 1 & 1) * N : 0, seed = big ? 7919 * (at + 1) + (look >> 2) : seed(p);
        boolean turn = (seed & 1) != 0;
        float k = big ? SHARD_GIANT : 1;
        float[][] out = new float[N * N][];
        for (int z = 0; z < N; z++) for (int x = 0; x < N; x++) {
            if (!whole(p, x, z)) continue;
            int s = turn ? ox + x : oz + z, d = turn ? oz + z : ox + x;
            // скалка — 1–2 пікс. на 1–3: смужки попарно, уздовж — по три
            int s0 = s, sn = 1;
            if (noise(s / 2, d / 3, seed + 11) < 0.35F) { s0 = s / 2 * 2; sn = 2; }
            int part = d % 3, cut = (int) (noise(s0, d / 3, seed + 12) * 3.99F), d0, dn;       // 1+2, 2+1, 3, 1+1+1
            if (cut == 0) { d0 = part == 0 ? 0 : 1; dn = part == 0 ? 1 : 2; }
            else if (cut == 1) { d0 = part == 2 ? 2 : 0; dn = part == 2 ? 1 : 2; }
            else if (cut == 2) { d0 = 0; dn = 3; }
            else { d0 = part; dn = 1; }
            d0 += d / 3 * 3;
            float plate = Math.max(-1, Math.min(1, (smooth((s0 + sn / 2F) / PLATE_WIDE, (d0 + dn / 2F) / PLATE_WIDE, seed + 13) * 2 - 1) * 2));
            float h = plate * PLATE + (noise(s0, d0, seed + 14) * 2 - 1) * OWN, far = noise(s0, d0, seed + 15);
            boolean up = noise(s0, d0, seed + 16) < 0.5F + 0.3F * plate;
            if (far < LONG) h += (up ? 1 : -1) * (LONG_MIN + (LONG_MAX - LONG_MIN) * far / LONG);
            float point = POINT_MIN + (POINT_MAX - POINT_MIN) * (far < LONG ? 1 : noise(s0, d0, seed + 17));
            boolean fs = noise(s0, d0, seed + 18) < 0.5F, fd = noise(s0, d0, seed + 19) < 0.5F;       // у якого кута кінчик
            float[] c = out[z * N + x] = new float[4];
            for (int i = 0; i < 4; i++) {
                int cx = ox + x + (i >= 2 ? 1 : 0), cz = oz + z + (i == 1 || i == 2 ? 1 : 0);
                float a = ((turn ? cx : cz) - s0) / (float) sn, b = ((turn ? cz : cx) - d0) / (float) dn;
                float low = ((fs ? a : 1 - a) + (fd ? b : 1 - b)) / 2;              // 0 — кінчик, 1 — протилежний кут
                c[i] = (h + (up ? 0.5F - low : low - 0.5F) * point) * k;
            }
        }
        return out;
    }

    private static float smooth(float x, float z, int salt) {
        int ix = (int) x, iz = (int) z;
        float fx = x - ix, fz = z - iz;
        fx *= fx * (3 - 2 * fx);
        fz *= fz * (3 - 2 * fz);
        float a = noise(ix, iz, salt), b = noise(ix + 1, iz, salt), c = noise(ix, iz + 1, salt), d = noise(ix + 1, iz + 1, salt);
        return (a + (b - a) * fx) * (1 - fz) + (c + (d - c) * fx) * fz;
    }

    private static float lerp(java.util.Random r, float a, float b) { return a + (b - a) * r.nextFloat(); }

    /** Сліди сокири: {x, z, наскільки не дорубано 0…1, нахил по x, нахил по z}; кожне місце зарубки — від найближчого */
    private static float[][] facets(java.util.Random r, int s) {
        float[][] f = new float[(FACETS_MIN + r.nextInt(FACETS_MAX - FACETS_MIN + 1)) * (s / N) * (s / N)][];
        for (int i = 0; i < f.length; i++) f[i] = new float[]{ r.nextFloat() * s, r.nextFloat() * s, r.nextFloat(), (r.nextFloat() * 2 - 1) * TILT, (r.nextFloat() * 2 - 1) * TILT };
        return f;
    }

    private static float facet(float[][] f, int x, int z) {
        float[] best = f[0];
        float near = Float.MAX_VALUE;
        for (float[] o : f) {
            float d = (o[0] - x) * (o[0] - x) + (o[1] - z) * (o[1] - z);
            if (d < near) { near = d; best = o; }
        }
        return Math.max(0, Math.min(1, best[2] + best[3] * (x - best[0]) + best[4] * (z - best[1])));
    }

    /** Число, стале для цього перерізу: порвані волокна в кожного дерева свої, а після падіння й повороту — ті самі */
    public static int seed(float[] profile) {
        int h = 17;
        for (int i = CORNERS; i < PROFILE; i++) h = h * 31 + (profile[i] > 0.5F ? 1 : 0);
        return h & 0xFFFF;
    }

    /** Розкриття без зламу біля найбільшого: спершу як h, далі плавно до max */
    private static float open(float h, float max) {
        return max < 0.01F ? 0 : max * (1 - (float) Math.exp(-h / max));
    }

    /** Стале «випадкове» число 0…1 для клітинки (сліди сокири не міняються від удару до удару) */
    public static float noise(int x, int z, int salt) {
        int h = x * 374761393 + z * 668265263 + salt * 1274126177;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 1023) / 1023F;
    }
}
