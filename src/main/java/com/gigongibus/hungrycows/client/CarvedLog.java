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

    /**
     * Нижня частина (lo != null) і/або верхня (hi != null). joined — стовбур ще стоїть: ціле дерево від низу до верху; інакше ціле
     * дерево порвалось на висоті at — стирчать волокна.
     */
    static void draw(float[] lo, float[] hi, boolean joined, int at, Out out) {
        if (lo != null) out.quad(Direction.DOWN, new float[][]{ { 0, 0, 0 }, { 16, 0, 0 }, { 16, 0, 16 }, { 0, 0, 16 } }, END, 1);
        if (hi != null) out.quad(Direction.UP, new float[][]{ { 0, 16, 0 }, { 0, 16, 16 }, { 16, 16, 16 }, { 16, 16, 0 } }, END, 1);
        float[] any = lo != null ? lo : hi;
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            boolean whole = Notch.whole(any, x, z);
            float deep = 1 - Math.min(DEEP_MAX, DEEP_SHADE * Math.min(Math.min(x, 15 - x), Math.min(z, 15 - z)));
            if (!whole) {
                boolean rim = x == 0 || z == 0 || x == 15 || z == 15;
                if (lo != null) cut(out, Direction.UP, new float[][]{ c(lo, x, z), c(lo, x, z + 1), c(lo, x + 1, z + 1), c(lo, x + 1, z) }, rim, deep);
                if (hi != null) cut(out, Direction.DOWN, new float[][]{ c(hi, x, z), c(hi, x + 1, z), c(hi, x + 1, z + 1), c(hi, x, z + 1) }, rim, deep);
            } else if (!joined) {
                float t = torn(at, x, z, lo != null);
                float[][] v = { { x, t, z }, { x, t, z + 1 }, { x + 1, t, z + 1 }, { x + 1, t, z } };
                if (lo == null) { float[] s = v[1]; v[1] = v[3]; v[3] = s; }
                cut(out, lo != null ? Direction.UP : Direction.DOWN, v, false, deep);
            }
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int nx = x + d.getStepX(), nz = z + d.getStepZ();
                int ax = d == Direction.EAST ? x + 1 : x, az = d == Direction.SOUTH ? z + 1 : z;       // кут a — менший уздовж грані …
                int bx = d == Direction.WEST ? x : x + 1, bz = d == Direction.NORTH ? z : z + 1;       // … b — більший
                if (nx < 0 || nz < 0 || nx > 15 || nz > 15) {              // зовні — кора
                    if (joined && whole) wall(out, d, ax, az, bx, bz, 0, 0, 16, 16, BARK, 1);
                    else {
                        float t = torn(at, x, z, lo != null);
                        if (lo != null) wall(out, d, ax, az, bx, bz, 0, 0, whole ? t : h(lo, ax, az), whole ? t : h(lo, bx, bz), BARK, 1);
                        if (hi != null) wall(out, d, ax, az, bx, bz, whole ? t : h(hi, ax, az), whole ? t : h(hi, bx, bz), 16, 16, BARK, 1);
                    }
                    continue;
                }
                if (!whole) continue;
                boolean next = Notch.whole(any, nx, nz);
                if (joined) {                                              // дно зарубки
                    if (!next) wall(out, d, ax, az, bx, bz, h(lo, ax, az), h(lo, bx, bz), h(hi, ax, az), h(hi, bx, bz), CUT, wallShade(d) * deep);
                    continue;
                }
                float t = torn(at, x, z, lo != null), n = torn(at, nx, nz, lo != null);
                if (lo != null) wall(out, d, ax, az, bx, bz, next ? n : h(lo, ax, az), next ? n : h(lo, bx, bz), t, t, CUT, wallShade(d) * deep);
                else wall(out, d, ax, az, bx, bz, t, t, next ? n : h(hi, ax, az), next ? n : h(hi, bx, bz), CUT, wallShade(d) * deep);
            }
        }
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
