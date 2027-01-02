package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Рівний блок 16×16 з поваленого стовбура, що вже став БЛОКАМИ (Fij, 25.12: «неможливо розрубити нормальну колоду 16 на 16»): лінія біля
 * стику двох колод стає точно на стик, а удар відділяє легшу частину цілою — вона відходить убік фізичним тілом. Для дерева, що ще
 * фізичне, те саме робить `BodyChop.chopSeam`.
 */
public final class BlockSeam {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double PART_SPEED = 1.7;      // відділена частина відходить так швидко (бл./с) — щілина у кілька пікселів
    private static final int MAX_ROW = 64;             // довшого стовбура не міряємо
    private static final int REMEMBER = 64;            // стільки недорубаних стиків пам'ятає світ

    private static final java.util.Map<Long, Float> FORCE = new java.util.LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<Long, Float> e) {
            return size() > REMEMBER;
        }
    };

    private BlockSeam() {
    }

    /** Чи продовжується колода (шматок) w у клітинці pos сусідньою колодою з боку sign — стовбур в один ряд */
    public static boolean seam(BlockGetter level, BlockPos pos, WoodPiece w, Direction.Axis axis, int sign) {
        if (axis != w.grain || axis == Direction.Axis.Y || (sign < 0 ? w.pos(axis) != 0 : w.pos(axis) + w.size(axis) != WoodPiece.FULL) || WholeLogs.cut(w, axis, sign)) return false;
        BlockPos n = pos.relative(axis, sign);
        if (level.getBlockEntity(n) instanceof WoodPileBlockEntity pile) {
            if (pile.strings() > 0) return false;
            for (WoodPiece o : pile.pieces()) {
                if (o.grain != axis || WholeLogs.cut(o, axis, -sign) || (sign < 0 ? o.pos(axis) + o.size(axis) != WoodPiece.FULL : o.pos(axis) != 0)) continue;
                boolean over = true;
                for (Direction.Axis a : Direction.Axis.values())
                    if (a != axis && (o.pos(a) + o.size(a) <= w.pos(a) || w.pos(a) + w.size(a) <= o.pos(a))) over = false;
                if (over) return true;
            }
            return false;
        }
        BlockState s = level.getBlockState(n);
        return Chopping.woodOf(s) != null && s.hasProperty(RotatedPillarBlock.AXIS) && s.getValue(RotatedPillarBlock.AXIS) == axis;
    }

    /**
     * Скільки пікселів стовбура ще лежить за шматком w у бік sign, не рахуючи його самого (Fij, 26.12: стовбур — одне ціле, тож і розміри
     * відрубаного — від краю стовбура, а не від краю блока)
     */
    public static int beyond(BlockGetter level, BlockPos pos, WoodPiece w, Direction.Axis axis, int sign) {
        int sum = 0;
        for (int i = 0; i < MAX_ROW && WholeLogs.full(w, axis) && seam(level, pos, w, axis, sign); i++) {
            pos = pos.relative(axis, sign);
            if (level.getBlockEntity(pos) instanceof WoodPileBlockEntity pile) {
                List<WoodPiece> held = chain(pile, axis, sign);
                if (held.isEmpty()) break;
                for (WoodPiece o : held) sum += o.size(axis);
                w = held.get(held.size() - 1);
            } else {
                w = Chopping.pieceOfLog(level.getBlockState(pos));
                sum += WoodPiece.FULL;
            }
        }
        return sum;
    }

    /** Колода — частина довшого стовбура (хоч з одного кінця тримається за сусідню): уздовж не розколеться, спершу відрубай упоперек (Fij, 26.12) */
    public static boolean held(BlockGetter level, BlockPos pos, WoodPiece w) {
        return beyond(level, pos, w, w.grain, -1) > 0 || beyond(level, pos, w, w.grain, 1) > 0;
    }

    /** Де лінія: як завжди (`Chopping.lineAt`), а біля стику — рівно на ньому (0 або вся довжина) */
    public static int lineAt(BlockGetter level, BlockPos pos, WoodPiece w, Direction.Axis axis, double coord) {
        int n = w.size(axis);
        double d = coord - w.pos(axis), snap = Math.min(BodyChop.SEAM_SNAP, n / 4.0);
        if (d <= snap && seam(level, pos, w, axis, -1)) return 0;
        if (d >= n - snap && seam(level, pos, w, axis, 1)) return n;
        if (d <= snap && Giant.beyond(level, pos, w, axis, -1) > 0) return 0;        // посередині товстого стовбура
        if (d >= n - snap && Giant.beyond(level, pos, w, axis, 1) > 0) return n;
        return Chopping.lineAt(w, axis, coord);
    }

    private static long key(ServerLevel level, BlockPos pos, Direction.Axis axis, int sign) {
        return (sign < 0 ? pos.relative(axis, -1) : pos).asLong() * 31 + level.dimension().location().hashCode();
    }

    /** У стик поруч уже били, та не дорубали: приціл з'їхав на піксель-два — рубаємо далі той самий стик, а не починаємо нове місце (Fij, 26.12) */
    public static int stay(ServerLevel level, BlockPos pos, WoodPiece w, Direction.Axis axis, int at) {
        int n = w.size(axis);
        if (axis != w.grain || n < 4 * Chopping.NOTCH_SNAP) return at;
        if (at <= Chopping.NOTCH_SNAP && FORCE.containsKey(key(level, pos, axis, -1)) && seam(level, pos, w, axis, -1)) return 0;
        if (at >= n - Chopping.NOTCH_SNAP && FORCE.containsKey(key(level, pos, axis, 1)) && seam(level, pos, w, axis, 1)) return n;
        return at;
    }

    /** Удар по стику; слабкі удари в той самий стик (з обох колод) додаються */
    public static Chopping.Result chop(ServerLevel level, BlockPos pos, WoodPiece w, Direction.Axis axis, int at, float power) {
        int sign = at == 0 ? -1 : 1;
        if (!seam(level, pos, w, axis, sign)) return Chopping.Result.NONE;
        BlockPos other = pos.relative(axis, sign);
        long key = key(level, pos, axis, sign);
        float force = power + FORCE.getOrDefault(key, 0F);
        if (force < Chopping.need(w, axis)) {
            FORCE.put(key, force);
            return Chopping.Result.STUCK;
        }
        FORCE.remove(key);
        Vec3 plane = Vec3.atCenterOf(pos).relative(Direction.fromAxisAndDirection(axis, sign < 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE), 0.5);
        Set<BlockPos> mine = side(level, pos, plane, axis), theirs = side(level, other, plane, axis);
        boolean own = mine.size() <= theirs.size();
        Set<BlockPos> move = own ? mine : theirs;
        if (mine.contains(other) || move.size() > Physics.WAKE_MAX) { move = Set.of(pos); own = true; }   // тримаються ще десь — відходить лише ця колода
        WoodBodyEntity e = lift(level, move, own ? pos : other);
        Vec3 out = Chopping.unit(axis).scale(own ? -sign : sign);
        e.body.v.set(new Vector3d(out.x, 0, out.z).mul(PART_SPEED));
        e.parted = true;
        PhysicsWorld.of(level).wakeNear(pos);
        PhysicsWorld.of(level).wakeNear(other);
        return Chopping.Result.CLEAN;
    }

    /**
     * Стовбур, що лежить блоками, перерубали посередині колоди pos (Fij, 26.12: стовбур — одне ціле): a — ближча вздовж осі частина цієї колоди,
     * b — дальша; joinedA / joinedB — чи тримається вона за сусідню. Легша частина стовбура разом зі своєю половинкою відходить фізичним тілом,
     * важча лишається. Половинки сусідніх колод складаються в цілу (`WholeLogs`).
     */
    public static void across(ServerLevel level, BlockPos pos, WoodPiece a, WoodPiece b, Direction.Axis axis, boolean joinedA, boolean joinedB) {
        FallenLogs fallen = FallenLogs.get(level);
        boolean mark = fallen.isFallen(level, pos);
        level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2 | 16);
        fallen.unmark(pos);
        BlockPos before = pos.relative(axis, -1), after = pos.relative(axis, 1);
        Set<BlockPos> sa = joinedA ? new HashSet<>(side(level, before, Vec3.atCenterOf(pos), axis)) : new HashSet<>();
        Set<BlockPos> sb = joinedB ? new HashSet<>(side(level, after, Vec3.atCenterOf(pos), axis)) : new HashSet<>();
        if (sa.contains(after)) {                                            // товстий стовбур: решта колод ще тримає — лежить цілим тілом, доки не перерубають усі (Fij, 1.01)
            WoodPiece w = WoodPiece.whole(axis, a.anyBark(), false, a.wood);
            w.moist = a.moist;
            put(level, pos, w);
            sa.add(pos);
            WoodBodyEntity all = lift(level, sa, pos);
            all.moved = true;
            Vector3d c = all.body.toLocal(new Vector3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5), new Vector3d());
            for (int i = 0; i < all.body.parts.size(); i++) {
                Part q = all.body.parts.get(i);
                if (q.leaf || q.c.distance(c) > 0.1) continue;
                BodyChop.rebuild(level, all, i, List.of(a, b), BodyChop.cellOf(q), axis, 0, false);
                break;
            }
            return;
        }
        boolean aMoves = sa.size() * 16 + a.size(axis) <= sb.size() * 16 + b.size(axis);
        Set<BlockPos> move = aMoves ? sa : sb, keep = aMoves ? sb : sa;
        put(level, pos, aMoves ? a : b);
        move.add(pos);
        WoodBodyEntity e = lift(level, move, pos);
        double sign = aMoves ? -1 : 1;
        Vec3 out = Chopping.unit(axis).scale(sign * PART_SPEED);
        e.body.v.set(out.x, 0, out.z);
        e.parted = true;
        e.turned = move.size() == 1 || e.body.parts.size() == 1;
        put(level, pos, aMoves ? b : a);
        if (mark) fallen.mark(pos);
        keep.add(pos);
        // і та частина, що лишилась, тепер може скластися в цілі колоди (її вже рубали з іншого кінця)
        if (WholeLogs.join(Physics.bodyOf(level, keep, List.of(), pos))) {
            WoodBodyEntity k = lift(level, keep, pos);
            k.parted = true;
            k.turned = k.body.parts.size() == 1;
        }
        PhysicsWorld.of(level).wakeNear(pos);
    }

    private static WoodBodyEntity lift(ServerLevel level, Set<BlockPos> cells, BlockPos o) {
        List<BlockPos> logs = List.copyOf(cells);
        // відрубаний раніше кінець, що ліг у ту саму клітинку, — уже не частина стовбура: лишається, де лежить
        java.util.Map<BlockPos, List<WoodPiece>> loose = new java.util.HashMap<>();
        for (BlockPos c : logs) {
            Direction d = Direction.fromDelta(Integer.signum(c.getX() - o.getX()), Integer.signum(c.getY() - o.getY()), Integer.signum(c.getZ() - o.getZ()));
            if (d == null || !o.relative(d, o.distManhattan(c)).equals(c) || !(level.getBlockEntity(c) instanceof WoodPileBlockEntity pile) || pile.pieces().size() < 2) continue;
            if (!pile.pieces().stream().allMatch(w -> WholeLogs.full(w, d.getAxis()))) continue;
            List<WoodPiece> held = chain(pile, d.getAxis(), d.getAxisDirection().getStep()), rest = new java.util.ArrayList<>(pile.pieces());
            rest.removeAll(held);
            if (held.isEmpty() || rest.isEmpty()) continue;
            loose.put(c, rest);
            pile.setPieces(held);
        }
        WoodBodyEntity e = Physics.lift(level, logs, com.gigongibus.hungrycows.fell.TreeShape.hanging(level, logs, Set.of()), o);
        loose.forEach((c, l) -> {
            level.setBlock(c, Chopping.WOOD_PILE.get().defaultBlockState(), 2 | 16);
            if (level.getBlockEntity(c) instanceof WoodPileBlockEntity pile) pile.setPieces(l);
        });
        return e;
    }

    /** Шматки купи на всю товщину, що тримаються один за одного від ближчого краю клітинки (out — куди далі від стовбура) */
    private static List<WoodPiece> chain(WoodPileBlockEntity pile, Direction.Axis axis, int out) {
        List<WoodPiece> l = new java.util.ArrayList<>();
        int at = out > 0 ? 0 : WoodPiece.FULL;
        for (boolean more = true; more; ) {
            more = false;
            for (WoodPiece w : pile.pieces()) {
                if (l.contains(w) || !WholeLogs.full(w, axis) || (out > 0 ? w.pos(axis) : w.pos(axis) + w.size(axis)) != at || WholeLogs.cut(w, axis, -out)
                        || !l.isEmpty() && WholeLogs.cut(l.get(l.size() - 1), axis, out)) continue;
                l.add(w);
                at = out > 0 ? w.pos(axis) + w.size(axis) : w.pos(axis);
                more = true;
                break;
            }
        }
        return l;
    }

    private static void put(ServerLevel level, BlockPos pos, WoodPiece w) {
        level.setBlock(pos, Chopping.WOOD_PILE.get().defaultBlockState(), 2 | 16);
        if (level.getBlockEntity(pos) instanceof WoodPileBlockEntity pile) pile.setPieces(new java.util.ArrayList<>(List.of(w)));
    }

    /** Усе повалене, що тримається за start, не переходячи через розруб; колоди, які поставив гравець, — весь ряд від розрубу до краю */
    private static Set<BlockPos> side(ServerLevel level, BlockPos start, Vec3 plane, Direction.Axis axis) {
        FallenLogs fallen = FallenLogs.get(level);
        Set<BlockPos> seen = new HashSet<>();
        seen.add(start.immutable());
        if (!fallen.isFallen(level, start)) {
            Direction out = Direction.fromAxisAndDirection(axis, start.getCenter().subtract(plane).get(axis) < 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE);
            for (BlockPos p = start; seen.size() <= Physics.WAKE_MAX; p = p.relative(out)) {
                BlockState s = level.getBlockState(p);
                if (level.getBlockEntity(p) instanceof WoodPileBlockEntity pile) {
                    int step = out.getAxisDirection().getStep();
                    List<WoodPiece> held = pile.strings() > 0 ? List.of() : chain(pile, axis, step);
                    if (held.isEmpty()) break;
                    seen.add(p.immutable());
                    WoodPiece end = held.get(held.size() - 1);
                    if ((step > 0 ? end.pos(axis) + end.size(axis) != WoodPiece.FULL : end.pos(axis) != 0) || WholeLogs.cut(end, axis, step)) break;      // відрубаний кінець
                    continue;
                }
                if (Chopping.woodOf(s) == null || !s.hasProperty(RotatedPillarBlock.AXIS) || s.getValue(RotatedPillarBlock.AXIS) != axis) break;
                seen.add(p);
            }
            return seen;
        }
        ArrayDeque<BlockPos> q = new ArrayDeque<>(seen);
        while (!q.isEmpty() && seen.size() <= Physics.WAKE_MAX) {
            BlockPos p = q.poll();
            for (BlockPos n : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) {
                if (seen.contains(n) || !fallen.isFallen(level, n) || crosses(p, n, plane, axis)) continue;
                BlockPos c = n.immutable();
                seen.add(c);
                q.add(c);
            }
        }
        return seen;
    }

    private static boolean crosses(BlockPos p, BlockPos o, Vec3 plane, Direction.Axis axis) {
        Vec3 a = p.getCenter().subtract(plane), b = o.getCenter().subtract(plane);
        if (a.get(axis) * b.get(axis) >= 0) return false;
        for (Direction.Axis x : Direction.Axis.values()) if (x != axis && Math.min(Math.abs(a.get(x)), Math.abs(b.get(x))) > BodyChop.SEAM_WIDE) return false;
        return true;
    }
}
