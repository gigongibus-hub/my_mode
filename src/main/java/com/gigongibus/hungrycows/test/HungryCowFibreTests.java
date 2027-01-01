package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.client.CarvedLog;
import com.gigongibus.hungrycows.client.HingeFibres;
import com.gigongibus.hungrycows.fell.Notch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;

/** Волокна в зрубі (Fij, 1.01: «щоб виглядало гарно, а не дивно, і з тестами») — чиста геометрія, без дерева у світі */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowFibreTests {
    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();
    private static final float AT = 8, HALF = 0.45F;

    private record Cut(float[] lo, float[] hi, HingeFibres f, int whole) {}

    /** Зруб: рубали зі сходу (падає на схід); around — по колу */
    private static Cut cut(int seed, boolean around) {
        RandomSource r = RandomSource.create(seed);
        Notch n = new Notch();
        for (int i = 0; n.depth() < 12 && i < 300; i++) {
            double a = around ? i * 2.4 : r.nextGaussian() * 0.35;
            n.strike(8 + Math.cos(a) * 40, 8 + Math.sin(a) * 40, -Math.cos(a), -Math.sin(a), 8, 0, false, r);
        }
        float[][] p = n.profile((int) AT, 6, 6, 1 + seed, false, 0, 0);
        int whole = 0;
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) if (Notch.whole(p[1], x, z)) whole++;
        return new Cut(p[0], p[1], HingeFibres.of(List.of(new HingeFibres.Log(-0.5F - HALF, -AT / 16, -0.5F, p[1])), 1, 0, seed), whole);
    }

    /** Падає на схід (+x) на стільки градусів */
    private static Quaternionf lean(float deg) { return new Quaternionf().rotateZ((float) -Math.toRadians(deg)); }

    /** Нахил за часом, як у грі: 2 с поволі до 9°, далі дедалі швидше */
    private static float tilt(float tick) { return tick < 40 ? 9 * (float) Math.pow(tick / 40, 2.2) : 9 + 0.5F * (tick - 40) + 0.045F * (tick - 40) * (tick - 40); }

    @GameTest(template = "platform", batch = "fibres", timeoutTicks = 100)
    public static void fibresTearLikeVideo(GameTestHelper h) throws Exception {
        StringBuilder log = new StringBuilder(), bad = new StringBuilder();
        Vector3f off = new Vector3f();
        for (int seed = 0; seed < 40; seed++) {
            boolean around = seed % 4 == 3;
            Cut c = cut(seed, around);
            HingeFibres f = c.f;
            if (f == null) { bad.append(seed).append(": волокон немає; "); continue; }
            // 1) скалки разом — рівно вся недорубана частина
            int cells = 0, all = f.slats.size();
            for (var k : f.slats) cells += k.cells();
            if (cells != c.whole) bad.append(seed).append(": клітинок ").append(cells).append(" з ").append(c.whole).append("; ");
            // 2) стоїть рівно — нічого не видно; ледь відкрилось — стінка без дірок і росте точно від пня до стовбура
            int[] n = new int[1];
            f.tick(lean(0), off, 0, true, true);
            f.draw(lean(0), off, 0, (v, d) -> n[0]++);
            if (n[0] > 0) bad.append(seed).append(": стоїть рівно, а видно ").append(n[0]).append("; ");
            if (!around) {
                int holes = holes(c, lean(2.5F), log);
                if (holes > 0) bad.append(seed).append(": дірок ").append(holes).append("; ");
            }
            // 3) рветься поступово: на 2° ціла, далі дедалі менше, до 60° — жодної; кадр за кадром нічого не стрибає
            float prev = 1, half = -1, first = -1, last = -1;
            int[] low = new int[1];
            List<float[][]> before = null;
            for (float t = 0; t < 90; t += 0.25F) {
                Quaternionf q = lean(tilt(t));
                int snapped = t == (int) t ? f.tick(q, off, t, tilt(t) < 70, false).size() : 0;
                float left = 0;
                for (var k : f.slats) if (k.whole()) left++;
                left /= all;
                if (left > prev + 1e-6) bad.append(seed).append(": зрослось; ");
                if (left < 1 && first < 0) first = tilt(t);
                if (left <= 0.5F && half < 0) half = tilt(t);
                if (left == 0 && last < 0) last = tilt(t);
                prev = left;
                List<float[][]> now = new ArrayList<>();
                f.draw(q, off, t, (v, d) -> {
                    now.add(v);
                    for (float[] p : v) for (float x : p) if (!Float.isFinite(x)) low[0]++;
                    for (float[] p : v) if (p[3] < -0.01F || p[3] > 16.01F || p[4] < -0.01F || p[4] > 16.01F) low[0]++;
                    if (d < 0.3F || d > 1.1F) low[0]++;
                });
                if (before != null && snapped == 0 && before.size() == now.size()) {
                    float jump = 0, moved = (tilt(t) - tilt(t - 0.25F)) / 57.3F * 1.3F;
                    for (int i = 0; i < now.size(); i++) for (int j = 0; j < 4; j++) {
                        float[] a = now.get(i)[j], b = before.get(i)[j];
                        jump = Math.max(jump, (float) Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2])));
                    }
                    if (jump > moved + 2.2F / 16) bad.append(seed).append(String.format(": на %.1f° стрибок %.1f пікс.; ", tilt(t), jump * 16));
                }
                before = now;
            }
            if (low[0] > 0) bad.append(seed).append(": хибних чисел ").append(low[0]).append("; ");
            if (last < 0) bad.append(seed).append(": не порвалось до кінця; ");
            if (!around && (first < 2 || first > 14 || half < 6 || half > 30)) bad.append(seed).append(String.format(": перша лусне на %.1f°, половина на %.1f°; ", first, half));
            // 4) зуби: більшість — на стовбурі, не довші за блок; гупнуло — обсипались усі
            int up = 0, down = 0;
            float longest = 0;
            for (var k : f.slats) {
                float a = f.low(k, 90) * 16, b = f.high(k, 90) * 16;
                longest = Math.max(longest, Math.max(a, b));
                if (b > a) up++; else down++;
            }
            if (longest > 12) bad.append(seed).append(": зуб ").append(longest).append(" пікс.; ");
            int[] fell = new int[1];
            f.hit = 90;
            boolean done = false;
            for (int t = 90; t < 260 && !done; t++) { f.tick(lean(88), off, t, false, false); done = f.crumble(t, (k, l) -> fell[0]++); }
            n[0] = 0;
            f.draw(lean(88), off, 260, (v, d) -> n[0]++);
            if (!done || n[0] > 0) bad.append(seed).append(": не обсипалось; ");
            if (seed < 8) log.append(String.format("%n  %d%s: скалок %d, перша лусне на %.1f°, половина на %.1f°, остання на %.1f°; на стовбурі %d, на пні %d, найдовший %.1f пікс., відпало %d",
                    seed, around ? " (по колу)" : "", all, first, half, last, up, down, longest, fell[0]));
        }
        LOG.info("[тест] fibresTearLikeVideo:{}", log);
        if (new java.io.File("fibres.txt").exists()) dump();
        h.assertTrue(bad.isEmpty(), bad.toString());
        h.succeed();
    }

    /** Велетень: зруб на 4 колоди, падає навскіс — стінка одна на всіх, рветься вся, жодного хибного числа */
    @GameTest(template = "platform", batch = "fibres", timeoutTicks = 100)
    public static void fibresGiantDiagonal(GameTestHelper h) {
        StringBuilder bad = new StringBuilder();
        for (int seed = 0; seed < 12; seed++) {
            List<HingeFibres.Log> logs = new ArrayList<>();
            int whole = 0, cells = 0;
            for (int q = 0; q < 4; q++) {
                Cut c = cut(seed * 10 + q, false);
                whole += c.whole;
                logs.add(new HingeFibres.Log(-1.64F + (q & 1), -AT / 16, -1.64F + (q >> 1), c.hi));
            }
            float d = (float) Math.sqrt(0.5);
            HingeFibres f = HingeFibres.of(logs, d, d, seed);
            for (var k : f.slats) cells += k.cells();
            if (cells != whole) bad.append(seed).append(": клітинок ").append(cells).append(" з ").append(whole).append("; ");
            int[] wrong = new int[2];
            for (int t = 0; t < 90; t++) {
                Quaternionf q = new Quaternionf().rotateAxis((float) Math.toRadians(tilt(t)), d, 0, -d);
                f.tick(q, new Vector3f(), t, tilt(t) < 70, false);
                wrong[1] = 0;
                f.draw(q, new Vector3f(), t, (v, dim) -> { wrong[1]++; for (float[] p : v) for (float x : p) if (!Float.isFinite(x) || Math.abs(x) > 17) wrong[0]++; });
                if (t == 30 && wrong[1] == 0 || wrong[1] > 12000) bad.append(seed).append(": граней ").append(wrong[1]).append("; ");
            }
            for (var k : f.slats) if (k.whole()) { bad.append(seed).append(": ціла після падіння; "); break; }
            if (wrong[0] > 0) bad.append(seed).append(": хибних чисел ").append(wrong[0]).append("; ");
        }
        h.assertTrue(bad.isEmpty(), bad.toString());
        h.succeed();
    }

    /** Промені крізь щілину між пнем і стовбуром ззаду: мусять влучити у стінку, де недорубане суцільне */
    private static int holes(Cut c, Quaternionf q, StringBuilder log) {
        List<float[][]> wall = new ArrayList<>();
        c.f.draw(q, new Vector3f(), 1, (v, d) -> wall.add(v));
        int holes = 0;
        for (int z = 0; z < 16; z++) for (int part = 1; part < 4; part++) {
            int x = 0;
            if (!Notch.whole(c.hi, x, z)) continue;                // зовні тут уже вирубано
            float wx = x / 16F - 0.5F - HALF, wz = (z + 0.43F) / 16 - 0.5F, y = (c.lo[z * 17] * 0.57F + c.lo[z * 17 + 17] * 0.43F - AT) / 16;      // не рівно по діагоналі грані
            Vector3f a = new Vector3f(wx, y, wz), b = q.transform(new Vector3f(a)), p = a.lerp(b, part / 4F - 0.03F);
            boolean hit = false;
            for (float[][] v : wall) for (int t = 0; t < 2 && !hit; t++)
                hit = org.joml.Intersectionf.intersectRayTriangle(new Vector3f(p).sub(1, 0, 0), new Vector3f(1, 0, 0), v(v[0]), v(v[1 + t]), v(v[2 + t]), 1e-7F) > 0;
            if (!hit) { holes++; log.append(" дірка ").append(z).append("/").append(part); }
        }
        return holes;
    }

    private static Vector3f v(float[] p) { return new Vector3f(p[0], p[1], p[2]); }

    /** Кадри у файл — щоб намалювати й подивитись без гри (є файл `run-gametest/fibres.txt`) */
    private static void dump() throws Exception {
        try (PrintWriter w = new PrintWriter("fibres_out.txt")) {
            for (int seed = 0; seed < 2; seed++) {
                Cut c = cut(seed, false);
                float next = 0;
                float[] show = { 2.5F, 5, 8, 11, 15, 20, 27, 36, 50, 66 };
                int s = 0;
                for (float t = 0; t < 90 && s < show.length; t += 0.5F) {
                    Quaternionf q = lean(tilt(t));
                    if (t == (int) t) c.f.tick(q, new Vector3f(), t, true, false);
                    if (tilt(t) < show[s]) continue;
                    s++;
                    w.printf("F %d %.1f%n", seed, tilt(t));
                    for (boolean up : new boolean[]{ false, true }) for (var g : CarvedLog.build(List.of(new CarvedLog.Sec(up ? null : c.lo, up ? c.hi : null, (int) AT)), up ? new int[]{ 0, 8, 0, 16, 16, 16 } : new int[]{ 0, 0, 0, 16, 8, 16 })) {
                        float[][] v = new float[4][];
                        for (int i = 0; i < 4; i++) {
                            Vector3f p = new Vector3f(g.v()[i][0] / 16 - 0.5F - HALF, (g.v()[i][1] - AT) / 16, g.v()[i][2] / 16 - 0.5F);
                            if (up) q.transform(p);
                            v[i] = new float[]{ p.x, p.y, p.z, 0, 0 };
                        }
                        print(w, g.kind() == 0 ? "B" : g.kind() == 2 ? "E" : "C", v, g.dim());
                    }
                    c.f.draw(q, new Vector3f(), t, (v, d) -> print(w, "W", v, d));
                }
            }
        }
    }

    private static void print(PrintWriter w, String kind, float[][] v, float dim) {
        w.print(kind + " " + dim);
        for (float[] p : v) w.print(" " + p[0] + " " + p[1] + " " + p[2] + " " + p[3] + " " + p[4]);
        w.println();
    }
}
