package com.gigongibus.hungrycows.chop;

import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.RigidBody;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.gigongibus.hungrycows.weight.WoodClock;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * РІДИНА У ФІЗИЧНОМУ ДЕРЕВІ (Fij, 2.01: «переходимо до кривих посудин, а точніше всіх, які можна зробити з дерева»): видовбаний стовбур чи шматок, що лежить як
 * завгодно криво. Поверхня води завжди рівна у світі; нахилив — зайве виливається через найнижчий край; вода важить. Рахує `Basin`, лише «вгору» тут — за
 * поворотом тіла.
 */
public final class Ponds {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int SPLASH_EVERY = 5;             // витікає — бризки й звук не частіше разу на стільки тіків
    public static final int RAIN_EVERY = 40;              // дощ: перевіряти раз на стільки тіків …
    public static final double RAIN_STEP = 0.5;           // … і доливати, коли набралось стільки міліметрів
    public static final int FLOOD_EVERY = 10;             // плаває: чи не заливається через край
    private static final int BUSY = 10;                   // велика посудина на ходу перераховується рідше: не більше 1/10 часу
    private static final int SAMPLES = 64;                // нахилилась: звідки тепер куди стікає — за стількома клітинками води
    private static final int MOST = 8_000_000;            // більшого тіла не рахує

    private Ponds() {}

    /** Вода в одній ямці тіла */
    public static final class Pond {
        public Vector3d at;                               // дно ямки в системі тіла (бл.); null — у найбільшу
        public final String kind;
        public float litres;
        // пораховане для теперішнього нахилу (не зберігається)
        public Tank tank;
        public IntOpenHashSet region;
        public double level;
        public final Vector3d mid = new Vector3d();       // середина води (система тіла)

        public Pond(Vector3d at, String kind, float litres) { this.at = at; this.kind = kind; this.litres = litres; mid.set(at == null ? new Vector3d() : at); }

        public double mass() { return litres / com.gigongibus.hungrycows.weight.WoodWeight.UNIT; }
    }

    /** Одне дерево з порожнинами в тілі: клітинки-пікселі в системі тіла */
    public static final class Tank implements Basin.Shape {
        final byte[] grid;
        public final int sx, sy, sz;
        public final Vector3d corner;                            // нижній кут клітинки (0, 0, 0), бл. у системі тіла
        Basin.Slope slope = Basin.UPRIGHT;
        final List<Basin.Pool> pools = new ArrayList<>();
        int drained = -1;
        private Int2IntMap catches;
        private Basin.Slope catchSlope, holdSlope;
        private IntArrayList starts;
        private List<Hold> holds;

        Tank(byte[] grid, int sx, int sy, int sz, Vector3d corner) { this.grid = grid; this.sx = sx; this.sy = sy; this.sz = sz; this.corner = corner; }

        int cell(int x, int y, int z) { return Basin.cell(x - sx / 2, y - sy / 2, z - sz / 2); }
        public int x(int c) { return Basin.x(c) + sx / 2; }
        public int y(int c) { return Basin.y(c) + sy / 2; }
        public int z(int c) { return Basin.z(c) + sz / 2; }

        @Override public int slots() { return grid.length; }
        @Override public int slot(int c) {
            int x = x(c), y = y(c), z = z(c);
            return x < 0 || y < 0 || z < 0 || x >= sx || y >= sy || z >= sz ? -1 : (y * sz + z) * sx + x;
        }

        int type(int x, int y, int z) { return x < 0 || y < 0 || z < 0 || x >= sx || y >= sy || z >= sz ? Basin.OUT : grid[(y * sz + z) * sx + x]; }

        @Override public int at(int from, int to) { return type(x(to), y(to), z(to)); }
        @Override public List<Basin.Pool> pools() { return pools; }
        @Override public void add(Basin.Pool p) { pools.add(p); }
        @Override public void remove(Basin.Pool p) { pools.remove(p); }
        @Override public Basin.Slope slope() { return slope; }
        @Override public void drains(int cell) { drained = cell; }

        public Vector3d local(int c) { return new Vector3d(corner).add((x(c) + 0.5) / 16, (y(c) + 0.5) / 16, (z(c) + 0.5) / 16); }

        /** Клітинка в цій точці тіла; −1 — поза ним чи дерево */
        int cellAt(Vector3d l) {
            int x = (int) Math.floor((l.x - corner.x) * 16), y = (int) Math.floor((l.y - corner.y) * 16), z = (int) Math.floor((l.z - corner.z) * 16);
            return type(x, y, z) == Basin.AIR ? cell(x, y, z) : -1;
        }

        public int cellOf(Vector3d l) { return Math.max(0, cellAt(l)); }

        /** Той самий вигляд, але порожній — подивитись, що скільки тримає */
        private Tank empty() {
            Tank t = new Tank(grid, sx, sy, sz, corner);
            t.slope = slope;
            return t;
        }

        /** Промінь (пікселі сітки) до першого дерева: остання порожня клітинка перед ним; −1 — влучив знадвору; −2 — повз. len[0] — скільки пройшов */
        private int ray(double ox, double oy, double oz, double dx, double dy, double dz, double most, double[] len) {
            double[] o = { ox, oy, oz }, d = { dx, dy, dz };
            int[] size = { sx, sy, sz };
            double in = 0, out = most;
            for (int a = 0; a < 3; a++) {
                if (Math.abs(d[a]) < 1e-9) { if (o[a] < 0 || o[a] >= size[a]) return -2; continue; }
                double t1 = -o[a] / d[a], t2 = (size[a] - o[a]) / d[a];
                in = Math.max(in, Math.min(t1, t2));
                out = Math.min(out, Math.max(t1, t2));
            }
            if (in >= out) return -2;
            int[] c = new int[3], step = new int[3];
            double[] next = new double[3], delta = new double[3];
            for (int a = 0; a < 3; a++) {
                c[a] = Math.max(0, Math.min(size[a] - 1, (int) Math.floor(o[a] + d[a] * (in + 1e-6))));
                step[a] = d[a] > 0 ? 1 : -1;
                delta[a] = Math.abs(d[a]) < 1e-9 ? 1e18 : 1 / Math.abs(d[a]);
                next[a] = Math.abs(d[a]) < 1e-9 ? 1e18 : (c[a] + (d[a] > 0 ? 1 : 0) - o[a]) / d[a];
            }
            int last = -1;
            double t = in;
            while (t < out) {
                int k = type(c[0], c[1], c[2]);
                if (k == Basin.WOOD) { if (len != null) len[0] = t; return last; }
                last = k == Basin.AIR ? cell(c[0], c[1], c[2]) : -1;
                int a = next[0] <= next[1] && next[0] <= next[2] ? 0 : next[1] <= next[2] ? 1 : 2;
                t = next[a];
                next[a] += delta[a];
                c[a] += step[a];
                if (c[a] < 0 || c[a] >= size[a]) break;
            }
            return -2;
        }

        /** Куди стікає те, що падає згори: дно ямки → скільки стовпчиків 1 × 1 піксель над нею відкрито */
        Int2IntMap catches() {
            if (catches != null && catchSlope.same(slope)) return catches;
            Vector3d up = new Vector3d(slope.ux, slope.uy, slope.uz), t1 = new Vector3d(Math.abs(up.x) < 0.9 ? 1 : 0, 0, Math.abs(up.x) < 0.9 ? 0 : 1);
            t1.fma(-t1.dot(up), up).normalize();
            Vector3d t2 = new Vector3d(t1).cross(up).negate(), mid = new Vector3d(sx / 2.0, sy / 2.0, sz / 2.0);
            int[] half = new int[2];
            double high = (Math.abs(up.x) * sx + Math.abs(up.y) * sy + Math.abs(up.z) * sz) / 2 + 1;
            for (int k = 0; k < 2; k++) { Vector3d t = k == 0 ? t1 : t2; half[k] = (int) Math.ceil((Math.abs(t.x) * sx + Math.abs(t.y) * sy + Math.abs(t.z) * sz) / 2); }
            IntArrayList starts = new IntArrayList();
            double o1 = slope.e < 1.0001 ? odd(t1) : 0.5, o2 = slope.e < 1.0001 ? odd(t2) : 0.5;
            for (int j = -half[1]; j < half[1]; j++) for (int i = -half[0]; i < half[0]; i++) {
                Vector3d p = new Vector3d(mid).fma(i + o1, t1).fma(j + o2, t2).fma(high, up);
                starts.add(Math.max(-1, ray(p.x, p.y, p.z, -up.x, -up.y, -up.z, 2 * high, null)));
            }
            catchSlope = slope;
            this.starts = starts;
            return catches = Basin.drops(this, starts);
        }

        /** Стоїть рівно: промінь — серединою клітинки */
        private double odd(Vector3d t) { int n = Math.abs(t.x) > 0.5 ? sx : Math.abs(t.y) > 0.5 ? sy : sz; return (n & 1) == 0 ? 0.5 : 0; }

        /** Налити в найбільші ямки; повертає зайве */
        float fill(String kind, float litres) {
            List<float[]> by = new ArrayList<>();
            for (int sink : catches().keySet()) {
                Tank t = empty();
                Basin.pour(t, sink, kind, 1e9F, false);
                by.add(new float[]{ Float.intBitsToFloat(sink), t.litres() });
            }
            by.sort((a, b) -> Float.compare(b[1], a[1]));
            for (float[] s : by) { if (litres < Basin.EPS) break; litres = Basin.pour(this, Float.floatToRawIntBits(s[0]), kind, litres, true); }
            return litres;
        }

        /** Повні ямки: скільки місця до кожної висоти — для плавання */
        List<Hold> holds() {
            if (holds != null && holdSlope.same(slope)) return holds;
            holds = new ArrayList<>();
            Tank t = empty();
            for (int s : catches().keySet()) Basin.pour(t, s, "", 1e9F, false);
            for (Basin.Pool p : t.pools) holds.add(new Hold(this, p));
            holdSlope = slope;
            return holds;
        }

        float litres() {
            float l = 0;
            for (Basin.Pool p : pools) l += p.litres;
            return l;
        }
    }

    /** Ямка, повна до країв: об'єм і середина всього, що нижче висоти k (пікселі над її дном) */
    public static final class Hold {
        final Vector3d at;                                // дно (бл., система тіла)
        private final double base;                        // висота дна ямки відносно клітинки at
        private final double[] vol;
        private final Vector3d[] mid;
        public final Pond rim;                            // повна до країв — де її поверхня
        public Object surface;                            // … готова до малювання

        Hold(Tank t, Basin.Pool p) {
            rim = new Pond(t.local(p.cell), "", p.litres);
            rim.tank = t;
            rim.region = p.region;
            rim.level = p.level;
            at = t.local(p.cell);
            base = t.slope.h(p.cell) + t.slope.e / 2;     // at — середина клітинки
            int n = (int) Math.ceil(p.level - t.slope.h(p.cell)) + 2;
            vol = new double[n];
            mid = new Vector3d[n];
            for (int i = 0; i < n; i++) mid[i] = new Vector3d();
            for (int c : p.region) {
                double h = t.slope.h(c) + t.slope.e / 2 - base;
                int k = Math.max(0, Math.min(n - 1, (int) Math.round(h + 0.5)));
                vol[k]++;
                mid[k].add(t.x(c) + 0.5, t.y(c) + 0.5, t.z(c) + 0.5);
            }
            for (int i = 1; i < n; i++) { vol[i] += vol[i - 1]; mid[i].add(mid[i - 1]); }
            double k = vol[n - 1] == 0 ? 0 : p.litres / vol[n - 1];
            for (int i = 0; i < n; i++) { if (vol[i] > 0) mid[i].div(vol[i] * 16).add(t.corner); vol[i] *= k; }
        }
    }

    /** Ямки, дно яких нижче рівня води довкола */
    public static List<Hold> afloat(WoodBodyEntity e) {
        RigidBody b = e.body;
        if (tanks(b).isEmpty() || !e.isInWater() && !e.level().containsAnyLiquid(e.getBoundingBox())) return List.of();
        if (b.settled != tanks(b) || b.slope == null) settle(b);
        List<Hold> l = new ArrayList<>();
        for (Tank t : tanks(b)) for (Hold h : t.holds()) {
            Vector3d w = b.toWorld(h.at.x, h.at.y, h.at.z, new Vector3d());
            if (surface(e.level(), w.x, w.y, w.z) > w.y) l.add(h);
        }
        return l;
    }

    /** Плаває: де й скільки води (т) витісняє порожнина нижче рівня води довкола — тому видовбане тримається на воді, як човен */
    public static List<Pond> sunk(WoodBodyEntity e) {
        RigidBody b = e.body;
        List<Pond> l = new ArrayList<>();
        if (tanks(b).isEmpty()) return l;
        if (b.settled != tanks(b) || b.slope == null) settle(b);
        for (Tank t : tanks(b)) for (Hold h : t.holds()) {
            Vector3d w = b.toWorld(h.at.x, h.at.y, h.at.z, new Vector3d());
            double s = surface(e.level(), w.x, w.y, w.z);
            if (s == Double.NEGATIVE_INFINITY) continue;
            double up = (s - w.y) * 16;
            int k = Math.max(0, Math.min(h.vol.length - 1, (int) up)), n = Math.min(h.vol.length - 1, k + 1);
            double f = Math.max(0, Math.min(1, up - k));
            Pond p = new Pond(new Vector3d(h.mid[n]), Vessel.WATER, (float) (h.vol[k] + (h.vol[n] - h.vol[k]) * f));
            if (p.litres > Basin.EPS) l.add(p);
        }
        return l;
    }

    // ================= тіло =================

    /** Видовбані дерева тіла; пам'ятаються, поки частини ті самі */
    public static List<Tank> tanks(RigidBody b) {
        if (b.tanks != null) return b.tanks;
        List<Tank> l = new ArrayList<>();
        boolean[] in = new boolean[b.parts.size()];
        for (int i = 0; i < in.length; i++) {
            Part p = b.parts.get(i);
            if (in[i] || p.gone || p.piece == null || p.piece.dug == null) continue;
            List<Hollow.Member> all = Hollow.of(b, i);
            int[] lo = { 0, 0, 0 }, hi = { 0, 0, 0 };
            for (Hollow.Member m : all) {
                in[m.id()] = true;
                int[] at = { m.x(), m.y(), m.z() }, s = { m.w().sx, m.w().sy, m.w().sz };
                for (int a = 0; a < 3; a++) { lo[a] = Math.min(lo[a], at[a]); hi[a] = Math.max(hi[a], at[a] + s[a]); }
            }
            int sx = hi[0] - lo[0], sy = hi[1] - lo[1], sz = hi[2] - lo[2];
            if ((long) sx * sy * sz > MOST || Math.max(sx, Math.max(sy, sz)) > 1000) continue;
            byte[] g = new byte[sx * sy * sz];
            java.util.Arrays.fill(g, (byte) Basin.OUT);
            for (Hollow.Member m : all) for (int y = 0; y < m.w().sy; y++) for (int z = 0; z < m.w().sz; z++) {
                int row = ((m.y() - lo[1] + y) * sz + m.z() - lo[2] + z) * sx + m.x() - lo[0];
                if (m.w().plain()) java.util.Arrays.fill(g, row, row + m.w().sx, (byte) Basin.WOOD);
                else for (int x = 0; x < m.w().sx; x++) g[row + x] = (byte) (m.w().wood(x, y, z) ? Basin.WOOD : Basin.AIR);
            }
            l.add(new Tank(g, sx, sy, sz, new Vector3d(p.c).sub(p.hx, p.hy, p.hz).add(lo[0] / 16.0, lo[1] / 16.0, lo[2] / 16.0)));
        }
        return b.tanks = l;
    }

    private static Basin.Slope slope(RigidBody b) {
        Basin.Slope s = new Basin.Slope(b.rot.get(0, 1), b.rot.get(1, 1), b.rot.get(2, 1));
        return s.uy == 1 ? Basin.UPRIGHT : s;
    }

    /** Чи є що перераховувати: повернулось або його різали */
    private static boolean moved(RigidBody b) { return b.settled != tanks(b) || b.slope == null || !b.slope.same(slope(b)); }

    /** Велика порожнина крутиться: перераховувати не частіше, ніж забирає десяту частину часу */
    private static boolean busy(RigidBody b) {
        return b.settled == tanks(b) && b.slope != null && b.ponds.stream().noneMatch(p -> p.tank == null) && System.nanoTime() - b.settledAt < b.settleCost * BUSY;
    }

    private static void aim(RigidBody b) {
        Basin.Slope s = slope(b);
        for (Tank t : tanks(b)) { t.slope = s; t.pools.clear(); t.drained = -1; }
        b.slope = s;
        b.settled = tanks(b);
        b.settledAt = System.nanoTime();
    }

    private static void spill(RigidBody b, Vector3d local, String kind, float litres) {
        if (litres < Basin.EPS) return;
        b.spilled += litres;
        b.spilledKind = kind;
        b.spilledAt = b.toWorld(local.x, local.y, local.z, new Vector3d());
    }

    /** Вся вода тіла шукає рівень за теперішнього повороту; зайве — витекло */
    public static void settle(RigidBody b) {
        List<Pond> was = b.ponds;
        aim(b);
        for (Pond p : was) {
            Tank t = null;
            int start = -1;
            if (p.at == null) for (Tank o : tanks(b)) { t = o; p.litres = o.fill(p.kind, p.litres); if (p.litres < Basin.EPS) break; }
            if (p.at == null) { spill(b, t == null ? b.com : t.local(t.drained < 0 ? t.cell(t.sx / 2, t.sy - 1, t.sz / 2) : t.drained), p.kind, p.litres); continue; }
            for (Tank o : tanks(b)) { start = o.cellAt(p.at); if (start >= 0) { t = o; break; } }
            if (t == null) { spill(b, p.at, p.kind, p.litres); continue; }
            Int2IntMap to = new Int2IntOpenHashMap();
            int lost = 0;
            if (p.region != null && p.tank == t && !p.region.isEmpty()) {       // кожна порція води — туди, куди вона тепер стікає
                int step = Math.max(1, p.region.size() / SAMPLES), i = 0;
                for (int c : p.region) if (i++ % step == 0) { int s = Basin.descend(t, c); if (s < 0) lost++; else ((Int2IntOpenHashMap) to).addTo(s, 1); }
            } else { int s = Basin.descend(t, start); if (s < 0) lost = 1; else to.put(s, 1); }
            int all = lost;
            for (int n : to.values()) all += n;
            float rest = p.litres * lost / all;
            // кілька порцій в одну ямку — одним разом: спершу найбільша, решта — до неї
            List<int[]> by = new ArrayList<>();
            for (var e : to.int2IntEntrySet()) by.add(new int[]{ e.getIntKey(), e.getIntValue() });
            by.sort((x, y) -> y[1] - x[1]);
            if (by.size() > 1 && t.pools.isEmpty()) {          // спершу — усе в найбільшу: якщо вийшла одна вода на всі, так воно й є
                float over = Basin.pour(t, by.get(0)[0], p.kind, p.litres - rest, false);
                boolean one = t.pools.size() == 1;
                for (int[] e : by) one &= t.pools.size() == 1 && t.pools.get(0).region.contains(e[0]);
                if (one) { rest += over; by.clear(); } else { t.pools.clear(); t.drained = -1; }
            }
            Map<Integer, Float> more = new HashMap<>();
            next:
            for (int[] e : by) {
                float l = p.litres * e[1] / all;
                for (Basin.Pool q : t.pools) if (q.region.contains(e[0])) { more.merge(q.cell, l, Float::sum); continue next; }
                rest += Basin.pour(t, e[0], p.kind, l, false);
            }
            for (var e : more.entrySet()) rest += Basin.pour(t, e.getKey(), p.kind, e.getValue(), false);
            spill(b, t.drained < 0 ? p.at : t.local(t.drained), p.kind, rest);
        }
        gather(b);
    }

    /** Ямки → вода тіла, її вага */
    private static void gather(RigidBody b) {
        List<Pond> now = new ArrayList<>();
        for (Tank t : tanks(b)) for (Basin.Pool q : t.pools) {
            Pond p = new Pond(t.local(q.cell), q.kind, q.litres);
            p.tank = t;
            p.region = q.region;
            p.level = q.level;
            Vector3d sum = new Vector3d();
            double all = 0;
            for (int c : q.region) { double k = t.slope.part(q.level - t.slope.h(c)); all += k; sum.add((t.x(c) + 0.5) * k, (t.y(c) + 0.5) * k, (t.z(c) + 0.5) * k); }
            if (all > 0) p.mid.set(sum.div(all * 16).add(t.corner));
            now.add(p);
        }
        b.ponds = now;
        b.settleCost = Math.max(b.settleCost / 2, System.nanoTime() - b.settledAt);
        b.weigh();
    }

    /** Вода тіла — назад у ямки (перед тим, як долити чи зачерпнути) */
    private static void open(RigidBody b) {
        if (moved(b) || b.ponds.stream().anyMatch(p -> p.tank == null)) settle(b);
    }

    /** Налити в тіло, куди влізе; зайве витікає */
    public static void add(WoodBodyEntity e, Vessel.Liquid l) {
        if (l == null) return;
        e.body.ponds = new ArrayList<>(e.body.ponds);
        e.body.ponds.add(new Pond(null, l.kind(), l.litres()));
        settle(e.body);
        e.syncPonds();
    }

    /** Уся рідина тіла разом (різні — та, якої більше); тіло лишається порожнім */
    public static Vessel.Liquid take(RigidBody b) {
        Vessel.Liquid l = all(b);
        b.ponds = new ArrayList<>();
        return l;
    }

    /** Забрати всю воду з тіла ямками */
    public static List<Pond> out(RigidBody b) {
        open(b);
        List<Pond> l = b.ponds;
        b.ponds = new ArrayList<>();
        return l;
    }

    public static Vessel.Liquid all(RigidBody b) {
        Map<String, Float> by = new HashMap<>();
        for (Pond p : b.ponds) by.merge(p.kind, p.litres, Float::sum);
        String most = null;
        for (String k : by.keySet()) if (most == null || by.get(k) > by.get(most)) most = k;
        return most == null ? null : new Vessel.Liquid(most, by.get(most));
    }

    /** Тіло розділили (та сама система координат): вода — туди, де лишилась її частина порожнини */
    public static void share(RigidBody from, List<RigidBody> to) {
        List<Pond> was = from.ponds;
        if (was.isEmpty() || to.isEmpty()) return;
        from.ponds = new ArrayList<>();
        for (Pond p : was) {
            int[] n = new int[to.size()];
            Vector3d[] low = new Vector3d[n.length];
            double[] h = new double[n.length];
            int all = 0;
            List<Vector3d> cells = new ArrayList<>();
            if (p.region != null) for (int c : p.region) cells.add(p.tank.local(c)); else cells.add(p.at);
            for (Vector3d c : cells) {
                all++;
                for (int i = 0; i < n.length; i++) {
                    boolean in = false;
                    for (Tank t : tanks(to.get(i))) in |= t.cellAt(c) >= 0;
                    if (!in) continue;
                    double y = from.rot.transform(new Vector3d(c)).y;
                    if (n[i]++ == 0 || y < h[i]) { h[i] = y; low[i] = c; }
                    break;
                }
            }
            float left = p.litres;
            for (int i = 0; i < n.length; i++) if (n[i] > 0) { float l = p.litres * n[i] / all; to.get(i).ponds.add(new Pond(low[i], p.kind, l)); left -= l; }
            if (left > p.litres * 0.001F) spill(to.get(0), p.at, p.kind, left);
        }
    }

    // ================= щотіку (сервер) =================

    public static void tick(WoodBodyEntity e) {
        RigidBody b = e.body;
        ServerLevel level = (ServerLevel) e.level();
        int clock = e.tickCount + e.getId();
        boolean changed = false;
        if (!b.ponds.isEmpty() && moved(b) && !busy(b)) { settle(b); changed = true; }
        if (clock % RAIN_EVERY == 0) changed |= rain(e, level);
        if (b.inWater && clock % FLOOD_EVERY == 0) changed |= flood(e, level);
        if (b.spilled > 0.1F && clock % SPLASH_EVERY == 0) {
            Vessel.splash(level, new Vec3(b.spilledAt.x, b.spilledAt.y, b.spilledAt.z), b.spilledKind, b.spilled);
            b.spilled = 0;
        }
        if (changed) e.syncPonds();
    }

    /** Чи падає тут дощ (не сніг): біом і жодного блока вгорі; top — верх посудини */
    public static boolean rains(ServerLevel level, int x, double top, int z) {
        BlockPos at = BlockPos.containing(x, top, z);
        return level.isLoaded(at) && level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) <= Math.ceil(top - 1e-3) && level.getBiome(at).value().getPrecipitationAt(at) == Biome.Precipitation.RAIN;
    }

    /** Дерево над цим блоком (гра купи й фізичні тіла дахом не вважає) — дощ не пройде крізь нього, а повз — пройде */
    public static final class Shade {
        private final List<WoodPileBlockEntity> piles = new ArrayList<>();
        private final ServerLevel level;
        private final WoodBodyEntity self;
        private final boolean bodies;
        public final boolean open;

        public Shade(ServerLevel level, int x, double top, int z, WoodBodyEntity self) {
            this.level = level;
            this.self = self;
            open = rains(level, x, top, z);
            if (!open) { bodies = false; return; }
            for (var be : level.getChunk(x >> 4, z >> 4).getBlockEntities().values())
                if (be instanceof WoodPileBlockEntity p && p.getBlockPos().getX() == x && p.getBlockPos().getZ() == z && p.getBlockPos().getY() >= top - 1e-3) piles.add(p);
            var near = com.gigongibus.hungrycows.phys.BodyCollision.near(level, new net.minecraft.world.phys.AABB(x, top, z, x + 1, top + HIGH, z + 1));
            bodies = near.stream().anyMatch(b -> b != self);
        }

        public boolean over(double x, double y, double z) {
            int px = (int) Math.floor((x - Math.floor(x)) * 16), pz = (int) Math.floor((z - Math.floor(z)) * 16);
            for (WoodPileBlockEntity p : piles) for (WoodPiece w : p.pieces())
                if (px >= w.x && px < w.x + w.sx && pz >= w.z && pz < w.z + w.sz) for (int i = 0; i < w.sy; i++) if (w.wood(px - w.x, i, pz - w.z) || w.garden != null && w.garden.soil(px - w.x, i, pz - w.z)) return true;
            return bodies && com.gigongibus.hungrycows.phys.BodyBlocks.between(level, new Vec3(x, y, z), new Vec3(x, y + HIGH, z), self);
        }
    }

    private static final double HIGH = 64;                // чи висить над посудиною фізичне дерево: на стільки блоків угору

    /** Скільки літрів з такої площі (стовпчиків 1 × 1 піксель); менше за найменше, що рахується, — зрідка, але стільки ж у середньому */
    static float fallen(ServerLevel level, double mm, int columns) {
        float l = (float) (mm * columns / 256), least = Basin.EPS * 2;
        return l >= least ? l : level.random.nextFloat() < l / least ? least : 0;
    }

    private static boolean rain(WoodBodyEntity e, ServerLevel level) {
        double now = WoodClock.rainMm(level), mm = now - e.rainSeen;
        if (e.rainSeen < 0 || mm < 0) { e.rainSeen = now; return false; }
        if (mm < RAIN_STEP) return false;
        e.rainSeen = now;
        RigidBody b = e.body;
        if (tanks(b).isEmpty()) return false;
        open(b);
        if (b.ponds.isEmpty()) aim(b);
        double top = b.aabb()[4];
        boolean any = false;
        Map<Long, Shade> sky = new HashMap<>();
        for (Tank t : tanks(b)) {
            t.catches();
            IntArrayList wet = new IntArrayList();
            for (int c : t.starts) {
                if (c < 0) continue;
                Vector3d l = t.local(c), w = b.toWorld(l.x, l.y, l.z, new Vector3d());
                int x = (int) Math.floor(w.x), z = (int) Math.floor(w.z);
                Shade s = sky.computeIfAbsent((long) x << 32 | z & 0xFFFFFFFFL, k -> new Shade(level, x, top, z, e));
                if (s.open && !s.over(w.x, top, w.z)) wet.add(c);
            }
            for (var c : (wet.size() == t.starts.size() ? t.catches() : Basin.drops(t, wet)).int2IntEntrySet()) {
                float litres = fallen(level, mm, c.getIntValue());
                if (litres <= 0) continue;
                Basin.pour(t, c.getIntKey(), Vessel.WATER, litres, false);      // повна — дощ стікає через край
                any = true;
            }
        }
        if (any) gather(b);
        return any;
    }

    /** Плаває чи лежить на дні: край нижче рівня води довкола — заливається (Fij: «реалістично») */
    private static boolean flood(WoodBodyEntity e, ServerLevel level) {
        RigidBody b = e.body;
        if (tanks(b).isEmpty()) return false;
        open(b);
        if (b.ponds.isEmpty()) aim(b);
        boolean any = false;
        for (Tank t : tanks(b)) for (int sink : t.catches().keySet()) {
            Tank full = t.empty();
            full.pools.addAll(t.pools);
            float had = full.litres();
            Basin.pour(full, sink, Vessel.WATER, 1e6F, false);
            if (full.drained < 0 || full.litres() - had < 0.05F) continue;
            Vector3d l = t.local(full.drained), w = b.toWorld(l.x, l.y, l.z, new Vector3d());
            if (surface(level, w.x, w.y, w.z) <= w.y) continue;
            t.pools.clear();
            t.pools.addAll(full.pools);
            any = true;
        }
        if (any) gather(b);
        return any;
    }

    /** Рівень води світу над точкою; −∞ — точка не у воді */
    public static double surface(Level level, double x, double y, double z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(Math.floor(x), Math.floor(y), Math.floor(z));
        double s = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 16; i++, p.move(0, 1, 0)) {
            FluidState f = level.getFluidState(p);
            if (!f.is(FluidTags.WATER)) break;
            s = p.getY() + f.getHeight(level, p);
        }
        return s > y ? s : Double.NEGATIVE_INFINITY;
    }

    // ================= прицілитись =================

    /** Куди в порожнину дивиться: {яка посудина, клітинка (−1 — клацнув по дереву знадвору), відстань ×1000}; null — повз */
    public static int[] pick(RigidBody b, Vec3 eye, Vec3 look, double reach) {
        Vector3d o = b.toLocal(new Vector3d(eye.x, eye.y, eye.z), new Vector3d()), d = b.rot.transformTranspose(new Vector3d(look.x, look.y, look.z));
        int[] best = null;
        List<Tank> all = tanks(b);
        for (int i = 0; i < all.size(); i++) {
            Tank t = all.get(i);
            double[] len = { 0 };
            int c = t.ray((o.x - t.corner.x) * 16, (o.y - t.corner.y) * 16, (o.z - t.corner.z) * 16, d.x, d.y, d.z, reach * 16, len);
            if (c == -2 || best != null && len[0] / 16 * 1000 >= best[2]) continue;
            best = new int[]{ i, c, (int) (len[0] / 16 * 1000) };
        }
        return best;
    }

    /** Посудина й клітинка — у пакет гравця (`TurnPacket.POUR`): x — яка посудина, y — рівень (−1 — по дереву знадвору), z — місце на ньому */
    public static BlockPos pack(int tank, int cell) { return cell < 0 ? new BlockPos(tank, -1, 0) : new BlockPos(tank, cell >> 20, cell & 0xFFFFF); }

    public static int unpack(BlockPos p) { return p.getY() << 20 | p.getZ() & 0xFFFFF; }

    /** Чи тримає тіло хоч щось — інакше відро поводиться, як завжди */
    public static boolean holds(WoodBodyEntity e, int tank) {
        if (e.level().isClientSide && !e.pondsTag().isEmpty()) view(e); else if (moved(e.body)) settle(e.body);
        Tank t = tanks(e.body).get(tank);
        return !t.pools.isEmpty() || !t.catches().isEmpty();
    }

    /** Ямка, в яку ллють чи з якої черпають: за клітинкою, інакше — найбільша; −1 — не тримає */
    static int sink(Tank t, int cell) {
        if (cell >= 0 && t.at(cell, cell) == Basin.AIR) { int s = Basin.descend(t, cell); if (s >= 0) return s; }
        int best = -1;
        float most = 0;
        for (int s : t.catches().keySet()) { Tank x = t.empty(); Basin.pour(x, s, "", 1e9F, false); if (x.litres() > most) { most = x.litres(); best = s; } }
        return best;
    }

    /** Відкрити посудину тіла, щоб долити чи зачерпнути; потім — done */
    static Tank begin(WoodBodyEntity e, int tank) {
        open(e.body);
        if (e.body.ponds.isEmpty()) aim(e.body);
        return tank < 0 || tank >= tanks(e.body).size() ? null : tanks(e.body).get(tank);
    }

    static void done(WoodBodyEntity e) {
        gather(e.body);
        e.syncPonds();
    }

    // ================= форма в руках: довша за блок =================

    /** Скільки літрів тримають ці частини разом, якщо «вгору» — d, і чи це посудина */
    public static float capacity(RigidBody b, net.minecraft.core.Direction d) {
        float l = 0;
        for (Tank t : tanks(b)) {
            Tank x = t.empty();
            x.slope = new Basin.Slope(d.getStepX(), d.getStepY(), d.getStepZ());
            for (int s : x.catches().keySet()) Basin.pour(x, s, "", 1e9F, false);
            l += x.litres();
        }
        return l;
    }

    // ================= зберегти, передати =================

    public static ListTag save(List<Pond> l) {
        ListTag t = new ListTag();
        for (Pond p : l) {
            CompoundTag c = new CompoundTag();
            if (p.at != null) { c.putDouble("X", p.at.x); c.putDouble("Y", p.at.y); c.putDouble("Z", p.at.z); }
            c.putString("Kind", p.kind);
            c.putFloat("L", p.litres);
            t.add(c);
        }
        return t;
    }

    public static List<Pond> load(ListTag t) {
        List<Pond> l = new ArrayList<>();
        for (Tag x : t) {
            CompoundTag c = (CompoundTag) x;
            l.add(new Pond(c.contains("X") ? new Vector3d(c.getDouble("X"), c.getDouble("Y"), c.getDouble("Z")) : null, c.getString("Kind"), c.getFloat("L")));
        }
        return l;
    }

    /** Гравцю: вода за теперішнім нахилом (порахована за тим, що сказав сервер) */
    public static List<Pond> view(WoodBodyEntity e) {
        ListTag t = e.pondsTag();
        if (t.isEmpty()) return List.of();
        RigidBody b = e.body;
        if (e.pondsSeen != t || moved(b) && !busy(b) || b.ponds.isEmpty()) {
            b.ponds = load(t);
            settle(b);
            b.spilled = 0;
            e.pondsSeen = t;
            e.clientPonds = null;
        }
        return b.ponds;
    }
}
