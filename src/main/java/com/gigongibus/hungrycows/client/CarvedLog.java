package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.fell.Notch;
import net.minecraft.core.Direction;

/**
 * Вирубана сокирою колода (Fij, 25.12) — грані в пікселях за формою `fell/Notch.profile` (висоти в кутах клітинок): нижня частина й/або
 * верхня. Навскісні площини гладкі, по краю — темна смужка кори, усередині — свіже дерево. Спільне для зарубки, пня і стовбура, що падає.
 */
final class CarvedLog {
    private CarvedLog() {
    }

    static final int BARK = 0, CUT = 1, END = 2;      // кора, свіже вирубане дерево, торець з кільцями
    static final float DEEP_SHADE = 0.02F;            // що глибше в зарубці, то темніше: −2% за піксель від кори …
    static final float DEEP_MAX = 0.12F;              // … до −12%
    static final float FLOOR = 0.2F, SIDE = 0.12F;    // нахил грані: донизу темніше, догори світліше (±20%), убік — до −12%
    static final float RIM = 0.7F;                    // зріз кори по краю зарубки — темніший

    static final float THIN = 3F;                     // між двома зарубками лишилось тонше 3 пікс. — скалка відламалась

    interface Out {
        /** dim — затінення (1 — без нього); для свіжого дерева — вже з нахилом грані */
        void quad(Direction d, float[][] v, int kind, float dim);
    }

    static final int[] ALL = { 0, 0, 0, 16, 16, 16 };

    /**
     * Нижня частина (lo != null) і/або верхня (hi != null); обидві — стовбур не розділений: ціле дерево від низу до верху; одна — ціле
     * дерево порвалось на висоті at, стирчать волокна. b — яка частина колоди є в шматку (x0, y0, z0, x1, y1, z1).
     */
    static void draw(float[] lo, float[] hi, int at, int[] b, Out out) { draw(lo, hi, at, b, null, null, out); }

    /**
     * Межа між двома зарубками на одній колоді — для кожної клітинки (16×16) своя: де котрась глибше за середину між ними, межа відходить
     * (рівна межа лишала «половинку рівного дерева» — Fij, 26.12). hi, at — нижня зарубка, lo, up — верхня; min … max — далі вже інші зарубки.
     */
    static float[] between(float[] hi, int at, float[] lo, int up, int min, int max) {
        float[] out = new float[256];
        float mid = in((at + up) / 2, min, max);
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            boolean cutUp = lo != null && !Notch.whole(lo, x, z), cutLow = hi != null && !Notch.whole(hi, x, z);
            if (cutUp && cutLow && raw(lo, x, z)[4] - raw(hi, x, z)[4] < THIN) { out[z * 16 + x] = Float.NaN; continue; }
            float s = mid;
            if (cutUp) { float[] c = raw(lo, x, z); s = Math.min(s, Math.min(Math.min(c[0], c[1]), Math.min(c[2], c[3]))); }
            if (cutLow) { float[] c = raw(hi, x, z); s = Math.max(s, Math.max(Math.max(c[0], c[1]), Math.max(c[2], c[3]))); }
            out[z * 16 + x] = in(s, cutLow ? in(at, min, max) : min, cutUp ? in(up, min, max) : max);
        }
        return out;
    }

    /** Межі всіх зарубок на колоді (від нижчої до вищої; los / his — null, де тієї частини немає); [i] — між i−1 та i */
    static float[][] splits(java.util.List<float[]> los, java.util.List<float[]> his, int[] ats, int y0, int y1) {
        float[][] out = new float[ats.length + 1][];
        for (int i = 1; i < ats.length; i++)
            out[i] = between(his.get(i - 1), ats[i - 1], los.get(i), ats[i], i > 1 ? (int) in(ats[i - 2], y0, y1) : y0, i + 1 < ats.length ? (int) in(ats[i + 1], y0, y1) : y1);
        return out;
    }

    /** from / to — межі з сусідніми зарубками для кожної клітинки (див. `splits`); null — край шматка */
    static void draw(float[] lo, float[] hi, int at, int[] b, float[] from, float[] to, Out out) {
        boolean joined = lo != null && hi != null;
        float[] any = lo != null ? lo : hi;
        final float b0 = b[1], b1 = b[4];
        float top = b[4] < at ? b[4] : 99, bottom = b[1] > at ? b[1] : -99;   // відрубано нижче / вище зарубки — рівно там
        // клин переходить у сусідню колоду (Fij, 26.12): клітинку на стику малює лише та колода, у якій більша її частина
        boolean seamLo = b[1] == 0 && from == null, seamHi = b[4] == 16 && to == null;
        int seed = Notch.seed(any);
        boolean down = lo != null && b[1] == 0 && from == null, up = hi != null && b[4] == 16 && to == null;
        for (int i = 0; i < Notch.CORNERS; i++) { if (down && lo[i] <= b0) down = false; if (up && hi[i] >= b1) up = false; }
        if (down) out.quad(Direction.DOWN, flat(b[0], b[2], b[3], b[5], b0, false), END, 1);
        if (up) out.quad(Direction.UP, flat(b[0], b[2], b[3], b[5], b1, true), END, 1);
        for (int z = b[2]; z < b[5]; z++) for (int x = b[0]; x < b[3]; x++) {
            boolean whole = Notch.whole(any, x, z), solid = joined && whole;
            boolean noLow = gone(from, x, z), noHigh = gone(to, x, z);        // між зарубками тут уже нічого
            float y0 = from == null || noLow ? b0 : from[z * 16 + x], y1 = to == null || noHigh ? b1 : to[z * 16 + x];
            if (y0 >= y1) continue;
            float deep = 1 - Math.min(DEEP_MAX, DEEP_SHADE * Math.min(Math.min(x, 15 - x), Math.min(z, 15 - z)));
            float tl = lo == null ? 0 : Math.max(y0, Math.min(top, torn(at, x, z, true, seed))), th = hi == null ? 0 : Math.min(y1, Math.max(bottom, torn(at, x, z, false, seed)));
            // висоти в чотирьох кутах: 00, 01 (z + 1), 11, 10
            float[] l = new float[4], h = new float[4];
            boolean low = false, high = false;
            for (int k = 0; k < 4; k++) {
                int cx = k > 1 ? x + 1 : x, cz = k == 1 || k == 2 ? z + 1 : z;
                if (lo != null) l[k] = whole ? tl : Math.max(y0, Math.min(top, h(lo, cx, cz)));
                if (hi != null) h[k] = whole ? th : Math.min(y1, Math.max(bottom, h(hi, cx, cz)));
                low |= lo != null && l[k] > y0 + 1e-3;
                high |= hi != null && h[k] < y1 - 1e-3;
            }
            low &= !noLow;
            high &= !noHigh;
            float[] ql = l, qh = h;                                       // навскісні грані: на стику — як є, без обрізання по краю блока
            if (!whole && lo != null) {
                float[] r = raw(lo, x, z);
                if (seamLo && r[4] <= 0) low = false;
                else if (seamHi && top == 16 && r[4] >= 16) ql = new float[]{ 16, 16, 16, 16 };
                else if (seamLo && r[4] < 2 || seamHi && top == 16) ql = r;
            }
            if (!whole && hi != null) {
                float[] r = raw(hi, x, z);
                if (seamHi && r[4] >= 16) high = false;
                else if (seamLo && bottom == 0 && r[4] <= 0) qh = new float[]{ 0, 0, 0, 0 };
                else if (seamHi && r[4] > 14 || seamLo && bottom == 0) qh = r;
            }
            if (lo != null && !down && (solid || low)) out.quad(Direction.DOWN, flat(x, z, x + 1, z + 1, y0, false), from == null ? END : CUT, from == null ? 1 : (1 - 2 * FLOOR) * deep);
            if (hi != null && !up && (solid || high)) out.quad(Direction.UP, flat(x, z, x + 1, z + 1, y1, true), to == null ? END : CUT, to == null ? 1 : deep);
            boolean rim = !whole && (x == 0 || z == 0 || x == 15 || z == 15);
            if (!solid && low) {
                float[][] v = { { x, ql[0], z }, { x, ql[1], z + 1 }, { x + 1, ql[2], z + 1 }, { x + 1, ql[3], z } };
                if (level(ql, top)) out.quad(Direction.UP, v, END, 1); else cut(out, Direction.UP, v, rim, deep);
            }
            if (!solid && high) {
                float[][] v = { { x, qh[0], z }, { x + 1, qh[3], z }, { x + 1, qh[2], z + 1 }, { x, qh[1], z + 1 } };
                if (level(qh, bottom)) out.quad(Direction.DOWN, v, END, 1); else cut(out, Direction.DOWN, v, rim, deep);
            }
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int nx = x + d.getStepX(), nz = z + d.getStepZ();
                int ax = d == Direction.EAST ? x + 1 : x, az = d == Direction.SOUTH ? z + 1 : z;       // кут a — менший уздовж грані …
                int bx = d == Direction.WEST ? x : x + 1, bz = d == Direction.NORTH ? z : z + 1;       // … b — більший
                int ka = k(ax - x, az - z), kb = k(bx - x, bz - z);
                if (nx < b[0] || nz < b[2] || nx >= b[3] || nz >= b[5]) {  // зовні — кора; відрубано всередині колоди — свіже дерево
                    boolean bark = nx < 0 || nz < 0 || nx > 15 || nz > 15;
                    int kind = bark ? BARK : CUT;
                    float dim = bark ? 1 : wallShade(d);
                    if (solid) wall(out, d, ax, az, bx, bz, y0, y0, y1, y1, kind, dim);
                    else {
                        if (lo != null && !noLow) wall(out, d, ax, az, bx, bz, y0, y0, l[ka], l[kb], kind, dim);
                        if (hi != null && !noHigh) wall(out, d, ax, az, bx, bz, h[ka], h[kb], y1, y1, kind, dim);
                    }
                    continue;
                }
                boolean voidLo = lo != null && gone(from, nx, nz), voidHi = hi != null && gone(to, nx, nz);     // поруч скалка відламалась — видно край
                if (!whole) {
                    if (voidLo && low) wall(out, d, ax, az, bx, bz, y0, y0, l[ka], l[kb], CUT, wallShade(d) * deep);
                    if (voidHi && high) wall(out, d, ax, az, bx, bz, h[ka], h[kb], y1, y1, CUT, wallShade(d) * deep);
                    continue;
                }
                boolean next = Notch.whole(any, nx, nz);
                if (joined) {                                              // дно зарубки
                    if (!next) wall(out, d, ax, az, bx, bz, voidLo ? y0 : in(h(lo, ax, az), y0, y1), voidLo ? y0 : in(h(lo, bx, bz), y0, y1),
                            voidHi ? y1 : in(h(hi, ax, az), y0, y1), voidHi ? y1 : in(h(hi, bx, bz), y0, y1), CUT, wallShade(d) * deep);
                    continue;
                }
                float n = torn(at, nx, nz, lo != null, seed);
                if (lo != null) wall(out, d, ax, az, bx, bz, voidLo ? y0 : in(next ? n : h(lo, ax, az), y0, top), voidLo ? y0 : in(next ? n : h(lo, bx, bz), y0, top), tl, tl, CUT, wallShade(d) * deep);
                else wall(out, d, ax, az, bx, bz, th, th, voidHi ? y1 : in(next ? n : h(hi, ax, az), bottom, y1), voidHi ? y1 : in(next ? n : h(hi, bx, bz), bottom, y1), CUT, wallShade(d) * deep);
            }
        }
    }

    private static boolean gone(float[] split, int x, int z) { return split != null && Float.isNaN(split[z * 16 + x]); }

    /** Висоти в кутах клітинки (00, 01, 11, 10) і середня */
    private static float[] raw(float[] p, int x, int z) {
        float a = h(p, x, z), b = h(p, x, z + 1), c = h(p, x + 1, z + 1), d = h(p, x + 1, z);
        return new float[]{ a, b, c, d, (a + b + c + d) / 4 };
    }

    private static int k(int dx, int dz) { return dx == 0 ? dz : dz == 0 ? 3 : 2; }

    private static float in(float v, float min, float max) { return Math.max(min, Math.min(max, v)); }

    private static boolean level(float[] c, float y) {
        for (float v : c) if (Math.abs(v - y) > 1e-3) return false;
        return true;
    }

    private static float[][] flat(int x0, int z0, int x1, int z1, float y, boolean up) {
        return up ? new float[][]{ { x0, y, z0 }, { x0, y, z1 }, { x1, y, z1 }, { x1, y, z0 } } : new float[][]{ { x0, y, z0 }, { x1, y, z0 }, { x1, y, z1 }, { x0, y, z1 } };
    }

    /** Порвані волокна: на пні стирчать угору, на стовбурі — донизу */
    private static float torn(int at, int x, int z, boolean stump, int seed) {
        float n = Notch.noise(x, z, 3 + seed);
        return stump ? at + Notch.SPLINTERS * n * n : at - Notch.SPLINTERS * (1 - n) * (1 - n) * 0.6F;
    }

    private static float h(float[] p, int x, int z) { return p[z * 17 + x]; }

    private static float[] c(float[] p, int x, int z) { return new float[]{ x, h(p, x, z), z }; }

    private static float wallShade(Direction d) { return 1 - FLOOR - (d.getAxis() == Direction.Axis.X ? SIDE : 0); }

    /** Навскісна грань: світлість — за справжнім нахилом */
    private static void cut(Out out, Direction d, float[][] v, boolean rim, float deep) {
        float ax = v[2][0] - v[0][0], ay = v[2][1] - v[0][1], az = v[2][2] - v[0][2], bx = v[3][0] - v[1][0], by = v[3][1] - v[1][1], bz = v[3][2] - v[1][2];
        float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx, l = Math.max(1e-6F, (float) Math.sqrt(nx * nx + ny * ny + nz * nz));
        float shade = 1 - FLOOR + (d == Direction.UP ? FLOOR : -FLOOR) * Math.abs(ny) / l - SIDE * Math.abs(nx) / l;
        out.quad(d, v, rim ? BARK : CUT, rim ? RIM * shade : shade * deep);
    }

    /** Прямовисна грань між двома кутами (a, b) з різними висотами */
    private static void wall(Out out, Direction d, int ax, int az, int bx, int bz, float a0, float b0, float a1, float b1, int kind, float dim) {
        if (a1 - a0 < 1e-3 && b1 - b0 < 1e-3) return;
        a1 = Math.max(a0, a1);
        b1 = Math.max(b0, b1);
        float[] la = { ax, a0, az }, ua = { ax, a1, az }, lb = { bx, b0, bz }, ub = { bx, b1, bz };
        out.quad(d, d == Direction.NORTH || d == Direction.EAST ? new float[][]{ la, ua, ub, lb } : new float[][]{ la, lb, ub, ua }, kind, dim);
    }

    /** Місце на текстурі для точки грані (пікс.): бік — висота вздовж V, верх і низ — як лежить */
    static float u(Direction d, float[] v) { return d.getAxis() == Direction.Axis.X ? v[2] : v[0]; }

    static float v(Direction d, float[] v) { return d.getAxis() == Direction.Axis.Y ? v[2] : 16 - v[1]; }
}
