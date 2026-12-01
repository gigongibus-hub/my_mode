package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.CowCalfhood;
import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ai.DrinkMilkGoal;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

/** Дитинство теляти (Fij, 01.12, крок 1): етапи, ріст, межа від матері, трава, відлучення */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowCalfTests {
    private static final Logger LOG = LogUtils.getLogger();

    /** Мати з телям потрібного віку (доби) */
    static HungryCow[] pair(GameTestHelper h, BlockPos motherAt, BlockPos calfAt, double days) {
        HungryCow mother = TestWorld.cow(h, motherAt);
        mother.setAge(0);
        HungryCow calf = TestWorld.cow(h, calfAt);
        calf.setBaby(true);
        calf.family.setupNewborn(mother, null);
        calf.aging.newborn();
        calf.setAge(-HungryCow.CALF_GROW_TICKS + (int) (days * 24000));
        calf.updateGrowth();   // ріст одразу
        mother.family.addChild(calf.family.name);
        mother.cycle.onBirth();
        mother.milk.startLactation(true);
        return new HungryCow[] { mother, calf };
    }

    /** Етапи й ріст: новонароджене 0,4 дорослої, старше — більше; рамка росте разом */
    @GameTest(template = "arena", batch = "calfhood", timeoutTicks = 100)
    public static void stagesAndGrowth(GameTestHelper h) {
        TestWorld.calm(h);
        double[] days = { 0.1, 1, 5, 20, 50, 90 };
        String[] want = { "NEWBORN", "HIDING", "EXPLORER", "CRECHE", "JUVENILE", "WEANING" };
        float lastW = 0;
        StringBuilder log = new StringBuilder();
        for (int i = 0; i < days.length; i++) {
            HungryCow c = TestWorld.cow(h, new BlockPos(2 + i * 2, 2, 7));
            c.setBaby(true);
            c.setAge(-HungryCow.CALF_GROW_TICKS + (int) (days[i] * 24000));
            c.updateGrowth();
            float w = c.getBbWidth();
            log.append(CowCalfhood.stage(c)).append(" ").append(String.format("%.2f", c.ageScale())).append(" ").append(String.format("%.2f", w)).append("; ");
            h.assertTrue(CowCalfhood.stage(c).name().equals(want[i]), "етап " + days[i] + " діб: " + CowCalfhood.stage(c));
            h.assertTrue(w >= lastW, "рамка менша: " + log);
            lastW = w;
            c.discard();
        }
        LOG.info("[тест] теля росте: {}", log);
        h.assertTrue(lastW > 0.8, "старе теля не виросло: " + log);
        h.succeed();
    }

    /** Новонароджене за 10 бл. повертається до матері; дитсадок (20 діб) за 10 бл. — ні (межа 25) */
    @GameTest(template = "arena", batch = "calfhood", timeoutTicks = 300)
    public static void olderCalfRoamsFurther(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow[] young = pair(h, new BlockPos(2, 2, 2), new BlockPos(12, 2, 2), 0.2);
        HungryCow[] old = pair(h, new BlockPos(2, 2, 12), new BlockPos(12, 2, 12), 20);
        for (HungryCow c : new HungryCow[] { young[0], old[0] }) c.setNoAi(true);   // матері стоять
        young[1].hunger = 0; old[1].hunger = 0;
        boolean[] pulled = { false };
        h.onEachTick(() -> {
            if (old[1].goalSelector.getRunningGoals().anyMatch(g -> g.getGoal() instanceof com.gigongibus.hungrycows.ai.FollowMotherGoal
                    || g.getGoal() instanceof com.gigongibus.hungrycows.ai.ComeToSoundGoal)) pulled[0] = true;
        });
        h.runAfterDelay(240, () -> {
            double dy = young[1].distanceTo(young[0]), dold = old[1].distanceTo(old[0]);
            LOG.info("[тест] відстань від матері: новонароджене {} бл., дитсадок {} бл.", String.format("%.1f", dy), String.format("%.1f", dold));
            h.assertTrue(dy < 6.5, "новонароджене не повернулось: " + dy);
            h.assertTrue(!pulled[0], "дитсадок за 10 бл. від матері пішов до неї (" + String.format("%.1f", dold) + " бл.)");
            for (HungryCow c : new HungryCow[] { young[0], young[1], old[0], old[1] }) c.discard();
            h.succeed();
        });
    }

    /** Трава: дослідник бере 10%, підліток 70%; відлучення: старому теляті мати відмовляє */
    @GameTest(template = "arena", batch = "calfhood", timeoutTicks = 1400)
    public static void grassAndWeaning(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow[] p = pair(h, new BlockPos(5, 2, 7), new BlockPos(7, 2, 7), 95);
        HungryCow young = TestWorld.cow(h, new BlockPos(3, 2, 3));
        young.setBaby(true);
        young.setAge(-HungryCow.CALF_GROW_TICKS + 5 * 24000);
        young.updateGrowth();
        h.assertTrue(CowCalfhood.grassShare(young) == CowCalfhood.GRASS_EXPLORER, "дослідник: частка трави " + CowCalfhood.grassShare(young));
        double refuseOld = CowCalfhood.refuseChance(p[1], p[0]);
        h.assertTrue(refuseOld > 0.5, "старому теляті мати майже не відмовляє: " + refuseOld);
        HungryCow creche = TestWorld.cow(h, new BlockPos(3, 2, 11));
        creche.setBaby(true);
        creche.setAge(-HungryCow.CALF_GROW_TICKS + 20 * 24000);
        creche.updateGrowth();
        h.assertTrue(CowCalfhood.refuseChance(creche, p[0]) == 0, "дитсадку мати відмовляє");
        p[0].setNoAi(true);
        h.onEachTick(() -> p[1].hunger = 60);   // голодне весь час — пробує знову й знову
        int before = DrinkMilkGoal.weanRefusals;
        h.runAfterDelay(1200, () -> {
            int refused = DrinkMilkGoal.weanRefusals - before;
            LOG.info("[тест] відлучення: шанс відмови {}, відмов за 60 с {}, голод теляти {}", String.format("%.2f", refuseOld), refused, p[1].hunger);
            h.assertTrue(refused > 0, "мати жодного разу не відмовила");
            for (HungryCow c : new HungryCow[] { p[0], p[1], young, creche }) c.discard();
            h.succeed();
        });
    }
}
