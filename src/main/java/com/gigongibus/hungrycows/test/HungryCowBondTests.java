package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.CowBond;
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

/** Мати й теля (Fij, 08.12): загубилось і розлука, відкидання, чуже теля, сон разом, під матір у дощ, двійнята, прощання */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowBondTests {
    private static final Logger LOG = LogUtils.getLogger();

    /** Дослідник (5 діб) застряг за кам'яною стіною за 28 бл. від матері: губиться й кличе, мати шукає, обходить стіну, зустрічаються */
    @GameTest(template = "bigbarn", batch = "calf_lost", timeoutTicks = 3600)
    public static void lostCalfAndMotherFindEachOther(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        // стіна між ними, обійти можна з півночі (z < 4)
        for (int z = 4; z <= 22; z++) for (int y = 2; y <= 4; y++) h.setBlock(new BlockPos(25, y, z), Blocks.STONE);
        HungryCow[] p = HungryCowCalfTests.pair(h, new BlockPos(12, 2, 12), new BlockPos(40, 2, 12), 5);
        HungryCow mother = p[0], calf = p[1];
        calf.goalSelector.removeAllGoals(g -> true);   // теля застрягло за стіною (не може прийти само) — мати мусить знайти
        int before = CowBond.reunions;
        boolean[] lost = { false }, searched = { false };
        h.onEachTick(() -> {
            for (HungryCow c : p) { c.hunger = 0; c.thirst = 0; c.setInvulnerable(true); }
            lost[0] |= calf.bond.lost;
            searched[0] |= mother.bond.searching;
            if (h.getTick() % 200 == 0) LOG.info("[тест] загубилось: t{} відстань {} загубилось {} шукає {}", h.getTick() / 20,
                    Math.round(calf.distanceTo(mother)), calf.bond.lost, mother.bond.searching);
        });
        h.succeedWhen(() -> {
            h.assertTrue(lost[0], "теля не загубилось");
            h.assertTrue(searched[0], "мати не шукала");
            h.assertTrue(CowBond.reunions > before, "не зустрілись, відстань " + Math.round(calf.distanceTo(mother)));
            LOG.info("[тест] загубилось і знайшлось за {} с", h.getTick() / 20);
            for (int z = 4; z <= 22; z++) for (int y = 2; y <= 4; y++) h.setBlock(new BlockPos(25, y, z), Blocks.AIR);
            for (HungryCow c : p) c.discard();
        });
    }

    /** Мати не приймає теля: відганяє; прив'язана на повідку — терпить, і після 3 годувань приймає */
    @GameTest(template = "arena", batch = "calf_reject", timeoutTicks = 2400)
    public static void rejectedCalfAcceptedOnLeash(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow[] p = HungryCowCalfTests.pair(h, new BlockPos(7, 2, 7), new BlockPos(9, 2, 7), 5);
        HungryCow mother = p[0], calf = p[1];
        mother.bond.reject(calf);
        h.setBlock(new BlockPos(7, 2, 4), Blocks.OAK_FENCE);
        boolean[] leashed = { false };
        h.onEachTick(() -> {
            mother.hunger = 0; mother.thirst = 0;
            if (calf.hunger < 50) calf.hunger = 50;   // голодне весь час (60+ — уже голодує й гине)
            if (!leashed[0] && calf.bond.refusedByMother >= 1) {
                leashed[0] = true;
                var knot = net.minecraft.world.entity.decoration.LeashFenceKnotEntity.getOrCreateKnot(h.getLevel(), h.absolutePos(new BlockPos(7, 2, 4)));
                mother.setLeashedTo(knot, true);
                LOG.info("[тест] відкинуте: мати відігнала {} раз(и) — прив'язали", calf.bond.refusedByMother);
            }
            if (h.getTick() % 100 == 0) LOG.info("[тест] відкинуте t{}: відст {} на повідку {} годувань {} цілі {} голод {}", h.getTick() / 20,
                    String.format("%.1f", calf.distanceTo(mother)), mother.isLeashed(), mother.bond.acceptFeeds,
                    calf.goalSelector.getRunningGoals().map(g -> g.getGoal().getClass().getSimpleName()).toList(), calf.hunger
                    + " шукає їжу " + calf.shouldSeekFood() + " відмов " + calf.bond.refusedByMother + " молоко " + mother.milk.amount() + " лакт " + mother.milk.isLactating());
        });
        h.succeedWhen(() -> {
            h.assertTrue(leashed[0], "мати жодного разу не відігнала");
            h.assertTrue(mother.bond.rejected == null, "ще не прийняла: годувань " + mother.bond.acceptFeeds);
            LOG.info("[тест] прийняла за {} с", h.getTick() / 20);
            mother.dropLeash(true, false);
            h.setBlock(new BlockPos(7, 2, 4), Blocks.AIR);
            for (HungryCow c : p) c.discard();
        });
    }

    /** Чуже теля: сирота йде до самок; ті, що щойно втратили своє теля, приймають (майже завжди) */
    @GameTest(template = "arena", batch = "calf_reject", timeoutTicks = 1200)
    public static void grievingCowAdoptsOrphan(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow[] cows = { TestWorld.cow(h, new BlockPos(3, 2, 3)), TestWorld.cow(h, new BlockPos(11, 2, 3)) };
        for (HungryCow c : cows) {
            c.setAge(0);
            c.milk.startLactation(false);
            c.bond.calfLostAt = h.getLevel().getGameTime();
        }
        HungryCow orphan = TestWorld.cow(h, new BlockPos(7, 2, 11));
        orphan.setBaby(true);
        orphan.setAge(-HungryCow.CALF_GROW_TICKS + 5 * 24000);
        orphan.updateGrowth();
        h.assertTrue(cows[0].bond.grieving(), "не тужить");
        h.onEachTick(() -> { for (HungryCow c : cows) { c.hunger = 0; c.thirst = 0; c.setNoAi(true); } });
        h.succeedWhen(() -> {
            h.assertTrue(!orphan.family.isOrphan(), "сироту не прийняли");
            LOG.info("[тест] сироту прийняли за {} с", h.getTick() / 20);
            for (HungryCow c : cows) c.discard();
            orphan.discard();
        });
    }

    /** Уночі мати спить — теля лягає біля її боку */
    @GameTest(template = "arena", batch = "calf_night", timeoutTicks = 800)
    public static void calfSleepsBesideMother(GameTestHelper h) {
        TestWorld.calm(h);
        h.getLevel().setDayTime(18000);
        HungryCow[] p = HungryCowCalfTests.pair(h, new BlockPos(4, 2, 7), new BlockPos(11, 2, 7), 6);
        HungryCow mother = p[0], calf = p[1];
        mother.setNoAi(true);
        h.onEachTick(() -> {
            mother.sleeping = true; for (HungryCow c : p) { c.hunger = 0; c.thirst = 0; }
            if (h.getTick() % 40 == 0) LOG.info("[тест] сон t{}: відст {} до місця {} спить {} цілі {}", h.getTick() / 20, String.format("%.2f", calf.distanceTo(mother)),
                    String.format("%.2f", calf.position().distanceTo(com.gigongibus.hungrycows.ai.CalfShelterGoal.belly(mother, calf, com.gigongibus.hungrycows.ai.CalfSleepGoal.SIDE))),
                    calf.sleeping, calf.goalSelector.getRunningGoals().map(g -> g.getGoal().getClass().getSimpleName()).toList());
        });
        h.succeedWhen(() -> {
            h.assertTrue(calf.sleeping, "теля не спить (відстань " + String.format("%.1f", calf.distanceTo(mother)) + ")");
            h.assertTrue(calf.distanceTo(mother) < 1.9, "спить далеко: " + calf.distanceTo(mother));
            LOG.info("[тест] теля лягло біля матері за {} с, {} бл.", h.getTick() / 20, String.format("%.2f", calf.distanceTo(mother)));
            h.getLevel().setDayTime(6000);
            for (HungryCow c : p) c.discard();
        });
    }

    /** Дощ — теля стає під бік матері */
    @GameTest(template = "arena", batch = "calf_rain", timeoutTicks = 600)
    public static void calfShelterUnderMotherInRain(GameTestHelper h) {
        TestWorld.calm(h);
        h.getLevel().setDayTime(6000);
        h.getLevel().setWeatherParameters(0, 6000, true, false);
        h.getLevel().setRainLevel(1);
        HungryCow[] p = HungryCowCalfTests.pair(h, new BlockPos(4, 2, 7), new BlockPos(11, 2, 7), 6);
        HungryCow mother = p[0], calf = p[1];
        mother.setNoAi(true);
        h.onEachTick(() -> { for (HungryCow c : p) { c.hunger = 0; c.thirst = 0; } });
        h.succeedWhen(() -> {
            h.assertTrue(calf.distanceTo(mother) < 1.3, "не під матір'ю: " + String.format("%.1f", calf.distanceTo(mother)));
            LOG.info("[тест] у дощ під матір за {} с", h.getTick() / 20);
            h.getLevel().setWeatherParameters(6000, 0, false, false);
            h.getLevel().setRainLevel(0);
            for (HungryCow c : p) c.discard();
        });
    }

    /** Друге теля з двійні слабше; мати йде попрощатися з мертвим телям */
    @GameTest(template = "arena", batch = "calf_reject", timeoutTicks = 600)
    public static void weakTwinAndFarewell(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow[] p = HungryCowCalfTests.pair(h, new BlockPos(2, 2, 7), new BlockPos(9, 2, 7), 5);
        HungryCow mother = p[0], calf = p[1];
        float full = calf.getMaxHealth();
        calf.bond.weakTwin = true;
        calf.onGenesChanged();
        float weak = calf.getMaxHealth();
        LOG.info("[тест] слабше з двійні: здоров'я {} → {}", full, weak);
        h.assertTrue(Math.abs(weak / full - CowBond.WEAK_TWIN_HEALTH) < 0.02, "здоров'я " + full + " → " + weak);
        mother.hunger = 0; mother.thirst = 0;
        h.runAfterDelay(20, () -> calf.hurt(calf.damageSources().generic(), 1000));
        boolean[] there = { false };
        h.onEachTick(() -> {
            mother.hunger = 0; mother.thirst = 0;
            if (mother.bond.farewellPos != null && mother.distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(mother.bond.farewellPos)) < 2.5 * 2.5) there[0] = true;
        });
        h.succeedWhen(() -> {
            h.assertTrue(there[0], "мати не прийшла попрощатися (місце " + mother.bond.farewellPos + ")");
            h.assertTrue(mother.bond.grieving(), "не пам'ятає втрату");
            LOG.info("[тест] прощання: прийшла за {} с", h.getTick() / 20);
            mother.discard();
        });
    }
}
