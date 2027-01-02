package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.phys.Physics;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Лід ламається від дерева, що впало з 6 блоків, — і лише від дерева (Fij, 27.12) */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowIceTests {
    /** Стовбур: з 4 блоків лід тримає; з 6 — ламається; щільний лід тримає; свиня з 8 блоків — теж не ламає */
    @GameTest(template = "arena", batch = "ice", timeoutTicks = 160)
    public static void iceBreaksUnderTree(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos[] at = { new BlockPos(3, 2, 3), new BlockPos(11, 2, 3), new BlockPos(3, 2, 11), new BlockPos(11, 2, 11) };
        for (int i = 0; i < 4; i++) {
            for (BlockPos p : BlockPos.betweenClosed(at[i].offset(-2, 0, -1), at[i].offset(2, 0, 1))) h.setBlock(p, i == 2 ? Blocks.PACKED_ICE : Blocks.ICE);
            if (i < 3) Physics.spawnLog(h.getLevel(), h.absolutePos(at[i].offset(-1, i == 0 ? 5 : 7, 0)), 0, 3);
        }
        var pig = h.spawn(EntityType.PIG, at[3].above());
        pig.setInvulnerable(true);
        var p3 = h.absolutePos(at[3]);
        pig.moveTo(p3.getX() + 0.5, p3.getY() + 9, p3.getZ() + 0.5);
        h.runAfterDelay(100, () -> {
            int[] n = new int[4];
            for (int i = 0; i < 4; i++) for (BlockPos p : BlockPos.betweenClosed(at[i].offset(-2, 0, -1), at[i].offset(2, 0, 1))) if (holds(h, p)) n[i]++;
            LogUtils.getLogger().info("[тест] лід лишився (з 15): з 4 бл. {}, з 6 — {}, щільний {}, свиня {}", n[0], n[1], n[2], n[3]);
            for (BlockPos a : at) for (BlockPos p : BlockPos.betweenClosed(a.offset(-3, 0, -3), a.offset(3, 2, 3))) h.setBlock(p, Blocks.AIR);
            HungryCowFellTests.clear(h, 0);
            h.killAllEntities();
            if (n[0] != 15 || n[2] != 15 || n[3] != 15 || n[1] > 12) h.fail("лід: " + java.util.Arrays.toString(n));
            h.succeed();
        });
    }

    private static boolean holds(GameTestHelper h, BlockPos p) {
        Block b = h.getBlockState(p).getBlock();
        return b == Blocks.ICE || b == Blocks.PACKED_ICE;
    }
}
