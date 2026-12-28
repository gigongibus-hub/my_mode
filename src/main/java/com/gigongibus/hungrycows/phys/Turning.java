package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * ПОВЕРНУТИ ДЕРЕВО РУКАМИ (Fij, 24.12: «затиснути шифт, клацнути правою кнопкою миші і стрілочками чи WASD розвернути так, як
 * потрібно»). Присів + ПКМ порожньою рукою або сокирою по шматку (у купі чи фізичному) або по цілій колоді (і поставленій) — гравець
 * тримає її, поки присідає: A/D (←/→) — довкола вертикалі, W/S (↑/↓) — нахилити від себе / на себе. Відпустив Shift — лягає.
 * Гру гравця веде `client/TurnClient`; сам поворот — тут, на сервері, щотіку. Важке повертається повільніше.
 */
public final class Turning {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double TURN_SPEED = 90;       // градусів за секунду (легке, до однієї колоди)
    public static final double MAX_MASS = 8;          // важче (колод) руками не повернути — спершу розрубай
    public static final double TOO_HEAVY = 15;        // тонн: таке дерево людина й по колу не зрушить (Fij, 28.12)
    public static final double REACH = 6;             // далі від гравця (бл.) — випускає
    public static final double LIFT = 0.04;           // поки тримає, ледь припіднято над землею (бл.)
    public static final double SHIFT_MAX = 0.6;       // заважають сусіди — відсувається вбік щонайбільше на стільки (за тік — до MOVE_SPEED)
    public static final double RAISE_MAX = 1.25;      // і вбік ніяк — піднімає над ними щонайбільше на стільки
    public static final double STEP = 1 / 16.0;
    public static final double MOVE_SPEED = 0.15;     // відсуває / піднімає, бл. за тік
    public static final double MARGIN = 0.03;         // «торкається» — ще не заважає
    public static final double SAMPLE = 0.2;          // перевіряє точки через стільки блока
    public static final double FLAT_AXIS = 0.5;       // нахиляє довкола власного ребра, якщо воно лежить майже рівно
    // клавіші
    public static final byte LEFT = 1, RIGHT = 2, AWAY = 4, BACK = 8;

    private Turning() {}

    /** Гравець може тримати: присів, руки порожні або з сокирою */
    public static boolean ready(net.minecraft.world.entity.player.Player p) {
        return p.isShiftKeyDown() && !p.isSpectator() && !com.gigongibus.hungrycows.carry.Carrying.busy(p) && (p.getMainHandItem().isEmpty() || Chopping.holdsAxe(p));
    }

    /** Взяти фізичне тіло */
    public static boolean hold(ServerPlayer p, WoodBodyEntity e) {
        if (e.dragger != null && e.dragger != p && ready(p) && !e.isRemoved() && !far(p, e)) return Trunk.help(p, e);   // удвох — сильніші (Fij, 28.12)
        if (!ready(p) || e.isRemoved() || e.left() || e.holder != null || e.dragger != null || e.body.hinged || e.ropeHorse != null || e.tethered || !e.ties.isEmpty()) return false;
        if (e.body.dirty) e.body.recompute();
        if (far(p, e)) return false;
        // цілий стовбур на льоду чи снігу — тягти за собою; на землі — лише крутити по колу (Fij, 27.12)
        if (e.kind == WoodBodyEntity.TREE && Trunk.slides(p.serverLevel(), e.body)) return Trunk.grab(p, e);
        e.air();
        if (e.body.mass > MAX_MASS && e.kind != WoodBodyEntity.TREE || e.body.mass > TOO_HEAVY) {     // заважка: лише рипнула
            e.level().playSound(null, e.blockPosition(), SoundEvents.WOOD_HIT, SoundSource.BLOCKS, 0.8F, 0.5F);
            return false;
        }
        release(p);
        e.setHolder(p);
        e.holdFloor = e.body.aabb()[1];
        e.level().playSound(null, e.blockPosition(), SoundEvents.WOOD_HIT, SoundSource.BLOCKS, 0.6F, 0.9F);
        return true;
    }

    /** Ціла колода, яку можна взяти: та, що рубається (`Chopping.loggable`), і на ній нічого не стоїть (щоб не витягти колоду з-під стіни) */
    public static boolean freeLog(net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        return Chopping.loggable(level, pos) && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty();
    }

    /** Взяти те, що стоїть блоком: шматок з купи, цілу колоду (`freeLog`) або колоду поваленого дерева (її — порожньою рукою). null — нема чого */
    public static WoodBodyEntity hold(ServerPlayer p, BlockPos pos) {
        WoodBodyEntity e = lift(p, pos);
        return e != null && hold(p, e) ? e : null;
    }

    /** Те саме, але лише перетворити на тіло (хто й що з ним робитиме — окремо) */
    public static WoodBodyEntity lift(ServerPlayer p, BlockPos pos) {
        ServerLevel level = p.serverLevel();
        if (!ready(p) || !level.hasChunkAt(pos) || p.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) > REACH + 1 || !level.mayInteract(p, pos)) return null;
        WoodBodyEntity e;
        if (level.getBlockEntity(pos) instanceof WoodPileBlockEntity pile) {
            if (pile.strings() > 0) return null;
            int[] hit = Chopping.pick(pile.pieces(), pos, p.getEyePosition(), p.getLookAngle());
            if (hit == null) return null;
            pile.air();
            WoodPiece w = pile.pieces().remove(hit[0]);
            if (pile.pieces().isEmpty()) level.removeBlock(pos, false);
            else pile.changed();
            e = WoodBodyEntity.spawnPiece(level, w, new Vector3d(pos.getX(), pos.getY(), pos.getZ()), new Vector3d(), new Vector3d());
        } else {
            boolean fallen = FallenLogs.get(level).isFallen(level, pos);
            if (!freeLog(level, pos) && (!fallen || !p.getMainHandItem().isEmpty())) return null;
            if (fallen) {                                             // повалений стовбур — одне ціле (Fij, 27.12): береться весь
                e = Physics.wake(level, pos, Vec3.ZERO, Vec3.atCenterOf(pos));
                if (e == null) return null;
                e.turned = e.body.parts.size() == 1;
                return e;
            }
            RigidBody b = new RigidBody();
            b.parts.add(Part.log(level.getBlockState(pos), new Vector3d(), com.gigongibus.hungrycows.weight.WetLogs.take(level, pos)));
            b.pos.set(pos.getX(), pos.getY(), pos.getZ());
            b.recompute();
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            e = new WoodBodyEntity(level, b, WoodBodyEntity.TREE);
            e.plain = true;
            e.turned = true;
            level.addFreshEntity(e);
        }
        PhysicsWorld.of(level).wakeNear(pos);
        return e;
    }

    /** Випустити все, що тримає гравець */
    public static void release(ServerPlayer p) {
        for (WoodBodyEntity e : PhysicsWorld.of(p.serverLevel()).bodies()) {
            if (e.holder == p) e.setHolder(null);
            if (e.dragger == p) e.setDragger(null, null);
            if (e.helpers.remove(p) != null) { Trunk.slow(p, 0); e.syncDrag(); }
        }
    }

    public static void keys(ServerPlayer p, byte keys) {
        for (WoodBodyEntity e : PhysicsWorld.of(p.serverLevel()).bodies()) if (e.holder == p) e.holdKeys = keys;
    }

    private static boolean far(ServerPlayer p, WoodBodyEntity e) {
        return p.level() != e.level() || e.body.comWorld(new Vector3d()).distance(p.getX(), p.getEyeY(), p.getZ()) > REACH + e.body.radius;
    }

    /** Щотіку, поки гравець тримає (з `WoodBodyEntity.afterPhysics`) */
    static void step(WoodBodyEntity e, PhysicsWorld world) {
        ServerPlayer p = e.holder;
        if (p.isRemoved() || !p.isAlive() || !ready(p) || far(p, e)) { e.setHolder(null); return; }
        RigidBody b = e.body;
        double a = Math.toRadians(TURN_SPEED / 20) / Math.sqrt(Math.max(1, b.mass));
        int k = e.holdKeys, yaw = ((k & LEFT) != 0 ? 1 : 0) - ((k & RIGHT) != 0 ? 1 : 0), tilt = ((k & AWAY) != 0 ? 1 : 0) - ((k & BACK) != 0 ? 1 : 0);
        Quaterniond q = new Quaterniond(b.q);
        if (yaw != 0) q.premul(new Quaterniond().rotateY(yaw * a));
        if (tilt != 0) {
            Vector3d ax = tiltAxis(b, p.getYRot());
            q.premul(new Quaterniond().rotateAxis(tilt * a, ax.x, ax.y, ax.z));
        }
        q.normalize();
        Vector3d com = b.comWorld(new Vector3d());
        if (b.mass > MAX_MASS) {                                      // велике — лише по колу, на місці, і поки ніщо не заважає
            if (yaw == 0) return;
            Quaterniond turn = new Quaterniond(b.q).premul(new Quaterniond().rotateY(yaw * a)).normalize();
            Vector3d at = place(b, turn, com.x, com.y, com.z);
            if (world.stuckPoints(e, at, turn, Trunk.MARGIN, Trunk.SAMPLE) > world.stuckPoints(e, b.pos, b.q, Trunk.MARGIN, Trunk.SAMPLE)) return;
            b.q.set(turn);
            b.pos.set(at);
            b.updateWorld();
            e.setPos(at.x, at.y, at.z);
            return;
        }
        // де так вільно: на місці; заважають сусіди — трохи вбік; і вбік ніяк — над ними
        double rest = e.holdFloor + LIFT - lowest(b, q);
        Vector3d want = room(e, world, q, com.x, rest, com.z);
        if (want == null) return;                                     // так не вміщається — лишається, як є
        Vector3d d = want.sub(com);
        if (d.length() > MOVE_SPEED) q.set(b.q);                      // спершу відсунути, тоді повертати
        if (d.length() > MOVE_SPEED) d.normalize(MOVE_SPEED);
        b.q.set(q);
        b.pos.set(place(b, q, com.x + d.x, com.y + d.y, com.z + d.z));
        b.updateWorld();
        e.setPos(b.pos.x, b.pos.y, b.pos.z);
    }

    /** Найближче вільне місце центру мас для повороту q; null — немає */
    private static Vector3d room(WoodBodyEntity e, PhysicsWorld world, Quaterniond q, double x, double y, double z) {
        RigidBody b = e.body;
        if (world.fits(e, place(b, q, x, y, z), q, MARGIN, SAMPLE)) return new Vector3d(x, y, z);
        for (double s = STEP; s <= SHIFT_MAX; s += STEP)
            for (int i = 0; i < 8; i++) {
                double sx = x + Math.cos(i * Math.PI / 4) * s, sz = z + Math.sin(i * Math.PI / 4) * s;
                if (world.fits(e, place(b, q, sx, y, sz), q, MARGIN, SAMPLE)) return new Vector3d(sx, y, sz);
            }
        for (double r = STEP; r <= RAISE_MAX; r += STEP)
            if (world.fits(e, place(b, q, x, y + r, z), q, MARGIN, SAMPLE)) return new Vector3d(x, y + r, z);
        return null;
    }

    /** Вісь нахилу «від себе»: власне ребро тіла, найближче до правої руки гравця, — тоді шматок перевертається рівно, через свій край */
    private static Vector3d tiltAxis(RigidBody b, float yRot) {
        double r = Math.toRadians(yRot);
        Vector3d side = new Vector3d(Math.cos(r), 0, Math.sin(r));    // вгору × уперед
        Vector3d best = side;
        double score = 0;
        for (int i = 0; i < 3; i++) {
            Vector3d w = b.rot.transform(new Vector3d(i == 0 ? 1 : 0, i == 1 ? 1 : 0, i == 2 ? 1 : 0));
            if (Math.abs(w.y) > FLAT_AXIS) continue;
            double d = w.dot(side);
            if (Math.abs(d) <= score) continue;
            score = Math.abs(d);
            best = new Vector3d(w.x, 0, w.z).normalize().mul(Math.signum(d));
        }
        return best;
    }

    /** На скільки найнижча точка нижча за центр мас при повороті q (від'ємне) */
    private static double lowest(RigidBody b, Quaterniond q) {
        org.joml.Matrix3d m = new org.joml.Matrix3d().rotation(q);
        double low = 0;
        for (Part p : b.parts) {
            if (p.gone || p.leaf) continue;
            double y = m.transform(new Vector3d(p.c).sub(b.com)).y - Math.abs(m.m01()) * p.hx - Math.abs(m.m11()) * p.hy - Math.abs(m.m21()) * p.hz;
            low = Math.min(low, y);
        }
        return low;
    }

    /** Початок системи тіла, щоб центр мас був у (x, y, z) */
    private static Vector3d place(RigidBody b, Quaterniond q, double x, double y, double z) {
        return new Vector3d(x, y, z).sub(q.transform(new Vector3d(b.com)));
    }
}
