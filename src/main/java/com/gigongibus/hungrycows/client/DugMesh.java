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

    public static float LAP = 0.015F;            // прямокутники на волосинку більші — щоб на стиках не блимали точки

    public static final float HIDE = 0.05F;      // на стільки (пікс.) коротший бік, схований між двома частинами дерева

    /** v — кути від нижнього кута шматка; inner — стінка чи дно вирізаного, а не зовнішній бік */
    public record Quad(Direction d, float[][] v, boolean inner, Direction other) {       // other — навскісна грань: другий бік, куди вона дивиться
        /** Затінення: навскісна — посередині між двома боками */
        float shade(boolean own) { return other == null ? DugMesh.shade(d, own) : (DugMesh.shade(d, own) + DugMesh.shade(other, own)) / 2; }

        /** hide — бік між двома частинами одного дерева: край ледь коротший за шматок, інакше крізь кору світилась би тонка риска */
        float[][] on(WoodPiece w, boolean hide) {
            float[][] o = new float[4][];
            int[] s = { w.sx, w.sy, w.sz }, at = { w.x, w.y, w.z };
            for (int i = 0; i < 4; i++) {
                o[i] = v[i].clone();
                for (int a = 0; a < 3; a++) {
                    if (hide && a != d.getAxis().ordinal()) o[i][a] = Math.max(HIDE, Math.min(s[a] - HIDE, o[i][a]));
                    o[i][a] += at[a];
                }
            }
            return o;
        }
    }

    /** own — світло ще не затінює за напрямком грані */
    static float shade(Direction d, boolean own) {
        return !own ? 1 : switch (d) { case UP -> UP; case DOWN -> DOWN; case EAST, WEST -> SIDE_X; default -> SIDE_Z; };
    }

    @SuppressWarnings("unchecked")
    public static List<Quad> of(WoodPiece w) {
        if (w.dug.mesh != null && w.dug.meshFor == w.dug) return (List<Quad>) w.dug.mesh;
        List<Quad> out = new ArrayList<>();
        int[] s = { w.sx, w.sy, w.sz }, c = new int[3];
        for (Direction d : Direction.values()) {
            int n = d.getAxis().ordinal(), u = n == 0 ? 1 : 0, v = n == 2 ? 1 : 2;
            boolean plus = d.getAxisDirection() == Direction.AxisDirection.POSITIVE;
            for (int k = 0; k < s[n]; k++) {
                boolean[] f = new boolean[s[u] * s[v]], all;
                c[n] = k;
                for (c[v] = 0; c[v] < s[v]; c[v]++) for (c[u] = 0; c[u] < s[u]; c[u]++)
                    f[c[v] * s[u] + c[u]] = w.wood(c[0], c[1], c[2]) && w.slant(c[0], c[1], c[2]) == 0 && w.open(c[0], c[1], c[2], d);
                all = f.clone();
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
                    out.add(new Quad(d, corners(d, n, u, v, at, i - lap(all, s[u], s[v], i - 1, j, 1, b, inner), j - lap(all, s[u], s[v], i, j - 1, a, 1, inner),
                            i + a + lap(all, s[u], s[v], i + a, j, 1, b, inner), j + b + lap(all, s[u], s[v], i, j + b, a, 1, inner)), inner, null));
                }
            }
        }
        if (w.dug.slanted()) for (int y = 0; y < w.sy; y++) for (int z = 0; z < w.sz; z++) for (int x = 0; x < w.sx; x++) {
            int m = w.slant(x, y, z), fx = x, fy = y, fz = z;
            if (m == 0 || !w.wood(x, y, z)) continue;
            for (Quad q : half(x, y, z, m, d -> w.open(fx, fy, fz, d))) {
                int n = q.d.getAxis().ordinal(), at = n == 0 ? x : n == 1 ? y : z;
                boolean edge = q.other == null && (q.d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? at == s[n] - 1 : at == 0);
                out.add(edge ? new Quad(q.d, q.v, false, null) : q);
            }
        }
        w.dug.mesh = out;
        w.dug.meshFor = w.dug;
        return out;
    }

    /** На скільки збільшити край зовнішньої грані: смужка за ним (від i, j, розміром a × b) — теж дерево чи вже за шматком. У вирізане не заходить: на стику колод там світились темні цятки торця */
    private static float lap(boolean[] f, int su, int sv, int i, int j, int a, int b, boolean inner) {
        if (!inner) for (int y = j; y < j + b; y++) for (int x = i; x < i + a; x++) if (x >= 0 && y >= 0 && x < su && y < sv && !f[y * su + x]) return 0;
        return LAP;
    }

    /** Грані половинки пікселя (x, y, z), зрізаної з боків mask: навскісна, дві рівні й трикутні торці — ті, що open */
    static List<Quad> half(int x, int y, int z, int mask, java.util.function.Predicate<Direction> open) {
        Direction a = null, b = null;
        for (Direction d : Direction.values()) if ((mask >> d.get3DDataValue() & 1) != 0) { if (a == null) a = d; else b = d; }
        int i = a.getAxis().ordinal(), j = b.getAxis().ordinal(), k = 3 - i - j;
        int ia = a.getAxisDirection().getStep() > 0 ? 1 : 0, jb = b.getAxisDirection().getStep() > 0 ? 1 : 0;
        float[] at = { x, y, z };
        float[][][] p = new float[2][3][];           // на кожному кінці осі k: край a, край b, цілий кут
        for (int e = 0; e < 2; e++) for (int c = 0; c < 3; c++) {
            float[] v = at.clone();
            v[k] += e;
            v[i] += c == 0 ? ia : 1 - ia;
            v[j] += c == 1 ? jb : 1 - jb;
            p[e][c] = v;
        }
        List<Quad> out = new ArrayList<>();
        float[][] s = { p[0][0].clone(), p[1][0].clone(), p[1][1].clone(), p[0][1].clone() };
        s[0][k] -= LAP; s[3][k] -= LAP; s[1][k] += LAP; s[2][k] += LAP;
        out.add(new Quad(a, facing(s, a), true, b));
        for (Direction d : new Direction[]{ a.getOpposite(), b.getOpposite() }) if (open.test(d)) {
            int n = d.getAxis().ordinal();
            float[] lo = at.clone(), hi = { x + 1, y + 1, z + 1 };
            if (d.getAxisDirection().getStep() > 0) lo[n] = hi[n]; else hi[n] = lo[n];
            out.add(new Quad(d, corners(d, lo, hi), true, null));
        }
        for (int e = 0; e < 2; e++) {
            Direction d = Direction.fromAxisAndDirection(Direction.Axis.values()[k], e == 1 ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE);
            if (open.test(d)) out.add(new Quad(d, facing(new float[][]{ p[e][0], p[e][1], p[e][2], p[e][2] }, d), true, null));
        }
        return out;
    }

    /** Кути в тому порядку, щоб грань дивилась у бік d */
    private static float[][] facing(float[][] v, Direction d) {
        float ax = v[2][0] - v[0][0], ay = v[2][1] - v[0][1], az = v[2][2] - v[0][2], bx = v[3][0] - v[1][0], by = v[3][1] - v[1][1], bz = v[3][2] - v[1][2];
        float to = (ay * bz - az * by) * d.getStepX() + (az * bx - ax * bz) * d.getStepY() + (ax * by - ay * bx) * d.getStepZ();
        return to > 0 ? v : new float[][]{ v[3], v[2], v[1], v[0] };
    }

    /** Чотири кути грані d бруска lo…hi, проти годинникової стрілки, якщо дивитись ззовні. Тут, а не в `WoodPileRenderer`: форму снігу рахує й сервер, а класів малювання гри там немає */
    static float[][] corners(Direction d, float[] lo, float[] hi) {
        float x0 = lo[0], y0 = lo[1], z0 = lo[2], x1 = hi[0], y1 = hi[1], z1 = hi[2];
        return switch (d) {
            case DOWN -> new float[][]{ { x0, y0, z0 }, { x1, y0, z0 }, { x1, y0, z1 }, { x0, y0, z1 } };
            case UP -> new float[][]{ { x0, y1, z0 }, { x0, y1, z1 }, { x1, y1, z1 }, { x1, y1, z0 } };
            case NORTH -> new float[][]{ { x0, y0, z0 }, { x0, y1, z0 }, { x1, y1, z0 }, { x1, y0, z0 } };
            case SOUTH -> new float[][]{ { x0, y0, z1 }, { x1, y0, z1 }, { x1, y1, z1 }, { x0, y1, z1 } };
            case WEST -> new float[][]{ { x0, y0, z0 }, { x0, y0, z1 }, { x0, y1, z1 }, { x0, y1, z0 } };
            default -> new float[][]{ { x1, y0, z0 }, { x1, y1, z0 }, { x1, y1, z1 }, { x1, y0, z1 } };
        };
    }

    private static float[][] corners(Direction d, int n, int u, int v, float at, float u0, float v0, float u1, float v1) {
        float[] lo = new float[3], hi = new float[3];
        lo[n] = hi[n] = at;
        lo[u] = u0; hi[u] = u1; lo[v] = v0; hi[v] = v1;
        return corners(d, lo, hi);
    }
}
