package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.chop.WoodPiece;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.HashSet;
import java.util.Set;

/**
 * Повалене дерево стає блоками ЦІЛИМ (Fij, 25.12: «баг, бо дерево падає не рівно»). Раніше кожна колода шукала собі клітинку сама: коли
 * стовбур лежав навскіс, вони ставали сходинками, а обрубок зі зрубом — збоку чи зі щілиною. Тепер усе дерево разом довертається до
 * найближчого рівного положення, і частини лишаються одна біля одної так, як росли.
 */
final class Lattice {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    static final int SHIFT = 2;                    // куди ще можна посунути все дерево, щоб влізло (блоків у кожен бік)
    static final double NO_FLOOR = 8;              // «ціна» місця, де під деревом нічого (висить) …
    static final double HANGS = 2;                 // … і за частку колод, що нависають
    static final double BLOCKED = 5;               // кожна частина, якій завадив блок
    static final double MAX_BLOCKED = 0.25;        // завадило більше чверті — кожна колода шукає місце сама, як раніше

    final Quaterniond turn;
    final BlockPos[] cells;                        // куди частина тіла; null — їй там завадив блок
    private final Matrix3d m;

    private Lattice(Quaterniond turn, BlockPos[] cells) {
        this.turn = turn;
        this.cells = cells;
        this.m = new Matrix3d().rotation(turn);
    }

    /** Куди ляже тіло цілим; null — ніяк */
    static Lattice of(ServerLevel level, RigidBody b, java.util.function.Predicate<BlockPos> chips) {
        b.updateWorld();
        int n = b.parts.size();
        Quaterniond turn = nearest(b.q);
        int[][] off = new int[n][];
        Vector3d first = null, mean = new Vector3d(), ideal = new Vector3d();
        int wood = 0;
        for (int i = 0; i < n; i++) {
            Part p = b.parts.get(i);
            if (p.gone || p.leaf) continue;
            if (first == null) first = BodyChop.cellOf(p);
        }
        if (first == null) return null;
        for (int i = 0; i < n; i++) {
            Part p = b.parts.get(i);
            if (p.gone) continue;
            Vector3d c = BodyChop.cellOf(p), d = new Vector3d(c).sub(first);
            boolean even = Math.abs(d.x - Math.rint(d.x)) + Math.abs(d.y - Math.rint(d.y)) + Math.abs(d.z - Math.rint(d.z)) <= 0.05;
            if (!even && p.kind == Part.PIECE) return null;
            // межі колод у стовбурі зсунулись (`WholeLogs`), а гілки й листя — ні: їх усі разом посунути до найближчої клітинки
            if (even) d.set(Math.rint(d.x), Math.rint(d.y), Math.rint(d.z));
            else d.set(Math.floor(d.x + 0.499), Math.floor(d.y + 0.499), Math.floor(d.z + 0.499));
            turn.transform(d);
            off[i] = new int[]{ (int) Math.round(d.x), (int) Math.round(d.y), (int) Math.round(d.z) };
            if (p.leaf) continue;
            wood++;
            mean.add(off[i][0], off[i][1], off[i][2]);
            ideal.add(b.toWorld(c.x + 0.5, c.y + 0.5, c.z + 0.5, new Vector3d()));
        }
        ideal.sub(mean).div(wood);                                    // де була б середина першої колоди
        BlockPos base = BlockPos.containing(ideal.x, ideal.y, ideal.z), best = null;
        double bestScore = Double.MAX_VALUE;
        for (BlockPos at : BlockPos.betweenClosed(base.offset(-SHIFT, -SHIFT, -SHIFT), base.offset(SHIFT, SHIFT, SHIFT))) {
            double score = at.getCenter().distanceToSqr(ideal.x, ideal.y, ideal.z);
            if (score >= bestScore) continue;
            Set<BlockPos> own = new HashSet<>();
            for (int i = 0; i < n; i++) if (off[i] != null && !b.parts.get(i).leaf) own.add(at.offset(off[i][0], off[i][1], off[i][2]));
            int blocked = 0, held = 0;
            for (int i = 0; i < n; i++) {
                Part p = b.parts.get(i);
                if (off[i] == null || p.leaf) continue;
                BlockPos c = at.offset(off[i][0], off[i][1], off[i][2]);
                if (!free(level, c, p, chips)) blocked++;
                BlockPos under = c.below();
                if (!own.contains(under) && level.getBlockState(under).isFaceSturdy(level, under, Direction.UP)) held++;
            }
            if (blocked > wood * MAX_BLOCKED) continue;
            score += blocked * BLOCKED + (held == 0 ? NO_FLOOR : HANGS * (1 - (double) held / wood));
            if (score < bestScore) { bestScore = score; best = at.immutable(); }
        }
        if (best == null) return null;
        BlockPos[] cells = new BlockPos[n];
        for (int i = 0; i < n; i++) {
            if (off[i] == null) continue;
            BlockPos c = best.offset(off[i][0], off[i][1], off[i][2]);
            Part p = b.parts.get(i);
            if (p.leaf || free(level, c, p, chips)) cells[i] = c;
        }
        Lattice l = new Lattice(turn, cells);
        // короткий кусок знизу (стовбур стоїть на ньому): у своїй клітинці він висів би над її дном, осідав — і дерево розривалось на дві частини (Fij, 2.01)
        for (int i = 0; i < n; i++) {
            Part p = b.parts.get(i);
            if (cells[i] == null || p.kind != Part.PIECE || p.piece.carve != null) continue;
            WoodPiece w = l.piece(p.piece);
            boolean held = w.y == 0;
            for (int k = 0; k < n && !held; k++) if (k != i && cells[i].equals(cells[k])) held = true;
            if (!held) cells[i] = null;
        }
        return l;
    }

    /** Чи всі колоди й шматки мають своє місце */
    static boolean whole(Lattice l, RigidBody b) {
        if (l == null) return false;
        for (int i = 0; i < l.cells.length; i++) if (!b.parts.get(i).gone && !b.parts.get(i).leaf && l.cells[i] == null) return false;
        return true;
    }

    /** Рівний поворот, за якого СТОВБУР (вісь y дерева) відхиляється найменше; далі — найменше прокрутити його довкола себе */
    static Quaterniond nearest(org.joml.Quaterniondc q) {
        Vector3d trunk = q.transform(new Vector3d(0, 1, 0));
        Quaterniond best = null;
        double dot = -2;
        for (Quaterniond t : WoodPiece.turnsNear(q)) {
            double d = t.transform(new Vector3d(0, 1, 0)).dot(trunk);
            if (d > dot + 1e-3) { dot = d; best = t; }
        }
        return best;
    }

    private static boolean free(ServerLevel level, BlockPos c, Part p, java.util.function.Predicate<BlockPos> chips) {
        BlockState there = level.getBlockState(c);
        if (p.kind == Part.PIECE) return there.canBeReplaced() && there.getFluidState().isEmpty();
        return there.canBeReplaced() || chips.test(c);
    }

    /** Шматок (обрубок зі зрубом) — повернутий разом з деревом, на своєму місці в клітинці */
    WoodPiece piece(WoodPiece w) {
        WoodPiece o = w.rotated(m);
        Vector3d c = turn.transform(new Vector3d(w.x + w.sx / 2.0 - 8, w.y + w.sy / 2.0 - 8, w.z + w.sz / 2.0 - 8));
        o.x = (int) Math.round(c.x + 8 - o.sx / 2.0);
        o.y = (int) Math.round(c.y + 8 - o.sy / 2.0);
        o.z = (int) Math.round(c.z + 8 - o.sz / 2.0);
        return o;
    }

    /** Вісь колоди після повороту */
    Direction.Axis axis(Direction.Axis a) {
        Vector3d v = turn.transform(new Vector3d(a == Direction.Axis.X ? 1 : 0, a == Direction.Axis.Y ? 1 : 0, a == Direction.Axis.Z ? 1 : 0));
        return Math.abs(v.x) > 0.5 ? Direction.Axis.X : Math.abs(v.y) > 0.5 ? Direction.Axis.Y : Direction.Axis.Z;
    }
}
