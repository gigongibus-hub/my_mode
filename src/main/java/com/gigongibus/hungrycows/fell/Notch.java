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
    public static final float CHIP = 15;             // повний удар залізною сокирою вибирає стільки клітинок із 256 (дуб — близько 15 ударів)
    public static final float CHIP_WEAK = 0.15F;     // ледь замахнувся — лише 15% від повного удару
    public static final float ROUND = 8;             // наскільки зарубка широка: клітинка на s пікс. убік «глибша» на s²/8
    public static final float FREE_DEPTH = 5;        // до 5 пікс. углиб сокира йде вільно …
    public static final float JAM = 0.13F;           // … далі в вузькій зарубці застрягає: кожен піксель — на 13% довше (обійти — швидше)
    public static final float OPEN_BASE = 0.6F;      // клин: на дні розкритий на стільки пікс. …
    public static final float OPEN_UP = 0.6F, OPEN_DOWN = 0.35F;       // … і на стільки більше за кожен піксель до кори (вгору / вниз)
    public static final float MAX_UP = 5, MAX_DOWN = 3;                // але не більше
    public static final float ROUGH = 0.9F;          // нерівні сліди сокири (пікс.)
    public static final float SPLINTERS = 2F;        // на пні стирчать волокна, що порвались (до 2 пікс.)

    private final long[] cut = new long[4];
    private int removed;

    public boolean isCut(int x, int z) {
        int i = z * N + x;
        return (cut[i >> 6] >>> (i & 63) & 1) != 0;
    }

    private void set(int x, int z) {
        if (isCut(x, z)) return;
        int i = z * N + x;
        cut[i >> 6] |= 1L << (i & 63);
        removed++;
    }

    public int removed() { return removed; }

    public long[] data() { return cut.clone(); }

    public void load(long[] d) {
        removed = 0;
        for (int i = 0; i < 4; i++) {
            cut[i] = i < d.length ? d[i] : 0;
            removed += Long.bitCount(cut[i]);
        }
    }

    /** Рівний зріз з одного боку на px пікселів (команда; старі збереження, де зарубка була щілиною з одного боку) */
    public void slab(Direction side, float px) {
        for (int z = 0; z < N; z++) for (int x = 0; x < N; x++) {
            int d = switch (side) { case NORTH -> z; case SOUTH -> 15 - z; case WEST -> x; default -> 15 - x; };
            if (d < px) set(x, z);
        }
    }

    /**
     * Удар: (px, pz) — звідки летить сокира, (dx, dz) — куди (усе в пікселях перерізу, лише горизонтально); force — скільки клітинок
     * вибрав би удар по цілій корі. Повертає середину вирубаного (для трісок) або null, коли рубати вже нічого.
     */
    public Vec2 strike(double px, double pz, double dx, double dz, float force, net.minecraft.util.RandomSource rnd) {
        double l = Math.sqrt(dx * dx + dz * dz);
        double[] in = l < 1e-6 ? null : enter(px, pz, dx / l, dz / l);
        if (in == null) {                                        // дивився трохи повз — у середину стовбура
            dx = 8 - px;
            dz = 8 - pz;
            l = Math.max(1e-6, Math.sqrt(dx * dx + dz * dz));
            in = enter(px, pz, dx / l, dz / l);
            if (in == null) in = new double[]{ 8, 0 };
        }
        dx /= l;
        dz /= l;
        float[] cost = new float[N * N];
        float first = Float.MAX_VALUE;
        for (int i = 0; i < cost.length; i++) {
            if (isCut(i % N, i / N)) { cost[i] = Float.MAX_VALUE; continue; }
            double x = i % N + 0.5 - in[0], z = i / N + 0.5 - in[1], t = x * dx + z * dz, s = x * dz - z * dx;
            cost[i] = (float) (t + s * s / ROUND) + rnd.nextFloat() * 0.8F;
            first = Math.min(first, cost[i]);
        }
        if (first == Float.MAX_VALUE) return null;
        int n = Math.max(1, Math.round(force / (1 + JAM * Math.max(0, first - FREE_DEPTH))));
        float mx = 0, mz = 0;
        int got = 0;
        for (; got < n; got++) {
            int best = -1;
            for (int i = 0; i < cost.length; i++) if (cost[i] < Float.MAX_VALUE && (best < 0 || cost[i] < cost[best])) best = i;
            if (best < 0) break;
            cost[best] = Float.MAX_VALUE;
            set(best % N, best / N);
            mx += best % N + 0.5F;
            mz += best / N + 0.5F;
        }
        return got == 0 ? null : new Vec2(mx / got, mz / got);
    }

    /** Де промінь входить у квадрат стовбура; null — повз */
    private static double[] enter(double px, double pz, double dx, double dz) {
        double t0 = 0, t1 = 1e9;
        for (int a = 0; a < 2; a++) {
            double p = a == 0 ? px : pz, d = a == 0 ? dx : dz;
            if (Math.abs(d) < 1e-9) { if (p < 0 || p > N) return null; continue; }
            double u = -p / d, v = (N - p) / d;
            t0 = Math.max(t0, Math.min(u, v));
            t1 = Math.min(t1, Math.max(u, v));
        }
        return t0 > t1 ? null : new double[]{ px + dx * t0, pz + dz * t0 };
    }

    /**
     * Висота дерева в кожній клітинці (пікс. від низу колоди): [0] — верх нижньої частини, [1] — низ верхньої; ціле дерево — обидві = at.
     */
    public float[][] profile(int at) {
        float[] lo = new float[N * N], hi = new float[N * N];
        for (int i = 0; i < lo.length; i++) {
            int x = i % N, z = i / N;
            if (!isCut(x, z)) { lo[i] = hi[i] = at; continue; }
            float d2 = 24 * 24;
            for (int k = 0; k < lo.length; k++) if (!isCut(k % N, k / N)) {
                int ex = k % N - x, ez = k / N - z;
                d2 = Math.min(d2, ex * ex + ez * ez);
            }
            float d = (float) Math.sqrt(d2) - 1;
            hi[i] = at + Math.min(Math.min(MAX_UP, 15 - at), OPEN_BASE + OPEN_UP * d) - ROUGH * noise(x / 2, z / 2, 1) * 0.5F;
            lo[i] = at - Math.min(Math.min(MAX_DOWN, at - 1), OPEN_BASE + OPEN_DOWN * d) + ROUGH * noise(x / 2, z / 2, 2) * 0.5F;
        }
        return new float[][]{ lo, hi };
    }

    /** Стале «випадкове» число 0…1 для клітинки (сліди сокири не міняються від удару до удару) */
    public static float noise(int x, int z, int salt) {
        int h = x * 374761393 + z * 668265263 + salt * 1274126177;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 1023) / 1023F;
    }
}
