package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.weight.WoodWeight;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * ДЕРЕВО ТИСНЕ (Fij, 28.12): те, що лягло на паркан, скло чи тонкі дошки, важить стільки, скільки важить, — не витримують, спершу тріщать
 * (видно тріщини), потім ламаються, і воно падає далі. Перевіряється, поки лежить і ще не застигло.
 */
final class Pressing {
    // ================= ТАБЛИЦЯ ЧИСЕЛ (ПРОПОЗИЦІЯ) — скільки кг тримає один блок =================
    static final double GLASS = 250;                   // скло й шибка
    static final double HANGING = 150;                 // ліхтар, ланцюг, люк, що висить
    static final double THIN_WOOD = 900;               // дерев'яний півблок, люк, двері, під якими порожньо
    static final double FENCE = 1500;                  // дерев'яний паркан, хвіртка
    static final double PLANKS = 2200;                 // дошки, під якими порожньо
    static final int EVERY = 5;                        // перевіряє раз на стільки тіків
    static final int CRACK_TICKS = 60;                 // стільки тріщить, коли перевантажено ледь-ледь …
    static final double CRACK_FASTEST = 4;             // … важче — швидше, але не більше ніж у стільки разів

    private final Map<BlockPos, Double> cracks = new HashMap<>();

    boolean busy() {
        return !cracks.isEmpty();
    }

    /** Скільки кг витримає блок; безмежно — усе міцне й те, що лежить на твердому */
    static double strength(ServerLevel level, BlockPos pos, BlockState s) {
        Block b = s.getBlock();
        if (b instanceof AbstractGlassBlock || b instanceof StainedGlassPaneBlock || s.getSoundType() == SoundType.GLASS && b instanceof IronBarsBlock) return GLASS;
        if (b instanceof LanternBlock || b instanceof ChainBlock) return HANGING;
        if (!s.ignitedByLava() && !s.is(BlockTags.PLANKS)) return Double.POSITIVE_INFINITY;
        if (b instanceof FenceBlock || b instanceof FenceGateBlock) return FENCE;
        boolean hollow = !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP, SupportType.CENTER);
        if (b instanceof DoorBlock || b instanceof TrapDoorBlock) return hollow || b instanceof DoorBlock ? THIN_WOOD : Double.POSITIVE_INFINITY;
        if (b instanceof SlabBlock) return hollow || s.getValue(SlabBlock.TYPE) == net.minecraft.world.level.block.state.properties.SlabType.TOP ? THIN_WOOD : Double.POSITIVE_INFINITY;
        if (b instanceof StairBlock || s.is(BlockTags.PLANKS)) return hollow ? PLANKS : Double.POSITIVE_INFINITY;
        return Double.POSITIVE_INFINITY;
    }

    /** Раз на EVERY тіків, поки тіло лежить; true — щось зламалось, лежати вже ні на чому */
    boolean step(ServerLevel level, WoodBodyEntity e, Map<BlockPos, Double> load) {
        Iterator<Map.Entry<BlockPos, Double>> it = cracks.entrySet().iterator();
        while (it.hasNext()) {
            BlockPos p = it.next().getKey();
            if (load.containsKey(p)) continue;
            level.destroyBlockProgress(id(e, p), p, -1);
            it.remove();
        }
        boolean broke = false;
        for (Map.Entry<BlockPos, Double> x : load.entrySet()) {
            BlockPos p = x.getKey();
            BlockState s = level.getBlockState(p);
            double most = strength(level, p, s), kg = x.getValue() * WoodWeight.UNIT;
            if (kg <= most) { if (cracks.remove(p) != null) level.destroyBlockProgress(id(e, p), p, -1); continue; }
            double was = cracks.getOrDefault(p, 0.0), now = was + EVERY * Math.min(CRACK_FASTEST, kg / most) / CRACK_TICKS;
            if (now >= 1) {
                cracks.remove(p);
                level.destroyBlockProgress(id(e, p), p, -1);
                level.destroyBlock(p, true);
                broke = true;
                continue;
            }
            cracks.put(p, now);
            level.destroyBlockProgress(id(e, p), p, (int) (now * 10));
            if ((int) (now * 5) != (int) (was * 5) || was == 0) {
                level.playSound(null, p, s.getSoundType().getHitSound(), SoundSource.BLOCKS, 1F, 0.6F + (float) now * 0.5F);
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), p.getX() + 0.5, p.getY() + 0.6, p.getZ() + 0.5, 6, 0.3, 0.3, 0.3, 0.02);
            }
        }
        return broke;
    }

    void clear(ServerLevel level, WoodBodyEntity e) {
        for (BlockPos p : cracks.keySet()) level.destroyBlockProgress(id(e, p), p, -1);
        cracks.clear();
    }

    private static int id(WoodBodyEntity e, BlockPos p) {
        return -(e.getId() * 31 + p.hashCode() & 0x3FFFFFFF) - 2;
    }
}
