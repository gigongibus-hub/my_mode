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
 * сніг лише на рівні блоки. Тут він лягає на верхній бік кожної колоди за тими самими правилами (сніжить, холодно, просто неба, так само
 * часто) і лежить разом із нею — під тим самим кутом. Дерево зрушили, перевернули чи поруч вогонь — осипається.
 */
public final class SnowOnWood {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    static final int EVERY = 20;                       // раз на стільки тіків
    static final int COLUMN_TICKS = 4096;              // гра засипає кожну клітинку в середньому раз на стільки тіків (16 × 256)
    static final double HOLD_UP = 0.77;                // тримається, поки бік нахилений не крутіше ~40°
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
        Direction top = Direction.getNearest(up.x, up.y, up.z);
        double steep = up.x * top.getStepX() + up.y * top.getStepY() + up.z * top.getStepZ();
        boolean moves = !b.asleep && b.v.length() + b.w.length() > SHED_SPEED;
        boolean changed = false;
        for (Part p : b.parts) {
            if (p.gone || p.leaf) continue;
            if (p.snow != 0) {
                boolean fell = moves || b.inWater || steep < HOLD_UP || p.snow != top.ordinal() + 1;
                if (!fell && level.random.nextInt(MELT_TICKS / EVERY) == 0) {
                    BlockPos at = above(b, p, top);
                    if (level.getBrightness(LightLayer.BLOCK, at) > MELT_LIGHT) { p.snow = 0; changed = true; }
                }
                if (fell) { shed(level, b, p); p.snow = 0; changed = true; }
                continue;
            }
            if (!b.asleep || b.inWater || steep < HOLD_UP || level.random.nextDouble() >= chance) continue;
            BlockPos at = above(b, p, top);
            if (!level.getBiome(at).value().coldEnoughToSnow(at) || level.getHeight(Heightmap.Types.MOTION_BLOCKING, at.getX(), at.getZ()) > at.getY()) continue;
            if (level.getBrightness(LightLayer.BLOCK, at) >= 10 || covered(b, p, top)) continue;
            p.snow = (byte) (top.ordinal() + 1);
            changed = true;
        }
        if (changed) e.syncSnow();
    }

    /** Клітинка просто над верхнім боком колоди */
    private static BlockPos above(RigidBody b, Part p, Direction top) {
        Vector3d c = b.toWorld(p.c.x, p.c.y, p.c.z, new Vector3d());
        return BlockPos.containing(c.x, c.y + p.h(top.getAxis().ordinal()) + 0.1, c.z);
    }

    /** Над цим боком — своя ж гілка чи крона */
    private static boolean covered(RigidBody b, Part p, Direction top) {
        for (double d = 0.3; d < 4; d += 0.5) {
            double k = p.h(top.getAxis().ordinal()) + d;
            for (Part o : b.parts) if (o != p && !o.gone && o.contains(p.c.x + top.getStepX() * k, p.c.y + top.getStepY() * k, p.c.z + top.getStepZ() * k, 0)) return true;
        }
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
