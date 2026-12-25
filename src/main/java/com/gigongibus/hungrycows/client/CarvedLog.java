package com.gigongibus.hungrycows.client;

import net.minecraft.core.Direction;

/**
 * Вирубана сокирою колода (Fij, 25.12) — грані в пікселях за висотами кожної з 16×16 клітинок (`fell/Notch.profile`): нижня частина
 * до висоти lo, верхня від висоти hi; ціле дерево — lo == hi. Спільне для зарубки, пня і стовбура, що падає.
 */
final class CarvedLog {
    private CarvedLog() {
    }

    static final int BARK = 0, CUT = 1, END = 2;      // кора, свіже вирубане дерево, торець з кільцями
    static final float DEEP_SHADE = 0.035F;           // що глибше в зарубці, то темніше: −3,5% за піксель від кори …
    static final float DEEP_MAX = 0.2F;               // … до −20%

    interface Out {
        /** dim — затінення в глибині зарубки (1 — без нього) */
        void quad(Direction d, float[][] v, int kind, float dim);
    }

    /** Нижня частина (lo != null) і/або верхня (hi != null); solid(i) — клітинка ціла, межі між частинами не видно */
    static void draw(float[] lo, float[] hi, boolean joined, Out out) {
        if (lo != null) quad(out, Direction.DOWN, 0, 0, 0, 16, 0, 16, END, 1);
        if (hi != null) quad(out, Direction.UP, 0, 16, 0, 16, 16, 16, END, 1);
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int i = z * 16 + x;
            boolean whole = joined && lo[i] == hi[i];
            float dim = 1 - Math.min(DEEP_MAX, DEEP_SHADE * Math.min(Math.min(x, 15 - x), Math.min(z, 15 - z)));
            if (!whole && lo != null) quad(out, Direction.UP, x, lo[i], z, x + 1, lo[i], z + 1, CUT, dim);
            if (!whole && hi != null) quad(out, Direction.DOWN, x, hi[i], z, x + 1, hi[i], z + 1, CUT, dim);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int nx = x + d.getStepX(), nz = z + d.getStepZ();
                if (nx < 0 || nz < 0 || nx > 15 || nz > 15) continue;
                int n = nz * 16 + nx;
                if (lo != null && lo[i] > lo[n]) side(out, d, x, z, 1, lo[n], lo[i], CUT, dim);
                if (hi != null && hi[i] < hi[n]) side(out, d, x, z, 1, hi[i], hi[n], CUT, dim);
            }
        }
        // кора: сусідні стовпчики однакової висоти — однією гранню
        for (Direction d : Direction.Plane.HORIZONTAL) {
            boolean alongX = d.getAxis() == Direction.Axis.Z;
            int edge = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 15 : 0;
            for (int k = 0; k < 16; ) {
                int i = alongX ? edge * 16 + k : k * 16 + edge, len = 1;
                for (; k + len < 16; len++) {
                    int j = alongX ? edge * 16 + k + len : (k + len) * 16 + edge;
                    if (lo != null && lo[j] != lo[i] || hi != null && hi[j] != hi[i]) break;
                }
                int x = alongX ? k : edge, z = alongX ? edge : k;
                if (joined && lo[i] == hi[i]) side(out, d, x, z, len, 0, 16, BARK, 1);
                else {
                    if (lo != null) side(out, d, x, z, len, 0, lo[i], BARK, 1);
                    if (hi != null) side(out, d, x, z, len, hi[i], 16, BARK, 1);
                }
                k += len;
            }
        }
    }

    private static void side(Out out, Direction d, int x, int z, int len, float y0, float y1, int kind, float dim) {
        if (y1 - y0 < 1e-3) return;
        boolean alongX = d.getAxis() == Direction.Axis.Z;
        quad(out, d, x, y0, z, x + (alongX ? len : 1), y1, z + (alongX ? 1 : len), kind, dim);
    }

    private static void quad(Out out, Direction d, float x0, float y0, float z0, float x1, float y1, float z1, int kind, float dim) {
        out.quad(d, switch (d) {
            case DOWN -> new float[][]{ { x0, y0, z0 }, { x1, y0, z0 }, { x1, y0, z1 }, { x0, y0, z1 } };
            case UP -> new float[][]{ { x0, y1, z0 }, { x0, y1, z1 }, { x1, y1, z1 }, { x1, y1, z0 } };
            case NORTH -> new float[][]{ { x0, y0, z0 }, { x0, y1, z0 }, { x1, y1, z0 }, { x1, y0, z0 } };
            case SOUTH -> new float[][]{ { x0, y0, z1 }, { x1, y0, z1 }, { x1, y1, z1 }, { x0, y1, z1 } };
            case WEST -> new float[][]{ { x0, y0, z0 }, { x0, y0, z1 }, { x0, y1, z1 }, { x0, y1, z0 } };
            default -> new float[][]{ { x1, y0, z0 }, { x1, y1, z0 }, { x1, y1, z1 }, { x1, y0, z1 } };
        }, kind, dim);
    }

    /** Місце на текстурі для точки грані (пікс.): бік — висота вздовж V, верх і низ — як лежить */
    static float u(Direction d, float[] v) { return d.getAxis() == Direction.Axis.X ? v[2] : v[0]; }

    static float v(Direction d, float[] v) { return d.getAxis() == Direction.Axis.Y ? v[2] : 16 - v[1]; }
}
