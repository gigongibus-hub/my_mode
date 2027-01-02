package com.gigongibus.hungrycows.phys;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3d;

/**
 * Fij (25.12): «крізь фізичне дерево і в нього можна ставити блоки» — тепер не можна: ні в клітинку, де воно лежить, ні дістати
 * крізь нього до блока позаду. Питає `mixin/BlockItemMixin` — і в грі гравця, і на сервері.
 */
public final class BodyBlocks {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double MARGIN = 0.06;        // так глибоко блок ще може «торкнутись» дерева (впритул ставити можна)
    public static final double TINY = 60 / 4096.0;   // дрібна скалка (частка колоди) ставити не заважає

    private BodyBlocks() {}

    public static boolean blocked(BlockPlaceContext ctx, BlockState st) {
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        VoxelShape shape = st.getCollisionShape(level, pos, CollisionContext.empty());
        if (shape.isEmpty()) shape = st.getShape(level, pos);
        for (AABB b : shape.toAabbs()) if (touches(level, b.move(pos))) return true;
        return ctx.getPlayer() != null && between(level, ctx.getPlayer().getEyePosition(), ctx.getClickLocation());
    }

    private static boolean counts(Part p) {
        return !p.gone && 8 * p.hx * p.hy * p.hz > TINY;
    }

    /** Чи залазить box у якусь частину фізичного дерева (і в листя) */
    public static boolean touches(Level level, AABB box) {
        double[] h = { box.getXsize() / 2 - MARGIN, box.getYsize() / 2 - MARGIN, box.getZsize() / 2 - MARGIN };
        for (int i = 0; i < 3; i++) h[i] = Math.max(0.005, h[i]);
        Vec3 c = box.getCenter();
        for (WoodBodyEntity e : BodyCollision.near(level, box)) {
            if (e.left()) continue;
            for (Part p : e.body.hard()) if (counts(p) && overlap(e.body, p, c, h)) return true;
        }
        return false;
    }

    /** Рівний брусок (c, h) і повернутий: чи є вісь, що їх розділяє */
    private static boolean overlap(RigidBody b, Part p, Vec3 c, double[] h) {
        Vector3d w = b.toWorld(p.c.x, p.c.y, p.c.z, new Vector3d()).sub(c.x, c.y, c.z);
        double[] d = { w.x, w.y, w.z }, k = { p.hx, p.hy, p.hz };
        double[][] a = new double[3][3];                                    // a[i] — вісь i бруска у світі
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) a[i][j] = b.rot.get(i, j);
        double[][] axes = new double[15][];
        for (int i = 0; i < 3; i++) {
            axes[i] = new double[]{ i == 0 ? 1 : 0, i == 1 ? 1 : 0, i == 2 ? 1 : 0 };
            axes[3 + i] = a[i];
        }
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
            double[] u = axes[i], v = a[j];
            axes[6 + i * 3 + j] = new double[]{ u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0] };
        }
        for (double[] n : axes) {
            if (n[0] * n[0] + n[1] * n[1] + n[2] * n[2] < 1e-6) continue;
            double r = 0;
            for (int i = 0; i < 3; i++) r += h[i] * Math.abs(n[i]) + k[i] * Math.abs(a[i][0] * n[0] + a[i][1] * n[1] + a[i][2] * n[2]);
            if (Math.abs(d[0] * n[0] + d[1] * n[1] + d[2] * n[2]) >= r) return false;
        }
        return true;
    }

    /** Чи стоїть фізичне дерево між оком і місцем, куди клацнув (частина, в якій саме око, — ні: гравець у кроні) */
    public static boolean between(Level level, Vec3 eye, Vec3 to) { return between(level, eye, to, null); }

    public static boolean between(Level level, Vec3 eye, Vec3 to, WoodBodyEntity skip) {
        double len = eye.distanceTo(to) - MARGIN;
        if (len <= 0) return false;
        Vec3 look = to.subtract(eye).normalize();
        for (WoodBodyEntity e : BodyCollision.near(level, new AABB(eye, to))) {
            if (e.left() || e == skip) continue;
            Vector3d o = e.body.toLocal(new Vector3d(eye.x, eye.y, eye.z), new Vector3d());
            Vector3d d = e.body.rot.transformTranspose(new Vector3d(look.x, look.y, look.z));
            for (Part p : e.body.hard()) {
                if (!counts(p)) continue;
                double near = -1e9, far = 1e9;
                for (int a = 0; a < 3; a++) {
                    double s = p.c(a) - o.get(a), v = d.get(a);
                    if (Math.abs(v) < 1e-9) { if (Math.abs(s) > p.h(a)) far = -1e9; continue; }
                    near = Math.max(near, s / v - p.h(a) / Math.abs(v));
                    far = Math.min(far, s / v + p.h(a) / Math.abs(v));
                }
                if (near <= far && near > 0 && near < len) return true;
            }
        }
        return false;
    }
}
