package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.fell.Notch;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * ВОЛОКНА В ЗРУБІ. Сам злам — скалки пня й стовбура (`Notch.shards`): вони витягуються одна з одної й лишаються (Fij, 1.01: «дивно, якщо вони після
 * розривання пропадають»). А тут — лише кілька тонких волокон між ними, які ще тримаються, ледь тягнуться й лускають: порване сховалось у свою скалку.
 * Лише геометрія, без гри (у блоках, від точки обертання на пні) — щоб перевіряти тестами.
 */
public final class HingeFibres {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float PX = 1 / 16F;
    public static final float SHARE = 0.3F;                        // волокно — з кожної третьої клітинки зламу
    public static final float SNAP_MIN = 1.2F, SNAP_MAX = 4.5F;    // витягується на стільки пікселів і рветься (дерево — не гума) …
    public static final float SNAP_WAVE = 5F;                      // … сусідні — майже разом: рветься хвилею, що йде вздовж зламу (хвиля — 5 пікс.)
    public static final float SNAP_OWN = 0.3F;                     // і кожне ще трохи по-своєму (±30%)
    public static final float GIANT = 1.6F;                        // у велетня все довше у стільки разів
    public static final float SLIT_FROM = 0.05F, SLIT = 0.75F;     // тягнеться — тоншає: перед розривом на 75%
    public static final float BREAK_MIN = 0.3F, BREAK_MAX = 0.7F;  // де рветься (частка довжини)
    public static final float BACK_TICKS = 1.6F;                   // луснуло — обидва кінці відскакують у свої скалки за ~0,15 с
    public static final float GONE_TICKS = 8;                      // і за стільки тіків їх уже немає
    public static final float TIP = 0.06F;                         // кінчик гострий: 6% товщини
    public static final float MIN_LEN = 0.3F;                      // коротше — не видно
    public static final float RIM = 0.97F, DEEP = 0.78F;           // світлість: зовні, у глибині
    public static final float TONE_MIN = 0.84F, TONE_MAX = 1.05F;  // кожне трохи світліше чи темніше за сусіднє

    // Fij (1.01): «вони не прогинаються, це не дуже» — скалки пня тягне за деревом, скалки стовбура — назад до пня; вирвались — пружинять
    public static final float LEAN = 2.6F, LEAN_MAX = 0.6F;        // кінчик нахиляється у стільки разів дужче за дерево, не більше (рад)
    public static final float LEAN_UNTIL = 0.3F;                   // дерево нахилилось на стільки (~17°) — скалки вже вийшли одна з одної …
    public static final float LEAN_SPRING = 0.9F, LEAN_KEEP = 0.74F;      // … і хитаються: пружність, скільки руху лишається за тік
    public static final float LEAN_FROM = 1, LEAN_ROOT = 9, LEAN_STEP = 2;        // гнеться з пікселя над зрубом; плавно — перші 9 пікс., далі рівно

    /** На скільки пікселів убік зсунута точка скалки за r пікселів від зрубу, коли кінчик нахилено на lean */
    public static float lean(float r, float lean) {
        r -= LEAN_FROM;
        if (r <= 0) return 0;
        // ламана по рівнях LEAN_STEP: на тих самих рівнях порізано й грані (`CarvedLog.slice`), тож сусідні скалки сходяться край у край
        float k = Mth.floor(r / LEAN_STEP) * LEAN_STEP, t = (r - k) / LEAN_STEP;
        return lean * Mth.lerp(t, arc(k), arc(k + LEAN_STEP));
    }

    private static float arc(float r) {
        float in = Math.min(r, LEAN_ROOT);
        return in * in / (2 * LEAN_ROOT) + (r - in);
    }

    /** Низ однієї колоди стовбура: де її кут від точки обертання (бл.), поверхня зламу (`Notch.profile`, низ верхньої частини), котра колода велетня й висота зрубу */
    public record Log(float x, float y, float z, float[] hi, int look, int at) {}

    public interface Out {
        /** Чотири точки (x, y, z — у блоках; u, v — у пікселях: u — упоперек волокна, v — уздовж) і світлість */
        void quad(float[][] v, float dim);
    }

    /** Одне волокно */
    public static final class Slat {
        final List<float[]> corners = new ArrayList<>();           // x, y низу стовбура, z, y верху пня
        final List<int[]> edges = new ArrayList<>();               // кут a, кут b, 1 — зовні, номер боку
        final Vector3f mid = new Vector3f();
        float snap, at, dim;                                       // розрив (бл.), де рветься (0 — біля пня), відтінок
        public float when = -1;                                    // коли луснуло (тік); −1 — ціле
        float len;                                                 // яке було завдовжки (бл.)
        final Vector3f lowTo = new Vector3f(), highTo = new Vector3f();     // куди було натягнуте: у світі й у системі стовбура

        public boolean whole() { return when < 0; }
    }

    public final List<Slat> slats = new ArrayList<>();

    private HingeFibres() {
    }

    /** null — недорубаного немає */
    public static HingeFibres of(List<Log> logs, float dx, float dz, long seed) {
        HingeFibres f = new HingeFibres();
        boolean big = logs.size() > 1, alongX = Math.abs(dx) >= Math.abs(dz);
        Random r = new Random(seed);
        r.nextInt();
        int salt = r.nextInt(9999);
        for (Log l : logs) {
            float[][] sh = Notch.shards(l.hi, l.look, l.at);
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                float[] h = sh[z * 16 + x];
                int gx = Math.round((l.x - logs.get(0).x) * 16) + x, gz = Math.round((l.z - logs.get(0).z) * 16) + z;
                float own = r.nextFloat(), at = r.nextFloat(), tone = r.nextFloat();
                if (h == null || Notch.noise(gx, gz, salt) > SHARE) continue;
                Slat k = new Slat();
                for (int i = 0; i < 4; i++) {
                    int cx = i >= 2 ? 1 : 0, cz = i == 1 || i == 2 ? 1 : 0;
                    float y = l.hi[(z + cz) * 17 + x + cx] + h[i];
                    boolean edge = false;                          // на межі з зарубкою вона вже трохи розкрита: пень там нижчий за стовбур
                    for (int n = 0; n < 4; n++) {
                        int nx = x + cx - n % 2, nz = z + cz - n / 2;
                        if (nx >= 0 && nz >= 0 && nx < 16 && nz < 16 && sh[nz * 16 + nx] == null) edge = true;
                    }
                    k.corners.add(new float[]{ l.x + (x + cx) * PX, l.y + y * PX, l.z + (z + cz) * PX, l.y + (y - (edge ? 2 * Notch.OPEN_BASE : 0)) * PX });
                    int nx = x + (i == 0 ? -1 : i == 2 ? 1 : 0), nz = z + (i == 1 ? 1 : i == 3 ? -1 : 0);
                    k.edges.add(new int[]{ i, (i + 1) % 4, nx < 0 || nz < 0 || nx > 15 || nz > 15 || sh[nz * 16 + nx] == null ? 1 : 0, i });
                }
                for (float[] c : k.corners) k.mid.add(c[0], c[1], c[2]);
                k.mid.div(4);
                k.snap = Mth.lerp(wave(alongX ? gz : gx, salt), SNAP_MIN, SNAP_MAX) * (1 - SNAP_OWN + 2 * SNAP_OWN * own) * (big ? GIANT : 1) * PX;
                k.at = Mth.lerp(at, BREAK_MIN, BREAK_MAX);
                k.dim = TONE_MIN + (TONE_MAX - TONE_MIN) * tone;
                f.slats.add(k);
            }
        }
        return f.slats.isEmpty() ? null : f;
    }

    private static float wave(int s, int salt) {
        float side = (s + 40) / SNAP_WAVE, fr = side - (int) side;
        return Mth.lerp(fr * fr * (3 - 2 * fr), Notch.noise((int) side, 3, salt), Notch.noise((int) side + 1, 3, salt));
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
        return out;
    }

    /** Усе порвалось і сховалось — малювати вже нічого */
    public boolean done(float now) {
        for (Slat k : slats) if (k.whole() || now - k.when < GONE_TICKS) return false;
        return true;
    }

    /** Скільки ще стирчить з пня / зі стовбура (бл.) */
    public float low(Slat k, float now) { return k.whole() ? 0 : k.at * k.len * back(now - k.when); }
    public float high(Slat k, float now) { return k.whole() ? 0 : (1 - k.at) * k.len * back(now - k.when); }

    private static float back(float age) { return age >= GONE_TICKS ? 0 : (float) Math.exp(-Math.max(0, age) / BACK_TICKS); }

    // ---------- малюнок ----------

    private static final float[] LEVELS = { 0, 0.25F, 0.5F, 0.75F, 1 };
    private static final float[] PIECE = { 0, 0.4F, 0.75F, 1 };

    /** Усе видиме: координати — від точки обертання на пні */
    public void draw(Quaternionf q, Vector3f off, float now, Out out) {
        Vector3f axis = q.transform(new Vector3f(0, 1, 0)), to = new Vector3f();
        for (Slat k : slats) {
            if (k.whole()) { if (gap(k, q, off, to) > 0.02F * PX) whole(k, q, off, axis, out, to.length()); continue; }
            float l = low(k, now), h = high(k, now);
            if (l > MIN_LEN * PX) piece(k, null, null, l, out);
            if (h > MIN_LEN * PX) piece(k, q, off, h, out);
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
    private void piece(Slat k, Quaternionf q, Vector3f off, float len, Out out) {
        boolean up = q == null;
        float sg = up ? 1 : -1;
        Vector3f to = new Vector3f(up ? k.lowTo : k.highTo).sub(0, 1, 0).mul(0.5F);
        Vector3f[][] p = new Vector3f[PIECE.length][k.corners.size()];
        float[] l = new float[PIECE.length];
        for (int i = 0; i < p.length; i++) {
            float t = PIECE[i], w = 1 - (1 - TIP) * t;
            l[i] = t * len * 16;
            for (int c = 0; c < k.corners.size(); c++) {
                float[] v = k.corners.get(c);
                float y = up ? v[3] : v[1];
                Vector3f a = new Vector3f(k.mid.x + (v[0] - k.mid.x) * w, y + (k.mid.y - y) * t, k.mid.z + (v[2] - k.mid.z) * w);
                a.add(0, sg * len * t, 0).fma(sg * len * t * t, to);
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

    /** Де лусне ціла */
    public Vector3f breakAt(Slat k, Quaternionf q, Vector3f off) {
        return new Vector3f(k.mid).lerp(q.transform(new Vector3f(k.mid)).add(off), k.at);
    }
}
