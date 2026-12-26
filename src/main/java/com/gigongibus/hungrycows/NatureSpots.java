package com.gigongibus.hungrycows;

import com.gigongibus.hungrycows.fell.TreeShape;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Де живуть птахи й цвіркуни (Fij, 26.12): «прив'язка звука птахів до випадкового дерева… і цвіркунів до трави».
 * Вирішує саме місце: у того самого дерева птахи є завжди (або немає ніколи), у кожній траві цвіркун — свій на кожну ніч.
 */
public final class NatureSpots {
    private NatureSpots() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ (Fij, 26.12) =================
    public static final float SMALL_TREE = 0.10F;     // малий дуб, ялина (та інші дерева) — у кожному десятому птахи
    public static final float BIG_TREE = 0.30F;       // великі: розлогий дуб, стовбур 2×2
    public static final float TALL_GRASS = 0.40F;     // висока трава (і папороть) — цвіркун цієї ночі
    public static final float SHORT_GRASS = 0.15F;    // низька
    public static final int BIG_OAK_LOGS = 7;         // дуб від стількох колод — великий (у звичайного 4–6)
    public static final int TRUNK_LOOK = 45;          // так глибоко під верхом крони шукаємо землю

    /** Дерево: де стоїть стовбур, верх крони, чи велике */
    public record Tree(BlockPos root, BlockPos crown, boolean big) {
    }

    /** Дерево, чий СТОВБУР стоїть під цією точкою (верх крони); null — тут не стовбур або не природне дерево */
    public static Tree treeUnder(BlockGetter level, BlockPos top) {
        boolean leaf = false;
        BlockPos.MutableBlockPos p = top.mutable();
        for (int i = 0; i < TRUNK_LOOK; i++, p.move(0, -1, 0)) {
            BlockState s = level.getBlockState(p);
            if (s.is(BlockTags.LEAVES)) leaf |= s.hasProperty(LeavesBlock.PERSISTENT) && !s.getValue(LeavesBlock.PERSISTENT);
            else if (s.is(BlockTags.LOGS)) {
                if (!leaf) return null;                              // стовп без листя
                if (!level.getBlockState(p.below()).is(BlockTags.DIRT)) continue;
                BlockPos root = p.immutable(), corner = corner(level, root);
                boolean big = corner != null || (s.is(Blocks.OAK_LOG) && bigOak(level, root));
                return new Tree(corner != null ? corner : root, top.below(Math.min(2, (top.getY() - p.getY()) / 3)), big);
            } else if (!s.getCollisionShape(level, p).isEmpty() && !s.is(Blocks.SNOW)) return null;   // земля
        }
        return null;
    }

    private static boolean bigOak(BlockGetter level, BlockPos root) {
        TreeShape t = TreeShape.scan(level, root);
        return t != null && t.logs.size() + 1 >= BIG_OAK_LOGS;
    }

    /** Кут стовбура 2×2 (для всіх чотирьох колод — той самий); null — стовбур в одну колоду */
    private static BlockPos corner(BlockGetter level, BlockPos root) {
        for (int x = -1; x <= 0; x++)
            for (int z = -1; z <= 0; z++) {
                BlockPos c = root.offset(x, 0, z);
                boolean all = true;
                for (int i = 0; i < 4 && all; i++) all = level.getBlockState(c.offset(i & 1, 0, i >> 1)).is(level.getBlockState(root).getBlock());
                if (all) return c;
            }
        return null;
    }

    /** Чи живуть у цьому дереві птахи */
    public static boolean hasBirds(Tree t) {
        return roll(t.root(), 0) < (t.big() ? BIG_TREE : SMALL_TREE);
    }

    /** Чи сюрчить у цій траві (нижня половина) цвіркун цієї ночі */
    public static boolean hasCricket(BlockState s, BlockPos p, long day) {
        float chance = s.is(Blocks.TALL_GRASS) || s.is(Blocks.LARGE_FERN) ? TALL_GRASS : s.is(Blocks.GRASS) || s.is(Blocks.FERN) ? SHORT_GRASS : 0;
        return chance > 0 && roll(p, day + 1) < chance;
    }

    /** Число 0…1, стале для місця */
    public static float roll(BlockPos p, long salt) {
        long h = Mth.getSeed(p.getX(), p.getY(), p.getZ()) * 0x9E3779B97F4A7C15L + salt * 0xC2B2AE3D27D4EB4FL;
        h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
        h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
        return ((h ^ h >>> 31) >>> 40) / (float) (1 << 24);
    }
}
