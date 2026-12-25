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

    interface Out {
        /** dim — затінення (1 — без нього); для свіжого дерева — вже з нахилом грані */
        void quad(Direction d, float[][] v, int kind, float dim);
    }

    static final int[] ALL = { 0, 0, 0, 16, 16, 16 };

    /**
     * Нижня частина (lo != null) і/або верхня (hi != null); обидві — стовбур не розділений: ціле дерево від низу до верху; одна — ціле
     * дерево порвалось на висоті at, стирчать волокна. b — яка частина колоди є в шматку (x0, y0, z0, x1, y1, z1).
     */
    static void draw(float[] lo, float[] hi, int at, int[] b, Out out) {
        boolean joined = lo != null && hi != null;
        float[] any = lo != null ? lo : hi;
        float y0 = b[1], y1 = b[4], top = b[4] < at ? b[4] : 99, bottom = b[1] > at ? b[1] : -99;   // відрубано нижче / вище зарубки — рівно там
        boolean down = lo != null && b[1] == 0, up = hi != null && b[4] == 16;
        if (down) out.quad(Direction.DOWN, flat(b[0], b[2], b[3], b[5], y0, false), END, 1);
        if (up) out.quad(Direction.UP, flat(b[0], b[2], b[3], b[5], y1, true), END, 1);
        for (int z = b[2]; z < b[5]; z++) for (int x = b[0]; x < b[3]; x++) {
            boolean whole = Notch.whole(any, x, z), solid = joined && whole;
            float deep = 1 - Math.min(DEEP_MAX, DEEP_SHADE * Math.min(Math.min(x, 15 - x), Math.min(z, 15 - z)));
            float tl = lo == null ? 0 : Math.max(y0, Math.min(top, torn(at, x, z, true))), th = hi == null ? 0 : Math.min(y1, Math.max(bottom, torn(at, x, z, false)));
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
            if (lo != null && !down && (solid || low)) out.quad(Direction.DOWN, flat(x, z, x + 1, z + 1, y0, false), END, 1);
            if (hi != null && !up && (solid || high)) out.quad(Direction.UP, flat(x, z, x + 1, z + 1, y1, true), END, 1);
            boolean rim = !whole && (x == 0 || z == 0 || x == 15 || z == 15);
            if (!solid && low) {
                float[][] v = { { x, l[0], z }, { x, l[1], z + 1 }, { x + 1, l[2], z + 1 }, { x + 1, l[3], z } };
                if (level(l, top)) out.quad(Direction.UP, v, END, 1); else cut(out, Direction.UP, v, rim, deep);
            }
            if (!solid && high) {
                float[][] v = { { x, h[0], z }, { x + 1, h[3], z }, { x + 1, h[2], z + 1 }, { x, h[1], z + 1 } };
                if (level(h, bottom)) out.quad(Direction.DOWN, v, END, 1); else cut(out, Direction.DOWN, v, rim, deep);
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
                        if (lo != null) wall(out, d, ax, az, bx, bz, y0, y0, l[ka], l[kb], kind, dim);
                        if (hi != null) wall(out, d, ax, az, bx, bz, h[ka], h[kb], y1, y1, kind, dim);
                    }
                    continue;
                }
                if (!whole) continue;
                boolean next = Notch.whole(any, nx, nz);
                if (joined) {                                              // дно зарубки
                    if (!next) wall(out, d, ax, az, bx, bz, in(h(lo, ax, az), y0, y1), in(h(lo, bx, bz), y0, y1), in(h(hi, ax, az), y0, y1), in(h(hi, bx, bz), y0, y1), CUT, wallShade(d) * deep);
                    continue;
                }
                float n = torn(at, nx, nz, lo != null);
                if (lo != null) wall(out, d, ax, az, bx, bz, in(next ? n : h(lo, ax, az), y0, top), in(next ? n : h(lo, bx, bz), y0, top), tl, tl, CUT, wallShade(d) * deep);
                else wall(out, d, ax, az, bx, bz, th, th, in(next ? n : h(hi, ax, az), bottom, y1), in(next ? n : h(hi, bx, bz), bottom, y1), CUT, wallShade(d) * deep);
            }
        }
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
    private static float torn(int at, int x, int z, boolean stump) {
        float n = Notch.noise(x, z, 3);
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
