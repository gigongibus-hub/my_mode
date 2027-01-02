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
            float w = c.getBbWidth() / c.sizeScale();   // без гена розміру (у кожної корови свій)
            log.append(CowCalfhood.stage(c)).append(" ").append(String.format("%.2f", c.ageScale())).append(" ").append(String.format("%.2f", w)).append("; ");
            h.assertTrue(CowCalfhood.stage(c).name().equals(want[i]), "етап " + days[i] + " діб: " + CowCalfhood.stage(c));
            h.assertTrue(w >= lastW - 0.001F, "рамка менша: " + log);
            lastW = w;
            c.discard();
        }
        LOG.info("[тест] теля росте: {}", log);
        h.assertTrue(lastW > 0.8, "старе теля не виросло: " + log);
        h.succeed();
    }

    /** Новонароджене за 10 бл. повертається до матері; дитсадок (20 діб) за 10 бл. — ні (межа 25) */
    @GameTest(template = "arena", batch = "calfhood", timeoutTicks = 1000)
    public static void olderCalfRoamsFurther(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow[] young = pair(h, new BlockPos(2, 2, 2), new BlockPos(12, 2, 2), 0.2);
        HungryCow[] old = pair(h, new BlockPos(2, 2, 12), new BlockPos(12, 2, 12), 20);
        for (HungryCow c : new HungryCow[] { young[0], old[0] }) c.setNoAi(true);   // матері стоять
        young[1].hunger = 0; old[1].hunger = 0;
        boolean[] pulled = { false };
        String[] why = { "" };
        h.onEachTick(() -> {
            // теля саме вирішило сходити до матері (мозок «до рідних» — тоді воно йде вже з половини межі) — це не «тягне», так і задумано
            // (перевірка 15.12: тест падав ~2 з 4 саме через це)
            if (!pulled[0] && !old[1].brain.is(com.gigongibus.hungrycows.CowBrain.Action.FAMILY) && old[1].goalSelector.getRunningGoals().anyMatch(g -> g.getGoal() instanceof com.gigongibus.hungrycows.ai.FollowMotherGoal
                    || g.getGoal() instanceof com.gigongibus.hungrycows.ai.ComeToSoundGoal)) {
                pulled[0] = true;
                why[0] = String.format("на %.1f с, за %.1f бл.; цілі %s; чує «%s»; межа %.0f", h.getTick() / 20.0, old[1].distanceTo(old[0]),
                        old[1].goalSelector.getRunningGoals().map(g -> g.getGoal().getClass().getSimpleName()).toList(),
                        old[1].hearing.comeWhy, CowCalfhood.maxDistance(old[1])) + "; мозок: " + old[1].brain.current().title;
            }
        });
        h.runAfterDelay(900, () -> {   // 45 с: новонароджене дорогою спотикається (раз на 3–8 бл.) і щоразу полежить до 13 с (Fij 03.12)
            double dy = young[1].distanceTo(young[0]), dold = old[1].distanceTo(old[0]);
            LOG.info("[тест] відстань від матері: новонароджене {} бл., дитсадок {} бл.", String.format("%.1f", dy), String.format("%.1f", dold));
            h.assertTrue(dy < 6.5, "новонароджене не повернулось: " + dy);
            h.assertTrue(!pulled[0], "дитсадок за 10 бл. від матері пішов до неї (" + String.format("%.1f", dold) + " бл.): " + why[0]);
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

    /** Новонароджене (крок 2): лежить мокре, кілька разів падає, поки встане; мати поруч вилизує (сохне швидше); потім шукає вим'я й п'є */
    @GameTest(template = "arena", batch = "calf_newborn", timeoutTicks = 3600)
    public static void newbornStandsAndSuckles(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow mother = TestWorld.cow(h, new BlockPos(7, 2, 7));
        mother.setAge(0);
        mother.hunger = 0;
        HungryCow calf = TestWorld.cow(h, new BlockPos(8, 2, 7));
        calf.setBaby(true);
        calf.family.setupNewborn(mother, null);
        calf.aging.newborn();
        calf.updateGrowth();
        mother.family.addChild(calf.family.name);
        mother.cycle.onBirth();
        mother.milk.startLactation(true);
        // Fij (04.12): теля з'являється позаду матері (як при пологах)
        mother.setYRot(0); mother.yBodyRot = 0;
        net.minecraft.world.phys.Vec3 at = com.gigongibus.hungrycows.CowCalfhood.birthSpot(mother, calf);
        double behind = -((at.x - mother.getX()) * -Math.sin(0) + (at.z - mother.getZ()) * Math.cos(0));   // > 0 — позаду
        calf.moveTo(at.x, at.y, at.z, 0, 0);
        int falls0 = HungryCow.newbornFalls;
        calf.startNewborn();
        int tries = calf.newbornTries;
        int[] stoodAt = { -1 }, drankAt = { -1 };
        double[] maxMotherDist = { 0 };
        java.util.List<String> hurts = new java.util.ArrayList<>();
        float[] hp = { calf.getHealth() };
        int[] lookTicks = { 0 }, facedAt = { -1 };
        double[] around = { 0, Double.NaN };   // скільки мати обійшла довкола теляти (градусів), попередній кут
        int[] lyingNear = { 0 }, legsIn = { 0 };   // тіків, поки теля лежить і мати поруч / з них передні копита матері в теляті
        h.onEachTick(() -> {
            if (calf.lyingLow() && mother.distanceTo(calf) < 2.0) {
                lyingNear[0]++;
                double my = Math.toRadians(mother.yBodyRot), cy = Math.toRadians(calf.yBodyRot);
                double fx = -Math.sin(my), fz = Math.cos(my), hl = 1.05 * calf.ageScale(), hw = 0.4 * calf.ageScale();
                boolean in = false;
                for (int side = -1; side <= 1; side += 2) {   // ліве й праве переднє копито
                    double px = mother.getX() + fx * 0.85 * mother.sizeScale() + fz * side * 0.3 - calf.getX();
                    double pz = mother.getZ() + fz * 0.85 * mother.sizeScale() - fx * side * 0.3 - calf.getZ();
                    double a = px * -Math.sin(cy) + pz * Math.cos(cy), b = px * Math.cos(cy) + pz * Math.sin(cy);
                    if ((a / hl) * (a / hl) + (b / hw) * (b / hw) < 1) in = true;
                }
                if (in) legsIn[0]++;
            }
            if (calf.newbornLookAroundVisual()) lookTicks[0]++;
            if (calf.newbornBusy()) {
                double a = Math.toDegrees(Math.atan2(mother.getZ() - calf.getZ(), mother.getX() - calf.getX()));
                if (!Double.isNaN(around[1])) around[0] += Math.abs(net.minecraft.util.Mth.wrapDegrees(a - around[1]));
                around[1] = a;
                // повернулась мордою до теляти
                float face = (float) Math.toDegrees(Math.atan2(-(calf.getX() - mother.getX()), calf.getZ() - mother.getZ()));
                if (facedAt[0] < 0 && Math.abs(net.minecraft.util.Mth.wrapDegrees(face - mother.yBodyRot)) < 20) facedAt[0] = (int) h.getTick();
            }
            if (calf.getHealth() < hp[0] - 0.01F) {
                var src = calf.getLastDamageSource();
                hurts.add(String.format("%.1f с: −%.1f від %s (фаза %d)", h.getTick() / 20.0, hp[0] - calf.getHealth(),
                        src == null ? "?" : src.getMsgId() + (src.getEntity() != null ? " " + src.getEntity().getName().getString() : ""), calf.ragdollPhase));
            }
            hp[0] = calf.getHealth();
            mother.hunger = 0;
            if (calf.ragdollPhase == 0 && !calf.newbornBusy() && calf.newbornTries == 0 && stoodAt[0] < 0) stoodAt[0] = (int) h.getTick();
            if (stoodAt[0] > 0) maxMotherDist[0] = Math.max(maxMotherDist[0], mother.distanceTo(calf));
            if (drankAt[0] < 0 && calf.lastDrankTick > 0) drankAt[0] = (int) h.getTick();
        });
        h.succeedWhen(() -> {
            h.assertTrue(drankAt[0] > 0, "ще не попило (спроб " + tries + ", падінь " + (HungryCow.newbornFalls - falls0) + ", фаза " + calf.ragdollPhase
                    + ", мокре " + calf.wetNow() + ", голод " + calf.hunger + ", знайшло вим'я " + calf.foundUdder + ")");
            int falls = HungryCow.newbornFalls - falls0;
            LOG.info("[тест] новонароджене: падало {} разів (задумано {}), встало на {} с, попило на {} с, мокре {}, мати відходила до {} бл.",
                    falls, tries, stoodAt[0] / 20.0, drankAt[0] / 20.0, calf.wetNow(), String.format("%.1f", maxMotherDist[0]));
            h.assertTrue(falls <= 3, "падало забагато: " + falls);   // Fij 09.12: падає рідко (0–1 раз, поки встане)
            LOG.info("[тест] новонароджене поранене: {}; морда від вимені, коли пило: {}", hurts, String.format("%.2f", calf.lastDrinkUdder));
            // стає збоку на 0,65 і п'є, ближче 0,25 до того місця — тож буває до ~0,72 (заміри 15.12: 0,59–0,71 і до, і після змін);
            // помилка, яку тест ловить, давала 0,85
            h.assertTrue(calf.lastDrinkUdder < 0.75, "пило далеко від вимені: " + String.format("%.2f", calf.lastDrinkUdder) + " бл.");
            h.assertTrue(hurts.isEmpty(), "новонароджене поранилось: " + hurts);
            h.assertTrue(calf.wetNow() < 50, "мати не вилизала (мокре " + calf.wetNow() + ")");
            LOG.info("[тест] новонароджене роззиралось {} с; з'явилось позаду матері на {} бл.; мати повернулась до нього на {} с, обійшла довкола {}°",
                    lookTicks[0] / 20.0, String.format("%.2f", behind), facedAt[0] / 20.0, Math.round(around[0]));
            h.assertTrue(lookTicks[0] >= 50 && lookTicks[0] <= 110, "роззиралось не 3–5 с: " + lookTicks[0] + " тіків");
            h.assertTrue(behind > 0.8, "теля з'явилось не позаду матері: " + behind);
            h.assertTrue(facedAt[0] > 0, "мати не повернулась до теляти");
            h.assertTrue(around[0] > 60, "мати не обходила теля: " + Math.round(around[0]) + "°");
            LOG.info("[тест] теля лежало біля матері {} тіків, з них її передні копита в теляті {}", lyingNear[0], legsIn[0]);
            h.assertTrue(legsIn[0] <= lyingNear[0] / 10, "мати стояла над телям (копита в ньому " + legsIn[0] + " з " + lyingNear[0] + " тіків)");
            mother.discard(); calf.discard();
        });
    }

    /** Заховане теля (крок 2): ховається в траві й лежить; зомбі його не бере за ціль; мати приходить і теля п'є */
    @GameTest(template = "arena", batch = "calf_hide", timeoutTicks = 1600)
    public static void hiddenCalfLiesAndIsVisited(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        for (int x = 9; x <= 12; x++) for (int z = 9; z <= 12; z++) {
            h.setBlock(new BlockPos(x, 1, z), net.minecraft.world.level.block.Blocks.GRASS_BLOCK);
            h.setBlock(new BlockPos(x, 2, z), net.minecraft.world.level.block.Blocks.TALL_GRASS.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.DoublePlantBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER));
            h.setBlock(new BlockPos(x, 3, z), net.minecraft.world.level.block.Blocks.TALL_GRASS.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.DoublePlantBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
        }
        HungryCow[] p = pair(h, new BlockPos(3, 2, 3), new BlockPos(8, 2, 8), 1);
        p[0].hunger = 0;
        p[1].hunger = 0;
        p[1].setInvulnerable(true);
        p[0].setInvulnerable(true);   // зомбі тесту (для перевірки, що теля не видно) часом убивав матір — теля тужило, «мати не приходила»
        com.gigongibus.hungrycows.ai.MotherVisitGoal.TEST_INTERVAL = 600;
        TestWorld.Tracer trM = new TestWorld.Tracer(h, p[0], 100), trC = new TestWorld.Tracer(h, p[1], 100);
        int visits0 = com.gigongibus.hungrycows.ai.MotherVisitGoal.visits;
        int[] hidAt = { -1 };
        boolean[] zombieTookCalf = { false };
        net.minecraft.world.entity.monster.Zombie[] z = { null };
        h.onEachTick(() -> {
            p[0].hunger = 0;
            if (p[1].hiding && hidAt[0] < 0 && h.getTick() > 0) {
                hidAt[0] = (int) h.getTick();
                z[0] = h.spawn(net.minecraft.world.entity.EntityType.ZOMBIE, new BlockPos(5, 2, 12));
                z[0].setInvulnerable(true);
            }
            if (z[0] != null && p[1].hiding && h.getTick() > hidAt[0] + 40 && z[0].getTarget() == p[1]) zombieTookCalf[0] = true;
            if (z[0] != null && h.getTick() > hidAt[0] + 200) { z[0].discard(); z[0] = null; }   // далі зомбі лякав би матір
            if (h.getTick() == 1000) p[1].hunger = 40;   // зголодніло — мати прийде, і воно встане попити
        });
        h.runAfterDelay(1550, () -> {
            int visits = com.gigongibus.hungrycows.ai.MotherVisitGoal.visits - visits0;
            LOG.info("[тест] заховане: лягло на {} с у траві {}, зомбі взяв за ціль {}, мати приходила {} разів, голод теляти {}",
                    hidAt[0] / 20.0, p[1].level().getBlockState(p[1].blockPosition()).getBlock() + " " + h.relativePos(p[1].blockPosition()), zombieTookCalf[0], visits, p[1].hunger);
            com.gigongibus.hungrycows.ai.MotherVisitGoal.TEST_INTERVAL = -1;
            if (visits == 0) LOG.info("[тест] слід матері: {}; теля: {}", trM, trC);
            h.assertTrue(hidAt[0] > 0, "теля не сховалось");
            h.assertTrue(!zombieTookCalf[0], "зомбі побачив заховане теля");
            h.assertTrue(visits > 0, "мати не приходила");
            h.assertTrue(p[1].hunger < 40, "теля не попило, коли мати прийшла (голод " + p[1].hunger + ")");
            if (z[0] != null) z[0].discard();
            p[0].discard(); p[1].discard();
            h.succeed();
        });
    }

    /** Крок 3 (Fij, 08.12): дитсадок — телята тримаються купки, одна корова-нянька біля них; телята граються (наздоганялки, бодання, козлики) */
    @GameTest(template = "arena", batch = "calf_creche", timeoutTicks = 2000)
    public static void crecheNannyAndPlay(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        com.gigongibus.hungrycows.ai.PlayGoal.TEST_EVERY = 8;
        java.util.Arrays.fill(com.gigongibus.hungrycows.ai.PlayGoal.STARTED, 0);
        com.gigongibus.hungrycows.ai.PlayGoal.tags = 0;
        com.gigongibus.hungrycows.ai.PlayGoal.butts = 0;
        HungryCow[] p1 = pair(h, new BlockPos(2, 2, 2), new BlockPos(6, 2, 6), 20);
        HungryCow[] p2 = pair(h, new BlockPos(12, 2, 2), new BlockPos(8, 2, 6), 18);
        HungryCow[] p3 = pair(h, new BlockPos(2, 2, 12), new BlockPos(7, 2, 9), 22);
        HungryCow[] all = { p1[0], p1[1], p2[0], p2[1], p3[0], p3[1] };
        HungryCow[] calves = { p1[1], p2[1], p3[1] };
        int[] nannyTicks = { 0 }, nannyFar = { 0 }, calfFar = { 0 }, nearTicks = { 0 };
        java.util.Set<String> nannies = new java.util.HashSet<>();
        h.onEachTick(() -> {
            for (HungryCow c : all) { c.hunger = 0; c.thirst = 0; c.fear = 0; c.setInvulnerable(true); }
            if (h.getTick() < 200) return;   // перші 10 с — збираються
            HungryCow nanny = null;
            for (HungryCow c : all) if (c.nanny) { nanny = c; nannies.add(c.family.name); }
            net.minecraft.world.phys.Vec3 center = CowCalfhood.crecheCenter(java.util.Arrays.asList(calves));
            if (nanny != null) {
                nannyTicks[0]++;
                if (nanny.position().distanceTo(center) > CowCalfhood.NANNY_LEASH + 3) nannyFar[0]++;
            }
            for (HungryCow c : calves) {
                if (c.position().distanceTo(center) > CowCalfhood.CRECHE_CLOSE + 4) calfFar[0]++;
                if (c.nannyNear) nearTicks[0]++;
            }
        });
        h.runAtTickTime(1900, () -> {
            int[] st = com.gigongibus.hungrycows.ai.PlayGoal.STARTED;
            int kinds = (st[0] > 0 ? 1 : 0) + (st[1] > 0 ? 1 : 0) + (st[2] > 0 ? 1 : 0);
            LOG.info("[тест] дитсадок: нянька {} с (хто: {}), далеко від купки {} тіків; теля далеко від купки {} тіків з {}; «є нянька» {}; ігор: наздоганялки {} (догнало {}), бодання {} (стуків {}), козлики {}",
                    nannyTicks[0] / 20.0, nannies, nannyFar[0], calfFar[0], 3 * 1700, nearTicks[0], st[0], com.gigongibus.hungrycows.ai.PlayGoal.tags,
                    st[1], com.gigongibus.hungrycows.ai.PlayGoal.butts, st[2]);
            com.gigongibus.hungrycows.ai.PlayGoal.TEST_EVERY = -1;
            for (HungryCow c : all) c.discard();
            h.assertTrue(nannyTicks[0] > 1500, "няньки майже не було: " + nannyTicks[0] / 20.0 + " с");
            h.assertTrue(nannyFar[0] < 300, "нянька довго далеко від телят: " + nannyFar[0] + " тіків");
            h.assertTrue(calfFar[0] < 1200, "телята розбрелись від купки: " + calfFar[0] + " тіків");
            h.assertTrue(kinds >= 2, "грались лише в " + kinds + " гру(и): " + java.util.Arrays.toString(st));
            h.succeed();
        });
    }
}
