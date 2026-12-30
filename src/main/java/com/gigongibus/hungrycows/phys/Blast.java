package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.fell.TreeShape;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * ВИБУХ І ДЕРЕВО (Fij, 21.11: «дерево повинно ставати фізичним, якщо його підірвати»). Вибух зачепив колоду:
 * стоячого дерева — усе дерево (від низу стовбура) стає фізичним тілом і летить від вибуху; поваленої колоди — колоди й листя
 * поруч знову фізичні (`Physics.wake`); уже фізичні тіла поруч — їх відкидає. Колоди не зникають, як від звичайного вибуху.
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class Blast {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double RANGE = 8;            // далі 8 бл. від вибуху тіло вже не штовхає
    public static final double IMPULSE = 30;         // поштовх біля самого вибуху (маса × бл./с): дерево ~8 → ~4 бл./с …
    public static final double MAX_SPEED = 12;       // … але легке не швидше 12 бл./с
    public static final double LIFT = 0.35;          // трохи вгору (вибух підкидає)

    private Blast() {}

    @SubscribeEvent
    public static void onDetonate(ExplosionEvent.Detonate e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        Vec3 c = e.getExplosion().getPosition();
        List<BlockPos> blocks = e.getAffectedBlocks();
        Set<BlockPos> done = new HashSet<>();
        List<WoodBodyEntity> made = new ArrayList<>();
        FallenLogs fallen = FallenLogs.get(level);
        for (BlockPos p : new ArrayList<>(blocks)) {
            if (done.contains(p) || !trunk(level, p)) continue;
            if (cut(level, p)) {                                             // влучив у саму зарубку — дерево падає по ній (раніше вона зникала, а верх висів)
                Vec3 push = Vec3.atCenterOf(p).subtract(c);
                WoodBodyEntity b = Felling.collapse(level, p, push.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : push);
                if (b != null) { made.add(b); done.add(p); }
                continue;
            }
            if (fallen.isFallen(level, p)) {                                 // повалена колода — знову фізична
                WoodBodyEntity b = Physics.wake(level, p, Vec3.ZERO, Vec3.atCenterOf(p));
                if (b != null) made.add(b);
                done.add(p);
                continue;
            }
            BlockPos base = p;                                               // стоячий стовбур: вниз до низу
            for (int i = 0; i < 40 && trunk(level, base.below()) && !cut(level, base.below()); i++) base = base.below();
            TreeShape t = TreeShape.scan(level, base.below());
            if (t == null) continue;                                         // не дерево (стовп будинку) — як звичайний вибух
            done.addAll(t.logs);
            Vec3 push = Vec3.atCenterOf(p).subtract(c);
            WoodBodyEntity b = Felling.collapse(level, base.below(), push.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : push);
            if (b != null) made.add(b);
        }
        blocks.removeIf(done::contains);                                     // колоди не зникають — стали тілом
        // відкинути: щойно зроблені й уже фізичні тіла поруч
        for (Entity en : e.getAffectedEntities()) if (en instanceof WoodBodyEntity w && !w.left() && !made.contains(w)) made.add(w);
        for (WoodBodyEntity w : BodyCollision.near(level, new net.minecraft.world.phys.AABB(c, c).inflate(RANGE)))
            if (!made.contains(w)) made.add(w);
        for (WoodBodyEntity w : made) push(w.body, c);
    }

    /** Колода чи ціла колода, у яку зайшов край зарубки, чи сама зарубка (не пень) */
    private static boolean trunk(ServerLevel level, BlockPos p) {
        return level.getBlockState(p).is(BlockTags.LOGS) || level.getBlockEntity(p) instanceof com.gigongibus.hungrycows.fell.FellingCutBlockEntity f && !f.felled();
    }

    private static boolean cut(ServerLevel level, BlockPos p) {
        return level.getBlockEntity(p) instanceof com.gigongibus.hungrycows.fell.FellingCutBlockEntity f && !f.felled() && f.real();
    }

    /** Поштовх тілу від вибуху в точку частини, найближчої до вибуху (тож і крутить) */
    static void push(RigidBody b, Vec3 c) {
        if (b.dirty) b.recompute();
        if (b.mass <= 0) return;
        Vector3d cw = b.comWorld(new Vector3d()), near = null, tmp = new Vector3d();
        double best = Double.MAX_VALUE;
        for (Part p : b.parts) {
            if (p.gone) continue;
            b.toWorld(p.c.x, p.c.y, p.c.z, tmp);
            double d = tmp.distance(c.x, c.y, c.z);
            if (d < best) { best = d; near = new Vector3d(tmp); }
        }
        if (near == null || best > RANGE) return;
        Vector3d dir = new Vector3d(near).sub(c.x, c.y, c.z);
        if (dir.lengthSquared() < 1e-6) dir.set(0, 1, 0);
        dir.normalize();
        dir.y += LIFT;
        dir.normalize();
        double j = Math.min(IMPULSE * (1 - best / RANGE), MAX_SPEED * b.mass);
        b.impulse(dir.mul(j), near, cw);
        b.asleep = false;
        b.still = 0;
        b.landed = false;
    }
}
