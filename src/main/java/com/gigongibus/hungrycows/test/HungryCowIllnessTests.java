package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.CowInfection;
import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Ящур і вузликова хвороба (Fij, 22.11): як передаються, догляд і шанс смерті, молоко після одужання */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowIllnessTests {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();

    // 1. Ящур: від сусідки поруч, через руки гравця (торкнувся хворої — заніс далекій), через спільне сіно/воду
    @GameTest(template = "arena", batch = "illness", timeoutTicks = 1400)
    public static void fmdSpreads(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        CowInfection.TEST_SPREAD = 5;
        HungryCow sick = TestWorld.cow(h, new BlockPos(3, 2, 3));
        HungryCow near = TestWorld.cow(h, new BlockPos(4, 2, 3));
        HungryCow handCow = TestWorld.cow(h, new BlockPos(12, 2, 12));
        HungryCow spotCow = TestWorld.cow(h, new BlockPos(12, 2, 3));
        for (HungryCow c : new HungryCow[]{ sick, near, handCow, spotCow }) { c.setAge(0); c.setNoAi(true); }
        double speed = sick.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        sick.infection.startIll(CowInfection.Kind.FMD);
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("vet".getBytes()), "vet_tester"));
        boolean[] hand = { false }, spot = { false };
        double[] slow = { 0 }, milk = { 0 };
        h.runAfterDelay(5, () -> {
            // руки: торкнувся хворої, потім далекої здорової
            sick.mobInteract(p, InteractionHand.MAIN_HAND);
            handCow.mobInteract(p, InteractionHand.MAIN_HAND);
            hand[0] = handCow.infection.has(CowInfection.Kind.FMD);
            // спільне місце: хвора їла тут; здорова підходить і їсть там же (одразу відходить)
            sick.infection.atSharedSpot(false);
            BlockPos back = spotCow.blockPosition();
            spotCow.moveTo(sick.getX() + 1.5, sick.getY(), sick.getZ() + 1.5);
            spotCow.infection.atSharedSpot(false);
            spotCow.moveTo(back.getX() + 0.5, back.getY(), back.getZ() + 0.5);
            spot[0] = spotCow.infection.has(CowInfection.Kind.FMD);
            slow[0] = sick.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            milk[0] = sick.infection.milkFactor();
        });
        h.runAfterDelay(1390, () -> {
            CowInfection.TEST_SPREAD = 1;
            boolean nearInf = near.infection.has(CowInfection.Kind.FMD);
            LOG.info("[тест] fmdSpreads: сусідка {}, руками {}, спільне сіно {}, швидкість {} → {}, молоко ×{}, жар {}, рядок «{}»",
                    nearInf, hand[0], spot[0], speed, slow[0], milk[0], sick.infection.fever(), sick.infection.line());
            for (HungryCow c : new HungryCow[]{ sick, near, handCow, spotCow }) c.discard();
            h.assertTrue(nearInf, "сусідка поруч не заразилась за 70 с");
            h.assertTrue(hand[0], "гравець не заніс ящур на руках");
            h.assertTrue(spot[0], "не заразилась зі спільного сіна");
            h.assertTrue(slow[0] < speed * 0.8 && milk[0] == 0.5 && sick.infection.fever() > 0, "хвора не кульгає / молоко / жар");
            h.succeed();
        });
    }

    // 2. Шанс смерті за таблицею Fij і догляд; одужала — молоко ×0,5 ще 10 діб і більше не хворіє вузликовою
    @GameTest(template = "arena", batch = "illness", timeoutTicks = 200)
    public static void deathTableAndRecovery(GameTestHelper h) {
        TestWorld.calm(h);
        double vet = CowInfection.deathChance(CowInfection.Kind.FMD, 1, true, 0), good = CowInfection.deathChance(CowInfection.Kind.FMD, 1, false, 1),
                bad = CowInfection.deathChance(CowInfection.Kind.FMD, 1, false, 0), calfLsdBad = CowInfection.deathChance(CowInfection.Kind.LSD, 0, false, 0),
                oldLsdHalf = CowInfection.deathChance(CowInfection.Kind.LSD, 2, false, 0.5);
        HungryCow c = TestWorld.cow(h, new BlockPos(7, 2, 7));
        c.setAge(0);
        c.setNoAi(true);
        CowInfection.TEST_DEATH = 0;
        c.infection.startIll(CowInfection.Kind.LSD);
        boolean wasIll = c.infection.ill();
        c.infection.finishSoon();
        h.runAfterDelay(60, () -> {
            CowInfection.TEST_DEATH = -1;
            boolean recovered = c.isAlive() && !c.infection.ill();
            double milk = c.infection.milkFactor();
            boolean again = c.infection.infect(CowInfection.Kind.LSD);
            LOG.info("[тест] deathTableAndRecovery: ящур доросла лікар {} / добрий {} / поганий {}, теля вузликова погано {}, стара догляд 50% {}; хворіла {}, одужала {}, молоко ×{}, знову заразилась {}",
                    vet, good, bad, calfLsdBad, oldLsdHalf, wasIll, recovered, milk, again);
            c.discard();
            h.assertTrue(vet == 0.05 && good == 0.07 && bad == 0.14 && calfLsdBad == 0.25 && Math.abs(oldLsdHalf - 0.18) < 1e-9, "таблиця смерті не та");
            h.assertTrue(wasIll && recovered && milk == 0.5 && !again, "не одужала як треба");
            h.succeed();
        });
    }

    // 3. Вузликова: комахи переносять на 10 бл. (тепло, без дощу)
    @GameTest(template = "arena", batch = "illness_lsd", timeoutTicks = 1400)
    public static void lsdInsectsSpread(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        CowInfection.TEST_SPREAD = 8;
        HungryCow sick = TestWorld.cow(h, new BlockPos(2, 2, 7));
        HungryCow far = TestWorld.cow(h, new BlockPos(12, 2, 7));
        for (HungryCow c : new HungryCow[]{ sick, far }) { c.setAge(0); c.setNoAi(true); }
        sick.infection.startIll(CowInfection.Kind.LSD);
        boolean warm = CowInfection.insectsActive(h.getLevel(), sick.blockPosition());
        h.runAfterDelay(1390, () -> {
            CowInfection.TEST_SPREAD = 1;
            boolean got = far.infection.has(CowInfection.Kind.LSD);
            LOG.info("[тест] lsdInsectsSpread: тепло {}, далека корова (10 бл.) заразилась {}", warm, got);
            sick.discard();
            far.discard();
            h.assertTrue(warm && got, "комахи не перенесли вузликову");
            h.succeed();
        });
    }

    // 4. Лупа (Fij): клацнув у рот / копита / вим'я / бік — своя фраза; хвора ящуром — пухирі, здорова — «усе гаразд»
    @GameTest(template = "arena", batch = "illness", timeoutTicks = 40)
    public static void loupeShowsParts(GameTestHelper h) {
        TestWorld.calm(h);
        HungryCow sick = TestWorld.cow(h, new BlockPos(4, 2, 7)), well = TestWorld.cow(h, new BlockPos(10, 2, 7));
        for (HungryCow c : new HungryCow[]{ sick, well }) { c.setAge(0); c.setNoAi(true); c.setYRot(0); c.yBodyRot = 0; }
        sick.infection.startIll(CowInfection.Kind.FMD);
        java.util.function.BiFunction<HungryCow, double[], com.gigongibus.hungrycows.CowInspect.Part> at = (c, d) ->
                com.gigongibus.hungrycows.CowInspect.partAt(c, c.position().add(0, c.getBbHeight() * d[1], d[0]));   // yaw 0 — уперед = +z
        var mouth = at.apply(sick, new double[]{ 0.6, 0.6 });
        var eyes = at.apply(sick, new double[]{ 0.6, 0.9 });
        var hooves = at.apply(sick, new double[]{ 0.1, 0.1 });
        var udder = at.apply(sick, new double[]{ -0.3, 0.3 });
        var skin = at.apply(sick, new double[]{ 0, 0.7 });
        String sMouth = com.gigongibus.hungrycows.CowInspect.look(sick, mouth), wMouth = com.gigongibus.hungrycows.CowInspect.look(well, mouth),
                sSkin = com.gigongibus.hungrycows.CowInspect.look(sick, skin);
        LOG.info("[тест] loupeShowsParts: {} {} {} {} {}; хвора: «{}», здорова: «{}», шкіра хворої: «{}»", mouth, eyes, hooves, udder, skin, sMouth, wMouth, sSkin);
        sick.discard();
        well.discard();
        h.assertTrue(mouth == com.gigongibus.hungrycows.CowInspect.Part.MOUTH && eyes == com.gigongibus.hungrycows.CowInspect.Part.EYES
                && hooves == com.gigongibus.hungrycows.CowInspect.Part.HOOVES && udder == com.gigongibus.hungrycows.CowInspect.Part.UDDER
                && skin == com.gigongibus.hungrycows.CowInspect.Part.SKIN, "частини тіла не ті");
        h.assertTrue(sMouth.contains("Пухирі") && !wMouth.contains("Пухирі"), "лупа не показує пухирі");
        h.succeed();
    }

    // IK (Fij, 28.11): з'їла траву — 1,5 с дивиться на те місце (голова донизу, кут синхронізується гравцям)
    @GameTest(template = "arena", batch = "graze", timeoutTicks = 600)
    public static void cowLowersHeadToGrass(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        for (int x = 5; x <= 9; x++) for (int z = 5; z <= 9; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.GRASS_BLOCK);
        h.setBlock(new BlockPos(7, 2, 9), Blocks.GRASS);
        HungryCow c = TestWorld.cow(h, new BlockPos(7, 2, 6));
        c.setAge(0);
        c.hunger = 60;
        float[] best = { -90 };
        boolean[] grazed = { false };
        h.onEachTick(() -> {
            if (c.grazing()) { grazed[0] = true; best[0] = Math.max(best[0], c.getXRot()); }
        });
        h.succeedWhen(() -> {
            h.assertTrue(grazed[0] && best[0] > 25, "голова не опустилась до трави: їла " + grazed[0] + ", кут " + best[0]);
            LOG.info("[тест] cowLowersHeadToGrass: голова донизу на {}°", best[0]);
            c.discard();
            for (int x = 5; x <= 9; x++) for (int z = 5; z <= 9; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
        });
    }

    /** Fij (28.11): вода на блок нижче берега чи трава за парканом — на коліна; вода врівень і звичайна трава — лише нахил */
    @GameTest(template = "arena", batch = "graze", timeoutTicks = 60)
    public static void kneelsToLowWater(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow c = TestWorld.cow(h, new BlockPos(7, 2, 7));
        c.goalSelector.removeAllGoals(g -> true);
        Vec3 p = c.position();
        BlockPos fence = new BlockPos(7, 2, 8), grass = new BlockPos(7, 1, 9);
        String[] res = new String[4];
        h.runAtTickTime(5, () -> { c.reachDown(new Vec3(p.x + 1.5, p.y - 1.11, p.z), 20); });          // вода на блок нижче берега
        h.runAtTickTime(7, () -> res[0] = kneelState(c));
        h.runAtTickTime(30, () -> { c.reachDown(new Vec3(p.x + 1.5, p.y - 0.11, p.z), 2); });         // вода врівень
        h.runAtTickTime(31, () -> res[1] = kneelState(c));
        h.runAtTickTime(36, () -> { c.reachDown(new Vec3(p.x + 1.5, p.y, p.z), 2); });                // звичайна трава поруч
        h.runAtTickTime(37, () -> { res[2] = kneelState(c); h.setBlock(fence, Blocks.OAK_FENCE); });
        h.runAtTickTime(42, () -> { c.reachDown(Vec3.atBottomCenterOf(h.absolutePos(grass)).add(0, 1, 0), 2); });   // трава за парканом
        h.runAtTickTime(43, () -> {
            res[3] = kneelState(c);
            LOG.info("[тест] kneelsToLowWater: вода нижче — {}, вода врівень — {}, трава — {}, трава за парканом — {}", res[0], res[1], res[2], res[3]);
            h.setBlock(fence, Blocks.AIR);
            c.discard();
            h.assertTrue("коліна".equals(res[0]) && "нахил".equals(res[1]) && "нахил".equals(res[2]) && "коліна".equals(res[3]),
                    "очікувалось коліна/нахил/нахил/коліна: " + String.join("/", res));
            h.succeed();
        });
    }

    private static String kneelState(HungryCow c) {
        return c.face(HungryCow.FACE_KNEEL) ? "коліна" : c.face(HungryCow.FACE_BOW) ? "нахил" : "нічого";
    }

    /** Fij (28.11): корова центром ваги над порожнечею не висить, а зісковзує й падає; центр над блоком — стоїть */
    @GameTest(template = "arena", batch = "graze", timeoutTicks = 200)
    public static void cowSlidesOffEdge(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        BlockPos a = new BlockPos(4, 2, 7), b = new BlockPos(10, 2, 7);
        h.setBlock(a, Blocks.STONE);
        h.setBlock(b, Blocks.STONE);
        HungryCow hang = TestWorld.cow(h, a.above());
        HungryCow ok = TestWorld.cow(h, b.above());
        for (HungryCow c : new HungryCow[] { hang, ok }) { c.goalSelector.removeAllGoals(g -> true); c.setYRot(0); c.yBodyRot = 0; }
        Vec3 ha = hang.position(), oa = ok.position();
        hang.setPos(ha.x + 0.8, ha.y, ha.z);     // центр 0,3 бл. за краєм блока (рамка ще на ньому)
        ok.setPos(oa.x, oa.y, oa.z - 0.02);      // посередині блока — усі копита на ньому
        // Fij (знімок): центр над блоком, але передні копита за краєм (корова повернута до краю) — теж падає
        BlockPos w = new BlockPos(7, 2, 3);
        h.setBlock(w, Blocks.STONE);
        HungryCow front = TestWorld.cow(h, w.above());
        front.goalSelector.removeAllGoals(g -> true);
        front.setYRot(0); front.yBodyRot = 0; front.yBodyRotO = 0;   // дивиться на +z
        Vec3 fa = front.position();
        front.setPos(fa.x, fa.y, fa.z + 0.2);    // центр ще над блоком (+0,2), передні копита на +0,575 — у повітрі
        double y0 = hang.getY();
        h.runAfterDelay(60, () -> {
            double fell = y0 - hang.getY(), stay = y0 - ok.getY(), frontFell = y0 - front.getY();
            LOG.info("[тест] cowSlidesOffEdge: над краєм упала на {}, над блоком {}, передні копита за краєм {}", fell, stay, frontFell);
            h.assertTrue(frontFell > 0.9, "корова з передніми копитами в повітрі не впала: " + frontFell);
            front.discard();
            h.setBlock(w, Blocks.AIR);
            h.assertTrue(fell > 0.9, "корова над порожнечею не впала: " + fell + String.format(" (на землі %s, поворот %.0f, висить %d, відносно %s, ціль %s, без ШІ %s, повідок %s)",
                    hang.onGround(), hang.yBodyRot, hang.hangTicks, h.relativeVec(hang.position()), hang.getNavigation().isDone(), hang.isNoAi(), hang.isLeashed()));
            h.assertTrue(stay < 0.1, "корова над блоком упала: " + stay);
            hang.discard();
            ok.discard();
            h.setBlock(a, Blocks.AIR);
            h.setBlock(b, Blocks.AIR);
            h.succeed();
        });
    }

    /** Fij (28.11, «м'який поштовх»): морда корови залізла в стіну — корову легенько відштовхує від неї */
    @GameTest(template = "arena", batch = "graze", timeoutTicks = 200)
    public static void noseOutOfWall(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        BlockPos at = new BlockPos(7, 2, 9);
        for (int x = 5; x <= 9; x++) for (int y = 2; y <= 3; y++) h.setBlock(new BlockPos(x, y, 10), Blocks.STONE);
        HungryCow c = TestWorld.cow(h, at);
        c.goalSelector.removeAllGoals(g -> true);
        Vec3 start = h.absoluteVec(new Vec3(7.5, 2, 9.5));
        h.runAfterDelay(5, () -> {
            // повернути мордою до стіни: стіна на відносному z 10 → у світі напрям знаходимо за двома точками
            Vec3 wall = h.absoluteVec(new Vec3(7.5, 2, 10.5));
            float yaw = (float) Math.toDegrees(Math.atan2(-(wall.x - start.x), wall.z - start.z));
            c.setYRot(yaw); c.yBodyRot = yaw; c.yBodyRotO = yaw; c.setYHeadRot(yaw);
            c.setPos(start.x, start.y, start.z);
        });
        h.runAfterDelay(60, () -> {
            Vec3 wall = h.absoluteVec(new Vec3(7.5, 2, 10.5));
            double before = start.distanceTo(wall), after = c.position().distanceTo(wall);
            LOG.info("[тест] noseOutOfWall: від стіни було {}, стало {}", before, after);
            h.assertTrue(after > before + 0.2, "морду не відштовхнуло від стіни: " + before + " → " + after);
            c.discard();
            for (int x = 5; x <= 9; x++) for (int y = 2; y <= 3; y++) h.setBlock(new BlockPos(x, y, 10), Blocks.AIR);
            h.succeed();
        });
    }

    /** Fij (28.11, крок 1 «своєї рамки»): голова й зад — частини тіла; удар у голову ранить корову, гра знаходить частину за номером */
    @GameTest(template = "arena", batch = "graze", timeoutTicks = 100)
    public static void cowHeadPart(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow c = TestWorld.cow(h, new BlockPos(7, 2, 7));
        c.setAge(0);
        c.goalSelector.removeAllGoals(g -> true);
        c.setYRot(0); c.yBodyRot = 0; c.yBodyRotO = 0; c.setYHeadRot(0);   // дивиться на +z світу
        h.runAfterDelay(5, () -> {
            com.gigongibus.hungrycows.CowPart head = c.parts[0], rear = c.parts[1];
            double ahead = head.getZ() - c.getZ(), behind = rear.getZ() - c.getZ();
            boolean found = h.getLevel().getEntityOrPart(head.getId()) == head && h.getLevel().getEntityOrPart(rear.getId()) == rear;
            float hp = c.getHealth();
            head.hurt(h.getLevel().damageSources().generic(), 2);
            LOG.info("[тест] cowHeadPart: голова на {} попереду, зад на {} позаду, знайдено за номером {}, здоров'я {} → {}",
                    ahead, behind, found, hp, c.getHealth());
            h.assertTrue(ahead > 0.5 && behind < -0.3, "частини не там: голова " + ahead + ", зад " + behind);
            h.assertTrue(found, "гра не знаходить частини за номером");
            h.assertTrue(c.getHealth() < hp, "удар у голову не поранив корову");
            c.discard();
            h.succeed();
        });
    }

    /** Fij (28.11, крок 2 «своєї рамки», «як справжня корова»): у проході в 1 блок корова не розвертається (морда/зад у стіні),
     *  у полі — так; не може 10 с — тіло на мить «м'яке», і розвертається */
    @GameTest(template = "arena", batch = "graze", timeoutTicks = 400)
    public static void noTurnInNarrowPassage(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow in = TestWorld.cow(h, new BlockPos(7, 2, 7));
        HungryCow open = TestWorld.cow(h, new BlockPos(7, 2, 12));
        for (HungryCow c : new HungryCow[] { in, open }) {
            c.setAge(0); c.goalSelector.removeAllGoals(g -> true);
            c.genes.set(com.gigongibus.hungrycows.CowGenes.Gene.SIZE, 30);   // велика корова (ген до ×1,15) ширша за прохід в 1 блок —
            c.onGenesChanged();                                              // з'являлась уже в стіні й задихалась
        }
        // прохід уздовж x шириною 1 (стіни на z 6 і z 8), корова посередині на z 7 — стіни вже після того, як корова зменшилась
        for (int x = 2; x <= 12; x++) for (int y = 2; y <= 3; y++) { h.setBlock(new BlockPos(x, y, 6), Blocks.STONE); h.setBlock(new BlockPos(x, y, 8), Blocks.STONE); }
        float[] start = new float[2];
        int[] t = { 0 };
        float[] early = new float[2];
        h.onEachTick(() -> {
            t[0]++;
            if (t[0] < 10) {   // вирівняти вздовж проходу (уздовж осі x у світі) — знайти, куди x у світі
                Vec3 a = h.absoluteVec(new Vec3(7.5, 2, 7.5)), b = h.absoluteVec(new Vec3(8.5, 2, 7.5));
                float along = (float) Math.toDegrees(Math.atan2(-(b.x - a.x), b.z - a.z));
                for (HungryCow c : new HungryCow[] { in, open }) { c.setYRot(along); c.yBodyRot = along; c.yBodyRotO = along; c.setYHeadRot(along); c.bodyYaw = along; }
                start[0] = start[1] = along;
                return;
            }
            for (HungryCow c : new HungryCow[] { in, open }) {   // «хоче» розвернутись: +12° щотіку
                float y = c.yBodyRot + 12;
                c.setYRot(y); c.yBodyRot = y; c.setYHeadRot(y);
            }
            if (t[0] == 70) { early[0] = Math.abs(net.minecraft.util.Mth.wrapDegrees(in.yBodyRot - start[0]));
                              early[1] = in.ghostUntil > in.tickCount ? 1 : 0; }
        });
        h.runAfterDelay(70, () -> {
            float turnedOpen = Math.abs(net.minecraft.util.Mth.wrapDegrees(open.yBodyRot - start[1]));
            LOG.info("[тест] noTurnInNarrowPassage: за 3 с у проході повернулась на {}°, у полі на {}° (крутиться)", early[0], turnedOpen);
            h.assertTrue(early[0] < 45, "у проході 1 блок розвернулась: " + early[0] + "°");
        });
        h.runAfterDelay(300, () -> {
            boolean ghosted = in.ghostUntil > 0 || in.stuckUntil > 0 || in.bodyBlocked < com.gigongibus.hungrycows.CowBody.GHOST_AFTER / 2;   // «м'яке», (рідко) «Застрягла» або й не застрягала
            LOG.info("[тест] noTurnInNarrowPassage: через 15 с «м'яке» тіло було: {}", ghosted);
            h.assertTrue(ghosted, "застрягла назавжди: тіло так і не стало «м'яким»");
            in.discard(); open.discard();
            for (int x = 2; x <= 12; x++) for (int y = 2; y <= 3; y++) { h.setBlock(new BlockPos(x, y, 6), Blocks.AIR); h.setBlock(new BlockPos(x, y, 8), Blocks.AIR); }
            h.succeed();
        });
    }

    /** Fij (28.11): у проході в 1 блок ціль позаду — корова не б'ється об стіни й не крутиться, а йде задом */
    @GameTest(template = "arena", batch = "graze", timeoutTicks = 500)
    public static void backsUpInNarrowPassage(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow c = TestWorld.cow(h, new BlockPos(9, 2, 7));
        c.setAge(0); c.goalSelector.removeAllGoals(g -> true);
        c.genes.set(com.gigongibus.hungrycows.CowGenes.Gene.SIZE, 30);
        c.onGenesChanged();
        for (int x = 2; x <= 12; x++) for (int y = 2; y <= 3; y++) { h.setBlock(new BlockPos(x, y, 6), Blocks.STONE); h.setBlock(new BlockPos(x, y, 8), Blocks.STONE); }
        Vec3 a = h.absoluteVec(new Vec3(7.5, 2, 7.5)), b = h.absoluteVec(new Vec3(8.5, 2, 7.5));
        float along = (float) Math.toDegrees(Math.atan2(-(b.x - a.x), b.z - a.z));   // морда до x 12, ціль — до x 4 (позаду)
        Vec3 goal = h.absoluteVec(new Vec3(4.5, 2, 7.5));
        int[] t = { 0 }, bumps = { 0 }, sent = { 0 };
        float[] maxTurn = { 0 }, headSwings = { 0 }, lastHead = { 0 };
        h.onEachTick(() -> {
            t[0]++;
            if (t[0] < 10) { c.setYRot(along); c.yBodyRot = along; c.yBodyRotO = along; c.setYHeadRot(along); c.bodyYaw = along; lastHead[0] = along; return; }
            if (c.getNavigation().isDone() && c.position().distanceTo(goal) > 1 && sent[0] < 20) { c.getNavigation().moveTo(goal.x, goal.y, goal.z, 1.0); sent[0]++; }
            if (c.horizontalCollision) bumps[0]++;
            maxTurn[0] = Math.max(maxTurn[0], Math.abs(net.minecraft.util.Mth.wrapDegrees(c.yBodyRot - along)));
            headSwings[0] += Math.abs(net.minecraft.util.Mth.wrapDegrees(c.getYHeadRot() - lastHead[0]));
            lastHead[0] = c.getYHeadRot();
            if (c.position().distanceTo(goal) < 1.6) {
                LOG.info("[тест] backsUpInNarrowPassage: дійшла задом за {} тіків, поворот тулуба до {}°, удари об стіни {}, голова крутилась на {}°",
                        t[0], maxTurn[0], bumps[0], headSwings[0]);
                h.assertTrue(maxTurn[0] < 45, "розвернулась у проході: " + maxTurn[0] + "°");
                c.discard();
                for (int x = 2; x <= 12; x++) for (int y = 2; y <= 3; y++) { h.setBlock(new BlockPos(x, y, 6), Blocks.AIR); h.setBlock(new BlockPos(x, y, 8), Blocks.AIR); }
                h.succeed();
            }
        });
        h.runAfterDelay(490, () -> h.fail("не дійшла задом: відстань " + c.position().distanceTo(goal) + ", поворот " + maxTurn[0] + "°, удари " + bumps[0]
                + ", м'яке тіло " + (c.ghostUntil > 0) + ", шляхів " + sent[0] + ", де " + h.relativeVec(c.position()) + ", шлях " + c.getNavigation().getPath()
                + ", задом " + ((com.gigongibus.hungrycows.nav.CowMoveControl) c.getMoveControl()).isReversing()));
    }

    /** Крок 4 (Fij, 28.11): дорога йде просторим місцем, а не тісним тунелем в 1 блок, де довге тіло не розвернеться */
    @GameTest(template = "arena", batch = "body_path", timeoutTicks = 60)
    public static void pathPrefersRoomyWay(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        // стіна поперек z 5..9 (x 1..13), тунель в 1 блок на x 4, широкий прохід 3 бл. на x 9..11
        for (int x = 1; x <= 13; x++) for (int z = 5; z <= 9; z++) for (int y = 2; y <= 3; y++)
            if (x != 4 && (x < 9 || x > 11)) h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
        HungryCow c = TestWorld.cow(h, new BlockPos(4, 2, 2));
        c.setAge(0); c.goalSelector.removeAllGoals(g -> true);
        h.runAfterDelay(5, () -> {
            net.minecraft.world.level.pathfinder.Path p = c.getNavigation().createPath(h.absolutePos(new BlockPos(4, 2, 12)), 0);
            h.assertTrue(p != null, "шляху немає");
            boolean tunnel = false, wide = false;
            for (int i = 0; i < p.getNodeCount(); i++) {
                BlockPos r = h.relativePos(p.getNode(i).asBlockPos());
                BlockPos a = p.getNode(i).asBlockPos();
                BlockPos t = h.absolutePos(new BlockPos(4, 2, 7)), w0 = h.absolutePos(new BlockPos(9, 2, 7)), w1 = h.absolutePos(new BlockPos(11, 2, 7));
                if (a.equals(t)) tunnel = true;
                if (a.getY() == w0.getY() && Math.min(w0.getX(), w1.getX()) <= a.getX() && a.getX() <= Math.max(w0.getX(), w1.getX())
                        && Math.min(w0.getZ(), w1.getZ()) <= a.getZ() && a.getZ() <= Math.max(w0.getZ(), w1.getZ())) wide = true;
            }
            boolean tightInTunnel = CowBodyPathCheck.tight(c, h.absolutePos(new BlockPos(4, 2, 7)));
            LOG.info("[тест] pathPrefersRoomyWay: тунель {}, широкий прохід {}, точок {}, у тунелі «тісно» {}", tunnel, wide, p.getNodeCount(), tightInTunnel);
            h.assertTrue(tightInTunnel, "у тунелі в 1 блок «не тісно»");
            h.assertTrue(wide && !tunnel, "пішла тунелем, а не просторим проходом");
            c.discard();
            for (int x = 1; x <= 13; x++) for (int z = 5; z <= 9; z++) for (int y = 2; y <= 3; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
            h.succeed();
        });
    }

    /** Fij: у тісний глухий кут, де нічого немає, корова майже не йде (шанс 10%); є трава — іде */
    @GameTest(template = "arena", batch = "body_path", timeoutTicks = 60)
    public static void avoidsEmptyDeadEnd(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        // глухий кут: коридор в 1 блок x 7, z 6..10 (стіни x 6 і 8, торець z 11)
        for (int z = 6; z <= 11; z++) for (int y = 2; y <= 3; y++) {
            h.setBlock(new BlockPos(6, y, z), Blocks.STONE); h.setBlock(new BlockPos(8, y, z), Blocks.STONE);
            if (z == 11) h.setBlock(new BlockPos(7, y, z), Blocks.STONE);
        }
        java.util.List<HungryCow> cows = new java.util.ArrayList<>();
        for (int i = 0; i < 20; i++) {
            HungryCow c = TestWorld.cow(h, new BlockPos(3 + i % 3, 2, 2 + i / 7));
            c.goalSelector.removeAllGoals(g -> true); c.setNoAi(false);
            cows.add(c);
        }
        h.runAfterDelay(5, () -> {
            BlockPos end = h.absolutePos(new BlockPos(7, 2, 10));
            int empty = 0;
            for (HungryCow c : cows) if (c.getNavigation().createPath(end, 0) != null) empty++;
            h.setBlock(new BlockPos(7, 1, 10), Blocks.GRASS_BLOCK);
            int grass = 0;
            for (HungryCow c : cows) {
                ((com.gigongibus.hungrycows.nav.CowNavigation) c.getNavigation()).forgetDeadEnds();
                if (c.getNavigation().createPath(end, 0) != null) grass++;
            }
            LOG.info("[тест] avoidsEmptyDeadEnd: у порожній глухий кут пішли б {} з 20, з травою {} з 20", empty, grass);
            h.assertTrue(empty <= 7, "у порожній глухий кут ідуть " + empty + " з 20");
            h.assertTrue(grass >= 18, "до трави в глухому куті не йдуть: " + grass + " з 20");
            for (HungryCow c : cows) c.discard();
            for (int z = 6; z <= 11; z++) for (int y = 2; y <= 3; y++) for (int x = 6; x <= 8; x++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
            h.setBlock(new BlockPos(7, 1, 10), Blocks.STONE);
            h.succeed();
        });
    }

    static final class CowBodyPathCheck {
        static boolean tight(HungryCow c, BlockPos at) {
            return !com.gigongibus.hungrycows.CowBody.roomToTurn(c.level(), c, at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        }
    }

    /** Fij (28.11): у лабіринті з проходами в 1 блок корова (не бик) не застрягає на поворотах — згинається */
    @GameTest(template = "arena", batch = "body_path", timeoutTicks = 900)
    public static void bendsThroughMazeCorners(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        // усе камінь, вирізаний коридор в 1 блок: (2,z2)→(10,2)→(10,6)→(4,6)→(4,10)→(11,10) — 4 повороти по 90°
        for (int x = 1; x <= 13; x++) for (int z = 1; z <= 13; z++) for (int y = 2; y <= 3; y++) h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
        int[][] pts = { { 2, 2 }, { 10, 2 }, { 10, 6 }, { 4, 6 }, { 4, 10 }, { 11, 10 } };
        for (int i = 0; i + 1 < pts.length; i++) {
            int x0 = Math.min(pts[i][0], pts[i + 1][0]), x1 = Math.max(pts[i][0], pts[i + 1][0]);
            int z0 = Math.min(pts[i][1], pts[i + 1][1]), z1 = Math.max(pts[i][1], pts[i + 1][1]);
            for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) for (int y = 2; y <= 3; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
        }
        HungryCow c = TestWorld.cow(h, new BlockPos(2, 2, 2));
        c.setAge(0); c.goalSelector.removeAllGoals(g -> true);
        c.genes.set(com.gigongibus.hungrycows.CowGenes.Gene.SIZE, 30);
        c.onGenesChanged();
        Vec3 goal = h.absoluteVec(new Vec3(11.5, 2, 10.5));
        int[] t = { 0 }, sent = { 0 }, bends = { 0 }, ghost = { 0 };
        StringBuilder trace = new StringBuilder();
        h.onEachTick(() -> {
            t[0]++;
            if (t[0] < 5) return;
            if (c.getNavigation().isDone() && c.position().distanceTo(goal) > 1.6 && sent[0] < 40) { c.getNavigation().moveTo(goal.x, goal.y, goal.z, 1.0); sent[0]++; }
            if (Math.abs(c.bend()) > 20) bends[0]++;
            if (c.ghostUntil > c.tickCount || c.stuckUntil > c.tickCount) ghost[0]++;
            if (t[0] % 20 == 0 && trace.length() < 3000) trace.append(String.format(" [%d %s тулуб %.0f зад %.0f задом %s ціль %.1f,%.1f заблок %d]", t[0],
                    h.relativeVec(c.position()), c.yBodyRot, c.rearYaw, ((com.gigongibus.hungrycows.nav.CowMoveControl) c.getMoveControl()).isReversing(),
                    c.getMoveControl().getWantedX() - c.getX(), c.getMoveControl().getWantedZ() - c.getZ(), c.bodyBlocked));
            if (c.position().distanceTo(goal) < 1.6) {
                LOG.info("[тест] bendsThroughMazeCorners: пройшла лабіринт за {} тіків, зігнута {} тіків, «м'яка»/застрягла {} тіків, шляхів {}",
                        t[0], bends[0], ghost[0], sent[0]);
                h.assertTrue(ghost[0] == 0, "на поворотах тіло ставало «м'яким»/застрягало: " + ghost[0] + " тіків");
                c.discard();
                for (int x = 1; x <= 13; x++) for (int z = 1; z <= 13; z++) for (int y = 2; y <= 3; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                h.succeed();
            }
        });
        h.runAfterDelay(890, () -> {
            String where = String.valueOf(h.relativeVec(c.position()));
            for (int x = 1; x <= 13; x++) for (int z = 1; z <= 13; z++) for (int y = 2; y <= 3; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
            c.discard();
            h.fail("не пройшла лабіринт: де " + where + ", зігнута " + bends[0] + ", «м'яка» " + ghost[0] + ", шляхів " + sent[0] + trace);
        });
    }

    /** Замір (Fij, 28.11: «різкий поворот у середину й назад між стінами»): корова з цілями йде проходом туди й назад */
    @GameTest(template = "arena", batch = "body_trace", timeoutTicks = 1300)
    public static void corridorTurnTrace(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow c = TestWorld.cow(h, new BlockPos(3, 2, 7));
        c.setAge(0);
        c.genes.set(com.gigongibus.hungrycows.CowGenes.Gene.SIZE, 30);
        c.onGenesChanged();
        for (int x = 1; x <= 13; x++) for (int y = 2; y <= 3; y++) { h.setBlock(new BlockPos(x, y, 6), Blocks.STONE); h.setBlock(new BlockPos(x, y, 8), Blocks.STONE); }
        Vec3 far = h.absoluteVec(new Vec3(12.5, 2, 7.5)), near = h.absoluteVec(new Vec3(2.5, 2, 7.5));
        int[] t = { 0 }, leg = { 0 };
        float[] last = { Float.NaN, 0 };
        StringBuilder sb = new StringBuilder();
        float[] sum = { 0, 0 };
        float along = (float) Math.toDegrees(Math.atan2(-(far.x - near.x), far.z - near.z));
        h.onEachTick(() -> {
            t[0]++;
            if (t[0] < 5) { c.setYRot(along); c.yBodyRot = along; c.yBodyRotO = along; c.setYHeadRot(along); c.bodyYaw = along; return; }
            Vec3 goal = leg[0] % 2 == 0 ? far : near;
            if (c.position().distanceTo(goal) < 1.7) leg[0]++;
            if (c.getNavigation().isDone()) c.getNavigation().moveTo(goal.x, goal.y, goal.z, 1.0);
            float b = c.yBodyRot, hd = c.getYHeadRot();
            if (!Float.isNaN(last[0])) { sum[0] += Math.abs(net.minecraft.util.Mth.wrapDegrees(b - last[0])); sum[1] += Math.abs(net.minecraft.util.Mth.wrapDegrees(hd - last[1])); }
            if (!Float.isNaN(last[0]) && (Math.abs(net.minecraft.util.Mth.wrapDegrees(b - last[0])) > 4 || (t[0] > 690 && t[0] < 720)))
                if (sb.length() < 1500) sb.append(String.format(" [%d %.0f→%.0f yRot %.0f гол %.0f задом %s можна %s ціль %.2f від %.2f, %s]", t[0], last[0], b, c.getYRot(), c.getYHeadRot(), ((com.gigongibus.hungrycows.nav.CowMoveControl) c.getMoveControl()).isReversing(),
                        com.gigongibus.hungrycows.CowBody.canTurn(c, c.getYRot(), c.getYRot() + 180), c.getMoveControl().getWantedX(), c.getX(),
                        c.goalSelector.getRunningGoals().map(g -> g.getGoal().getClass().getSimpleName()).findFirst().orElse("-")));
            last[0] = b; last[1] = hd;
        });
        h.runAfterDelay(1200, () -> {
            LOG.info("[тест] corridorTurnTrace: ходок {}, поворот тулуба {}°, голови {}°; стрибки тулуба:{}", leg[0], sum[0], sum[1], sb);
            c.discard();
            for (int x = 1; x <= 13; x++) for (int y = 2; y <= 3; y++) { h.setBlock(new BlockPos(x, y, 6), Blocks.AIR); h.setBlock(new BlockPos(x, y, 8), Blocks.AIR); }
            h.succeed();
        });
    }

    /** Fij (28.11): корова залазить на блок — передні копита на блоці, задні над землею на блок нижче — не падає;
     *  над обривом у 2 блоки (задні в повітрі) — зісковзує, як було */
    @GameTest(template = "arena", batch = "graze", timeoutTicks = 100)
    public static void climbingStepNoSlide(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        // сходинка: блок 1 бл. заввишки (корова на ньому, задом до краю); обрив: стовпчик 2 бл.
        BlockPos s1 = new BlockPos(4, 2, 7), s2 = new BlockPos(10, 2, 7);
        for (int z = 7; z <= 11; z++) { h.setBlock(new BlockPos(4, 2, z), Blocks.STONE); h.setBlock(new BlockPos(10, 2, z), Blocks.STONE); h.setBlock(new BlockPos(10, 3, z), Blocks.STONE); }
        HungryCow step = TestWorld.cow(h, s1.above()), cliff = TestWorld.cow(h, s2.above(2));
        for (HungryCow c : new HungryCow[] { step, cliff }) { c.goalSelector.removeAllGoals(g -> true); c.setYRot(0); c.yBodyRot = 0; c.yBodyRotO = 0; c.bodyYaw = 0; }
        // дивиться на +z (на блок), центр 0,3 бл. від краю: передні копита на блоці, задні (−0,74) над нижчим
        Vec3 a = step.position(), b = cliff.position();
        step.setPos(a.x, a.y, a.z - 0.2);
        cliff.setPos(b.x, b.y, b.z - 0.2);
        double y1 = step.getY(), y2 = cliff.getY();
        h.runAfterDelay(60, () -> {
            double fell1 = y1 - step.getY(), fell2 = y2 - cliff.getY();
            LOG.info("[тест] climbingStepNoSlide: на сходинці впала на {}, над обривом 2 бл. — на {}", fell1, fell2);
            h.assertTrue(fell1 < 0.1, "корова на сходинці впала: " + fell1);
            h.assertTrue(fell2 > 0.9, "корова над обривом не впала: " + fell2);
            step.discard(); cliff.discard();
            for (int z = 7; z <= 11; z++) { h.setBlock(new BlockPos(4, 2, z), Blocks.AIR); h.setBlock(new BlockPos(10, 2, z), Blocks.AIR); h.setBlock(new BlockPos(10, 3, z), Blocks.AIR); }
            h.succeed();
        });
    }

    /** Fij (29.11: «корови й бики все ще не можуть вибратись із простих ям»): яма на 1 блок, довкола трава, корова голодна */
    @GameTest(template = "arena", batch = "pit", timeoutTicks = 900)
    public static void cowClimbsOutOfPit(GameTestHelper h) {
        climbOutOfPit(h, false, 3);
    }

    @GameTest(template = "arena", batch = "pit_bull", timeoutTicks = 900)
    public static void bullClimbsOutOfPit(GameTestHelper h) {
        climbOutOfPit(h, true, 4);
    }

    static void climbOutOfPit(GameTestHelper h, boolean bull, int size) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        int lo = 7 - size / 2, hi = lo + size - 1;
        for (int x = 1; x <= 13; x++) for (int z = 1; z <= 13; z++) {
            boolean pit = x >= lo && x <= hi && z >= lo && z <= hi;
            h.setBlock(new BlockPos(x, 2, z), pit ? Blocks.AIR : Blocks.GRASS_BLOCK);
        }
        HungryCow c = bull ? HungryCowBullTests.spawnSex(h, true, 1, new BlockPos(7, 2, 7)).get(0) : TestWorld.cow(h, new BlockPos(7, 2, 7));
        c.setAge(0);
        c.hunger = 60;
        c.goalSelector.removeAllGoals(g -> true);   // лише йти до точки за ямою (без мозку й їжі)
        net.minecraft.world.phys.Vec3 goal = h.absoluteVec(new net.minecraft.world.phys.Vec3(7.5, 3, 12.5));
        h.onEachTick(() -> {
            if (h.getTick() % 20 == 0) {
                c.getNavigation().moveTo(goal.x, goal.y, goal.z, 1.0);
                var path = c.getNavigation().getPath();
                if (h.getTick() % 100 == 0) LOG.info("[тест] pit {}: поз {} шлях {} кінець {} досяжний {}", bull ? "бик" : "корова", c.position(),
                        path == null ? -1 : path.getNodeCount(), path == null ? null : path.getEndNode(), path != null && path.canReach());
            }
        });
        TestWorld.Tracer tr = new TestWorld.Tracer(h, c, 40);
        double floor = c.getY();
        h.succeedWhen(() -> {
            h.assertTrue(c.isAlive() && c.getY() > floor + 0.9, (bull ? "бик" : "корова") + " не вибралась з ями | " + tr);
            LOG.info("[тест] climbOutOfPit {}: вибралась за {} с", bull ? "бик" : "корова", h.getTick() / 20.0);
            c.discard();
            for (int x = 1; x <= 13; x++) for (int z = 1; z <= 13; z++) h.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
        });
    }

    /** Гени (Fij, 29.11: «гормони й імунітет у генах»): молозиво — теля, що пило молоко в перші доби, заражається рідше (за геном
     *  годувальниці); «спокій під час хвороби» — хвора з поганим геном набирає кортизолу більше */
    @GameTest(template = "arena", batch = "illness", timeoutTicks = 400)
    public static void colostrumAndSickStress(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow strongMom = TestWorld.cow(h, new BlockPos(3, 2, 3)), weakMom = TestWorld.cow(h, new BlockPos(11, 2, 3));
        strongMom.genes.set(com.gigongibus.hungrycows.CowGenes.Gene.COLOSTRUM_IMMUNITY, 100);
        weakMom.genes.set(com.gigongibus.hungrycows.CowGenes.Gene.COLOSTRUM_IMMUNITY, 0);
        HungryCow calfA = TestWorld.cow(h, new BlockPos(3, 2, 5)), calfB = TestWorld.cow(h, new BlockPos(11, 2, 5)), calfC = TestWorld.cow(h, new BlockPos(7, 2, 5));
        for (HungryCow c : new HungryCow[] { calfA, calfB, calfC }) { c.setAge(-24000); c.aging.newborn(); c.genes.set(com.gigongibus.hungrycows.CowGenes.Gene.IMMUNITY, 50); }
        double before = calfC.infectionFactor();
        calfA.drankColostrum(strongMom);
        calfB.drankColostrum(weakMom);
        double a = calfA.infectionFactor(), b = calfB.infectionFactor(), c = calfC.infectionFactor();
        LOG.info("[тест] молозиво: сильний ген {}, слабкий {}, без молока {} (було {})", String.format("%.2f", a), String.format("%.2f", b), String.format("%.2f", c), String.format("%.2f", before));
        h.assertTrue(a < b && b < c, "молозиво не захищає: " + a + " / " + b + " / " + c);
        // хвороба й кортизол
        HungryCow calm = TestWorld.cow(h, new BlockPos(5, 2, 10)), nervy = TestWorld.cow(h, new BlockPos(9, 2, 10));
        calm.genes.set(com.gigongibus.hungrycows.CowGenes.Gene.SICK_STRESS_RESIST, 100);
        nervy.genes.set(com.gigongibus.hungrycows.CowGenes.Gene.SICK_STRESS_RESIST, 0);
        calm.infection.startIll(CowInfection.Kind.FMD);
        nervy.infection.startIll(CowInfection.Kind.FMD);
        double[] start = { calm.chem.feelStress(), nervy.chem.feelStress() };
        h.runAfterDelay(300, () -> {
            double dc = calm.chem.feelStress() - start[0], dn = nervy.chem.feelStress() - start[1];
            LOG.info("[тест] хвора: кортизол спокійна +{}, нервова +{}", String.format("%.1f", dc), String.format("%.1f", dn));
            h.assertTrue(dn > dc + 1, "ген спокою під час хвороби не діє: " + dc + " / " + dn);
            for (HungryCow x : new HungryCow[] { strongMom, weakMom, calfA, calfB, calfC, calm, nervy }) x.discard();
            h.succeed();
        });
    }
}
