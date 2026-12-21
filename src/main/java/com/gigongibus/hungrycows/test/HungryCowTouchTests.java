package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModEntities;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

/**
 * Дотик (CowTouch, GroomGoal). Ігрова логіка не змінюється: тест «гладить» корову так само, як гравець (присів + ПКМ порожньою рукою).
 */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowTouchTests {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();

    private static HungryCow cow(GameTestHelper h, BlockPos at) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow c = TestWorld.cow(h, at);
        c.setAge(0);
        return c;
    }

    // Гравець, що присів, з порожньою рукою, стоїть з боку side (0 — перед мордою, 180 — позаду)
    private static FakePlayer player(GameTestHelper h, HungryCow c, float side) {
        FakePlayer p = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "touch_test"));
        double rad = Math.toRadians(c.yBodyRot + side);
        p.moveTo(c.getX() - Math.sin(rad) * 1.5, c.getY(), c.getZ() + Math.cos(rad) * 1.5, 0, 0);
        p.setShiftKeyDown(true);
        return p;
    }

    private static void freeze(HungryCow c) {
        c.goalSelector.removeAllGoals(g -> true);   // лише для тесту: корова стоїть і не крутиться
        c.setYRot(0);
        c.yBodyRot = 0;
        c.setYHeadRot(0);
    }

    // 1. Гладять спереду (друг): окситоцин і довіра ростуть; ззаду — лякається; чужого не підпускає
    @GameTest(template = "arena", batch = "touch", timeoutTicks = 100)
    public static void pettingFrontBackStranger(GameTestHelper h) {
        HungryCow a = cow(h, new BlockPos(3, 2, 3)), b = cow(h, new BlockPos(7, 2, 7)), s = cow(h, new BlockPos(11, 2, 11));
        for (HungryCow c : new HungryCow[]{ a, b, s }) freeze(c);
        FakePlayer front = player(h, a, 0), back = player(h, b, 180), stranger = player(h, s, 0);
        a.addTrust(front, 60, "тест", false);
        b.addTrust(back, 30, "тест", false);
        double oxy0 = a.chem.oxytocinLevel();
        int trust0 = a.trustOf(front);
        a.fear = 0; b.fear = 0; s.fear = 0;
        a.mobInteract(front, InteractionHand.MAIN_HAND);
        b.mobInteract(back, InteractionHand.MAIN_HAND);
        s.mobInteract(stranger, InteractionHand.MAIN_HAND);
        LOG.info("[тест] pettingFrontBackStranger: спереду окситоцин {} -> {}, довіра {} -> {}; ззаду страх {}; чужий страх {}, довіра {}",
                Math.round(oxy0), Math.round(a.chem.oxytocinLevel()), trust0, a.trustOf(front), b.fear, s.fear, s.trustOf(stranger));
        boolean ok1 = a.chem.oxytocinLevel() > oxy0 && a.trustOf(front) > trust0;
        boolean ok2 = b.fear >= 20, ok3 = s.fear > 0 && s.trustOf(stranger) == 0;
        a.discard(); b.discard(); s.discard();
        h.assertTrue(ok1, "погладили спереду — ні окситоцину, ні довіри");
        h.assertTrue(ok2, "торкнулись ззаду — не злякалась");
        h.assertTrue(ok3, "чужого підпустила");
        h.succeed();
    }

    // Колесо дій (Fij, 09.12): шия другові — найприємніше (мружиться); ніс чужому... (друг 20 — ще не друг) — лякається;
    // огляд пише в чат і в книгу з пером («День N — ім'я», далі рядки)
    @GameTest(template = "arena", batch = "touch", timeoutTicks = 100)
    public static void wheelPetAndExamine(GameTestHelper h) {
        HungryCow a = cow(h, new BlockPos(3, 2, 3)), b = cow(h, new BlockPos(9, 2, 9));
        freeze(a); freeze(b);
        FakePlayer pa = player(h, a, 0), pb = player(h, b, 0);
        a.addTrust(pa, 60, "тест", false);
        b.addTrust(pb, 20, "тест", false);
        a.fear = 0; b.fear = 0;
        double oxy0 = a.chem.oxytocinLevel();
        a.touch.petSpot(pa, com.gigongibus.hungrycows.CowWheel.Spot.NECK);
        b.touch.petSpot(pb, com.gigongibus.hungrycows.CowWheel.Spot.NOSE);
        boolean enjoy = a.enjoyUntil > a.tickCount;
        net.minecraft.world.item.ItemStack book = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WRITABLE_BOOK);
        pa.getInventory().add(book);
        com.gigongibus.hungrycows.CowWheel.examine(a, pa, com.gigongibus.hungrycows.CowWheel.Look.TEETH);
        com.gigongibus.hungrycows.CowWheel.examine(a, pa, com.gigongibus.hungrycows.CowWheel.Look.EYES);
        for (net.minecraft.world.item.ItemStack st : pa.getInventory().items) if (st.is(net.minecraft.world.item.Items.WRITABLE_BOOK)) book = st;   // add() кладе копію
        var pages = book.getOrCreateTag().getList("pages", 8);
        String page = pages.isEmpty() ? "" : pages.getString(0);
        LOG.info("[тест] wheelPetAndExamine: шия окситоцин {} -> {}, мружиться {}; ніс не другу страх {}; книга: {}",
                Math.round(oxy0), Math.round(a.chem.oxytocinLevel()), enjoy, b.fear, page.replace("\n", " | "));
        boolean ok1 = a.chem.oxytocinLevel() > oxy0 + 5 && enjoy, ok2 = b.fear >= 10;
        boolean ok3 = pages.size() == 1 && page.startsWith("День") && page.contains("Зуби:") && page.contains("\n\nОчі:");
        a.discard(); b.discard();
        h.assertTrue(ok1, "шию погладили — не приємно");
        h.assertTrue(ok2, "ніс не другу — не злякалась");
        h.assertTrue(ok3, "у книзі не той запис: " + page);
        h.succeed();
    }

    // Доїння — це час (Fij, 21.12): сідає 2,5 с (молоко ще не тече), доїть по 2 за півсекунди (відро наповнюється частинами),
    // корова стоїть; одне відро (25) — ~6,5 с доїння; потім встає. Друге доїння — «досить» посередині: подоєне лишається.
    @GameTest(template = "arena", batch = "touch", timeoutTicks = 600)
    public static void milkingTakesTime(GameTestHelper h) {
        HungryCow a = cow(h, new BlockPos(7, 2, 7));
        freeze(a);
        FakePlayer p = player(h, a, 90);
        a.addTrust(p, 60, "тест", false);
        a.milk.startLactation(true);
        int milk0 = a.milk.amount();
        p.getInventory().clearContent();
        p.getInventory().setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BUCKET, 3));
        boolean started = com.gigongibus.hungrycows.CowMilking.start(a, p, 25);
        net.minecraft.world.phys.Vec3 spot = com.gigongibus.hungrycows.CowMilking.spotOf(p);
        if (spot != null) p.setPos(spot.x, spot.y, spot.z);
        boolean immobile = a.isImmobile();
        int[] at = new int[6];
        h.runAfterDelay(40, () -> { at[0] = a.milk.amount(); p.setPos(spot.x, spot.y, spot.z); });                     // ще сідає
        h.runAfterDelay(90, () -> at[1] = a.milk.amount());                      // доїть ~2 с
        h.runAfterDelay(50 + 13 * 10 + 5, () -> at[2] = a.milk.amount());        // відро подоєне
        h.runAfterDelay(50 + 13 * 10 + 70, () -> {                               // встав
            at[3] = com.gigongibus.hungrycows.CowMilking.busy(p) ? 1 : 0;
            at[4] = a.isImmobile() ? 1 : 0;
            // друге: почав і «досить» через 3 с доїння
            com.gigongibus.hungrycows.CowMilking.start(a, p, 25);
            net.minecraft.world.phys.Vec3 s2 = com.gigongibus.hungrycows.CowMilking.spotOf(p);
            if (s2 != null) p.setPos(s2.x, s2.y, s2.z);
        });
        int base2 = 50 + 13 * 10 + 70;
        h.runAfterDelay(base2 + 50 + 30, () -> { at[5] = a.milk.amount(); com.gigongibus.hungrycows.CowMilking.cancel(p); });
        h.runAfterDelay(base2 + 50 + 30 + 80, () -> {
            int after = a.milk.amount();
            boolean stillBusy = com.gigongibus.hungrycows.CowMilking.busy(p);
            int buckets = 0, fillSum = 0;
            for (var st : p.getInventory().items) if (st.is(com.gigongibus.hungrycows.ModItems.QUALITY_MILK_BUCKET.get())) { buckets += st.getCount(); fillSum += com.gigongibus.hungrycows.CowWheel.fill(st); }
            LOG.info("[тест] milkingTakesTime: почав {}, стоїть {}, молоко {} -> сідає {} -> 2 с доїння {} -> відро {}; встав (доїть ще {}, стоїть {}); друге: 3 с {} -> «досить» {} (доїть {}); відер молока {}, налито {}%",
                    started, immobile, milk0, at[0], at[1], at[2], at[3], at[4], at[5], after, stillBusy, buckets, fillSum);
            a.discard();
            h.assertTrue(started && immobile, "не почала доїти або корова не стоїть");
            h.assertTrue(at[0] == milk0, "молоко потекло, поки гравець ще сідає");
            h.assertTrue(at[1] < milk0 && at[1] > milk0 - 25, "за 2 с доїння не потроху: " + milk0 + " -> " + at[1]);
            h.assertTrue(milk0 - at[2] == 25, "одне відро — не 25: " + (milk0 - at[2]));
            h.assertTrue(at[3] == 0 && at[4] == 0, "не встав або корова досі стоїть");
            h.assertTrue(at[5] < at[2], "друге доїння не почалось: " + at[2] + " -> " + at[5]);
            h.assertTrue(after >= at[5] - 2, "«досить» не зупинило доїння: " + at[5] + " -> " + after);
            h.assertTrue(!stillBusy && after > at[2] - 25, "після «досить» доїння не скінчилось: " + at[2] + " -> " + after);
            h.succeed();
        });
    }

    // Колесо: догляд і годування (Fij, 09.12): подоїти 50% у порожнє відро → відро налите частково; ще 100% — доливає;
    // вода з відра — половина спраги знято, відро лишилось на 50%; пшениця — по одній
    @GameTest(template = "arena", batch = "touch", timeoutTicks = 100)
    public static void wheelMilkAndFeed(GameTestHelper h) {
        HungryCow a = cow(h, new BlockPos(5, 2, 5));
        freeze(a);
        FakePlayer p = player(h, a, 90);
        a.addTrust(p, 60, "тест", false);
        a.milk.startLactation(true);
        int milk0 = a.milk.amount();
        var W = com.gigongibus.hungrycows.CowWheel.class;
        p.getInventory().clearContent();
        p.getInventory().setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BUCKET, 3));
        com.gigongibus.hungrycows.CowWheel.choose(p, a.getId(), com.gigongibus.hungrycows.CowWheel.Mode.CARE, 0, -1, 50);
        int milk1 = a.milk.amount();
        net.minecraft.world.item.ItemStack mb = net.minecraft.world.item.ItemStack.EMPTY;
        for (var st : p.getInventory().items) if (st.is(com.gigongibus.hungrycows.ModItems.QUALITY_MILK_BUCKET.get())) mb = st;
        int fill1 = mb.isEmpty() ? -1 : com.gigongibus.hungrycows.CowWheel.fill(mb);
        // вода й пшениця
        p.getInventory().setItem(5, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WATER_BUCKET));
        p.getInventory().setItem(6, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHEAT, 5));
        a.thirst = 80; a.hunger = 50;
        com.gigongibus.hungrycows.CowWheel.choose(p, a.getId(), com.gigongibus.hungrycows.CowWheel.Mode.FEED, 0, 5, 50);
        int thirst1 = a.thirst, waterFill = com.gigongibus.hungrycows.CowWheel.fill(p.getInventory().getItem(5));
        com.gigongibus.hungrycows.CowWheel.choose(p, a.getId(), com.gigongibus.hungrycows.CowWheel.Mode.FEED, 0, 6, 100);
        int wheat = p.getInventory().getItem(6).getCount(), hunger1 = a.hunger;
        LOG.info("[тест] wheelMilkAndFeed: молоко {} -> {}, відро налито {}%; спрага 80 -> {}, у відрі води {}%; пшениці 5 -> {}, голод 50 -> {}",
                milk0, milk1, fill1, thirst1, waterFill, wheat, hunger1);
        a.discard();
        h.assertTrue(milk1 > 0 && milk1 < milk0 && Math.abs((milk0 - milk1) - milk0 / 2) <= 1, "подоїла не половину: " + milk0 + " -> " + milk1);
        h.assertTrue(fill1 > 0 && fill1 <= 100, "відро молока не з'явилось");
        h.assertTrue(thirst1 == 30 && waterFill == 50, "напоїла не половиною відра: спрага " + thirst1 + ", у відрі " + waterFill);
        h.assertTrue(wheat == 4 && hunger1 < 50, "пшениця не по одній: " + wheat);
        h.succeed();
    }

    // Колесо: годування показує всю їжу з інвентаря (Fij: «взяв яблуко й моркву — видно лише яблуко»)
    @GameTest(template = "arena", batch = "touch", timeoutTicks = 40)
    public static void wheelShowsAllFood(GameTestHelper h) {
        HungryCow a = cow(h, new BlockPos(5, 2, 5));
        FakePlayer p = player(h, a, 90);
        p.getInventory().clearContent();
        net.minecraft.world.item.Item[] items = { net.minecraft.world.item.Items.APPLE, net.minecraft.world.item.Items.CARROT,
                net.minecraft.world.item.Items.WHEAT, net.minecraft.world.item.Items.MELON_SLICE, net.minecraft.world.item.Items.BEETROOT };
        for (int i = 0; i < items.length; i++) p.getInventory().setItem(i * 3, new net.minecraft.world.item.ItemStack(items[i], 4));
        var opts = com.gigongibus.hungrycows.CowWheel.feedOptions(p, a);
        StringBuilder sb = new StringBuilder();
        for (var o : opts) sb.append(o.stack().getItem()).append(' ');
        LOG.info("[тест] wheelShowsAllFood: {}", sb);
        a.discard();
        h.assertTrue(opts.size() == items.length, "показано не все: " + sb);
        h.succeed();
    }

    // 2. Мати й теля поруч, спокійні — вилизують одна одну (дружба росте)
    // 5 хв: вилизування тепер рідше (25% раз на 15 с, Fij: «надто часто») — за 2 хв інколи жодного разу
    @GameTest(template = "arena", batch = "touch", timeoutTicks = 6000)
    public static void motherAndCalfGroom(GameTestHelper h) {
        HungryCow mother = cow(h, new BlockPos(6, 2, 7));
        HungryCow calf = TestWorld.cow(h, new BlockPos(8, 2, 7));
        calf.setAge(-24000);
        calf.family.setupNewborn(mother, null);
        boolean[] cleared = { false };
        Runnable clear = () -> { cleared[0] = true; mother.discard(); calf.discard(); };
        h.onEachTick(() -> { mother.hunger = 0; calf.hunger = 0; mother.fear = 0; calf.fear = 0; });
        h.runAfterDelay(5999, clear);
        h.succeedWhen(() -> {
            h.assertTrue(!cleared[0], "за 5 хв не вилизали одна одну");
            h.assertTrue(mother.touch.bond(calf) > 0 && calf.touch.bond(mother) > 0, "ще не вилизували");
            LOG.info("[тест] motherAndCalfGroom: вилизали на {} с, дружба {} / {}", h.getTick() / 20.0,
                    Math.round(mother.touch.bond(calf)), Math.round(calf.touch.bond(mother)));
            clear.run();
        });
    }

    // 3. Вкололась ягідним кущем — місце стає поганим (обходитиме)
    @GameTest(template = "platform", batch = "touch", timeoutTicks = 40)
    public static void thornsMakeBadPlace(GameTestHelper h) {
        HungryCow c = cow(h, new BlockPos(4, 2, 4));
        freeze(c);
        double before = c.memory.placeValue(c.blockPosition());
        c.hurt(c.damageSources().sweetBerryBush(), 1.0F);
        double after = c.memory.placeValue(c.blockPosition());
        LOG.info("[тест] thornsMakeBadPlace: місце {} -> {}", before, after);
        c.discard();
        h.assertTrue(after < before, "колючки не зробили місце поганим");
        h.succeed();
    }
}
