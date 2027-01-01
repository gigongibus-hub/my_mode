package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.fell.Notch;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * ВОЛОКНА В ЗРУБІ (Fij, 1.01: «подобається ідея волокон, які тягнуться, але щоб виглядало гарно, а не дивно»). Як на його відео (смерека,
 * 1000051007): тягнеться не кілька мотузок, а вся НЕДОРУБАНА частина стовбура. Спершу це суцільна світла стінка між пнем і стовбуром, далі в
 * ній відкриваються вертикальні щілини, і вона рветься на ряд гострих зубів: більшість звисає зі стовбура, кілька стирчить із пня.
 * Стінка росте рівно з поверхні зламу (`Notch.profile`), яка в пня й стовбура та сама, тож щілин біля них немає.
 * Лише геометрія, без гри (у блоках, від точки обертання на пні) — щоб перевіряти тестами.
 */
public final class HingeFibres {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float PX = 1 / 16F;
    public static final int WIDE_1 = 68, WIDE_2 = 29;              // скалка завширшки 1 пікс. (68%), 2 (29%), 3 (решта)
    public static final int DEEP_MIN = 1, DEEP_MAX = 3;            // і завглибшки, пікс.
    public static final float SNAP_MIN = 1.8F, SNAP_MAX = 6F;      // витягується на стільки пікселів і рветься …
    public static final float SNAP_WAVE = 5F;                      // … сусідні — майже разом: рветься хвилею, що йде вздовж стінки (хвиля — 5 пікс.)
    public static final float SNAP_OWN = 0.25F;                    // і кожна ще трохи по-своєму (±25%)
    public static final float LONG = 0.07F, LONG_MORE = 1.7F;      // 7% — довгі: тримаються найдовше
    public static final float GIANT = 1.6F;                        // у велетня все довше у стільки разів
    public static final float SLIT_FROM = 0.15F, SLIT = 0.55F;     // з 15% розтягу тоншає, перед розривом — на 55%: між скалками видно щілини
    public static final float FANG = 0.72F;                        // 72% рвуться біля пня — зуб лишається на стовбурі; решта — шпичак на пні
    public static final float BREAK_MIN = 0.03F, BREAK_MAX = 0.22F; // де саме рветься (частка довжини від ближчого кінця)
    public static final float RECOIL = 0.25F, RECOIL_TICKS = 1.5F; // луснуло — коротшає на 25% за ~0,1 с …
    public static final float SHIVER = 0.16F, SHIVER_TICKS = 4;    // … і ще мить тремтить
    public static final float TIP = 0.06F;                         // кінчик гострий: 6% товщини
    public static final float TIP_TICKS = 1;                       // загострюється за стільки тіків
    public static final float MIN_LEN = 0.5F;                      // коротше пів пікселя — не видно
    public static final float RIM = 0.97F, DEEP = 0.72F;           // світлість: зовні, у глибині стінки
    public static final float TONE_MIN = 0.84F, TONE_MAX = 1.05F;  // кожна скалка трохи світліша чи темніша за сусідню
    public static final int CRUMBLE_FROM = 30, CRUMBLE_TO = 110;   // шпичаки на пні обсипаються через 1,5–5,5 с після того, як стовбур відірвався
    public static final int SHAKE_OFF = 8;                         // а зуби на стовбурі — коли він гупнув, упродовж 0,4 с

    /** Низ однієї колоди стовбура: де її кут від точки обертання (бл.) і поверхня зламу (`Notch.profile`, низ верхньої частини) */
    public record Log(float x, float y, float z, float[] hi) {}

    public interface Out {
        /** Чотири точки (x, y, z — у блоках; u, v — у пікселях: u — упоперек волокна, v — уздовж) і світлість */
        void quad(float[][] v, float dim);
    }

    /** Одна скалка */
    public static final class Slat {
        final List<float[]> corners = new ArrayList<>();           // x, y низу стовбура, z, y верху пня
        final List<int[]> edges = new ArrayList<>();               // кут a, кут b, 1 — зовні, номер боку
        final Vector3f mid = new Vector3f(), tip = new Vector3f();
        float snap, at, dim;                                       // розрив (бл.), де рветься (0 — біля пня), відтінок
        int cells;
        public float when = -1;                                    // коли луснула (тік); −1 — ціла
        float len;                                                 // яка була завдовжки (бл.)
        final Vector3f lowTo = new Vector3f(), highTo = new Vector3f();     // куди була натягнута: у світі й у системі стовбура
        public boolean lowGone, highGone;                          // обсипалось
        int crumble, shake;
        float phase;

        public boolean whole() { return when < 0; }
        public int cells() { return cells; }
    }

    public final List<Slat> slats = new ArrayList<>();
    private final Vector3f down = new Vector3f();                  // куди падає
    public float released = -1, hit = -1;                          // коли відірвався від пня / гупнув (тік)

    private HingeFibres() {
    }

    /** null — недорубаного немає */
    public static HingeFibres of(List<Log> logs, float dx, float dz, long seed) {
        HingeFibres f = new HingeFibres();
        f.down.set(dx, 0, dz);
        if (logs.isEmpty()) return null;
        boolean big = logs.size() > 1, alongX = Math.abs(dx) >= Math.abs(dz);
        Log o = logs.get(0);
        java.util.Set<Long> cut = new java.util.HashSet<>();       // вирубані клітинки
        Map<Long, float[]> cells = new HashMap<>();                // клітинка → x, z (бл.) і висоти в кутах 00, 01, 11, 10
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (Log l : logs) {
            int ox = Math.round((l.x - o.x) * 16), oz = Math.round((l.z - o.z) * 16);
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                if (!Notch.whole(l.hi, x, z)) { cut.add(key(ox + x, oz + z)); continue; }
                cells.put(key(ox + x, oz + z), new float[]{ l.x + x * PX, l.z + z * PX, l.y + l.hi[z * 17 + x] * PX, l.y + l.hi[z * 17 + 17 + x] * PX,
                        l.y + l.hi[z * 17 + 18 + x] * PX, l.y + l.hi[z * 17 + 1 + x] * PX });
                int side = alongX ? oz + z : ox + x;
                lo = Math.min(lo, side);
                hi = Math.max(hi, side);
            }
        }
        if (cells.isEmpty()) return null;
        Random r = new Random(seed);
        r.nextInt();
        int salt = r.nextInt(9999);
        for (int s = lo; s <= hi; s++) { f.waveLow = Math.min(f.waveLow, wave(s, salt)); f.waveHigh = Math.max(f.waveHigh, wave(s, salt)); }
        for (int s = lo; s <= hi; ) {                              // смужки впоперек падіння, у кожній — скалки одна за одною
            int w = r.nextInt(100);
            w = w < WIDE_1 ? 1 : w < WIDE_1 + WIDE_2 ? 2 : 3;
            for (int d = -40 - r.nextInt(2); d < 56; ) {
                int deep = DEEP_MIN + r.nextInt(DEEP_MAX - DEEP_MIN + 1);
                f.slat(cells, cut, alongX, s, Math.min(hi + 1, s + w), d, d + deep, r, salt, big);
                d += deep;
            }
            s += w;
        }
        return f.slats.isEmpty() ? null : f;
    }

    private static long key(int x, int z) { return (long) x << 32 ^ z & 0xFFFFFFFFL; }

    private void slat(Map<Long, float[]> cells, java.util.Set<Long> cut, boolean alongX, int s0, int s1, int d0, int d1, Random r, int salt, boolean big) {
        Slat k = new Slat();
        Map<Long, Integer> ids = new HashMap<>();
        for (int s = s0; s < s1; s++) for (int d = d0; d < d1; d++) {
            int x = alongX ? d : s, z = alongX ? s : d;
            float[] c = cells.get(key(x, z));
            if (c == null) continue;
            k.cells++;
            for (int e = 0; e < 4; e++) {                          // боки −x, +z, +x, −z: кути 00→01, 01→11, 11→10, 10→00
                int nx = x + (e == 0 ? -1 : e == 2 ? 1 : 0), nz = z + (e == 1 ? 1 : e == 3 ? -1 : 0);
                int ns = alongX ? nz : nx, nd = alongX ? nx : nz;
                boolean other = cells.containsKey(key(nx, nz));
                if (other && ns >= s0 && ns < s1 && nd >= d0 && nd < d1) continue;
                k.edges.add(new int[]{ corner(k, ids, cut, c, x, z, e), corner(k, ids, cut, c, x, z, (e + 1) % 4), other ? 0 : 1, e });
            }
        }
        if (k.cells == 0) return;
        for (float[] c : k.corners) k.mid.add(c[0], c[1], c[2]);
        k.mid.div(k.corners.size());
        float[] to = k.corners.get(r.nextInt(k.corners.size()));   // гострий кінчик — не посередині, а ближче до якогось кута
        k.tip.set(k.mid).lerp(new Vector3f(to[0], to[1], to[2]), 0.7F);
        float wave = (wave(s0, salt) - waveLow) / Math.max(0.05F, waveHigh - waveLow);
        k.snap = Mth.lerp(wave, SNAP_MIN, SNAP_MAX) * (1 - SNAP_OWN + 2 * SNAP_OWN * r.nextFloat()) * (big ? GIANT : 1) * PX;
        if (r.nextFloat() < LONG) k.snap *= LONG_MORE;
        float near = Mth.lerp(r.nextFloat(), BREAK_MIN, BREAK_MAX);
        k.at = r.nextFloat() < FANG ? near : 1 - near;
        k.dim = TONE_MIN + (TONE_MAX - TONE_MIN) * r.nextFloat();
        k.crumble = CRUMBLE_FROM + r.nextInt(CRUMBLE_TO - CRUMBLE_FROM);
        k.shake = r.nextInt(SHAKE_OFF);
        k.phase = r.nextFloat() * 6.28F;
        slats.add(k);
    }

    private float waveLow = 1, waveHigh = 0;                       // хвиля цього дерева: десь рветься першим, десь останнім — завжди

    private static float wave(int s, int salt) {
        float side = (s + 40) / SNAP_WAVE, fr = side - (int) side;
        return Mth.lerp(fr * fr * (3 - 2 * fr), Notch.noise((int) side, 3, salt), Notch.noise((int) side + 1, 3, salt));
    }

    private static int corner(Slat k, Map<Long, Integer> ids, java.util.Set<Long> cut, float[] c, int x, int z, int i) {
        int cx = x + (i >= 2 ? 1 : 0), cz = z + (i == 1 || i == 2 ? 1 : 0);
        return ids.computeIfAbsent(key(cx, cz), n -> {
            // на межі з зарубкою вона вже трохи розкрита: пень там нижчий за стовбур
            boolean edge = cut.contains(key(cx, cz)) || cut.contains(key(cx - 1, cz)) || cut.contains(key(cx, cz - 1)) || cut.contains(key(cx - 1, cz - 1));
            k.corners.add(new float[]{ c[0] + (i >= 2 ? PX : 0), c[2 + i], c[1] + (i == 1 || i == 2 ? PX : 0), c[2 + i] - (edge ? 2 * Notch.OPEN_BASE * PX : 0) });
            return k.corners.size() - 1;
        });
    }

    // ---------- щотіку ----------

    /** Наскільки розійшлися пень і стовбур посеред скалки (бл.); від'ємне — тут вони, навпаки, стиснуті */
    private static float gap(Slat k, Quaternionf q, Vector3f off, Vector3f to) {
        q.transform(k.mid, to).add(off).sub(k.mid);
        return to.y <= 0 ? -1 : to.length();
    }

    /**
     * Стовбур тепер повернутий на q (off — на скільки зсунувся з пня). Повертає скалки, що щойно луснули. held — ще тримається за пень;
     * fresh — дивимось уперше: те, що вже мало б луснути, луснуло давно.
     */
    public List<Slat> tick(Quaternionf q, Vector3f off, float now, boolean held, boolean fresh) {
        List<Slat> out = new ArrayList<>();
        Vector3f to = new Vector3f();
        for (Slat k : slats) {
            if (!k.whole()) continue;
            float g = gap(k, q, off, to);
            if (g < k.snap && held) continue;
            k.when = fresh ? now - 20 : now;
            k.len = Math.min(Math.max(g, 0), k.snap * 1.3F);
            if (g > 1e-4F) k.lowTo.set(to).div(g); else k.lowTo.set(0, 1, 0);
            k.highTo.set(new Quaternionf(q).conjugate().transform(new Vector3f(k.lowTo)));
            if (!fresh) out.add(k);
        }
        if (!held && released < 0) released = now;
        return out;
    }

    /** Обсипається: low — шпичак на пні (true) чи зуб на стовбурі. Повертає true, якщо все вже обсипалось */
    public boolean crumble(float now, java.util.function.BiConsumer<Slat, Boolean> fell) {
        boolean all = released >= 0;
        for (Slat k : slats) {
            if (!k.lowGone && released >= 0 && now >= released + k.crumble) { k.lowGone = true; if (low(k, now) > 2 * PX) fell.accept(k, true); }
            if (!k.highGone && hit >= 0 && now >= hit + k.shake) { k.highGone = true; if (high(k, now) > 2 * PX) fell.accept(k, false); }
            if (!k.highGone && released >= 0 && now >= released + CRUMBLE_TO * 2) k.highGone = true;       // не гупнув зовсім (завис) — однаково
            all &= k.lowGone && k.highGone;
        }
        return all;
    }

    /** Скільки лишилось стирчати з пня / зі стовбура (бл.) */
    public float low(Slat k, float now) { return k.whole() ? 0 : k.at * k.len * recoil(now - k.when); }
    public float high(Slat k, float now) { return k.whole() ? 0 : (1 - k.at) * k.len * recoil(now - k.when); }

    private static float recoil(float age) { return 1 - RECOIL * (1 - (float) Math.exp(-Math.max(0, age) / RECOIL_TICKS)); }

    // ---------- малюнок ----------

    private static final float[] LEVELS = { 0, 0.25F, 0.5F, 0.75F, 1 };
    private static final float[] PIECE = { 0, 0.4F, 0.75F, 1 };

    /** Усе видиме: координати — від точки обертання на пні */
    public void draw(Quaternionf q, Vector3f off, float now, Out out) {
        Vector3f axis = q.transform(new Vector3f(0, 1, 0)), to = new Vector3f();
        for (Slat k : slats) {
            if (k.whole()) { if (gap(k, q, off, to) > 0.02F * PX) whole(k, q, off, axis, out, to.length()); continue; }
            float age = Math.max(0, now - k.when), sharp = Math.min(1, age / TIP_TICKS);
            float shiver = SHIVER * (float) Math.exp(-age / SHIVER_TICKS) * Mth.sin(age * 2.4F + k.phase) * sharp;
            float l = low(k, now), h = high(k, now);
            if (!k.lowGone && l > MIN_LEN * PX) piece(k, null, null, l, sharp, shiver, out);
            if (!k.highGone && h > MIN_LEN * PX) piece(k, q, off, h, sharp, shiver, out);
        }
    }

    /** Ціла скалка: плавна дуга від пня (звідти йде прямо вгору) до стовбура (туди входить уздовж нього); розтягнута — тонша там, де лусне */
    private void whole(Slat k, Quaternionf q, Vector3f off, Vector3f axis, Out out, float gap) {
        float strain = Mth.clamp((gap / k.snap - SLIT_FROM) / (1 - SLIT_FROM), 0, 1), thin = SLIT * strain * strain * (3 - 2 * strain);
        Vector3f[][] p = new Vector3f[LEVELS.length][k.corners.size()];
        float[] len = new float[LEVELS.length];
        for (int i = 0; i < p.length; i++) {
            float t = LEVELS[i], w = 1 - thin * Mth.sin((float) Math.PI * (float) Math.pow(t, Math.log(0.5) / Math.log(k.at)));
            Vector3f mid = curve(new Vector3f(k.mid), 0, q, off, axis, t);
            for (int c = 0; c < k.corners.size(); c++) {
                float[] v = k.corners.get(c);
                p[i][c] = curve(new Vector3f(v[0], v[1], v[2]), v[1] - v[3], q, off, axis, t);
                if (w < 1) p[i][c].set(mid.x + (p[i][c].x - mid.x) * w, mid.y + (p[i][c].y - mid.y) * w, mid.z + (p[i][c].z - mid.z) * w);
            }
            len[i] = k.at < 0.5F ? (1 - t) * gap * 16 : t * gap * 16;       // волокно висмикується з того кінця, де лишиться: малюнок їде разом із ним
        }
        sides(k, p, len, false, out);
    }

    private static Vector3f curve(Vector3f a, float deep, Quaternionf q, Vector3f off, Vector3f axis, float t) {
        Vector3f b = q.transform(new Vector3f(a)).add(off);
        a.y -= deep;                                               // на пні — трохи нижче
        float m = a.distance(b), t2 = t * t, t3 = t2 * t;
        return a.mul(2 * t3 - 3 * t2 + 1).add(b.mul(3 * t2 - 2 * t3)).fma(m * (t3 - 2 * t2 + t), new Vector3f(0, 1, 0)).fma(m * (t3 - t2), axis);
    }

    /** Луснула: шпичак на пні (q = null) чи зуб на стовбурі — загострений, трохи вигнутий туди, куди тягнуло */
    private void piece(Slat k, Quaternionf q, Vector3f off, float len, float sharp, float shiver, Out out) {
        boolean up = q == null;
        float sg = up ? 1 : -1;
        Vector3f to = new Vector3f(up ? k.lowTo : k.highTo).sub(0, 1, 0).mul(0.5F), side = new Vector3f(down.z, 0, -down.x).mul(shiver);
        Vector3f[][] p = new Vector3f[PIECE.length][k.corners.size()];
        float[] l = new float[PIECE.length];
        for (int i = 0; i < p.length; i++) {
            float t = PIECE[i], w = 1 - (1 - TIP) * sharp * t;
            l[i] = t * len * 16;
            for (int c = 0; c < k.corners.size(); c++) {
                float[] v = k.corners.get(c);
                float y = up ? v[3] : v[1];
                Vector3f a = new Vector3f(k.tip.x + (v[0] - k.tip.x) * w, y + (k.tip.y - y) * sharp * t, k.tip.z + (v[2] - k.tip.z) * w);
                a.add(0, sg * len * t, 0).fma(sg * len * t * t, to).fma(len * t * t, side);
                p[i][c] = up ? a : q.transform(a).add(off);
            }
        }
        sides(k, p, l, !up, out);
    }

    /** flip — рівні йдуть згори вниз: грані обходити навпаки */
    private void sides(Slat k, Vector3f[][] p, float[] len, boolean flip, Out out) {
        for (int i = 0; i + 1 < p.length; i++) for (int[] e : k.edges) {
            Vector3f a = p[i][e[0]], b = p[i][e[1]], c = p[i + 1][e[1]], d = p[i + 1][e[0]];
            float[] u = k.corners.get(e[0]), w = k.corners.get(e[1]);
            boolean x = e[3] % 2 == 1;                             // бік уздовж x чи z
            float ua = ((x ? u[0] : u[2]) * 16 % 16 + 16) % 16, ub = ua + ((x ? w[0] - u[0] : w[2] - u[2]) * 16);
            if (ub > 16.01F || ub < -0.01F) { float m = ub > 16 ? -1 : 1; ua += m; ub += m; }
            float v0 = Math.min(16, len[i]), v1 = Math.min(16, len[i + 1]);
            Vector3f n = new Vector3f(b).sub(a).add(c).sub(d).cross(new Vector3f(d).sub(a).add(c).sub(b));
            float nl = Math.max(1e-9F, n.lengthSquared());
            if (nl <= 1e-9F) n.set(0, 0, 0);
            float shade = n.x == 0 && n.y == 0 && n.z == 0 ? 0.7F : (0.8F * n.z * n.z + 0.68F * n.x * n.x + (n.y > 0 ? 1 : 0.6F) * n.y * n.y) / nl;      // як гра затінює боки, тільки плавно
            float dim = (0.25F + 0.75F * shade) * k.dim * (e[2] == 1 ? RIM : DEEP);
            float[] A = { a.x, a.y, a.z, ua, v0 }, B = { b.x, b.y, b.z, ub, v0 }, C = { c.x, c.y, c.z, ub, v1 }, D = { d.x, d.y, d.z, ua, v1 };
            out.quad(flip ? new float[][]{ D, C, B, A } : new float[][]{ A, B, C, D }, dim);
        }
    }

    /** Середина шпичака (на пні) чи зуба (на стовбурі) — звідки летить, обсипаючись */
    public Vector3f where(Slat k, boolean low, Quaternionf q, Vector3f off, float now) {
        return low ? new Vector3f(k.mid).add(0, low(k, now) / 2, 0) : q.transform(new Vector3f(k.mid).sub(0, high(k, now) / 2, 0)).add(off);
    }

    /** Де лусне ціла */
    public Vector3f breakAt(Slat k, Quaternionf q, Vector3f off) {
        return new Vector3f(k.mid).lerp(q.transform(new Vector3f(k.mid)).add(off), k.at);
    }
}
