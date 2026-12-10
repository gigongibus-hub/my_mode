package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModEntities;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

/**
 * ЗАМІР ШВИДКОСТІ (Fij, 10.12: «давай перше» — чи не гальмує гра з великим стадом). Нічого не вимагає — лише пише в журнал,
 * скільки мілісекунд займає тік сервера: без корів, з 40 і з 80 коровами на траві (ліміт гри — 50 мс на тік, далі гальмує).
 */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowPerfTests {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final int PHASE = 20 * 30;   // кожна частина заміру — 30 с

    @GameTest(template = "bigbarn", batch = "perf", timeoutTicks = PHASE * 5 + 200)
    public static void herdTickCost(GameTestHelper h) {
        h.getLevel().setDayTime(3000);
        TestWorld.calm(h);
        // трава на майданчику (поза хлівом): блоки й низька трава
        for (int x = 2; x < 79; x++) for (int z = 2; z < 30; z++) {
            h.setBlock(new BlockPos(x, 1, z), Blocks.GRASS_BLOCK);
            if ((x + z) % 3 == 0) h.setBlock(new BlockPos(x, 2, z), Blocks.GRASS);
        }
        for (int x = 10; x < 70; x += 20) h.setBlock(new BlockPos(x, 1, 32), Blocks.WATER);
        var server = h.getLevel().getServer();
        List<HungryCow> cows = new ArrayList<>();
        double[] sum = new double[3];
        int[] n = new int[3];
        long[] last = { 0 };
        h.onEachTick(() -> {
            long now = System.nanoTime();
            if (last[0] != 0) { }
            last[0] = now;
            long t = h.getTick();
            int phase = t < PHASE ? 0 : t < PHASE * 3 ? 1 : 2;
            boolean measure = (phase == 0 && t > PHASE / 3) || (phase == 1 && t > PHASE * 2) || (phase == 2 && t > PHASE * 4);
            if (measure) {
                long[] times = server.tickTimes;
                sum[phase] += times[(server.getTickCount() - 1 + times.length) % times.length] / 1e6;
                n[phase]++;
            }
            if (t == PHASE || t == PHASE * 3) {
                for (int i = 0; i < 40; i++) {
                    HungryCow c = h.spawn(ModEntities.HUNGRY_COW.get(), new BlockPos(4 + (i % 10) * 7, 2, 4 + (i / 10) * 6 + (t == PHASE ? 0 : 3)));
                    cows.add(c);
                }
            }
            if (t == PHASE * 5) {
                LOG.info("[тест] herdTickCost: тік сервера без корів {} мс; 40 корів {} мс; 80 корів {} мс (ліміт 50); живих {}, з домом {}",
                        String.format("%.2f", sum[0] / Math.max(1, n[0])), String.format("%.2f", sum[1] / Math.max(1, n[1])),
                        String.format("%.2f", sum[2] / Math.max(1, n[2])), cows.stream().filter(HungryCow::isAlive).count(), cows.stream().filter(c -> c.home.home() != null).count());
                for (HungryCow c : cows) c.discard();
                h.succeed();
            }
        });
    }
}
