package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Лід ламається від падіння з 6 блоків (Fij, 27.12) */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowIceTests {
    /** Свиня: з 5 блоків лід тримає; з 6 — ламається; сніг зверху не рятує; щільний лід тримає */
    @GameTest(template = "arena", batch = "ice", timeoutTicks = 100)
    public static void iceBreaksUnderFall(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos[] at = { new BlockPos(3, 2, 3), new BlockPos(11, 2, 3), new BlockPos(3, 2, 11), new BlockPos(11, 2, 11) };
        for (int i = 0; i < 4; i++) {
            for (BlockPos p : BlockPos.betweenClosed(at[i].offset(-1, 0, -1), at[i].offset(1, 0, 1))) {
                h.setBlock(p, i == 3 ? Blocks.PACKED_ICE : Blocks.ICE);
                if (i == 2) h.setBlock(p.above(), Blocks.SNOW);
            }
            var pig = h.spawn(EntityType.PIG, at[i].above());
            pig.setHealth(1);
            pig.setInvulnerable(true);
            var p = h.absolutePos(at[i]);
            pig.moveTo(p.getX() + 0.5, p.getY() + 1 + (i == 0 ? 5 : 6), p.getZ() + 0.5);
        }
        h.runAfterDelay(60, () -> {
            h.assertBlockPresent(Blocks.ICE, at[0]);
            h.assertBlockPresent(Blocks.WATER, at[1]);
            h.assertBlockPresent(Blocks.WATER, at[2]);
            h.assertBlockPresent(Blocks.PACKED_ICE, at[3]);
            for (BlockPos a : at) for (BlockPos p : BlockPos.betweenClosed(a.offset(-1, 0, -1), a.offset(1, 1, 1))) h.setBlock(p, Blocks.AIR);
            h.killAllEntities();
            h.succeed();
        });
    }
}
