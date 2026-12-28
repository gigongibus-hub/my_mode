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
import org.joml.Vector3d;

import java.util.Collection;

/**
 * Сніг на повалених стовбурах і колодах, що лежать косо (Fij, 28.12: «щоб на кривих стовбурах теж падав сніг і був так само кривим»). Гра кладе
 * сніг лише на рівні блоки. Тут він лягає на верхні боки кожної колоди за тими самими правилами (сніжить, холодно, просто неба, так само
 * часто) і лежить разом із нею — під тим самим кутом. Дерево зрушили, перевернули чи поруч вогонь — осипається. Пень — так само (`stump`).
 */
public final class SnowOnWood {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    static final int EVERY = 20;                       // раз на стільки тіків
    static final int COLUMN_TICKS = 4096;              // гра засипає кожну клітинку в середньому раз на стільки тіків (16 × 256)
    static final double LAY_UP = 0.55;                 // лягає на бік, нахилений не крутіше ~57° (колода ребром угору — на обидва верхні боки; Fij, 28.12)
    static final double HOLD_UP = 0.5;                 // … і тримається до 60°
    static final double SHED_SPEED = 0.8;              // рухається швидше (бл./с) — осипається
    static final int MELT_LIGHT = 11;                  // світло від вогню яскравіше — тане, як звичайний сніг
    static final int MELT_TICKS = 1365;                // … у середньому за стільки тіків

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
