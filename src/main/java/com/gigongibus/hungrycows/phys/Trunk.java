package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.chop.Chopping;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.List;
import java.util.UUID;

/**
 * ПОВАЛЕНЕ ДЕРЕВО РУКАМИ (Fij, 27.12). Удар без сокири ледь зсуває його — на пів пікселя … піксель від того місця, куди вдарив; по листку —
 * зриває листок. Перетягнути — лише по льоду чи (значно повільніше) по снігу: присів + ПКМ — узявся, далі йдеш задом, дерево їде слідом; ще
 * раз ПКМ — відпустив. На лід чи сніг має спиратись більше половини стовбура, інакше застрягає. На звичайній землі той самий рух лише
 * повертає його по колу (`Turning`).
 */
public final class Trunk {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double PIXEL = 1 / 16.0;
    public static final double NUDGE_LIGHT = PIXEL;      // удар зсуває легке (до NUDGE_MASS колод) на піксель …
    public static final double NUDGE_MIN = PIXEL / 2;    // … важче — менше, але не менше пів пікселя
    public static final double NUDGE_MASS = 4;
    public static final int NUDGE_GAP = 5;               // не частіше раз на стільки тіків
    public static final double REACH = 5;                // дістає рукою (бл.)
    public static final double MARGIN = 0.06, SAMPLE = 0.25;   // «торкається» — ще не заважає; перевіряє точки через стільки блока

    public static final double SLIDE_SHARE = 0.5;        // на льоду й снігу має лежати більше такої частки стовбура
    public static final double ICE_SPEED = 2.4;          // легке по льоду, бл./с …
    public static final double SNOW_SPEED = 0.55;        // … по снігу
    public static final double DRAG_MASS = 12;           // стільки колод — удвічі повільніше, 24 — утричі …
    public static final double ICE_FRICTION = 0.04, SNOW_FRICTION = 0.12;   // тертя, поки тягнуть
    public static final double HOLD = 1.35;              // тягне, коли гравець далі від місця, за яке взявся (бл., по землі)
    public static final double LET_GO = 3.0;             // далі — вислизнуло з рук
    public static final double PULL_BIAS = 4;            // за кожен блок розтягу — швидше на стільки бл./с (до межі)
    public static final double WALK = 4.3;               // звичайна хода гравця, бл./с: його швидкість — під швидкість дерева
    public static final double STUCK_WALK = 0.25;        // застрягло — гравець майже не йде (бл./с)
    public static final int LOOK_DOWN = 4;               // землю під стовбуром шукає не глибше (бл.)
    public static final int FX_EVERY = 7;                // шурхіт і сніг з-під стовбура — раз на стільки тіків
    private static final UUID SLOW_ID = UUID.fromString("1d0f7a52-54b7-4b0e-9a63-7d5b1a0c9e27");

    private Trunk() {}

    // ---------- удар ----------

    /** Гравець ударив фізичне тіло не сокирою */
    public static void hit(ServerPlayer p, WoodBodyEntity e) {
        if (p.isSpectator() || e.isRemoved() || e.left() || e.holder != null || e.dragger != null || e.body.hinged
                || com.gigongibus.hungrycows.carry.Carrying.busy(p)) return;
        ServerLevel level = p.serverLevel();
        if (e.level() != level) return;
        if (e.body.dirty) e.body.recompute();
        Vec3 eye = p.getEyePosition(), look = p.getLookAngle();
        double[] h = pick(e.body, eye, look, REACH + 0.5);
        if (h == null) return;
        int i = (int) h[0];
        Part part = e.body.parts.get(i);
        Vec3 at = eye.add(look.scale(h[1]));
        if (part.leaf) { breakLeaf(level, p, e, part); return; }
        if (e.isPiece()) return;                                   // шматок штовхає `WoodBodyEntity.hurt`
        if (p.getAbilities().instabuild && !Chopping.holdsAxe(p)) {   // у творчому — ламається, як простий блок
            fx(level, part, at, 12);
            BodyChop.rebuild(level, e, i, List.of(), new Vector3d(part.c), Direction.Axis.Y, 0, false);
            return;
        }
        if (level.getGameTime() - e.lastNudge < NUDGE_GAP) return;
        e.lastNudge = level.getGameTime();
        nudge(level, e, at, look, p.isSprinting() ? 1.5 : 1);
        fx(level, part, at, 3);
    }

    private static void fx(ServerLevel level, Part part, Vec3 at, int n) {
        BlockState st = part.state != null ? part.state : com.gigongibus.hungrycows.chop.WoodPiece.block(part.piece.wood, false).defaultBlockState();
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, st), at.x, at.y, at.z, n, 0.08, 0.08, 0.08, 0.02);
        level.playSound(null, BlockPos.containing(at), SoundEvents.WOOD_HIT, SoundSource.BLOCKS, 0.9F, 0.6F);
    }

    /** Зсунути від удару в точку at уздовж погляду: саме це місце — на піксель чи пів, решта стовбура ледь повертається за ним. false — уперлось */
    public static boolean nudge(ServerLevel level, WoodBodyEntity e, Vec3 at, Vec3 look, double strength) {
        RigidBody b = e.body;
        Vector3d u = new Vector3d(look.x, 0, look.z);
        if (u.lengthSquared() < 1e-6) return false;
        u.normalize();
        double dist = Math.max(NUDGE_MIN, NUDGE_LIGHT / Math.max(1, b.mass / NUDGE_MASS)) * strength;
        Vector3d cw = b.comWorld(new Vector3d()), r = new Vector3d(at.x, at.y, at.z).sub(cw);
        double lever = r.z * u.x - r.x * u.z, spin = b.iWorldInv.m11, k = dist / (b.invMass + lever * lever * spin);
        PhysicsWorld world = PhysicsWorld.of(level);
        int was = world.stuckPoints(e, b.pos, b.q, MARGIN, SAMPLE);
        for (double part = 1; part > 0.2; part /= 2) {
            Quaterniond q = new Quaterniond(b.q).premul(new Quaterniond().rotateY(lever * spin * k * part)).normalize();
            Vector3d pos = new Vector3d(cw).fma(b.invMass * k * part, u).sub(q.transform(new Vector3d(b.com)));
            if (world.stuckPoints(e, pos, q, MARGIN, SAMPLE) > was) continue;
            e.moveTo(pos, q);
            return true;
        }
        return false;
    }

    private static void breakLeaf(ServerLevel level, ServerPlayer p, WoodBodyEntity e, Part part) {
        Vector3d c = e.body.toWorld(part.c.x, part.c.y, part.c.z, new Vector3d());
        BlockPos pos = BlockPos.containing(c.x, c.y, c.z);
        part.gone = true;
        e.partsChanged();
        level.playSound(null, pos, part.state.getSoundType().getBreakSound(), SoundSource.BLOCKS, 0.8F, 0.9F);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, part.state), c.x, c.y, c.z, 14, 0.3, 0.3, 0.3, 0.03);
        if (p.getAbilities().instabuild) return;
        for (var drop : Block.getDrops(part.state, level, pos, null, p, p.getMainHandItem())) Block.popResource(level, pos, drop);
        if (p.getMainHandItem().is(net.minecraft.world.item.Items.SHEARS))
            p.getMainHandItem().hurtAndBreak(1, p, x -> x.broadcastBreakEvent(net.minecraft.world.InteractionHand.MAIN_HAND));
    }

    /** На яку частину тіла (і листок) дивиться: {номер, відстань}; null — повз */
    public static double[] pick(RigidBody b, Vec3 eye, Vec3 look, double reach) {
        int[] wood = BodyChop.pick(b, eye, look, reach);
        double best = wood == null ? reach : wood[2] / 1000.0;
        int found = wood == null ? -1 : wood[0];
        Vector3d o = b.toLocal(new Vector3d(eye.x, eye.y, eye.z), new Vector3d());
        Vector3d d = b.rot.transformTranspose(new Vector3d(look.x, look.y, look.z));
        for (int i = 0; i < b.parts.size(); i++) {
            Part p = b.parts.get(i);
            if (p.gone || !p.leaf) continue;
            double in = 0, out = best;
            for (int a = 0; a < 3 && in < out; a++) {
                double oo = o.get(a) - p.c(a), dd = d.get(a), h = p.h(a);
                if (Math.abs(dd) < 1e-9) { if (Math.abs(oo) > h) in = out; continue; }
                double t1 = (-h - oo) / dd, t2 = (h - oo) / dd;
                in = Math.max(in, Math.min(t1, t2));
                out = Math.min(out, Math.max(t1, t2));
            }
            if (in >= out) continue;
            best = in;
            found = i;
        }
        return found < 0 ? null : new double[]{ found, best };
    }

    // ---------- перетягування ----------

    /** На чому лежить стовбур: частки {лід, сніг, решта} за колодами; де під ним порожньо — не рахується */
    public static double[] ground(ServerLevel level, RigidBody b) {
        double[] n = new double[3];
        Vector3d c = new Vector3d();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (Part part : b.parts) {
            if (part.gone || part.leaf) continue;
            b.toWorld(part.c.x, part.c.y, part.c.z, c);
            double low = c.y - Math.abs(b.rot.m01()) * part.hx - Math.abs(b.rot.m11()) * part.hy - Math.abs(b.rot.m21()) * part.hz;
            p.set(c.x, low + 0.05, c.z);
            for (int i = 0; i <= LOOK_DOWN; i++, p.move(Direction.DOWN)) {
                BlockState s = level.getBlockState(p);
                boolean snow = s.is(BlockTags.SNOW) || s.getBlock() instanceof SnowLayerBlock;
                if (!snow && s.getCollisionShape(level, p).isEmpty()) continue;
                n[snow ? 1 : s.is(BlockTags.ICE) ? 0 : 2] += part.mass;
                break;
            }
        }
        double sum = n[0] + n[1] + n[2];
        if (sum > 0) for (int i = 0; i < 3; i++) n[i] /= sum;
        return n;
    }

    public static boolean slides(ServerLevel level, RigidBody b) {
        double[] g = ground(level, b);
        return g[0] + g[1] > SLIDE_SHARE;
    }

    /** Узятись за стовбур, що лежить на льоду чи снігу */
    static boolean grab(ServerPlayer p, WoodBodyEntity e) {
        double[] h = pickWood(p, e);
        if (h == null || p.isPassenger()) return false;
        Vec3 at = p.getEyePosition().add(p.getLookAngle().scale(h[1]));
        Turning.release(p);
        e.setDragger(p, e.body.toLocal(new Vector3d(at.x, at.y, at.z), new Vector3d()));
        e.level().playSound(null, BlockPos.containing(at), SoundEvents.WOOD_HIT, SoundSource.BLOCKS, 0.7F, 0.7F);
        return true;
    }

    private static double[] pickWood(ServerPlayer p, WoodBodyEntity e) {
        int[] h = BodyChop.pick(e.body, p.getEyePosition(), p.getLookAngle(), Turning.REACH);
        return h == null ? null : new double[]{ h[0], h[2] / 1000.0 };
    }

    /** Чи гравець ще може тягти: живий, на ногах, руки порожні (або сокира), не вдарили */
    private static boolean able(ServerPlayer p, WoodBodyEntity e) {
        return !p.isRemoved() && p.isAlive() && p.level() == e.level() && !p.isSpectator() && !p.isPassenger() && !p.isSleeping() && p.hurtTime == 0
                && !com.gigongibus.hungrycows.carry.Carrying.busy(p) && (p.getMainHandItem().isEmpty() || Chopping.holdsAxe(p));
    }

    /** Раз на тік, поки тягнуть (з `PhysicsWorld.tick`): з якою швидкістю їде місце, за яке взявся; null — не тягнеться */
    static Vector3d pull(ServerLevel level, WoodBodyEntity e) {
        ServerPlayer p = e.dragger;
        RigidBody b = e.body;
        Vector3d knot = b.toWorld(e.dragLocal.x, e.dragLocal.y, e.dragLocal.z, new Vector3d());
        Vector3d n = new Vector3d(p.getX() - knot.x, 0, p.getZ() - knot.z);
        double dist = n.length();
        if (!able(p, e) || e.tied() || dist > LET_GO || Math.abs(knot.y - p.getY() - 0.7) > 2.2) { e.setDragger(null, null); return null; }
        if (level.getGameTime() % 5 == 0 || e.dragGround == null) e.dragGround = ground(level, b);
        double[] g = e.dragGround;
        double slick = g[0] + g[1], max = slick <= SLIDE_SHARE ? 0 : (ICE_SPEED * g[0] + SNOW_SPEED * g[1]) / slick / (1 + b.mass / DRAG_MASS);
        slow(p, 1 - Math.max(STUCK_WALK, max) / WALK);
        boolean pulls = dist > HOLD;
        if (!pulls) return null;
        if (max == 0) {                                            // застряг на землі: лише рипить
            if (level.getGameTime() % 25 == 0) level.playSound(null, BlockPos.containing(knot.x, knot.y, knot.z), com.gigongibus.hungrycows.ModSounds.CREAK.get(), SoundSource.BLOCKS, 0.6F, 0.8F);
            return null;
        }
        if (level.getGameTime() % FX_EVERY == 0 && b.v.length() > 0.15) scrape(level, b, g);
        return n.mul(Math.min(max, (dist - HOLD) * PULL_BIAS + max * 0.3) / dist);
    }

    /** Тертя під тілом, поки його тягнуть (−1 — звичайне) */
    static double friction(WoodBodyEntity e) {
        double[] g = e.dragGround;
        return e.dragger == null || g == null || g[0] + g[1] <= SLIDE_SHARE ? -1 : g[0] >= g[1] ? ICE_FRICTION : SNOW_FRICTION;
    }

    /** За підкрок, разом із дотиками: місце, за яке взявся, їде не повільніше за want */
    static void pull(RigidBody b, Vector3d local, Vector3d want) {
        Vector3d knot = b.toWorld(local.x, local.y, local.z, new Vector3d()), cw = b.comWorld(new Vector3d());
        knot.y = cw.y;                                             // тягне рівно — стовбур не перекидається
        double speed = want.length();
        Vector3d n = new Vector3d(want).div(speed);
        double vn = b.velAt(knot, cw, new Vector3d()).dot(n), k = b.invMassAlong(new Vector3d(knot).sub(cw), n);
        if (vn >= speed || k <= 0) return;
        b.impulse(n.mul((speed - vn) / k), knot, cw);
        b.asleep = false;
        b.still = 0;
    }

    /** З-під стовбура летить сніг чи крига, шурхоче */
    private static void scrape(ServerLevel level, RigidBody b, double[] g) {
        BlockState under = (g[0] >= g[1] ? net.minecraft.world.level.block.Blocks.ICE : net.minecraft.world.level.block.Blocks.SNOW_BLOCK).defaultBlockState();
        Vector3d c = new Vector3d();
        for (Part p : b.parts) {
            if (p.gone || p.leaf || level.random.nextInt(3) > 0) continue;
            b.toWorld(p.c.x, p.c.y, p.c.z, c);
            double low = c.y - Math.abs(b.rot.m01()) * p.hx - Math.abs(b.rot.m11()) * p.hy - Math.abs(b.rot.m21()) * p.hz;
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, under), c.x, low + 0.05, c.z, g[0] >= g[1] ? 2 : 5, 0.4, 0.02, 0.4, 0.02);
        }
        b.comWorld(c);
        level.playSound(null, BlockPos.containing(c.x, c.y, c.z), under.getSoundType().getStepSound(), SoundSource.BLOCKS, 0.6F, g[0] >= g[1] ? 0.5F : 0.7F);
    }

    static void slow(Player p, double amount) {
        AttributeInstance a = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (a == null) return;
        AttributeModifier m = a.getModifier(SLOW_ID);
        if (m != null && Math.abs(m.getAmount() + amount) < 0.01) return;
        if (m != null) a.removeModifier(SLOW_ID);
        if (amount > 0) a.addTransientModifier(new AttributeModifier(SLOW_ID, "hungrycows trunk drag", -amount, AttributeModifier.Operation.MULTIPLY_TOTAL));
    }
}
