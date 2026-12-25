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
    private static boolean seam(BlockGetter level, BlockPos pos, WoodPiece w, Direction.Axis axis, int sign) {
        if (axis != w.grain || axis == Direction.Axis.Y || (sign < 0 ? w.pos(axis) != 0 : w.pos(axis) + w.size(axis) != WoodPiece.FULL)) return false;
        BlockPos n = pos.relative(axis, sign);
        if (level.getBlockEntity(n) instanceof WoodPileBlockEntity pile) {
            if (pile.strings() > 0) return false;
            for (WoodPiece o : pile.pieces()) {
                if (o.grain != axis || (sign < 0 ? o.pos(axis) + o.size(axis) != WoodPiece.FULL : o.pos(axis) != 0)) continue;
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

    /** Де лінія: як завжди (`Chopping.lineAt`), а біля стику — рівно на ньому (0 або вся довжина) */
    public static int lineAt(BlockGetter level, BlockPos pos, WoodPiece w, Direction.Axis axis, double coord) {
        int n = w.size(axis);
        double d = coord - w.pos(axis), snap = Math.min(BodyChop.SEAM_SNAP, n / 4.0);
        if (d <= snap && seam(level, pos, w, axis, -1)) return 0;
        if (d >= n - snap && seam(level, pos, w, axis, 1)) return n;
        return Chopping.lineAt(w, axis, coord);
    }

    /** Удар по стику; слабкі удари в той самий стик (з обох колод) додаються */
    public static Chopping.Result chop(ServerLevel level, BlockPos pos, WoodPiece w, Direction.Axis axis, int at, float power) {
        int sign = at == 0 ? -1 : 1;
        if (!seam(level, pos, w, axis, sign)) return Chopping.Result.NONE;
        BlockPos other = pos.relative(axis, sign);
        long key = (sign < 0 ? other : pos).asLong() * 31 + level.dimension().location().hashCode();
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
        List<BlockPos> logs = List.copyOf(move);
        WoodBodyEntity e = Physics.lift(level, logs, com.gigongibus.hungrycows.fell.TreeShape.hanging(level, logs, Set.of()), own ? pos : other);
        Vec3 out = Chopping.unit(axis).scale(own ? -sign : sign);
        e.body.v.set(new Vector3d(out.x, 0, out.z).mul(PART_SPEED));
        e.parted = true;
        PhysicsWorld.of(level).wakeNear(pos);
        PhysicsWorld.of(level).wakeNear(other);
        return Chopping.Result.CLEAN;
    }

    /** Усе повалене, що тримається за start, не переходячи через розруб; колоди, які поставив гравець, — весь ряд від розрубу до краю */
    private static Set<BlockPos> side(ServerLevel level, BlockPos start, Vec3 plane, Direction.Axis axis) {
        FallenLogs fallen = FallenLogs.get(level);
        Set<BlockPos> seen = new HashSet<>();
        seen.add(start.immutable());
        if (!fallen.isFallen(level, start)) {
            Direction out = Direction.fromAxisAndDirection(axis, start.getCenter().subtract(plane).get(axis) < 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE);
            for (BlockPos p = start.relative(out); seen.size() <= Physics.WAKE_MAX; p = p.relative(out)) {
                BlockState s = level.getBlockState(p);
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
