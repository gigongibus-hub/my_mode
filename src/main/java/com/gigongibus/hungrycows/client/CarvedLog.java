package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.fell.Notch;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.List;

/**
 * Вирубана сокирою колода (Fij, 25.12) — грані в пікселях за формою `fell/Notch.profile` (висоти в кутах клітинок). Спільне для
 * зарубок, пня, стовбура, що падає, і шматків. Fij (26.12, «дивний баг, якщо сильно розрубати» — крізь дерево було видно): для кожної клітинки
 * 16×16 рахуємо, де по висоті ЛИШИЛОСЬ дерево після всіх зарубок разом, і закриваємо кожну відкриту грань — дірок не буває, хоч скільки рубай.
 */
public final class CarvedLog {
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

    public record Quad(Direction d, float[][] v, int kind, float dim) {}

    /** Зарубка: верх нижньої частини (null — її немає), низ верхньої (null — немає), висота. Обидві — стовбур не розділений */
    public record Sec(float[] lo, float[] hi, int at) {
        boolean whole(int x, int z) { return Notch.whole(lo != null ? lo : hi, x, z); }
    }

    public static final int[] ALL = { 0, 0, 0, 16, 16, 16 };
    private static final float FAR = 99;

    /** Пусте чи ціле місце в клітинці: висоти низу й верху в кутах 00, 01 (z + 1), 11, 10; rim… — чи край це кори */
    private record Span(float[] a, float[] b) {}

    static void draw(List<Quad> all, Out out) {
        for (Quad q : all) out.quad(q.d, q.v, q.kind, q.dim);
    }

    /** Усі грані колоди: b — яка її частина є в шматку (x0, y0, z0, x1, y1, z1) */
    public static List<Quad> build(List<Sec> secs, int[] b) {
        List<Quad> out = new ArrayList<>();
        List<List<Span>> solid = new ArrayList<>(256);
        int[] seeds = new int[secs.size()];
        for (int i = 0; i < seeds.length; i++) seeds[i] = Notch.seed(secs.get(i).lo != null ? secs.get(i).lo : secs.get(i).hi);
        boolean bottom = true, top = true;                            // кінці рівні й повні — одна велика грань замість 256
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            boolean in = x >= b[0] && x < b[3] && z >= b[2] && z < b[5];
            List<Span> l = in ? left(voids(secs, seeds, x, z), b[1], b[4]) : List.of();
            solid.add(l);
            if (!in) continue;
            bottom &= !l.isEmpty() && level(l.get(0).a, b[1]);
            top &= !l.isEmpty() && level(l.get(l.size() - 1).b, b[4]);
        }
        if (bottom) out.add(new Quad(Direction.DOWN, flat(b[0], b[2], b[3], b[5], b[1], false), END, 1));
        if (top) out.add(new Quad(Direction.UP, flat(b[0], b[2], b[3], b[5], b[4], true), END, 1));
        for (int z = b[2]; z < b[5]; z++) for (int x = b[0]; x < b[3]; x++) {
            float deep = 1 - Math.min(DEEP_MAX, DEEP_SHADE * Math.min(Math.min(x, 15 - x), Math.min(z, 15 - z)));
            boolean edge = x == 0 || z == 0 || x == 15 || z == 15;
            for (Span s : solid.get(z * 16 + x)) {
                float[] l = s.a, h = s.b;
                float[][] up = { { x, h[0], z }, { x, h[1], z + 1 }, { x + 1, h[2], z + 1 }, { x + 1, h[3], z } };
                float[][] down = { { x, l[0], z }, { x + 1, l[3], z }, { x + 1, l[2], z + 1 }, { x, l[1], z + 1 } };
                if (level(h, b[4])) { if (!top) out.add(new Quad(Direction.UP, up, END, 1)); }
                else cut(out, Direction.UP, up, edge && !torn(secs, x, z, true), deep);
                if (level(l, b[1])) { if (!bottom) out.add(new Quad(Direction.DOWN, down, END, 1)); }
                else cut(out, Direction.DOWN, down, edge && !torn(secs, x, z, false), deep);
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    int nx = x + d.getStepX(), nz = z + d.getStepZ();
                    int ax = d == Direction.EAST ? x + 1 : x, az = d == Direction.SOUTH ? z + 1 : z;       // кут a — менший уздовж грані …
                    int bx = d == Direction.WEST ? x : x + 1, bz = d == Direction.NORTH ? z : z + 1;       // … b — більший
                    int ka = k(ax - x, az - z), kb = k(bx - x, bz - z);
                    if (nx < b[0] || nz < b[2] || nx >= b[3] || nz >= b[5]) {                              // зовні — кора; відрубано всередині колоди — свіже дерево
                        boolean bark = nx < 0 || nz < 0 || nx > 15 || nz > 15;
                        wall(out, d, ax, az, bx, bz, l[ka], l[kb], h[ka], h[kb], bark ? BARK : CUT, bark ? 1 : wallShade(d));
                    } else open(out, d, ax, az, bx, bz, l[ka], l[kb], h[ka], h[kb], solid.get(nz * 16 + nx), k(ax - nx, az - nz), k(bx - nx, bz - nz), wallShade(d) * deep);
                }
            }
        }
        return out;
    }

    /** Що вирубано в клітинці, знизу вгору */
    private static List<Span> voids(List<Sec> secs, int[] seeds, int x, int z) {
        List<Span> l = new ArrayList<>();
        for (int i = 0; i < seeds.length; i++) {
            Sec s = secs.get(i);
            boolean whole = s.whole(x, z);
            if (whole && s.lo != null && s.hi != null) continue;
            l.add(new Span(s.lo == null ? all(-FAR) : whole ? all(torn(s.at, x, z, true, seeds[i])) : corners(s.lo, x, z),
                    s.hi == null ? all(FAR) : whole ? all(torn(s.at, x, z, false, seeds[i])) : corners(s.hi, x, z)));
        }
        if (l.size() < 2) return l;
        l.sort(java.util.Comparator.comparingDouble(v -> mean(v.a)));
        List<Span> out = new ArrayList<>();
        Span now = l.get(0);
        for (int i = 1; i < l.size(); i++) {
            Span n = l.get(i);
            if (mean(n.a) - mean(now.b) >= THIN) { out.add(now); now = n; continue; }
            float[] a = new float[4], b = new float[4];
            for (int k = 0; k < 4; k++) { a[k] = Math.min(now.a[k], n.a[k]); b[k] = Math.max(now.b[k], n.b[k]); }
            now = new Span(a, b);
        }
        out.add(now);
        return out;
    }

    /**
     * Дерево, що лишилось, у межах y0 … y1. Клин може переходити в сусідню колоду: клітинку на стику малює та колода, у якій більша її
     * частина, без обрізання по краю — стику не видно.
     */
    private static List<Span> left(List<Span> voids, int y0, int y1) {
        List<Span> out = new ArrayList<>(2);
        float[] from = all(y0);
        for (Span v : voids) {
            if (mean(v.a) >= y1) break;
            if (mean(v.b) <= y0) continue;
            if (mean(v.a) > y0) add(out, from, v.a, y0, y1);
            if (mean(v.b) >= y1) return out;
            from = v.b;
        }
        add(out, from, all(y1), y0, y1);
        return out;
    }

    private static void add(List<Span> out, float[] a, float[] b, int y0, int y1) {
        float[] l = new float[4], h = new float[4];
        for (int k = 0; k < 4; k++) {
            l[k] = y0 > 0 ? Math.max(y0, a[k]) : a[k];                // відрубано рівно (не край клітинки) — не далі зрізу
            h[k] = y1 < 16 ? Math.min(y1, b[k]) : b[k];
            if (h[k] < l[k]) { if (l[k] == y0) l[k] = h[k]; else h[k] = l[k]; }
        }
        if (mean(h) - mean(l) > 0.01F) out.add(new Span(l, h));
    }

    /**
     * Бік цілого місця (la…ha, lb…hb у двох кутах), якого не закриває сусідня клітинка. Де межі перетинаються, малюємо з запасом — зайве ховається
     * в сусідньому дереві.
     */
    private static void open(List<Quad> out, Direction d, int ax, int az, int bx, int bz, float la, float lb, float ha, float hb, List<Span> next, int ka, int kb, float dim) {
        for (Span n : next) {
            float na = n.a[ka], nb = n.a[kb], ma = n.b[ka], mb = n.b[kb];
            if (ma <= la && mb <= lb) continue;
            if (na >= ha && nb >= hb) break;
            boolean under = na <= ha && nb <= hb;                     // низ сусіднього нижче нашого верху в обох кутах
            wall(out, d, ax, az, bx, bz, la, lb, under ? na : Math.max(na, ha), under ? nb : Math.max(nb, hb), ha, hb, dim);
            if (ma >= la && mb >= lb) { la = ma; lb = mb; }
            if (la >= ha && lb >= hb) return;
        }
        wall(out, d, ax, az, bx, bz, la, lb, ha, hb, CUT, dim);
    }

    private static void wall(List<Quad> out, Direction d, int ax, int az, int bx, int bz, float a0, float b0, float a1, float b1, float maxA, float maxB, float dim) {
        wall(out, d, ax, az, bx, bz, a0, b0, Math.min(a1, maxA), Math.min(b1, maxB), CUT, dim);
    }

    /** Прямовисна грань між двома кутами (a, b) з різними висотами */
    private static void wall(List<Quad> out, Direction d, int ax, int az, int bx, int bz, float a0, float b0, float a1, float b1, int kind, float dim) {
        if (a1 - a0 < 1e-3 && b1 - b0 < 1e-3) return;
        a1 = Math.max(a0, a1);
        b1 = Math.max(b0, b1);
        float[] la = { ax, a0, az }, ua = { ax, a1, az }, lb = { bx, b0, bz }, ub = { bx, b1, bz };
        out.add(new Quad(d, d == Direction.NORTH || d == Direction.EAST ? new float[][]{ la, ua, ub, lb } : new float[][]{ la, lb, ub, ua }, kind, dim));
    }

    private static int k(int dx, int dz) { return dx == 0 ? dz : dz == 0 ? 3 : 2; }

    private static float[] all(float y) { return new float[]{ y, y, y, y }; }

    private static float mean(float[] c) { return (c[0] + c[1] + c[2] + c[3]) / 4; }

    private static float[] corners(float[] p, int x, int z) { return new float[]{ p[z * 17 + x], p[z * 17 + 17 + x], p[z * 17 + 18 + x], p[z * 17 + 1 + x] }; }

    private static boolean level(float[] c, float y) {
        for (float v : c) if (Math.abs(v - y) > 1e-3) return false;
        return true;
    }

    private static float[][] flat(int x0, int z0, int x1, int z1, float y, boolean up) {
        return up ? new float[][]{ { x0, y, z0 }, { x0, y, z1 }, { x1, y, z1 }, { x1, y, z0 } } : new float[][]{ { x0, y, z0 }, { x1, y, z0 }, { x1, y, z1 }, { x0, y, z1 } };
    }

    /** Чи цей край — порвані волокна (стовбур тут розділився), а не зріз кори сокирою */
    private static boolean torn(List<Sec> secs, int x, int z, boolean up) {
        for (Sec s : secs) if ((up ? s.hi : s.lo) == null && s.whole(x, z)) return true;
        return false;
    }

    /** Порвані волокна: на пні стирчать угору, на стовбурі — донизу */
    private static float torn(int at, int x, int z, boolean stump, int seed) {
        float n = Notch.noise(x, z, 3 + seed);
        return stump ? at + Notch.SPLINTERS * n * n : at - Notch.SPLINTERS * (1 - n) * (1 - n) * 0.6F;
    }

    private static float wallShade(Direction d) { return 1 - FLOOR - (d.getAxis() == Direction.Axis.X ? SIDE : 0); }

    /** Навскісна грань: світлість — за справжнім нахилом */
    private static void cut(List<Quad> out, Direction d, float[][] v, boolean rim, float deep) {
        float ax = v[2][0] - v[0][0], ay = v[2][1] - v[0][1], az = v[2][2] - v[0][2], bx = v[3][0] - v[1][0], by = v[3][1] - v[1][1], bz = v[3][2] - v[1][2];
        float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx, l = Math.max(1e-6F, (float) Math.sqrt(nx * nx + ny * ny + nz * nz));
        float shade = 1 - FLOOR + (d == Direction.UP ? FLOOR : -FLOOR) * Math.abs(ny) / l - SIDE * Math.abs(nx) / l;
        out.add(new Quad(d, v, rim ? BARK : CUT, rim ? RIM * shade : shade * deep));
    }

    /** Місце на текстурі для точки грані (пікс.): бік — висота вздовж V, верх і низ — як лежить; трохи за краєм клітинки — край картинки */
    static float u(Direction d, float[] v) { return in(d.getAxis() == Direction.Axis.X ? v[2] : v[0]); }

    static float v(Direction d, float[] v) { return in(d.getAxis() == Direction.Axis.Y ? v[2] : 16 - v[1]); }

    private static float in(float v) { return Math.max(0, Math.min(16, v)); }
}
