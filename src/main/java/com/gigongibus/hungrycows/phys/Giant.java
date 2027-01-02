package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.fell.TreeShape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ТОВСТИЙ СТОВБУР — ОДИН (Fij, 2.01: «щоб у великій ялині, якщо її розрізати, були не 4 різні стовпи, а один великий»). Стовбур 2×2 (велика ялина, темний
 * дуб) і далі складений з чотирьох колод, але кожна пам'ятає, з якого боку від неї серцевина (`WoodPiece.heart`): кільця на зрізі — одні на всіх, лінія
 * сокири — крізь усю товщину, і відпадає цілий кругляк. Позначку дає дерево, коли падає; колоди, які гравець поставив поруч сам, — окремі.
 */
public final class Giant {
    private Giant() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    // Скільки сили треба: сума за всі чверті, крізь які йде лінія (упоперек 4 × 0,95 — чотири повні удари; Fij: «давай»)
    public static final double SPLIT_APART = 0.6;      // розколоті вздовж половинки розходяться з такою швидкістю (бл./с)
    private static final double EPS = 0.02;
    private static final int MAX = 64;                 // стільки блоків одного стовбура (не з поваленого дерева) піднімається разом

    /** Чверть номер k (x + 2z) стовбура, що стоїть: де в неї серцевина */
    public static int heart(int k) {
        return 1 << ((k & 1) == 0 ? Direction.EAST : Direction.WEST).get3DDataValue() | 1 << ((k >> 1 & 1) == 0 ? Direction.SOUTH : Direction.NORTH).get3DDataValue();
    }

    /** Колода дерева, що стоїть: чверть велетня (0 — звичайна) */
    public static int heart(BlockGetter level, BlockPos pos) {
        BlockPos[] q = TreeShape.quad(level, pos);
        if (q != null) for (int k = 0; k < 4; k++) if (pos.equals(q[k])) return heart(k);
        return 0;
    }

    // ---------- фізичне тіло ----------

    /** Де (у системі тіла) проходить серцевина вздовж осі a */
    private static double line(Part p, WoodPiece w, Direction.Axis a) {
        return p.c(a.ordinal()) - p.h(a.ordinal()) + (WoodPiece.FULL - w.inBig(a)) / 16.0;
    }

    /** Усі частини того самого товстого стовбура, що тримаються за частину i (вона — перша); не велетень — лише вона */
    public static List<Integer> members(RigidBody b, int i) {
        List<Integer> l = new ArrayList<>(List.of(i));
        WoodPiece w = BodyChop.pieceOf(b.parts.get(i));
        if (w == null || w.heart == 0) return l;
        boolean[] in = new boolean[b.parts.size()];
        in[i] = true;
        for (int k = 0; k < l.size(); k++) for (int j : BodyChop.attached(b, l.get(k), in)) {
            Part o = b.parts.get(j);
            WoodPiece n = BodyChop.pieceOf(o);
            if (n == null || n.heart == 0 || n.grain != w.grain || !n.wood.equals(w.wood)) continue;
            boolean same = true;
            for (Direction.Axis a : Direction.Axis.values()) if (a != w.grain) same &= Math.abs(line(o, n, a) - line(b.parts.get(i), w, a)) < EPS;
            if (!same) continue;
            in[j] = true;
            l.add(j);
        }
        return l;
    }

    private static double lo(Part p, int a) { return p.c(a) - p.h(a); }
    private static double hi(Part p, int a) { return p.c(a) + p.h(a); }

    /** Крізь що йде лінія: частини, які вона ділить, і ті, що впираються в неї з того самого боку, що й частина i (лінія рівно на стику) */
    private static List<Integer> crossing(RigidBody b, List<Integer> all, int i, int a, double plane) {
        double side = b.parts.get(i).c(a) - plane;
        List<Integer> l = new ArrayList<>();
        for (int k : all) {
            Part p = b.parts.get(k);
            if (lo(p, a) < plane - EPS && hi(p, a) > plane + EPS || (side < 0 ? Math.abs(hi(p, a) - plane) : Math.abs(lo(p, a) - plane)) <= EPS) l.add(k);
        }
        return l;
    }

    private static double plane(RigidBody b, int i, int a, int at) { return lo(b.parts.get(i), a) + at / 16.0; }

    /**
     * Межі всього, крізь що пройде лінія (у системі тіла): {x0, y0, z0, x1, y1, z1}; null — рубається лише сама частина i. Для рамки.
     */
    public static double[] bounds(RigidBody b, int i, Direction.Axis axis, int at) {
        List<Integer> all = members(b, i);
        if (all.size() < 2) return null;
        int a = axis.ordinal();
        double plane = plane(b, i, a, at);
        double[] r = { 1e9, 1e9, 1e9, -1e9, -1e9, -1e9 };
        for (int k : crossing(b, all, i, a, plane)) for (int x = 0; x < 3; x++) {
            r[x] = Math.min(r[x], lo(b.parts.get(k), x));
            r[x + 3] = Math.max(r[x + 3], hi(b.parts.get(k), x));
        }
        r[a] = r[a + 3] = plane;
        return r;
    }

    /** Скільки пікселів товстого стовбура ще є за частиною i у бік sign упоперек волокон */
    public static int beyond(RigidBody b, int i, Direction.Axis axis, int sign) {
        Part p = b.parts.get(i);
        int a = axis.ordinal();
        double far = sign < 0 ? lo(p, a) : hi(p, a), from = far;
        for (int k : members(b, i)) far = sign < 0 ? Math.min(far, lo(b.parts.get(k), a)) : Math.max(far, hi(b.parts.get(k), a));
        return (int) Math.round(Math.abs(far - from) * 16);
    }

    /** Удар сокирою по товстому стовбуру; null — тут він звичайний (рубає `BodyChop`) */
    static Chopping.Result chop(ServerLevel level, WoodBodyEntity e, int i, WoodPiece w, Direction.Axis axis, int at, float power) {
        RigidBody b = e.body;
        List<Integer> all = members(b, i);
        if (all.size() < 2) return null;
        int a = axis.ordinal();
        boolean across = axis == w.grain, seam = at == 0 || at == w.size(axis);
        if (seam && !BodyChop.seam(b, i, a, at == 0 ? -1 : 1)) return Chopping.Result.NONE;
        double plane = plane(b, i, a, at);
        List<Integer> cross = crossing(b, all, i, a, plane);
        if (cross.size() < 2 && !seam) return null;
        // засічка спільна: скільки вже вклали саме в цю лінію
        float need = 0, before = 0;
        Map<Integer, WoodPiece> now = new HashMap<>();
        for (int k : cross) {
            Part p = b.parts.get(k);
            WoodPiece n = BodyChop.pieceOf(p).copy();
            n.moist = p.moist();
            need += Chopping.need(n, axis);
            int here = (int) Math.round((plane - lo(p, a)) * 16);
            if (here > 0 && here < n.size(axis)) {
                if (n.notchAxis == a && n.notchAt == here) before = Math.max(before, n.notch);
                n.notchAt = here;
                n.notchAxis = a;
                now.put(k, n);
            }
        }
        int key = BodyChop.seamKey(b.parts.get(i), a, at == 0 ? -1 : 1) * 31 + (int) Math.round(plane * 16);
        if (now.isEmpty() && e.seamKey == key) before = e.seamForce;
        float force = before + power;
        if (force < need) {
            if (now.isEmpty()) { e.seamKey = key; e.seamForce = force; return Chopping.Result.STUCK; }
            for (WoodPiece n : now.values()) n.notch = force;
            BodyChop.carved(e, now);
            return Chopping.Result.STUCK;
        }
        Vector3d mid = new Vector3d(b.parts.get(i).c);
        for (Direction.Axis o : Direction.Axis.values()) if (o != w.grain) mid.setComponent(o.ordinal(), line(b.parts.get(i), w, o));
        mid.setComponent(a, plane);
        List<Part> old = new ArrayList<>(), fresh = new ArrayList<>();
        for (int k : all) {
            Part p = b.parts.get(k);
            WoodPiece n = BodyChop.pieceOf(p).copy();
            n.moist = p.moist();
            int here = (int) Math.round((plane - lo(p, a)) * 16);
            if (here > 0 && here < n.size(axis)) {
                old.add(p);
                for (WoodPiece half : n.split(axis, here, 0)) fresh.add(Part.piece(half, BodyChop.cellOf(p)));
            } else if (!across && (here == 0 || here == n.size(axis))) {             // розкололи якраз по серцевині: назад не зростеться
                old.add(p);
                n.cut |= (byte) (1 << Direction.fromAxisAndDirection(axis, here == 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE).get3DDataValue());
                fresh.add(Part.piece(n, BodyChop.cellOf(p)));
            }
        }
        b.parts.removeAll(old);
        b.parts.addAll(fresh);
        if (across) BodyChop.through(b, mid, axis);                                  // гілка, що росла впритул до стовбура, — разом із ним
        BodyChop.rebuild(level, e, -1, List.of(), mid, axis, power, false, across ? BlockSeam.PART_SPEED : SPLIT_APART);
        return Chopping.Result.CLEAN;
    }

    // ---------- блоки (купи) ----------

    private static boolean reaches(WoodPiece w, Direction d) {
        int lo = w.pos(d.getAxis()), hi = lo + w.size(d.getAxis());
        return d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? hi == WoodPiece.FULL : lo == 0;
    }

    /** Сусідня чверть того самого стовбура з боку d (не відколота): її шматок; null — немає. Видно з самих шматків, тож знає і гра гравця */
    public static WoodPiece mate(BlockGetter level, BlockPos pos, WoodPiece w, Direction d) {
        if (w.heart == 0 || !w.heartTo(d) || (w.cut >> d.get3DDataValue() & 1) != 0 || !reaches(w, d)) return null;
        if (!(level.getBlockEntity(pos.relative(d)) instanceof WoodPileBlockEntity pile) || pile.strings() > 0) return null;
        Direction back = d.getOpposite();
        for (WoodPiece o : pile.pieces()) {
            if (!o.heartTo(back) || o.grain != w.grain || !o.wood.equals(w.wood) || (o.cut >> back.get3DDataValue() & 1) != 0 || !reaches(o, back)) continue;
            boolean over = true;
            for (Direction.Axis a : Direction.Axis.values()) {
                if (a == d.getAxis()) continue;
                over &= o.pos(a) < w.pos(a) + w.size(a) && w.pos(a) < o.pos(a) + o.size(a);
                if (a != w.grain) for (Direction s : new Direction[]{ Direction.fromAxisAndDirection(a, Direction.AxisDirection.NEGATIVE), Direction.fromAxisAndDirection(a, Direction.AxisDirection.POSITIVE) })
                    over &= o.heartTo(s) == w.heartTo(s);
            }
            if (over) return o;
        }
        return null;
    }

    /** Чи тримається за цей шматок ще хоч одна чверть */
    public static boolean joined(BlockGetter level, BlockPos pos, WoodPiece w) {
        if (w.heart != 0) for (Direction d : Direction.values()) if (mate(level, pos, w, d) != null) return true;
        return false;
    }

    /** Чверті в цьому ж ряду: зсув у пікселях від клітинки pos → шматок */
    private static Map<BlockPos, WoodPiece> ring(BlockGetter level, BlockPos pos, WoodPiece w) {
        Map<BlockPos, WoodPiece> m = new HashMap<>();
        m.put(pos, w);
        for (int step = 0; step < 2; step++) for (var en : List.copyOf(m.entrySet())) for (Direction d : Direction.values()) {
            BlockPos n = en.getKey().relative(d);
            WoodPiece o = m.containsKey(n) ? null : mate(level, en.getKey(), en.getValue(), d);
            if (o != null) m.put(n, o);
        }
        return m;
    }

    /** Те саме, що `bounds` для тіла, — у пікселях від клітинки pos */
    public static double[] bounds(BlockGetter level, BlockPos pos, WoodPiece w, Direction.Axis axis, int at) {
        Map<BlockPos, WoodPiece> m = ring(level, pos, w);
        if (m.size() < 2) return null;
        double[] r = { 1e9, 1e9, 1e9, -1e9, -1e9, -1e9 };
        int plane = w.pos(axis) + at;
        m.forEach((p, o) -> {
            int off = p.get(axis) * 16 - pos.get(axis) * 16 + o.pos(axis);
            boolean touch = o == w || off < plane && off + o.size(axis) > plane || (at == 0 ? off == plane : at == w.size(axis) && off + o.size(axis) == plane);
            if (touch) for (Direction.Axis a : Direction.Axis.values()) {
                int s = (p.get(a) - pos.get(a)) * 16 + o.pos(a);
                r[a.ordinal()] = Math.min(r[a.ordinal()], s);
                r[a.ordinal() + 3] = Math.max(r[a.ordinal() + 3], s + o.size(a));
            }
        });
        r[axis.ordinal()] = r[axis.ordinal() + 3] = plane;
        return r;
    }

    public static int beyond(BlockGetter level, BlockPos pos, WoodPiece w, Direction.Axis axis, int sign) {
        WoodPiece o = axis == w.grain ? null : mate(level, pos, w, Direction.fromAxisAndDirection(axis, sign < 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE));
        return o == null ? 0 : o.size(axis);
    }

    /** Увесь товстий стовбур, у якому лежить шматок, — знову фізичним тілом, на тому самому місці */
    public static WoodBodyEntity raise(ServerLevel level, BlockPos pos, WoodPiece w) {
        WoodBodyEntity e = Physics.raise(level, pos);
        if (e != null) return e;
        Set<BlockPos> all = new HashSet<>(Set.of(pos));
        List<BlockPos> q = new ArrayList<>(List.of(pos));
        for (int k = 0; k < q.size() && all.size() < MAX; k++) {
            BlockPos p = q.get(k);
            if (!(level.getBlockEntity(p) instanceof WoodPileBlockEntity pile)) continue;
            for (WoodPiece o : pile.pieces()) if (o.heart != 0) for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d);
                if ((mate(level, p, o, d) != null || d.getAxis() == o.grain && level.getBlockEntity(n) instanceof WoodPileBlockEntity && BlockSeam.seam(level, p, o, o.grain, d.getAxisDirection().getStep())) && all.add(n)) q.add(n);
            }
        }
        return Physics.lift(level, List.copyOf(all), List.of(), pos);
    }

    /** Удар по товстому стовбуру, що лежить блоками: він стає тілом і рубається тілом. null — шматок звичайний */
    public static Chopping.Result chop(ServerLevel level, Player player, BlockPos pos, WoodPiece w, Direction.Axis axis, int at, float power) {
        if (!joined(level, pos, w)) return null;
        double[] c = { pos.getX() + (w.x + w.sx / 2.0) / 16, pos.getY() + (w.y + w.sy / 2.0) / 16, pos.getZ() + (w.z + w.sz / 2.0) / 16 };
        double plane = pos.get(axis) + (w.pos(axis) + at) / 16.0;
        WoodBodyEntity e = raise(level, pos, w);
        int a = axis.ordinal();
        c[a] = plane + (c[a] < plane ? -0.01 : 0.01);                     // межі колод у тілі могли зсунутись — шукаємо ту, де лінія тепер
        Vector3d in = e.body.toLocal(new Vector3d(c[0], c[1], c[2]), new Vector3d());
        c[a] = plane;
        double line = e.body.toLocal(new Vector3d(c[0], c[1], c[2]), new Vector3d()).get(a);
        for (int i = 0; i < e.body.parts.size(); i++) {
            Part p = e.body.parts.get(i);
            WoodPiece n = BodyChop.pieceOf(p);
            if (n == null || !p.contains(in.x, in.y, in.z, 1e-4)) continue;
            int here = (int) Math.round((line - lo(p, a)) * 16);
            return BodyChop.chop(level, player, e, i, axis, Math.max(0, Math.min(n.size(axis), here)), power);
        }
        return Chopping.Result.NONE;
    }
}
