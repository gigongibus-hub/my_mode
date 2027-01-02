package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.chop.Carve;
import com.gigongibus.hungrycows.chop.WoodPiece;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.RotatedPillarBlock;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Стовбур — одне ціле, а не ряд окремих блоків (Fij, 26.12: «зрубати половину одного блоку і половину другого — чомусь не виходить цілий»).
 * Відрубали від стовбура частину — її довжину міряємо від краю: дві половинки сусідніх колод разом стають цілою колодою 16×16×16, зайве
 * лишається коротким шматком на кінці. Саме дерево не рухається — міняється лише, де в ньому межі колод. Зруби на кінцях лишаються.
 */
final class WholeLogs {
    private WholeLogs() {
    }

    private static final int FULL = WoodPiece.FULL;
    private static final double EPS = 0.02;

    /** Відрізок стовбура на всю товщину */
    private record Seg(Part part, WoodPiece w, boolean bark, boolean carvedLo, boolean carvedHi) {
        int len(int g) { return (int) Math.round(part.h(g) * 2 * FULL); }
    }

    /** Скласти цілі колоди, де від цього їх стане більше чи зникне зайва межа; true — щось змінилось (тілу потрібен `recompute`) */
    static boolean join(RigidBody b) {
        boolean any = false;
        for (int i = 0; i < b.parts.size(); i++) {                       // ціла чверть велетня з купи — знову колода стовбура
            Part p = b.parts.get(i);
            if (p.kind != Part.PIECE || p.piece.heart == 0 || p.piece.cut != 0 || !full(p.piece, p.piece.grain) || p.piece.size(p.piece.grain) != FULL) continue;
            Seg s = p.piece.plain() ? seg(p, p.piece.grain) : null;
            if (s == null) continue;
            Part log = Part.log(WoodPiece.block(p.piece.wood, !s.bark).defaultBlockState().setValue(RotatedPillarBlock.AXIS, p.piece.grain), BodyChop.cellOf(p), p.moist());
            log.heart = p.piece.heart;
            log.snow = p.snow;
            log.gone = p.gone;
            log.lit(p.lit());
            b.parts.set(i, log);
            any = true;
        }
        for (Direction.Axis axis : Direction.Axis.values())
            for (List<Seg> run : runs(b, axis)) any |= join(b, axis, run);
        return any;
    }

    private static Seg seg(Part p, Direction.Axis axis) {
        WoodPiece w = p.gone || p.leaf ? null : BodyChop.pieceOf(p);
        if (w == null || w.grain != axis || w.notch > 0 || w.dug != null) return null;
        int bark = 0, sides = 0;
        for (Direction d : Direction.values()) {
            byte f = w.faces[d.get3DDataValue()];
            if (d.getAxis() == axis) { if (f != WoodPiece.END) return null; continue; }
            if (w.size(d.getAxis()) != FULL) return null;
            if (w.heart != 0 && (w.cut >> d.get3DDataValue() & 1) != 0) return null;      // чверть велетня, відколота вздовж, — уже не колода
            if (w.heartTo(d)) continue;
            sides++;
            if (f == WoodPiece.BARK) bark++;
        }
        if (bark != 0 && bark != sides) return null;
        boolean lo = false, hi = false;
        for (Carve c = w.carve; c != null; c = c.other) {
            if (c.lo != null && c.hi != null) return null;               // ще не дорубана зарубка посередині
            if (c.dir(c.hi != null ? Direction.DOWN : Direction.UP).getAxisDirection() == Direction.AxisDirection.POSITIVE) hi = true; else lo = true;
        }
        return new Seg(p, w, bark > 0, lo, hi);
    }

    private static List<List<Seg>> runs(RigidBody b, Direction.Axis axis) {
        int g = axis.ordinal(), u = (g + 1) % 3, v = (g + 2) % 3;
        List<Seg> all = new ArrayList<>();
        for (Part p : b.parts) { Seg s = seg(p, axis); if (s != null) all.add(s); }
        all.sort(java.util.Comparator.comparingDouble(s -> s.part.c(g)));
        List<List<Seg>> out = new ArrayList<>();
        for (Seg s : all) {
            List<Seg> to = null;
            for (List<Seg> r : out) {
                Seg l = r.get(r.size() - 1);
                if (l.bark == s.bark && l.w.heart == s.w.heart && l.w.wood.equals(s.w.wood) && !l.carvedHi && !s.carvedLo && !cut(l.w, axis, 1) && !cut(s.w, axis, -1) && Math.abs(l.part.c(u) - s.part.c(u)) < EPS && Math.abs(l.part.c(v) - s.part.c(v)) < EPS
                        && Math.abs(s.part.c(g) - s.part.h(g) - l.part.c(g) - l.part.h(g)) < EPS) to = r;
            }
            if (to == null) out.add(to = new ArrayList<>());
            to.add(s);
        }
        return out;
    }

    private static boolean join(RigidBody b, Direction.Axis axis, List<Seg> run) {
        int g = axis.ordinal(), length = 0, whole = 0;
        for (Seg s : run) { length += s.len(g); if (s.len(g) == FULL) whole++; }
        // цілих колод стане більше, або зайва межа всередині короткого шматка зникне (Fij, 27.12: відрубаний кінець ділився надвоє)
        if (length / FULL <= whole && run.size() <= (length + FULL - 1) / FULL) return false;
        boolean lit = false;
        for (Seg s : run) lit |= s.part.lit();
        Seg first = run.get(0), last = run.get(run.size() - 1);
        Carve lo = first.carvedLo ? first.w.carve.grown(axis, 0, length - first.len(g)) : null;
        Carve hi = last.carvedHi ? last.w.carve.grown(axis, length - last.len(g), 0) : null;
        int rest = length % FULL;
        com.gigongibus.hungrycows.weight.Moist moist = null;             // волога — порівну на весь відрізок
        double wet = 0;
        for (Seg s : run) { moist = wet == 0 ? s.part.moist() : com.gigongibus.hungrycows.weight.Moist.mix(moist, wet, s.part.moist(), s.part.vol); wet += s.part.vol; }
        boolean restLast = last.carvedHi && !first.carvedLo;             // коротке — на тому кінці, де зруб: решта колод рівні
        Vector3d start = new Vector3d(first.part.c);
        start.setComponent(g, first.part.c(g) - first.part.h(g));
        for (Seg s : run) b.parts.remove(s.part);
        for (int at = 0; at < length; ) {
            boolean small = rest > 0 && (restLast ? length - at == rest : at == 0);
            int n = small ? rest : FULL;
            WoodPiece w = WoodPiece.whole(axis, first.bark, false, first.w.wood).heart(first.w.heart);
            int pos = small && !restLast ? FULL - rest : 0;
            if (axis == Direction.Axis.X) { w.x = pos; w.sx = n; } else if (axis == Direction.Axis.Y) { w.y = pos; w.sy = n; } else { w.z = pos; w.sz = n; }
            for (Direction.AxisDirection side : Direction.AxisDirection.values()) {
                int f = Direction.fromAxisAndDirection(axis, side).get3DDataValue();
                Seg end = side == Direction.AxisDirection.NEGATIVE ? at == 0 ? first : null : at + n == length ? last : null;
                if (end != null) w.cut |= (byte) (end.w.cut & 1 << f);
            }
            Carve c0 = lo == null ? null : lo.part(axis, length, at, n), c1 = hi == null ? null : hi.part(axis, length, at, n);
            w.moist = moist;
            w.carve = c0 == null ? c1 : c1 == null ? c0 : c0.with(c1);
            Vector3d corner = new Vector3d(start).sub(0.5, 0.5, 0.5);
            corner.setComponent(g, start.get(g) + (at - pos) / (double) FULL);
            Part made = n == FULL && w.carve == null
                    ? Part.log(WoodPiece.block(w.wood, !first.bark).defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis), corner, moist)
                    : Part.piece(w, corner);
            made.lit(lit);
            if (made.piece == null) made.heart = first.w.heart;
            b.parts.add(made);
            at += n;
        }
        return true;
    }

    /** Чи цей кінець шматка — розруб: те, що вже перерубали, назад не зростається */
    static boolean cut(WoodPiece w, Direction.Axis axis, int sign) {
        return (w.cut & 1 << Direction.fromAxisAndDirection(axis, sign < 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE).get3DDataValue()) != 0;
    }

    /** Чи шматок — відрізок стовбура на всю товщину вздовж axis */
    static boolean full(WoodPiece w, Direction.Axis axis) {
        if (w.grain != axis) return false;
        for (Direction.Axis a : Direction.Axis.values()) if (a != axis && w.size(a) != FULL) return false;
        return true;
    }
}
