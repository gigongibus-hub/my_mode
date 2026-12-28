package com.gigongibus.hungrycows.phys;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3d;

import java.util.Collection;

/**
 * Сніг на повалених стовбурах і колодах, що лежать косо (Fij, 28.12: «щоб на кривих стовбурах теж падав сніг і був так само кривим»). Гра кладе
 * сніг лише на рівні блоки. Тут він лягає на верхні боки кожної колоди за тими самими правилами (сніжить, холодно, просто неба, так само
 * часто) і лежить разом із нею — під тим самим кутом. Дерево зрушили, перевернули чи поруч вогонь — осипається. Пень — так само (`stump`).
 */
@Mod.EventBusSubscriber(modid = com.gigongibus.hungrycows.HungryCowsMod.MODID)
public final class SnowOnWood {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    static final int EVERY = 20;                       // раз на стільки тіків
    static final int COLUMN_TICKS = 4096;              // гра засипає кожну клітинку в середньому раз на стільки тіків (16 × 256)
    static final double LAY_UP = 0.55;                 // лягає на бік, нахилений не крутіше ~57° (колода ребром угору — на обидва верхні боки; Fij, 28.12)
    static final double HOLD_UP = 0.5;                 // … і тримається до 60°
    static final double SHED_SPEED = 0.8;              // рухається швидше (бл./с) — осипається
    static final int MELT_LIGHT = 11;                  // світло від вогню яскравіше — тане, як звичайний сніг
    static final int MELT_TICKS = 1365;                // … у середньому за стільки тіків

    static final double LAYER = 2 / 16.0;              // товщина шару (бл.)
    static final double SWEEP_NEAR = 0.03;             // приціл не далі стількох бл. від снігу — теж у сніг
    static final int SWEEP_GAP = 6;                    // прибрав — ще стільки тіків затиснута кнопка дерева не чіпає (як у грі між блоками)

    private SnowOnWood() {}

    static void tick(ServerLevel level, Collection<WoodBodyEntity> bodies) {
        if (level.getGameTime() % EVERY != 0) return;
        for (WoodBodyEntity e : bodies) if (!e.isRemoved() && !e.left()) step(level, e, level.isRaining() ? (double) EVERY / COLUMN_TICKS : 0);
    }

    /** Один огляд тіла; chance — з яким шансом засипає кожну колоду */
    public static void step(ServerLevel level, WoodBodyEntity e, double chance) {
        RigidBody b = e.body;
        boolean any = false;
        for (Part p : b.parts) if (p.snow != 0) { any = true; break; }
        if (!any && (chance <= 0 || !b.asleep)) return;
        Vector3d up = b.rot.transformTranspose(new Vector3d(0, 1, 0));
        boolean moves = !b.asleep && b.v.length() + b.w.length() > SHED_SPEED;
        boolean changed = false;
        for (Part p : b.parts) {
            if (p.gone || p.leaf) continue;
            int was = p.snow;
            for (Direction d : Direction.values()) {
                double steep = up.x * d.getStepX() + up.y * d.getStepY() + up.z * d.getStepZ();
                if (p.snowOn(d)) {
                    boolean fell = moves || b.inWater || steep < HOLD_UP;
                    if (fell) shed(level, b, p);
                    if (fell || level.random.nextInt(MELT_TICKS / EVERY) == 0 && level.getBrightness(LightLayer.BLOCK, above(b, p, d)) > MELT_LIGHT) p.snow &= (byte) ~(1 << d.ordinal());
                } else if (b.asleep && !b.inWater && steep >= LAY_UP && level.random.nextDouble() < chance && snows(level, above(b, p, d)) && !covered(b, p, d, up))
                    p.snow |= (byte) (1 << d.ordinal());
            }
            changed |= was != p.snow;
        }
        if (changed) e.syncSnow();
    }

    /** Тут може лягти сніг: холодно, просто неба, не біля вогню */
    private static boolean snows(ServerLevel level, BlockPos at) {
        return level.getBiome(at).value().coldEnoughToSnow(at) && level.getHeight(Heightmap.Types.MOTION_BLOCKING, at.getX(), at.getZ()) <= at.getY()
                && level.getBrightness(LightLayer.BLOCK, at) < 10;
    }

    /** Сніг на пні чи колоді із зарубкою (Fij, 28.12): верх нерівний, звичайний сніг на нього не лягає. Кличе сам блок щотіку */
    public static void stump(ServerLevel level, BlockPos pos, com.gigongibus.hungrycows.fell.FellingCutBlockEntity be) {
        if ((level.getGameTime() + pos.asLong()) % EVERY == 0) stump(level, pos, be, level.isRaining() ? (double) EVERY / COLUMN_TICKS : 0);
    }

    public static void stump(ServerLevel level, BlockPos pos, com.gigongibus.hungrycows.fell.FellingCutBlockEntity be, double chance) {
        BlockPos at = pos.above();
        if (be.snow()) {
            if (level.getBlockState(at).blocksMotion() || level.random.nextInt(MELT_TICKS / EVERY) == 0 && level.getBrightness(LightLayer.BLOCK, at) > MELT_LIGHT) be.snow(false);
        } else if (level.random.nextDouble() < chance && level.getBlockState(at).isAir() && snows(level, at) && !under(level, at)) be.snow(true);
    }

    /** Сніг на купі шматків (Fij, 28.12): на кожен шматок з відкритим верхом — окремо */
    public static void pile(ServerLevel level, BlockPos pos, com.gigongibus.hungrycows.chop.WoodPileBlockEntity be) {
        if ((level.getGameTime() + pos.asLong()) % EVERY == 0) pile(level, pos, be, level.isRaining() ? (double) EVERY / COLUMN_TICKS : 0);
    }

    public static void pile(ServerLevel level, BlockPos pos, com.gigongibus.hungrycows.chop.WoodPileBlockEntity be, double chance) {
        if (chance <= 0 && !be.snow()) return;
        BlockPos at = pos.above();
        boolean shut = level.getBlockState(at).blocksMotion(), hot = level.getBrightness(LightLayer.BLOCK, at) > MELT_LIGHT, changed = false;
        Boolean falls = null;
        for (var w : be.pieces()) {
            boolean was = w.snow;
            if (w.snow) w.snow = !shut && !(hot && level.random.nextInt(MELT_TICKS / EVERY) == 0);
            else if (level.random.nextDouble() < chance && be.open(w)) {
                if (falls == null) falls = level.getBlockState(at).isAir() && snows(level, at) && !under(level, at);
                w.snow = falls;
            }
            changed |= was != w.snow;
        }
        if (changed) be.sync();
    }

    // ---------- прибрати сніг ----------

    /** Хто й коли прибирав. Окремо для гри гравця й для сервера: в одиночній грі обидва «гравці» для мапи однакові (той самий номер) */
    private static final java.util.Map<net.minecraft.world.entity.player.Player, Long> SWEPT = new java.util.WeakHashMap<>(), SWEPT_CLIENT = new java.util.WeakHashMap<>();

    /** Пень, колода із зарубкою, купа: ЛКМ по снігу — зникає сніг, саме дерево не чіпає (Fij, 28.12: «як з нормальних блоків»). І в грі гравця, і на сервері */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLeftClick(PlayerInteractEvent.LeftClickBlock e) {
        var p = e.getEntity();
        var level = e.getLevel();
        if (e.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START || p.isSpectator() || com.gigongibus.hungrycows.carry.Carrying.busy(p)) return;
        var swept = level.isClientSide ? SWEPT_CLIENT : SWEPT;
        Long last = swept.get(p);
        if (last != null && level.getGameTime() >= last && level.getGameTime() - last < SWEEP_GAP) { e.setCanceled(true); return; }     // та сама затиснута кнопка
        if (!level.isClientSide && !(p instanceof net.minecraftforge.common.util.FakePlayer)) return;       // справжній гравець: вирішує його гра (нижче) — вона знає погляд точно, сервер відстає на мить
        if (!looksAtSnow(p, e.getPos(), e.getFace())) return;
        e.setCanceled(true);
        swept.put(p, level.getGameTime());
        if (p instanceof ServerPlayer sp) sweep(sp, e.getPos());
        else com.gigongibus.hungrycows.ModNetwork.CHANNEL.sendToServer(new TurnPacket(TurnPacket.SWEEP, -1, e.getPos().immutable(), (byte) 0));
    }

    /** Приціл у сніг на пеньку чи купі, а не в саме дерево */
    private static boolean looksAtSnow(net.minecraft.world.entity.player.Player p, BlockPos pos, Direction face) {
        var level = p.level();
        VoxelShape snow;
        if (level.getBlockEntity(pos) instanceof com.gigongibus.hungrycows.fell.FellingCutBlockEntity cut && cut.snow()) {
            if (!cut.felled() && face == Direction.UP) return true;
            snow = cut.snowShape();
        } else if (level.getBlockEntity(pos) instanceof com.gigongibus.hungrycows.chop.WoodPileBlockEntity pile && pile.snow()) snow = pile.snowShape();
        else return false;
        if (!(p.pick(p.getBlockReach(), 1, level.isClientSide) instanceof BlockHitResult hit) || !hit.getBlockPos().equals(pos)) return false;
        Vec3 at = hit.getLocation().subtract(pos.getX(), pos.getY(), pos.getZ());
        return snow.toAabbs().stream().anyMatch(x -> x.inflate(SWEEP_NEAR).contains(at));
    }

    /** Прибрати сніг з пенька чи купи (сервер) */
    public static void sweep(ServerPlayer p, BlockPos pos) {
        var level = p.level();
        if (p.isSpectator() || com.gigongibus.hungrycows.carry.Carrying.busy(p) || !level.isLoaded(pos) || !p.mayInteract(level, pos)
                || !p.canReach(pos, 1.5)) return;
        if (level.getBlockEntity(pos) instanceof com.gigongibus.hungrycows.fell.FellingCutBlockEntity cut && cut.snow()) cut.snow(false);
        else if (level.getBlockEntity(pos) instanceof com.gigongibus.hungrycows.chop.WoodPileBlockEntity pile && pile.snow()) { for (var w : pile.pieces()) w.snow = false; pile.sync(); }
        else return;
        SWEPT.put(p, level.getGameTime());                             // саме клацання приходить слідом — дерева не чіпає
        drop(p, Vec3.atBottomCenterOf(pos).add(0, 1, 0));
    }

    /** Для тестів: наступне клацання — нове, а не та сама затиснута кнопка */
    public static void forgetClick(net.minecraft.world.entity.player.Player p) { SWEPT.remove(p); }

    /** Фізичне дерево: сніг на тому боці, на який дивиться гравець, — геть. true — був і зник */
    public static boolean sweep(ServerPlayer p, WoodBodyEntity e) {
        Vec3 eye = p.getEyePosition(), look = p.getLookAngle();
        RigidBody b = e.body;
        double[] wood = Trunk.pick(b, eye, look, Trunk.REACH + 0.5);
        double best = wood == null ? Trunk.REACH + 0.5 : wood[1] + 1e-3;
        Vector3d o = b.toLocal(new Vector3d(eye.x, eye.y, eye.z), new Vector3d()), d = b.rot.transformTranspose(new Vector3d(look.x, look.y, look.z));
        Part found = null;
        Direction side = null;
        for (Part q : b.parts) {
            if (q.gone || q.snow == 0) continue;
            for (Direction f : Direction.values()) {
                if (!q.snowOn(f)) continue;
                int n = f.getAxis().ordinal(), sg = f.getAxisDirection().getStep();
                double in = 0, out = best;
                for (int a = 0; a < 3 && in < out; a++) {               // промінь крізь сам шар снігу
                    double lo = q.c(a) - q.h(a), hi = q.c(a) + q.h(a);
                    if (a == n) { if (sg > 0) { lo = hi; hi += LAYER; } else { hi = lo; lo -= LAYER; } }
                    if (Math.abs(d.get(a)) < 1e-9) { if (o.get(a) < lo || o.get(a) > hi) in = out; continue; }
                    double t1 = (lo - o.get(a)) / d.get(a), t2 = (hi - o.get(a)) / d.get(a);
                    in = Math.max(in, Math.min(t1, t2));
                    out = Math.min(out, Math.max(t1, t2));
                }
                if (in >= out) continue;
                best = in;
                found = q;
                side = f;
            }
        }
        if (found == null) return false;
        found.snow &= (byte) ~(1 << side.ordinal());
        e.syncSnow();
        drop(p, eye.add(look.scale(best)));
        return true;
    }

    /** Усе, як зі звичайним шаром снігу в грі: звук, крихти, лопатою — сніжка (шовковим дотиком — сам шар) і знос */
    private static void drop(ServerPlayer p, Vec3 at) {
        ServerLevel level = p.serverLevel();
        var snow = Blocks.SNOW.defaultBlockState();
        BlockPos pos = BlockPos.containing(at);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, snow), at.x, at.y + 0.05, at.z, 14, 0.3, 0.05, 0.3, 0.02);
        level.playSound(null, pos, SoundEvents.SNOW_BREAK, SoundSource.BLOCKS, 1F, 0.8F);
        if (p.getAbilities().instabuild) return;
        var tool = p.getMainHandItem();
        if (p.hasCorrectToolForDrops(snow)) for (var s : Block.getDrops(snow, level, pos, null, p, tool))
            level.addFreshEntity(new ItemEntity(level, at.x, at.y + 0.1, at.z, s));
        tool.mineBlock(level, snow, pos, p);
    }

    /** Над пнем лежить фізичне дерево */
    private static boolean under(ServerLevel level, BlockPos at) {
        Vector3d q = new Vector3d();
        for (WoodBodyEntity e : level.getEntitiesOfClass(WoodBodyEntity.class, new net.minecraft.world.phys.AABB(at).inflate(0, 2, 0))) for (double y = -0.3; y < 3; y += 0.4) {
            e.body.toLocal(new Vector3d(at.getX() + 0.5, at.getY() + y, at.getZ() + 0.5), q);
            for (Part p : e.body.parts) if (!p.gone && p.contains(q.x, q.y, q.z, 0)) return true;
        }
        return false;
    }

    /** Клітинка просто над серединою боку колоди */
    private static BlockPos above(RigidBody b, Part p, Direction d) {
        double k = p.h(d.getAxis().ordinal());
        Vector3d c = b.toWorld(p.c.x + d.getStepX() * k, p.c.y + d.getStepY() * k, p.c.z + d.getStepZ() * k, new Vector3d());
        return BlockPos.containing(c.x, c.y + 0.1, c.z);
    }

    /** Над цим боком (угору, до неба) — своя ж колода чи крона */
    private static boolean covered(RigidBody b, Part p, Direction d, Vector3d up) {
        double k = p.h(d.getAxis().ordinal());
        for (double y = 0.3; y < 4; y += 0.5) for (Part o : b.parts) if (o != p && !o.gone
                && o.contains(p.c.x + d.getStepX() * k + up.x * y, p.c.y + d.getStepY() * k + up.y * y, p.c.z + d.getStepZ() * k + up.z * y, 0)) return true;
        return false;
    }

    /** Лежить на блоці колоди p один шар снігу — перейде на тіло разом із колодою */
    static boolean on(ServerLevel level, BlockPos p) {
        var s = level.getBlockState(p.above());
        return s.is(Blocks.SNOW) && s.getValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS) == 1;
    }

    /** Колода стала блоком — і сніг на ній звичайний */
    static void lay(ServerLevel level, BlockPos log) {
        var s = Blocks.SNOW.defaultBlockState();
        if (level.getBlockState(log.above()).isAir() && s.canSurvive(level, log.above())) level.setBlock(log.above(), s, 3);
    }

    private static void shed(ServerLevel level, RigidBody b, Part p) {
        Vector3d c = b.toWorld(p.c.x, p.c.y, p.c.z, new Vector3d());
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.SNOW.defaultBlockState()), c.x, c.y + 0.4, c.z, 10, 0.3, 0.15, 0.3, 0.02);
        if (level.random.nextInt(3) == 0) level.playSound(null, BlockPos.containing(c.x, c.y, c.z), SoundEvents.SNOW_BREAK, SoundSource.BLOCKS, 0.6F, 0.9F);
    }
}
