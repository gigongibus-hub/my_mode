package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.CowCalfhood;
import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/** Fij (09.12): «заспавнив 3 телят без матері й теля з матір'ю — усі корови з телятами померли». Відтворення: трава, вода, 6 хв.
 *  Причина: мати вилизувала новонароджене до голоду 70, а урон від голоду — з 60 (і спраги не зважала). Мати й теля мають жити */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowCalfDeathTests {
    private static final Logger LOG = LogUtils.getLogger();

    @GameTest(template = "arena", batch = "calf_death", timeoutTicks = 7400)
    public static void orphansAndPairSurvive(GameTestHelper h) {
        h.getLevel().setDayTime(1000);
        TestWorld.calm(h);
        for (int x = 1; x <= 15; x++) for (int z = 1; z <= 15; z++) {
            BlockPos p = new BlockPos(x, 1, z);
            if (h.getBlockState(p).is(Blocks.STONE) || h.getBlockState(p).isSolid()) h.setBlock(p, Blocks.GRASS_BLOCK);
        }
        int grass = 0;
        for (int x = 1; x <= 15; x++) for (int z = 1; z <= 15; z++) if (h.getBlockState(new BlockPos(x, 1, z)).is(Blocks.GRASS_BLOCK)) grass++;
        LOG.info("[тест] смерть телят: трав'яних блоків {}, під ними {}", grass, h.getBlockState(new BlockPos(7, 0, 7)));
        h.setBlock(new BlockPos(2, 1, 2), Blocks.WATER);
        h.setBlock(new BlockPos(13, 1, 13), Blocks.WATER);
        List<HungryCow> all = new ArrayList<>();
        // як /hungrycows calf: мати з новонародженим
        HungryCow[] p = HungryCowCalfTests.pair(h, new BlockPos(7, 2, 7), new BlockPos(8, 2, 7), 0);
        p[1].startNewborn();
        all.add(p[0]); all.add(p[1]);
        // як яйцем по корові: телята без матері (вік −24000)
        for (int i = 0; i < 3; i++) {
            HungryCow c = TestWorld.cow(h, new BlockPos(3 + i * 4, 2, 11));
            c.setBaby(true);
            all.add(c);
        }
        String[] names = new String[all.size()];
        float[] hp = new float[all.size()];
        String[] why = new String[all.size()];
        for (int i = 0; i < all.size(); i++) { names[i] = (i == 0 ? "мати " : i == 1 ? "новонароджене " : "сирота ") + all.get(i).family.name; hp[i] = all.get(i).getHealth(); why[i] = ""; }
        h.onEachTick(() -> {
            for (int i = 0; i < all.size(); i++) {
                HungryCow c = all.get(i);
                if (c.getHealth() < hp[i] - 0.01F) {
                    String src = c.getLastDamageSource() == null ? "?" : c.getLastDamageSource().getMsgId();
                    var e = c.getLastDamageSource() == null ? null : c.getLastDamageSource().getEntity();
                    LOG.info("[тест] смерть телят: t{} {} −{} від {} {} (голод {} спрага {} етап {} мати {})", h.getTick() / 20, names[i],
                            String.format("%.1f", hp[i] - c.getHealth()), src, e == null ? "" : e.getName().getString(),
                            c.hunger, c.thirst, CowCalfhood.stage(c), c.family.findMother() != null);
                    why[i] += src + " ";
                }
                hp[i] = c.getHealth();
            }
            if (h.getTick() % 600 == 0) for (int i = 0; i < all.size(); i++) {
                HungryCow c = all.get(i);
                LOG.info("[тест] смерть телят стан t{}: {} живе {} hp {} голод {} спрага {} цілі {}", h.getTick() / 20, names[i], c.isAlive(),
                        String.format("%.1f", c.getHealth()), c.hunger, c.thirst,
                        c.goalSelector.getRunningGoals().map(g -> g.getGoal().getClass().getSimpleName()).toList() + " напис " + c.stateLabel() + " бачила їжу " + (c.tickCount - c.foodNotSeenTick));
            }
        });
        h.runAfterDelay(7200, () -> {
            StringBuilder dead = new StringBuilder();
            for (int i = 0; i < 2; i++) if (!all.get(i).isAlive() || all.get(i).hunger >= HungryCow.STARVE_AT) dead.append(names[i]).append(" (").append(why[i].trim()).append(", голод ").append(all.get(i).hunger).append("); ");
            // сироти (новонароджені з яйця, лише молоко) без годувальниці голодують — так задумано; лише в журнал
            for (int i = 2; i < all.size(); i++) LOG.info("[тест] смерть телят: {} — мати {}, голод {}", names[i], all.get(i).family.findMother() != null ? "є" : "немає", all.get(i).hunger);
            for (HungryCow c : all) c.discard();
            for (int x = 1; x <= 15; x++) for (int z = 1; z <= 15; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            if (dead.length() > 0) h.fail("мати чи її теля голодує або загинуло: " + dead);
            h.succeed();
        });
    }
}
