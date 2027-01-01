package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.chop.WoodPiece;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.List;

/** Грані шматка, на якому вирізано зубилом (без зрубу сокирою): сусідні однакові пікселі — одним прямокутником. Рахується раз і пам'ятається на вирізаному */
public final class DugMesh {
    private DugMesh() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    static final float DOWN = 0.62F, UP = 1F, SIDE_X = 0.72F, SIDE_Z = 0.82F;    // затінення стінок вирізаного — інакше заглибини не видно

    static final float LAP = 0.015F;             // прямокутники на волосинку більші — щоб на стиках не блимали точки

    /** v — кути від нижнього кута шматка; inner — стінка чи дно вирізаного, а не зовнішній бік */
    public record Quad(Direction d, float[][] v, boolean inner) {
        float[][] on(WoodPiece w) {
            float[][] o = new float[4][];
            for (int i = 0; i < 4; i++) o[i] = new float[]{ v[i][0] + w.x, v[i][1] + w.y, v[i][2] + w.z };
            return o;
        }
    }

    /** own — світло ще не затінює за напрямком грані */
    static float shade(Direction d, boolean own) {
        return !own ? 1 : switch (d) { case UP -> UP; case DOWN -> DOWN; case EAST, WEST -> SIDE_X; default -> SIDE_Z; };
    }

    @SuppressWarnings("unchecked")
    static List<Quad> of(WoodPiece w) {
        if (w.dug.mesh != null && w.dug.meshFor == w.dug) return (List<Quad>) w.dug.mesh;
        List<Quad> out = new ArrayList<>();
        int[] s = { w.sx, w.sy, w.sz }, c = new int[3];
        for (Direction d : Direction.values()) {
            int n = d.getAxis().ordinal(), u = n == 0 ? 1 : 0, v = n == 2 ? 1 : 2;
            boolean plus = d.getAxisDirection() == Direction.AxisDirection.POSITIVE;
            for (int k = 0; k < s[n]; k++) {
                boolean[] f = new boolean[s[u] * s[v]];
                c[n] = k;
                for (c[v] = 0; c[v] < s[v]; c[v]++) for (c[u] = 0; c[u] < s[u]; c[u]++)
                    f[c[v] * s[u] + c[u]] = w.wood(c[0], c[1], c[2]) && !w.wood(c[0] + d.getStepX(), c[1] + d.getStepY(), c[2] + d.getStepZ());
                boolean inner = plus ? k < s[n] - 1 : k > 0;
                float at = plus ? k + 1 : k;
                for (int j = 0; j < s[v]; j++) for (int i = 0; i < s[u]; i++) {
                    if (!f[j * s[u] + i]) continue;
                    int a = 1, b = 1;
                    while (i + a < s[u] && f[j * s[u] + i + a]) a++;
                    grow:
                    while (j + b < s[v]) {
                        for (int m = 0; m < a; m++) if (!f[(j + b) * s[u] + i + m]) break grow;
                        b++;
                    }
                    for (int y = 0; y < b; y++) for (int m = 0; m < a; m++) f[(j + y) * s[u] + i + m] = false;
                    out.add(new Quad(d, corners(d, n, u, v, at, i - LAP, j - LAP, i + a + LAP, j + b + LAP), inner));
                }
            }
        }
        w.dug.mesh = out;
        w.dug.meshFor = w.dug;
        return out;
    }

    private static float[][] corners(Direction d, int n, int u, int v, float at, float u0, float v0, float u1, float v1) {
        float[] lo = new float[3], hi = new float[3];
        lo[n] = hi[n] = at;
        lo[u] = u0; hi[u] = u1; lo[v] = v0; hi[v] = v1;
        return WoodPileRenderer.corners(d, lo, hi);
    }
}
