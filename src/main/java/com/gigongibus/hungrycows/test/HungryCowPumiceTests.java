package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.pumice.Pumice;
import com.gigongibus.hungrycows.pumice.PumiceBlock;
import com.gigongibus.hungrycows.pumice.PumiceEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Пемза (Fij, 26.12): падає, як пісок; у воді спливає й плаває на поверхні; течія несе; води не прибуває й не зникає */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowPumiceTests {
    private static Block kind(int i) {
        return Pumice.Kind.values()[i % 7].block.get();
    }

    private static void check(GameTestHelper h, String what, BlockPos pos, boolean water) {
        BlockState st = h.getBlockState(pos);
        if (!(st.getBlock() instanceof PumiceBlock) || st.getValue(PumiceBlock.WATERLOGGED) != water)
            h.fail(what + ": чекав пемзу (вода " + water + "), а там " + st);
    }

    @GameTest(template = "arena", batch = "pumice", timeoutTicks = 420)
    public static void fallsAndFloats(GameTestHelper h) {
        TestWorld.calm(h);
        // басейн 3 бл. завглибшки у кам'яних стінках: x 4..6, z 4..6, вода y 2..4
        for (int x = 3; x <= 7; x++) for (int z = 3; z <= 7; z++) for (int y = 2; y <= 4; y++)
            h.setBlock(new BlockPos(x, y, z), x == 3 || x == 7 || z == 3 || z == 7 ? Blocks.STONE : Blocks.WATER);
        h.setBlock(new BlockPos(10, 6, 10), kind(0));      // на землю
        h.setBlock(new BlockPos(10, 7, 10), kind(1));      // і друга зверху
        h.setBlock(new BlockPos(4, 7, 4), kind(2));        // у воду згори
        h.setBlock(new BlockPos(6, 2, 6), kind(3).defaultBlockState().setValue(PumiceBlock.WATERLOGGED, true));   // з дна
        h.runAfterDelay(60, () -> {
            check(h, "на землі", new BlockPos(10, 2, 10), false);
            check(h, "друга на першій", new BlockPos(10, 3, 10), false);
        });
        h.runAfterDelay(300, () -> {
            check(h, "упала у воду — на поверхні", new BlockPos(4, 4, 4), true);
            check(h, "сплила з дна", new BlockPos(6, 4, 6), true);
            for (BlockPos p : new BlockPos[]{ new BlockPos(4, 3, 4), new BlockPos(6, 2, 6), new BlockPos(6, 3, 6) })
                if (!h.getBlockState(p).is(Blocks.WATER) || !h.getBlockState(p).getFluidState().isSource()) h.fail("вода зникла: " + p);
            h.destroyBlock(new BlockPos(4, 4, 4));         // зламав — вода лишилась
        });
        h.runAfterDelay(320, () -> {
            if (!h.getBlockState(new BlockPos(4, 4, 4)).getFluidState().isSource()) h.fail("зламав пемзу — води немає");
            if (!h.getLevel().getEntitiesOfClass(PumiceEntity.class, new AABB(h.absolutePos(new BlockPos(7, 4, 7))).inflate(9)).isEmpty())
                h.fail("лишилась пемза, що не стала блоком");
            for (int x = 4; x <= 6; x++) for (int z = 4; z <= 6; z++) for (int y = 2; y <= 4; y++) h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
            h.succeed();
        });
    }

    @GameTest(template = "arena", batch = "pumice_flow", timeoutTicks = 420)
    public static void currentCarries(GameTestHelper h) {
        TestWorld.calm(h);
        for (int x = 2; x <= 11; x++) for (int z = 6; z <= 8; z++) if (z != 7 || x == 2) for (int y = 2; y <= 3; y++) h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
        h.setBlock(new BlockPos(3, 2, 7), Blocks.WATER);   // струмок тече вздовж x
        h.runAfterDelay(100, () -> h.setBlock(new BlockPos(4, 5, 7), kind(4)));
        h.runAfterDelay(400, () -> {
            int at = -1;
            for (int x = 3; x <= 13; x++) if (h.getBlockState(new BlockPos(x, 2, 7)).getBlock() instanceof PumiceBlock) at = x;
            org.slf4j.LoggerFactory.getLogger("pumice").info("[тест] currentCarries: з x 4 до x {}", at);
            h.setBlock(new BlockPos(3, 2, 7), Blocks.STONE);
            if (at < 6) h.fail("течія не понесла: x " + at);
            h.succeed();
        });
    }
}
