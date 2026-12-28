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
    public static final double FALLS = 0.4;              // рухається швидше (бл./с) — уже падає чи котиться
    public static final double PUSH_FALLING = 0.5;       // такому удар лише додає поштовху
    // удар по дереву на льоду: їде саме, і що легше, то далі (Fij, 27.12)
    public static final double ICE_HIT = 6, ICE_HIT_MAX = 2.5;   // швидкість від удару: 6 / (1 + колод), але не більше (бл./с)
    public static final double ICE_HIT_FRICTION = 0.06;  // і так ковзає, поки не спиниться
    public static final double ICE_HIT_TURN = 0.35;      // ударив не посередині — розвертає лише на таку частку
    public static final int NUDGE_GAP = 5;               // не частіше раз на стільки тіків
    public static final double REACH = 5;                // дістає рукою (бл.)
    public static final double MARGIN = 0.06, SAMPLE = 0.25;   // «торкається» — ще не заважає; перевіряє точки через стільки блока

    public static final double SLIDE_SHARE = 0.5;        // на льоду й снігу має лежати більше такої частки стовбура
    public static final double ICE_SPEED = 3.6;          // легке по льоду, бл./с …
    public static final double SNOW_SPEED = 0.75;        // … по снігу
    public static final double DRAG_MASS = 6;            // стільки колод — удвічі повільніше, 12 — утричі … (Fij, 27.12: «що більше, то слабкіше»)
    public static final double ICE_FRICTION = 0.04, SNOW_FRICTION = 0.12, GROUND_FRICTION = 0.2;   // тертя, поки тягнуть
    // СИЛА ОДНІЄЇ ЛЮДИНИ (Fij, 28.12: «реальна тяжкість»): важче — ні з місця; двоє гравців тягнуть удвічі більше, далі — розрубати чи кінь
    public static final double ICE_MOST = 16, SNOW_MOST = 9, GROUND_MOST = 1.1;   // тонн на лід / сніг / землю
    public static final double GROUND_SPEED = 0.8, GROUND_FASTEST = 1.4;   // одну тонну по землі, бл./с; легше — швидше, але не більше
    public static final double STRAIN = 0.35;            // що ближче до межі сили, то повільніше: на межі — така частка швидкості
    public static final double HIT_MOST = 16;            // удар кулаком важчого не зрушить зовсім
    // Fij (27.12): «камера сильно трясеться», «тягнути можна лише з одної сторони»: стовбур їде за гравцем рівно, без ривків, і з будь-якого боку
    public static final double HOLD_MIN = 0.6, HOLD_MAX = 2.8;   // відстань від гравця до місця, за яке взявся (бл., по землі), — у цих межах
    // Fij (27.12): «гравець занадто далеко відходить, а повинен прямо біля нього стояти», «штовхає — відводить убік», «сильно заносить»
    public static final double CLOSE = 0.65;             // тримає так, що від середини гравця до кори стільки (0,3 — уже впритул) …
    public static final double CLOSER = 1.2;             // … узявся здалеку — підтягує до себе (бл./с)
    public static final double STRETCH = 0.35;           // руки простягаються ще на стільки, далі гравець сам не відходить (`TurnClient`) …
    public static final double STRETCH_WALK = 0.02;      // … хіба дуже повільно (бл. за тік) — так можна відірватись від того, що застрягло
    public static final double TRAIL = 1.2;              // стовбур стає вздовж дороги, як причіп (1 — рівно як причіп, більше — швидше вирівнюється)
    public static final double TRAIL_FROM = 0.3, TRAIL_FULL = 0.8;   // узявся майже посередині (ближче стількох бл. до ваги) — не розвертає
    public static final double TURN_FORCE = 14;          // повертає його не різкіше (рад/с за с)
    public static final double STEER = 4;                // штовхає — веде туди, куди дивиться: за кожен блок убік стільки бл./с
    public static final double SLIP = 1.8;               // гравець далі ще на стільки — вислизнуло з рук
    public static final double SLACK = 0.03;             // руки ледь згинаються: на стільки ближче чи далі — стовбур ще стоїть
    public static final double PULL_BIAS = 8;            // за кожен блок розтягу — швидше на стільки бл./с (до межі)
    public static final double PUSH_BIAS = 16;           // … а штовхає — на стільки: щоб рушив раніше, ніж гравець упреться в нього грудьми
    public static final double PRESS = 0.15, PRESS_EASE = 0.35;   // штовхаючи, гравець підходить ближче на стільки, далі йде рівно зі стовбуром (`TurnClient`)
    public static final double DRAG_ACCEL = 5;           // розганяється й гальмує не різкіше (бл./с за с)
    public static final double DRAG_BRAKE = 8;           // … а гальмує, коли гравець пішов у другий бік, — дужче: інакше стовбур з розгону тікав з рук
    public static final double PULL_FORCE = 9;           // сила рук: розганяє стовбур не більше ніж на стільки бл./с за с — уперся в пень чи камінь, то стоїть, а не вилазить на нього
    public static final double SWING_DRAG = 3;           // дальній кінець не мотиляє: обертання гасне (за с)
    public static final double AWAY_EASE = 0.4;          // місце гравця доходить до сервера нерівно — відстань згладжує (частка за тік)
    public static final double SPEED_EASE = 0.15;        // межа швидкості міняється поступово (частка за тік)
    // удар: не стрибок за один тік, а важкий плавний зсув (Fij, 27.12: «занадто топорно»)
    // Fij (28.12): «скаче, коли штовхаєш ударами»: швидкість не обривається й не стрибає — наступний удар лише додає до того, що вже їде
    public static final double EASE = 0.3;              // що більше, то швидше доїжджає (за тік); рушає й спиняється завжди плавно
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
        if (SnowOnWood.sweep(p, e)) { e.lastNudge = level.getGameTime(); return; }      // спершу сніг, як зі звичайного блока (Fij, 28.12)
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
        // ще їде від попереднього удару — цей додається до нього
        Vector3d from = e.easing() ? e.easePos : b.pos;
        Quaterniond turn = e.easing() ? e.easeQ : b.q;
        Vector3d cw = turn.transform(new Vector3d(b.com)).add(from), r = new Vector3d(at.x, at.y, at.z).sub(cw);
        double lever = r.z * u.x - r.x * u.z, spin = b.iWorldInv.m11, k = dist / (b.invMass + lever * lever * spin);
        PhysicsWorld world = PhysicsWorld.of(level);
        if (!b.asleep && b.v.length() > FALLS || !world.balanced(b)) {    // вже падає чи звисає за край — удар лише підштовхує, а не тримає в повітрі (Fij, 27.12)
            e.fall();
            b.impulse(new Vector3d(u).mul(PUSH_FALLING * strength), new Vector3d(at.x, at.y, at.z), b.comWorld(new Vector3d()));
            return true;
        }
        if (b.mass > HIT_MOST) return false;                       // заважке — лише глухий стук (Fij, 28.12)
        if (ground(level, b)[0] > SLIDE_SHARE) {                   // на льоду — їде
            double v = Math.min(ICE_HIT_MAX, ICE_HIT / (1 + b.mass)) * strength;
            e.fall();
            b.slick = b.landed = true;
            Vector3d c = b.comWorld(new Vector3d()), p = new Vector3d(c).lerp(new Vector3d(at.x, c.y, at.z), ICE_HIT_TURN);
            b.impulse(new Vector3d(u).mul(v * b.mass), p, c);
            heave(level, e, u);
            return true;
        }
        int was = world.stuckPoints(e, b.pos, b.q, MARGIN, SAMPLE);
        for (double part = 1; part > 0.2; part /= 2) {
            Quaterniond q = new Quaterniond(turn).premul(new Quaterniond().rotateY(lever * spin * k * part)).normalize();
            Vector3d pos = new Vector3d(cw).fma(b.invMass * k * part, u).sub(q.transform(new Vector3d(b.com)));
            if (world.stuckPoints(e, pos, q, MARGIN, SAMPLE) > was) continue;
            e.ease(pos, q);
            heave(level, e, u);
            return true;
        }
        return false;
    }

    /** Важке зрушило: шкребе по землі, крона шелестить, стовбур ледь перекочується й вертається (це — у гравця, `WoodBodyEntity.rock`) */
    private static void heave(ServerLevel level, WoodBodyEntity e, Vector3d u) {
        RigidBody b = e.body;
        level.broadcastEntityEvent(e, e.rockSide(u) < 0 ? WoodBodyEntity.ROCK_BACK : WoodBodyEntity.ROCK);
        Vector3d c = new Vector3d();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        boolean heard = false;
        for (Part part : b.parts) {
            if (part.gone) continue;
            if (part.leaf ? level.random.nextInt(8) > 0 : level.random.nextInt(2) > 0) continue;
            b.toWorld(part.c.x, part.c.y, part.c.z, c);
            if (part.leaf) {
                level.sendParticles(com.gigongibus.hungrycows.fell.Felling.leafFx(part.state, ParticleTypes.FALLING_DUST), c.x, c.y - 0.3, c.z, 1, 0.3, 0.1, 0.3, 0);
                continue;
            }
            double low = low(b, part, c);
            BlockState s = level.getBlockState(p.set(c.x, low - 0.1, c.z));
            if (s.isAir()) continue;
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), c.x, low + 0.05, c.z, 3, 0.35, 0.02, 0.35, 0.02);
            if (!heard) level.playSound(null, p, s.getSoundType().getStepSound(), SoundSource.BLOCKS, 0.5F, 0.5F);
            heard = true;
        }
        if (b.leafMass > 0) level.playSound(null, e.blockPosition(), SoundEvents.GRASS_BREAK, SoundSource.BLOCKS, 0.4F, 0.6F);
    }

    /** Низ частини у світі (c — її середина) */
    static double low(RigidBody b, Part p, Vector3d c) {
        return c.y - Math.abs(b.rot.m01()) * p.hx - Math.abs(b.rot.m11()) * p.hy - Math.abs(b.rot.m21()) * p.hz;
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
            p.set(c.x, low(b, part, c) + 0.05, c.z);
            for (int i = 0; i <= LOOK_DOWN; i++, p.move(Direction.DOWN)) {
                BlockState s = level.getBlockState(p);
                boolean snow = snow(s);
                if (!snow && s.getCollisionShape(level, p).isEmpty()) continue;
                if (!snow && !s.is(BlockTags.ICE)) snow = snowAround(level, p);
                n[snow ? 1 : s.is(BlockTags.ICE) ? 0 : 2] += part.mass;
                break;
            }
        }
        double sum = n[0] + n[1] + n[2];
        if (sum > 0) for (int i = 0; i < 3; i++) n[i] /= sum;
        return n;
    }

    private static boolean snow(BlockState s) {
        return s.is(BlockTags.SNOW) || s.getBlock() instanceof SnowLayerBlock;
    }

    /** Земля, на якій лежить сніг (Fij, 27.12): просто під стовбуром його нема — він його й заступив, — але довкола є */
    private static boolean snowAround(ServerLevel level, BlockPos ground) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos n = ground.relative(d);
            if (snow(level.getBlockState(n.above())) || snow(level.getBlockState(n))) return true;
        }
        return snow(level.getBlockState(ground.above()));
    }

    public static boolean slides(ServerLevel level, RigidBody b) {
        double[] g = ground(level, b);
        return g[0] + g[1] > SLIDE_SHARE;
    }

    /** Найбільша швидкість, з якою стільки людей зрушить це тіло на такій землі (бл./с); 0 — не зрушить */
    public static double pace(double[] g, double mass, int people) {
        double slick = g[0] + g[1], most, v;
        if (slick > SLIDE_SHARE) {
            most = (ICE_MOST * g[0] + SNOW_MOST * g[1]) / slick * people;
            v = (ICE_SPEED * g[0] + SNOW_SPEED * g[1]) / slick / (1 + mass / people / DRAG_MASS);
        } else {
            most = GROUND_MOST * people;
            v = Math.min(GROUND_FASTEST, GROUND_SPEED * people / Math.max(1e-3, mass));
        }
        if (mass > most) return 0;
        double k = mass / most;
        return v * (1 - (1 - STRAIN) * Math.max(0, (k - 0.5) * 2));
    }

    /** Присів + R: підняти заважко — узятись і волочити за собою, хоч і по землі. false — і так не зрушить */
    public static boolean haul(ServerPlayer p, WoodBodyEntity e) {
        if (e.isRemoved() || e.left() || e.holder != null || e.body.hinged || e.tied()) return false;
        if (!p.getMainHandItem().isEmpty() && !Chopping.holdsAxe(p)) return false;
        if (e.dragger != null) return e.dragger != p && help(p, e);
        return pace(ground(p.serverLevel(), e.body), e.body.mass, 1) > 0 && grab(p, e);
    }

    /** Ще один гравець береться за той самий стовбур: удвох — сильніші */
    static boolean help(ServerPlayer p, WoodBodyEntity e) {
        double[] h = pickWood(p, e);
        if (h == null || p.isPassenger() || !able(p, e)) return false;
        Vec3 at = p.getEyePosition().add(p.getLookAngle().scale(h[1]));
        e.helpers.put(p, e.body.toLocal(new Vector3d(at.x, at.y, at.z), new Vector3d()));
        e.syncDrag();
        e.level().playSound(null, BlockPos.containing(at), SoundEvents.WOOD_HIT, SoundSource.BLOCKS, 0.7F, 0.7F);
        return true;
    }

    /** Помічники, що відійшли чи відпустили, — більше не рахуються */
    private static void checkHelpers(WoodBodyEntity e) {
        boolean gone = e.helpers.entrySet().removeIf(x -> {
            Vector3d k = e.body.toWorld(x.getValue().x, x.getValue().y, x.getValue().z, new Vector3d());
            if (able(x.getKey(), e) && Math.hypot(k.x - x.getKey().getX(), k.z - x.getKey().getZ()) < HOLD_MAX + SLIP) return false;
            slow(x.getKey(), 0);
            return true;
        });
        if (gone) e.syncDrag();
    }

    /** Узятись за стовбур, що лежить на льоду чи снігу */
    static boolean grab(ServerPlayer p, WoodBodyEntity e) {
        double[] h = pickWood(p, e);
        if (h == null || p.isPassenger()) return false;
        Vec3 at = p.getEyePosition().add(p.getLookAngle().scale(h[1]));
        Turning.release(p);
        e.setDragger(p, e.body.toLocal(new Vector3d(at.x, at.y, at.z), new Vector3d()));
        e.dragHold = Math.max(HOLD_MIN, Math.min(HOLD_MAX, Math.hypot(at.x - p.getX(), at.z - p.getZ())));
        e.level().playSound(null, BlockPos.containing(at), SoundEvents.WOOD_HIT, SoundSource.BLOCKS, 0.7F, 0.7F);
        return true;
    }

    private static double[] pickWood(ServerPlayer p, WoodBodyEntity e) {
        return grip(e, p.getEyePosition(), p.getLookAngle(), Turning.REACH);
    }

    /** За що береться: колода; з боку крони до неї не дістати — тоді за гілля, на яке дивиться (Fij, 27.12). {частина, відстань} або null */
    public static double[] grip(WoodBodyEntity e, Vec3 eye, Vec3 look, double reach) {
        int[] h = BodyChop.pick(e.body, eye, look, reach);
        if (h != null) return new double[]{ h[0], h[2] / 1000.0 };
        return e.kind == WoodBodyEntity.TREE && e.body.leafMass > 0 ? pick(e.body, eye, look, reach) : null;
    }

    /** Чи гравець ще може тягти: живий, на ногах, руки порожні (або сокира), не вдарили */
    private static boolean able(ServerPlayer p, WoodBodyEntity e) {
        return !p.isRemoved() && p.isAlive() && p.level() == e.level() && !p.isSpectator() && !p.isPassenger() && !p.isSleeping() && p.hurtTime == 0
                && !com.gigongibus.hungrycows.carry.Carrying.busy(p) && (p.getMainHandItem().isEmpty() || Chopping.holdsAxe(p));
    }

    /** На якій відстані від місця, за яке взявся, стоїть гравець, коли тримає впритул (бл., по землі); і в грі гравця */
    public static double near(RigidBody b, Vector3d local, Vec3 player) {
        Vector3d knot = b.toWorld(local.x, local.y, local.z, new Vector3d());
        double dx = knot.x - player.x, dz = knot.z - player.z, dist = Math.hypot(dx, dz), best = 1e9, y = knot.y;
        if (dist < 1e-3) return HOLD_MIN;
        for (Part p : b.parts) {                                   // на висоті середини колоди: узятись міг і зверху
            if (p.gone || p.leaf) continue;
            double d = p.c.distanceSquared(local);
            if (d < best) { best = d; y = b.toWorld(p.c.x, p.c.y, p.c.z, new Vector3d()).y; }
        }
        int[] h = BodyChop.pick(b, new Vec3(player.x, y, player.z), new Vec3(dx / dist, 0, dz / dist), dist + 0.1);
        return Math.max(HOLD_MIN, Math.min(HOLD_MAX, h == null ? CLOSE : dist - h[2] / 1000.0 + CLOSE));
    }

    /** Раз на тік, поки тягнуть (з `PhysicsWorld.tick`): {місце, за яке взявся; напрям до гравця; (швидкість туди, тертя, поштовх за підкрок); (поштовх убік)}; null — не тягнеться */
    static Vector3d[] pull(ServerLevel level, WoodBodyEntity e) {
        ServerPlayer p = e.dragger;
        RigidBody b = e.body;
        Vector3d knot = b.toWorld(e.dragLocal.x, e.dragLocal.y, e.dragLocal.z, new Vector3d());
        Vector3d n = new Vector3d(p.getX() - knot.x, 0, p.getZ() - knot.z);
        double dist = n.length();
        if (!e.helpers.isEmpty()) checkHelpers(e);
        if (!able(p, e) || e.tied() || dist > e.dragHold + SLIP || Math.abs(knot.y - p.getY() - 0.7) > 3) { e.setDragger(null, null); return null; }
        boolean first = e.dragGround == null;
        if (level.getGameTime() % 5 == 0 || first) e.dragGround = ground(level, b);
        double[] g = e.dragGround;
        double max = pace(g, b.mass, 1 + e.helpers.size());
        e.dragMax = first || max == 0 ? max : e.dragMax + (max - e.dragMax) * SPEED_EASE;
        slow(p, 1 - Math.max(STUCK_WALK, e.dragMax) / WALK);
        double load = max <= 0 ? 1 : Math.min(1, 0.4 + 0.6 * b.mass / (1 + e.helpers.size()) / (g[0] + g[1] > SLIDE_SHARE ? ICE_MOST : GROUND_MOST));
        com.gigongibus.hungrycows.carry.Carrying.toil(p, load);
        for (ServerPlayer o : e.helpers.keySet()) { slow(o, 1 - Math.max(STUCK_WALK, e.dragMax) / WALK); com.gigongibus.hungrycows.carry.Carrying.toil(o, load); }
        double near = near(b, e.dragLocal, p.position());
        if (max > 0 && dist < e.dragHold + STRETCH) e.dragHold = Math.max(near, Math.min(dist, e.dragHold - CLOSER / 20));
        double off = dist - e.dragHold, away = Math.signum(off) * Math.max(0, Math.abs(off) - SLACK);
        away = e.dragAway = first ? away : e.dragAway + (away - e.dragAway) * AWAY_EASE;
        if (max == 0) {                                            // застряг на землі: лише рипить
            e.dragSpeed = 0;
            if (away > 0 && level.getGameTime() % 25 == 0) level.playSound(null, BlockPos.containing(knot.x, knot.y, knot.z), com.gigongibus.hungrycows.ModSounds.CREAK.get(), SoundSource.BLOCKS, 0.6F, 0.8F);
            return null;
        }
        // відходить — стовбур за ним, іде на нього — штовхає перед собою; розганяється й спиняється плавно
        double want = Math.max(-e.dragMax, Math.min(e.dragMax, away * (away < 0 ? PUSH_BIAS : PULL_BIAS))), most = (want * e.dragSpeed < 0 ? DRAG_BRAKE : DRAG_ACCEL) / 20;
        e.dragSpeed += Math.max(-most, Math.min(most, want - e.dragSpeed));
        if (dist < 1e-3 || Math.abs(e.dragSpeed) < 1e-3 && b.asleep) return null;
        if (level.getGameTime() % FX_EVERY == 0 && b.v.length() > 0.15) scrape(level, b, g);
        n.div(dist);
        // штовхає: котить перед собою туди, куди дивиться. Не «від гравця до місця, за яке взявся»: воно зовсім близько, тож ледь зійшов убік — і
        // стовбур утікав у другий бік
        double steer = 0;
        if (e.dragSpeed < 0) {
            Vec3 f = Vec3.directionFromRotation(0, p.getYRot());
            if (f.x * -n.x + f.z * -n.z > 0.3) {
                steer = Math.max(-1, Math.min(1, (f.x * -n.z + f.z * n.x) * dist * STEER)) * Math.abs(e.dragSpeed);
                n.set(-f.x, 0, -f.z).normalize();
            }
        }
        // стовбур стає вздовж дороги: середина ваги — за місцем, за яке взявся, якщо дивитись від гравця (і тягне, і штовхає)
        Vector3d r = b.comWorld(new Vector3d()).sub(knot);
        double lever = Math.hypot(r.x, r.z), turn = 0;
        if (lever > TRAIL_FROM) turn = Math.sin(Math.max(-1.5, Math.min(1.5, Math.atan2(r.x * n.z - r.z * n.x, -r.x * n.x - r.z * n.z)))) * Math.abs(e.dragSpeed) * TRAIL / Math.max(TRAIL_FULL, lever)
                * Math.min(1, (lever - TRAIL_FROM) / (TRAIL_FULL - TRAIL_FROM));
        return new Vector3d[]{ new Vector3d(e.dragLocal), n, new Vector3d(e.dragSpeed, friction(e), 0), new Vector3d(0, steer, 0), new Vector3d(turn, 0, 0) };
    }

    /** Тертя під тілом, поки його тягнуть (−1 — звичайне) */
    static double friction(WoodBodyEntity e) {
        double[] g = e.dragGround;
        if (e.dragger == null || g == null) return -1;
        return g[0] + g[1] <= SLIDE_SHARE ? GROUND_FRICTION : g[0] >= g[1] ? ICE_FRICTION : SNOW_FRICTION;
    }

    /** За підкрок, разом із дотиками: місце, за яке взявся, їде до гравця (n) рівно зі швидкістю speed — і не швидше, щоб не наїхало */
    static void pull(RigidBody b, Vector3d local, Vector3d n, Vector3d state, Vector3d side, Vector3d turn, double dt) {
        double speed = state.x;
        Vector3d knot = b.toWorld(local.x, local.y, local.z, new Vector3d()), cw = b.comWorld(new Vector3d());
        knot.y = cw.y;                                             // тягне рівно — стовбур не перекидається
        double vn = b.velAt(knot, cw, new Vector3d()).dot(n), k = b.invMassAlong(new Vector3d(knot).sub(cw), n);
        if (k <= 0) return;
        double most = b.mass * PULL_FORCE * dt, j = Math.max(-most, Math.min(most, state.z + (speed - vn) / k)) - state.z;   // z — уже за цей підкрок
        state.z += j;
        b.impulse(new Vector3d(n).mul(j), knot, cw);
        // руки тримають кінець і вбік: їде рівно за гравцем, а не гойдається з боку в бік, як на мотузці (Fij, 27.12, відео)
        Vector3d t = new Vector3d(-n.z, 0, n.x);
        double kt = b.invMassAlong(new Vector3d(knot).sub(cw), t);
        if (kt > 0) {
            double jt = Math.max(-most, Math.min(most, side.x + (side.y - b.velAt(knot, cw, new Vector3d()).dot(t)) / kt)) - side.x;
            side.x += jt;
            b.impulse(t.mul(jt), knot, cw);
        }
        double was = turn.y, twist = TURN_FORCE * dt;
        turn.y = Math.max(-twist, Math.min(twist, was + turn.x - b.w.y));
        b.w.y += turn.y - was;
        if (Math.abs(speed) < 0.02) return;
        b.asleep = false;
        b.still = 0;
    }

    /** З-під стовбура летить сніг чи крига, шурхоче */
    private static void scrape(ServerLevel level, RigidBody b, double[] g) {
        BlockState under = (g[0] >= g[1] ? net.minecraft.world.level.block.Blocks.ICE : net.minecraft.world.level.block.Blocks.SNOW_BLOCK).defaultBlockState();
        Vector3d c = b.comWorld(new Vector3d());
        if (g[0] + g[1] <= SLIDE_SHARE) {                          // по землі — те, що справді під ним
            BlockState s = level.getBlockState(BlockPos.containing(c.x, b.aabb()[1] - 0.1, c.z));
            if (!s.isAir()) under = s;
        }
        for (Part p : b.parts) {
            if (p.gone || p.leaf || level.random.nextInt(3) > 0) continue;
            b.toWorld(p.c.x, p.c.y, p.c.z, c);
            double low = low(b, p, c);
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
