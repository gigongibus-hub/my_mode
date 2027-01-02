package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.fell.Notch;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.List;

/**
 * Вирубана сокирою колода (Fij, 25.12) — грані в пікселях за формою `fell/Notch.profile` (висоти в кутах клітинок). Спільне для
 * зарубок, пня, стовбура, що падає, і шматків. Fij (26.12, «дивний баг, якщо сильно розрубати» — крізь дерево було видно): для кожної клітинки
 * 16×16 рахуємо, де по висоті ЛИШИЛОСЬ дерево після всіх зарубок разом (і сусідніх колод), і закриваємо кожну відкриту грань. На краю колоди грані
 * обрізаються точно по ньому: сусідня колода починає рівно звідти — ні щілин, ні смужок на стику.
 */
public final class CarvedLog {
    private CarvedLog() {
    }

    static final int BARK = 0, CUT = 1, END = 2;      // кора, свіже вирубане дерево, торець з кільцями
    // Fij (26.12): «зроби види розрубу більш детальними, бо вони всі якісь однакові» — на свіжому дереві видно річні кільця (від кори до серця)
    static final float[] RINGS = { 1, 1, 0.93F, 0.98F, 0.89F, 0.95F, 0.86F, 0.88F };
    static final int CUTS = 4;                        // різних текстур свіжого дерева
    static final int FIBRE = CUT + 3 * CUTS;          // боки скалок у зламі — довгі волокна (текстура одразу після звичайних)
    static final int PATCH = 5;                       // клаптик однієї текстури — до 5 пікс.
    static final float BARK_OFF = 0.12F;              // по краю: кора злетіла (частка клітинок) …
    static final float BARK_IN = 0.3F;                // … або лишилась ще на піксель углиб
    static final float FLOOR = 0.2F, SIDE = 0.12F;    // нахил грані: донизу темніше, догори світліше (±20%), убік — до −12%
    static final float RIM = 0.7F;                    // зріз кори по краю зарубки — темніший
    static final float HOLDS = 0.75F;                 // шматок тримається за сусідній, якщо торкається хоч на 0,75 пікс.; ні за що не тримається — відпав (Fij, 26.12: «летючі пікселі»)
    static final float THIN = 3F;                     // між двома зарубками лишилось тонше 3 пікс. — скалка відламалась

    interface Out {
        /** kind: BARK, END або CUT + 3n — свіже дерево, текстура n (`isCut`) */
        /** dim — затінення (1 — без нього); для свіжого дерева — вже з нахилом грані */
        void quad(Direction d, float[][] v, int kind, float dim);
    }

    public record Quad(Direction d, float[][] v, int kind, float dim) {}

    /** Зарубка: верх нижньої частини (null — її немає), низ верхньої (null — немає), висота. Обидві — стовбур не розділений */
    public record Sec(float[] lo, float[] hi, int at, int quad) {
        /** quad — котра з 4 колод велетня (0…3), −1 — звичайний стовбур */
        public Sec(float[] lo, float[] hi, int at) { this(lo, hi, at, -1); }

        boolean whole(int x, int z) { return Notch.whole(lo != null ? lo : hi, x, z); }
    }

    public static final int[] ALL = { 0, 0, 0, 16, 16, 16 };
    private static final float FAR = 99;
    private static final float LAP_END = 4;           // а на кінці колоди — у стільки разів далі: під сусідню, інакше коли дерево падає, крізь стик світився торець (Fij, 1.01)
    public static float LAP = 0.015F;                 // бічні грані на волосинку довші — щоб на стиках граней не блимали точки (тест ставить 0)

    /** Пусте чи ціле місце в клітинці: висоти низу й верху в кутах 00, 01 (z + 1), 11, 10 */
    private record Span(float[] a, float[] b) {}

    static void draw(List<Quad> all, Out out) {
        for (Quad q : all) out.quad(q.d, q.v, q.kind, q.dim);
    }

    static boolean isCut(int kind) { return kind >= CUT && kind != END; }

    static int texture(int kind) { return kind < 3 ? 0 : (kind - 1) / 3; }

    /** Усі грані колоди: b — яка її частина є в шматку (x0, y0, z0, x1, y1, z1) */
    public static List<Quad> build(List<Sec> secs, int[] b) { return new Builder(secs, b).build(); }

    /** …і вирізане зубилом: dug — яких пікселів колоди немає ([(y · 16 + z) · 16 + x]) */
    public static List<Quad> build(List<Sec> secs, int[] b, boolean[] dug) { return build(secs, b, dug, null); }

    /** slant — зрізане навскіс (`Dig.slant`), так само за пікселями; null — немає */
    public static List<Quad> build(List<Sec> secs, int[] b, boolean[] dug, byte[] slant) {
        Builder w = new Builder(secs, b);
        w.dug = dug;
        w.slant = slant;
        return w.build();
    }

    static final int TILE = 4;                        // тверда форма: стовпчики 4×4 пікс.
    static final float ALIKE = 1;                     // сусідні стовпчики, що різняться не більше ніж на піксель, — один брусок

    /**
     * Тверда форма того, що лишилось (Fij, 27.12: «моделька має бути така, як вони виглядають, а не як цілий блок»): кілька брусків {x0, y0, z0, x1, y1, z1}
     * у пікселях колоди. Те саме дерево, що й малюється, лише грубіше.
     */
    public static List<float[]> boxes(List<Sec> secs, int[] b) { return new Builder(secs, b).boxes(); }

    private static final class Builder {
        final List<Sec> secs;
        final int[] b;
        final List<Quad> out = new ArrayList<>();
        final List<List<Span>> solid = new ArrayList<>(256);
        byte[] slant;                                 // зрізане навскіс (null — нічого)
        boolean[] dug;                                // вирізане зубилом (null — нічого)
        final float[][][] shards;                     // скалки зламу в кожної зарубки (null — не зламано); у твердій формі їх немає
        int look;                                     // від чого залежать текстури й кора по краю
        int gone;                                     // яких з 4 колод велетня вже немає (біти)
        int size = 16, ox, oz;                        // велетень: переріз 32×32, і де в ньому ця колода — кора лише зовні

        Builder(List<Sec> secs, int[] box) {
            this.secs = secs;
            b = box.clone();
            shards = new float[secs.size()][][];
            for (Sec s : secs) if (s.quad >= 0) { size = 32; ox = (s.quad & 1) * 16; oz = (s.quad >> 1 & 1) * 16; gone = s.quad >> 2; break; }
            // порвані волокна виходять за рівний край шматка — не обрізати їх по ньому (Fij, 27.12: «плоска»)
            for (Sec s : secs) {
                if (s.hi == null && box[4] >= s.at - 1) b[4] = s.at + Notch.TEAR_BOX;
                if (s.lo == null && box[1] <= s.at + 1) b[1] = s.at - Notch.TEAR_BOX;
            }
        }

        private void fill() {
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                solid.add(x >= b[0] && x < b[3] && z >= b[2] && z < b[5] ? dig(left(voids(secs, shards, b, x, z)), x, z, dug) : List.of());
            dropLoose();
            if (slant == null) return;
            boolean[] off = new boolean[4096];       // половинки малюються окремо (`halves`), тут їх місце порожнє
            for (int i = 0; i < 4096; i++) if (slant[i] != 0) { off[i] = solid(i % 16, i / 256, i / 16 % 16); if (!off[i]) slant[i] = 0; }
            for (int i = 0; i < 256; i++) if (!solid.get(i).isEmpty()) solid.set(i, dig(solid.get(i), i % 16, i / 16, off));
        }

        /** Чи є дерево посередині пікселя */
        private boolean solid(int x, int y, int z) {
            if (x < b[0] || z < b[2] || x >= b[3] || z >= b[5] || y + 0.5F < b[1] || y + 0.5F > b[4]) return false;
            for (Span s : solid.get(z * 16 + x)) if (mean(s.a) <= y + 0.5F && mean(s.b) >= y + 0.5F) return true;
            return false;
        }

        /** Пікселі, зрізані навскіс */
        private void halves() {
            for (int i = 0; i < 4096; i++) if (slant[i] != 0) {
                int x = i % 16, y = i / 256, z = i / 16 % 16, m = slant[i];
                for (DugMesh.Quad q : DugMesh.half(x, y, z, m, d -> open(x, y, z, m, d))) {
                    Direction d = q.d(), o = q.other();
                    int nx = x + d.getStepX(), ny = y + d.getStepY(), nz = z + d.getStepZ();
                    boolean edge = o == null && (nx < b[0] || nx >= b[3] || nz < b[2] || nz >= b[5] || ny < b[1] || ny >= b[4]);
                    boolean bark = d.getAxis() != Direction.Axis.Y && (ox + nx < 0 || oz + nz < 0 || ox + nx >= size || oz + nz >= size);
                    float dim = (light(d) + light(o == null ? d : o)) / 2;
                    out.add(edge && d.getAxis() == Direction.Axis.Y ? new Quad(d, q.v(), END, 1) : edge && bark ? new Quad(d, q.v(), BARK, 1) : new Quad(d, q.v(), fresh(x, z), dim * ring(x, z)));
                }
            }
        }

        private static float light(Direction d) { return d == Direction.UP ? 1 : d == Direction.DOWN ? 1 - 2 * FLOOR : wallShade(d); }

        private boolean open(int x, int y, int z, int m, Direction d) {
            int a = x + d.getStepX(), b1 = y + d.getStepY(), c = z + d.getStepZ();
            if (a < 0 || b1 < 0 || c < 0 || a > 15 || b1 > 15 || c > 15) return true;
            int n = slant[(b1 * 16 + c) * 16 + a];
            if (n == 0) return !solid(a, b1, c);
            if ((n >> d.getOpposite().get3DDataValue() & 1) != 0) return true;
            return (n & 3 << (d.get3DDataValue() & 6)) == 0 && n != m;
        }

        /** Забрати з клітинки вирізане зубилом */
        private List<Span> dig(List<Span> l, int x, int z, boolean[] dug) {
            if (dug == null) return l;
            for (int y = 0; y < 16; y++) {
                if (!dug[(y * 16 + z) * 16 + x]) continue;
                int y1 = y + 1;
                while (y1 < 16 && dug[(y1 * 16 + z) * 16 + x]) y1++;
                List<Span> out = new ArrayList<>();
                for (Span s : l) {
                    float[] lo = new float[4], hi = new float[4];
                    for (int k = 0; k < 4; k++) { lo[k] = Math.max(s.a[k], Math.min(s.b[k], y)); hi[k] = Math.min(s.b[k], Math.max(s.a[k], y1)); }
                    if (mean(lo) - mean(s.a) > 0.01F) out.add(new Span(s.a, lo));
                    if (mean(s.b) - mean(hi) > 0.01F) out.add(new Span(hi, s.b));
                }
                l = out;
                y = y1;
            }
            l = new ArrayList<>(l);                                   // вирізано до самого краю — за ним у цій клітинці вже не наше (інакше на стику колод лишалась поличка)
            l.removeIf(s -> max(s.b) <= b[1] + 0.01F || min(s.a) >= b[4] - 0.01F);
            return l;
        }

        List<float[]> boxes() {
            fill();
            List<float[]> out = new ArrayList<>();
            for (int z = b[2]; z < b[5]; z += TILE) for (int x = b[0]; x < b[3]; x += TILE) {
                int x1 = Math.min(b[3], x + TILE), z1 = Math.min(b[5], z + TILE), from = Integer.MIN_VALUE;
                for (int y = b[1]; y <= b[4]; y++) {                   // шар за шаром: ціле там, де дерева хоч половина
                    int n = 0;
                    if (y < b[4]) for (int k = z; k < z1; k++) for (int i = x; i < x1; i++) for (Span s : solid.get(k * 16 + i)) if (mean(s.a) <= y + 0.5F && mean(s.b) >= y + 0.5F) { n++; break; }
                    boolean full = n * 2 >= (x1 - x) * (z1 - z) && y < b[4];
                    if (full && from == Integer.MIN_VALUE) from = y;
                    if (!full && from != Integer.MIN_VALUE) { out.add(new float[]{ x, from, z, x1, y, z1 }); from = Integer.MIN_VALUE; }
                }
            }
            for (int a = 0; a < 3; a += 2) for (int i = 0; i < out.size(); i++) for (int j = i + 1; j < out.size(); j++) {
                float[] p = out.get(i), q = out.get(j);
                int o = 2 - a;
                if (p[a + 3] != q[a] && q[a + 3] != p[a] || p[o] != q[o] || p[o + 3] != q[o + 3] || Math.abs(p[1] - q[1]) > ALIKE || Math.abs(p[4] - q[4]) > ALIKE) continue;
                float w = p[a + 3] - p[a], u = q[a + 3] - q[a];
                p[1] = (p[1] * w + q[1] * u) / (w + u);
                p[4] = (p[4] * w + q[4] * u) / (w + u);
                p[a] = Math.min(p[a], q[a]);
                p[a + 3] = Math.max(p[a + 3], q[a + 3]);
                out.remove(j);
                j = i;
            }
            return out;
        }

        List<Quad> build() {
            for (Sec s : secs) look += (s.at & 15) * 37;
            for (int i = 0; i < shards.length; i++) { Sec s = secs.get(i); if (s.lo == null || s.hi == null) shards[i] = Notch.shards(s.lo != null ? s.lo : s.hi, s.quad, s.at); }
            fill();
            boolean bottom = true, top = true;                        // кінці рівні й повні — одна велика грань замість 256
            for (int z = b[2]; z < b[5]; z++) for (int x = b[0]; x < b[3]; x++) {
                List<Span> l = solid.get(z * 16 + x);
                bottom &= !l.isEmpty() && max(l.get(0).a) <= b[1] && min(l.get(0).b) > b[1];
                top &= !l.isEmpty() && min(l.get(l.size() - 1).b) >= b[4] && max(l.get(l.size() - 1).a) < b[4];
            }
            if (bottom) out.add(new Quad(Direction.DOWN, flat(b[0], b[2], b[3], b[5], b[1], false), END, 1));
            if (top) out.add(new Quad(Direction.UP, flat(b[0], b[2], b[3], b[5], b[4], true), END, 1));
            for (int z = b[2]; z < b[5]; z++) for (int x = b[0]; x < b[3]; x++) for (Span s : solid.get(z * 16 + x)) {
                lid(x, z, s, true, top);
                lid(x, z, s, false, bottom);
                for (Direction d : Direction.Plane.HORIZONTAL) side(x, z, s, d);
            }
            if (slant != null) halves();
            return out;
        }

        // ---------- верх і низ ----------

        /** Верх (чи низ) цілого місця в клітинці: навскісний зріз у межах колоди, а де дерево йде далі за край — рівний торець */
        private void lid(int x, int z, Span s, boolean up, boolean done) {
            float[] f = up ? s.b : s.a, g = up ? s.a : s.b;           // f — ця поверхня, g — протилежна
            float end = up ? b[4] : b[1], far = up ? b[1] : b[4], sg = up ? 1 : -1;
            float fMax = up ? max(f) : -min(f), fMin = up ? min(f) : -max(f), gMax = up ? max(g) : -min(g);
            if (fMax <= sg * far) return;
            if (fMax <= sg * end && fMin >= sg * far) { slope(x, z, new float[][]{ { x, f[0], z }, { x, f[1], z + 1 }, { x + 1, f[2], z + 1 }, { x + 1, f[3], z } }, up); return; }
            if (fMin >= sg * end && gMax <= sg * end) {
                if (!done) end(new float[][]{ { x, end, z }, { x, end, z + 1 }, { x + 1, end, z + 1 }, { x + 1, end, z } }, up);
                return;
            }
            for (int t = 0; t < 2; t++) {                             // ті самі два трикутники, на які гра ділить чотирикутник
                List<float[]> p = new ArrayList<>();                  // x, f, z, g
                for (int k : new int[]{ 0, 1 + t, 2 + t }) p.add(new float[]{ x + (k >= 2 ? 1 : 0), f[k], z + (k == 1 || k == 2 ? 1 : 0), g[k] });
                fan(x, z, clip(clip(p, 1, sg, -sg * far), 1, -sg, sg * end), up, false, 0);
                if (!done) fan(x, z, clip(clip(p, 1, sg, -sg * end), 3, -sg, sg * end), up, true, end);
            }
        }

        /** Частина многокутника, де v[i] · k + c ≥ 0 */
        private static List<float[]> clip(List<float[]> p, int i, float k, float c) {
            List<float[]> o = new ArrayList<>();
            for (int n = 0; n < p.size(); n++) {
                float[] u = p.get(n), v = p.get((n + 1) % p.size());
                float du = u[i] * k + c, dv = v[i] * k + c;
                if (du >= 0) o.add(u);
                if (du > 0 && dv < 0 || du < 0 && dv > 0) {
                    float t = du / (du - dv);
                    float[] m = new float[u.length];
                    for (int j = 0; j < m.length; j++) m[j] = u[j] + (v[j] - u[j]) * t;
                    o.add(m);
                }
            }
            return o;
        }

        private void fan(int x, int z, List<float[]> p, boolean up, boolean end, float y) {
            if (end) p = p.stream().map(v -> new float[]{ v[0], y, v[2] }).toList();
            for (int i = 1; i + 1 < p.size(); i += 2) {
                float[][] q = { p.get(0), p.get(i), p.get(i + 1), p.get(Math.min(i + 2, p.size() - 1)) };
                if (Math.abs((q[2][0] - q[0][0]) * (q[3][2] - q[1][2]) - (q[2][2] - q[0][2]) * (q[3][0] - q[1][0])) < 1e-4) continue;      // ниточка без площі
                if (end) end(q, up); else slope(x, z, q, up);
            }
        }

        private void end(float[][] v, boolean up) { out.add(new Quad(up ? Direction.UP : Direction.DOWN, up ? v : back(v), END, 1)); }

        /** Навскісна грань: світлість — за справжнім нахилом */
        private void slope(int x, int z, float[][] v, boolean up) {
            float ax = v[2][0] - v[0][0], ay = v[2][1] - v[0][1], az = v[2][2] - v[0][2], bx = v[3][0] - v[1][0], by = v[3][1] - v[1][1], bz = v[3][2] - v[1][2];
            float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx, l = Math.max(1e-6F, (float) Math.sqrt(nx * nx + ny * ny + nz * nz));
            float shade = 1 - FLOOR + (up ? FLOOR : -FLOOR) * Math.abs(ny) / l - SIDE * Math.abs(nx) / l;
            boolean rim = bark(x, z) && !torn(secs, x, z, up) && !chiselled(x, z, v, up);
            out.add(new Quad(up ? Direction.UP : Direction.DOWN, up ? v : back(v), rim ? BARK : fresh(x, z), rim ? RIM * shade : shade * ring(x, z)));
        }

        /** Рівна стінка, яку лишило зубило, — чиста, без рваної кори по краю */
        private boolean chiselled(int x, int z, float[][] v, boolean up) {
            if (dug == null && slant == null) return false;
            int y = Math.round(v[0][1]);
            for (float[] p : v) if (Math.abs(p[1] - y) > 0.01F) return false;
            if (!up) y--;
            int i = (y * 16 + z) * 16 + x;
            return y >= 0 && y < 16 && (dug != null && dug[i] || slant != null && slant[i] != 0);
        }

        private static float[][] back(float[][] v) { return new float[][]{ v[0], v[3], v[2], v[1] }; }

        // ---------- боки ----------

        /** Бік цілого місця: зовні — кора, усередині — лише те, чого не закриває сусідня клітинка (точно, хоч як перетинаються межі) */
        private void side(int x, int z, Span s, Direction d) {
            int nx = x + d.getStepX(), nz = z + d.getStepZ();
            int ax = d == Direction.EAST ? x + 1 : x, az = d == Direction.SOUTH ? z + 1 : z;       // кут a — менший уздовж грані …
            int bx = d == Direction.WEST ? x : x + 1, bz = d == Direction.NORTH ? z : z + 1;       // … b — більший
            int ka = k(ax - x, az - z), kb = k(bx - x, bz - z);
            boolean edge = nx < b[0] || nz < b[2] || nx >= b[3] || nz >= b[5];
            boolean bark = ox + nx < 0 || oz + nz < 0 || ox + nx >= size || oz + nz >= size || gone != 0 && (gone >> (ox + nx) / 16 + (oz + nz) / 16 * 2 & 1) != 0;
            List<Span> next = edge ? List.of() : solid.get(nz * 16 + nx);
            int na = edge ? 0 : k(ax - nx, az - nz), nb = edge ? 0 : k(bx - nx, bz - nz);
            float[][] m = new float[4 + next.size() * 2][];           // усі межі: {у куті a, у куті b}
            m[0] = new float[]{ s.a[ka], s.a[kb] };
            m[1] = new float[]{ s.b[ka], s.b[kb] };
            m[2] = new float[]{ b[1], b[1] };
            m[3] = new float[]{ b[4], b[4] };
            for (int i = 0; i < next.size(); i++) {
                m[4 + i * 2] = new float[]{ next.get(i).a[na], next.get(i).a[nb] };
                m[5 + i * 2] = new float[]{ next.get(i).b[na], next.get(i).b[nb] };
            }
            java.util.TreeSet<Float> at = new java.util.TreeSet<>(List.of(0F, 1F));                 // де межі перетинаються — ділимо
            for (int i = 0; i < m.length; i++) for (int j = 0; j < i; j++) {
                float p = m[i][0] - m[j][0], q = m[i][1] - m[j][1];
                if (p * q < 0) at.add(p / (p - q));
            }
            int kind = bark ? BARK : broken(x, z) ? FIBRE : fresh(x, z);
            float dim = bark ? 1 : edge ? wallShade(d) : wallShade(d) * ring(x, z);
            float s0 = 0;
            for (float s1 : at) {
                if (s1 - s0 < 1e-4F) continue;
                float mid = (s0 + s1) / 2;
                float[] lo = y(m[0], mid) > b[1] ? m[0] : m[2], hi = y(m[1], mid) < b[4] ? m[1] : m[3];
                for (int i = 4; i < m.length && y(lo, mid) < y(hi, mid); i += 2) {
                    if (y(m[i + 1], mid) <= y(lo, mid)) continue;
                    if (y(m[i], mid) >= y(hi, mid)) break;
                    if (y(m[i], mid) > y(lo, mid)) wall(d, ax, az, bx, bz, s0, s1, lo, m[i], kind, dim, m[2], m[3]);
                    lo = m[i + 1];
                }
                if (y(lo, mid) < y(hi, mid)) wall(d, ax, az, bx, bz, s0, s1, lo, hi, kind, dim, m[2], m[3]);
                s0 = s1;
            }
        }

        private static float y(float[] line, float s) { return line[0] + (line[1] - line[0]) * s; }

        private void wall(Direction d, int ax, int az, int bx, int bz, float s0, float s1, float[] lo, float[] hi, int kind, float dim, float[] y0, float[] y1) {
            float a0 = y(lo, s0), a1 = y(hi, s0), b0 = y(lo, s1), b1 = y(hi, s1);
            if (a1 - a0 < 1e-3 && b1 - b0 < 1e-3) return;
            if (kind != BARK) {                                       // на волосинку далі — щоб між гранями не блимали точки
                if (lo != y0) { a0 -= LAP; b0 -= LAP; }
                if (hi != y1) { a1 += LAP; b1 += LAP; }
            }
            if (lo == y0) { a0 -= LAP * LAP_END; b0 -= LAP * LAP_END; }
            if (hi == y1) { a1 += LAP * LAP_END; b1 += LAP * LAP_END; }
            float xa = ax + (bx - ax) * s0, za = az + (bz - az) * s0, xb = ax + (bx - ax) * s1, zb = az + (bz - az) * s1;
            float over = s0 == 0 && s1 == 1 ? LAP : 0;                // і вшир — теж на волосинку
            xa -= over * (bx - ax); za -= over * (bz - az); xb += over * (bx - ax); zb += over * (bz - az);
            float[] la = { xa, a0, za }, ua = { xa, a1, za }, lb = { xb, b0, zb }, ub = { xb, b1, zb };
            out.add(new Quad(d, d == Direction.NORTH || d == Direction.EAST ? new float[][]{ la, ua, ub, lb } : new float[][]{ la, lb, ub, ua }, kind, dim));
        }

        // ---------- вигляд ----------

        private int fresh(int x, int z) {
            x += ox;
            z += oz;
            int wob = (int) (Notch.noise(z / 3, 5, look) * 3);        // клаптики не по лінійці
            return CUT + 3 * (int) Math.min(CUTS - 1, Notch.noise((x + wob) / PATCH, z / PATCH, 31 + look) * CUTS);
        }

        private boolean broken(int x, int z) {
            for (float[][] s : shards) if (s != null && s[z * 16 + x] != null) return true;
            return false;
        }

        private float ring(int x, int z) { return RINGS[rim(x, z) % RINGS.length]; }

        /** Скільки пікселів до кори */
        private int rim(int x, int z) { return Math.min(Math.min(ox + x, size - 1 - ox - x), Math.min(oz + z, size - 1 - oz - z)); }

        /** Чи по краю зарубки тут кора: де-не-де вона злетіла, а де-не-де лишилась товща */
        private boolean bark(int x, int z) {
            int r = rim(x, z);
            float n = Notch.noise(ox + x, oz + z, 57 + look);
            return r == 0 ? n >= BARK_OFF : r == 1 && n < BARK_IN;
        }

        // ---------- що ні за що не тримається ----------

        /**
         * Шматочки, обрубані з усіх боків, відпадають (Fij, 26.12: «летючі пікселі»): лишається те, що з'єднане з рештою стовбура вгорі чи внизу
         * (межі зарубок тут ще не обрізані краєм колоди), а у відрубаного з обох кінців — найбільша частина.
         */
        private void dropLoose() {
            float lo = b[1] > 0 ? b[1] : -FAR, hi = b[4] < 16 ? b[4] : FAR;
            List<int[]> all = new ArrayList<>();                      // клітинка, номер
            int[][] id = new int[256][];
            for (int c = 0; c < 256; c++) {
                id[c] = new int[solid.get(c).size()];
                for (int i = 0; i < id[c].length; i++) { id[c][i] = all.size(); all.add(new int[]{ c, i }); }
            }
            int[] group = new int[all.size()];
            java.util.Arrays.fill(group, -1);
            List<float[]> size = new ArrayList<>();                   // об'єм, чи тримається кінця
            for (int st = 0; st < group.length; st++) if (group[st] < 0) {
                int g = size.size();
                float[] sum = { 0, 0 };
                size.add(sum);
                java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<>(List.of(st));
                group[st] = g;
                while (!q.isEmpty()) {
                    int[] e = all.get(q.poll());
                    Span s = solid.get(e[0]).get(e[1]);
                    sum[0] += Math.max(0, Math.min(16, mean(s.b)) - Math.max(0, mean(s.a)));
                    if (lo == -FAR && mean(s.a) <= -FAR + 1 || hi == FAR && mean(s.b) >= FAR - 1) sum[1] = 1;
                    int x = e[0] % 16, z = e[0] / 16;
                    for (Direction d : Direction.Plane.HORIZONTAL) {
                        int nx = x + d.getStepX(), nz = z + d.getStepZ();
                        if (nx < 0 || nz < 0 || nx > 15 || nz > 15) continue;
                        List<Span> l = solid.get(nz * 16 + nx);
                        for (int i = 0; i < l.size(); i++) {
                            int n = id[nz * 16 + nx][i];
                            if (group[n] >= 0) continue;
                            float over = Math.min(hi, Math.min(mean(s.b), mean(l.get(i).b))) - Math.max(lo, Math.max(mean(s.a), mean(l.get(i).a)));
                            if (over < HOLDS) continue;
                            group[n] = g;
                            q.add(n);
                        }
                    }
                }
            }
            int big = 0;
            for (int g = 1; g < size.size(); g++) if (size.get(g)[0] > size.get(big)[0]) big = g;
            for (int c = 0; c < 256; c++) {
                List<Span> keep = new ArrayList<>(2);
                for (int i = 0; i < id[c].length; i++) if (group[id[c][i]] == big || size.get(group[id[c][i]])[1] > 0) keep.add(solid.get(c).get(i));
                solid.set(c, keep);
            }
        }
    }

    /** Що вирубано в клітинці, знизу вгору */
    private static List<Span> voids(List<Sec> secs, float[][][] shards, int[] box, int x, int z) {
        List<Span> l = new ArrayList<>();
        for (int n = 0; n < secs.size(); n++) {
            Sec s = secs.get(n);
            boolean whole = s.whole(x, z);
            if (whole && s.lo != null && s.hi != null) continue;
            float[] a = s.lo == null ? all(-FAR) : corners(s.lo, x, z);
            float[] b = s.hi == null ? all(FAR) : corners(s.hi, x, z);
            float[] h = shards[n] == null ? null : shards[n][z * 16 + x];
            if (h != null) for (int k = 0; k < 4; k++) {          // яма — не далі за цю колоду
                if (s.hi == null) a[k] = Math.max(a[k] + h[k], Math.min(a[k], box[1] + Notch.SHARD_ROOM));
                else b[k] = Math.min(b[k] + h[k], Math.max(b[k], box[4] - Notch.SHARD_ROOM));
            }
            l.add(new Span(a, b));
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

    /** Дерево, що лишилось у клітинці, — без обрізання краєм колоди (±FAR — стовбур іде далі) */
    private static List<Span> left(List<Span> voids) {
        List<Span> out = new ArrayList<>(2);
        float[] from = all(-FAR);
        for (Span v : voids) {
            add(out, from, v.a);
            from = v.b;
        }
        add(out, from, all(FAR));
        return out;
    }

    private static void add(List<Span> out, float[] a, float[] b) {
        if (mean(b) - mean(a) < 0.01F) return;
        float[] h = new float[4];
        for (int k = 0; k < 4; k++) h[k] = Math.max(a[k], b[k]);
        out.add(new Span(a, h));
    }

    private static int k(int dx, int dz) { return dx == 0 ? dz : dz == 0 ? 3 : 2; }

    private static float[] all(float y) { return new float[]{ y, y, y, y }; }

    private static float mean(float[] c) { return (c[0] + c[1] + c[2] + c[3]) / 4; }

    private static float[] corners(float[] p, int x, int z) { return new float[]{ p[z * 17 + x], p[z * 17 + 17 + x], p[z * 17 + 18 + x], p[z * 17 + 1 + x] }; }

    private static float min(float[] c) { return Math.min(Math.min(c[0], c[1]), Math.min(c[2], c[3])); }

    private static float max(float[] c) { return Math.max(Math.max(c[0], c[1]), Math.max(c[2], c[3])); }

    private static float[][] flat(int x0, int z0, int x1, int z1, float y, boolean up) {
        return up ? new float[][]{ { x0, y, z0 }, { x0, y, z1 }, { x1, y, z1 }, { x1, y, z0 } } : new float[][]{ { x0, y, z0 }, { x1, y, z0 }, { x1, y, z1 }, { x0, y, z1 } };
    }

    /** Чи цей край — порвані волокна (стовбур тут розділився), а не зріз кори сокирою */
    private static boolean torn(List<Sec> secs, int x, int z, boolean up) {
        for (Sec s : secs) if ((up ? s.hi : s.lo) == null && s.whole(x, z)) return true;
        return false;
    }

    private static float wallShade(Direction d) { return 1 - FLOOR - (d.getAxis() == Direction.Axis.X ? SIDE : 0); }

    /** Місце на текстурі для точки грані (пікс.): бік — висота вздовж V, верх і низ — як лежить; трохи за краєм клітинки — край картинки */
    static float u(Direction d, float[] v) { return in(d.getAxis() == Direction.Axis.X ? v[2] : v[0]); }

    static float v(Direction d, float[] v) { return in(d.getAxis() == Direction.Axis.Y ? v[2] : 16 - v[1]); }

    private static final float EDGE = 0.06F;          // рівно на межі картинки гра бере колір сусідньої — блимали світлі точки

    private static float in(float v) { return Math.max(EDGE, Math.min(16 - EDGE, v)); }
}
