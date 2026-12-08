package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.HungryCowsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

/** Корова падає тілом (ragdoll, Fij 29.11) */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowRagdollTests {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String ARENA = "arena";

    /** Удар у бік — лягає (тулуб нахилився понад 45°), жодна точка не в блоці, потім встає й іде далі */
    @GameTest(template = ARENA, batch = "ragdoll", timeoutTicks = 400)
    public static void knockedDownGetsUp(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow cow = TestWorld.cow(h, new BlockPos(7, 2, 7));
        cow.setAge(0);
        Vec3 start = cow.position();
        double[] maxTilt = { 0 };
        boolean[] inside = { false }, wasDown = { false };
        int[] downTicks = { 0 };
        double[] minH = { 9 };
        Vec3[] lastDown = { null };
        h.runAfterDelay(20, () -> cow.knockDown(new Vec3(0.45, 0.15, 0), 40));
        h.onEachTick(() -> {
            if (cow.ragdoll != null && cow.ragdollPhase == 1) {
                wasDown[0] = true;
                downTicks[0]++;
                Vec3 u = cow.ragdoll.frame().U();
                maxTilt[0] = Math.max(maxTilt[0], Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, u.y)))));
                minH[0] = Math.min(minH[0], cow.ragdoll.center().y - start.y);
                lastDown[0] = cow.ragdoll.center();
                if (cow.ragdoll.anyInsideBlocks(h.getLevel())) {
                    if (!inside[0]) LOG.info("[тест] в блоці: {}", cow.ragdoll.debugInside(h.getLevel()));
                    inside[0] = true;
                }
            }
        });
        h.succeedWhen(() -> {
            h.assertTrue(wasDown[0], "корова не впала");
            h.assertTrue(cow.ragdollPhase == 0, "ще лежить / встає");
            LOG.info("[тест] ragdoll: нахил {}°, висота {}, лежала {} тіків, відлетіла {} бл., в блоці {}", Math.round(maxTilt[0]), String.format("%.2f", minH[0]), downTicks[0],
                    String.format("%.2f", new Vec3(lastDown[0].x - start.x, 0, lastDown[0].z - start.z).length()), inside[0]);
            h.assertTrue(cow.isAlive(), "корова загинула: " + (cow.getLastDamageSource() == null ? "?" : cow.getLastDamageSource().getMsgId()));
            // лягла: середина тулуба опустилась нижче 0,6 бл. (стоячи ~1,3) — на живіт чи на бік
            h.assertTrue(minH[0] < 0.6, "тулуб не ліг (висота " + minH[0] + ", нахил " + Math.round(maxTilt[0]) + "°)");
            h.assertTrue(!inside[0], "частина тіла пройшла крізь блок");
            h.assertTrue(cow.level().noCollision(cow), "встала в блоці");
            double flew = new Vec3(lastDown[0].x - start.x, 0, lastDown[0].z - start.z).length();
            h.assertTrue(flew < 4, "відлетіла задалеко: " + flew);
            cow.discard();
        });
    }

    /** Загинула — звичайна смерть гри (Fij 08.12: без падіння тілом), зникає як завжди */
    @GameTest(template = ARENA, batch = "ragdoll", timeoutTicks = 200)
    public static void deathCollapses(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow cow = TestWorld.cow(h, new BlockPos(7, 2, 7));
        cow.setAge(0);
        int[] removedAt = { -1 };
        int[] t = { 0 };
        boolean[] down = { false };
        h.runAfterDelay(10, () -> cow.hurt(cow.damageSources().generic(), 1000));
        h.onEachTick(() -> {
            t[0]++;
            if (cow.ragdollPhase == 1) down[0] = true;
            if (cow.isRemoved() && removedAt[0] < 0) removedAt[0] = t[0];
        });
        h.succeedWhen(() -> {
            h.assertTrue(removedAt[0] > 0, "ще не зникла");
            LOG.info("[тест] ragdoll смерть: лежала тілом {}, зникла на {} тіку", down[0], removedAt[0]);
            h.assertTrue(!down[0], "мертва впала тілом");
        });
    }

    /** Упала з висоти 5 бл. — приземляється на ноги (Fij 08.12: без падіння тілом) */
    @GameTest(template = ARENA, batch = "ragdoll", timeoutTicks = 400)
    public static void fallLandsAsBody(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow cow = TestWorld.cow(h, new BlockPos(7, 7, 7));
        cow.setAge(0);
        boolean[] down = { false };
        h.onEachTick(() -> { if (cow.ragdollPhase != 0) down[0] = true; });
        h.succeedWhen(() -> {
            h.assertTrue(cow.onGround(), "ще не приземлилась");
            h.assertTrue(!down[0], "після падіння впала тілом");
            h.assertTrue(cow.ragdollPhase == 0, "лежить: фаза " + cow.ragdollPhase + " на землі " + cow.onGround() + (cow.ragdoll != null ? " тіків " + cow.ragdoll.ticks + " " + cow.ragdoll.debugSpeeds() + " вода " + cow.ragdoll.inWater : "") + " y " + (cow.getY() - h.absoluteVec(Vec3.ZERO).y));
            cow.discard();
        });
    }

    /** Fij (29.11, відео): корова впала з цегли й лежачи крутилась на місці. Падає з 2 бл. біля цегли — після приземлення не крутиться */
    @GameTest(template = ARENA, batch = "ragdoll_spin", timeoutTicks = 400)
    public static void noSpinAfterFallNearBlocks(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        for (int y = 2; y <= 3; y++) { h.setBlock(new BlockPos(7, y, 7), net.minecraft.world.level.block.Blocks.BRICKS); h.setBlock(new BlockPos(6, y, 7), net.minecraft.world.level.block.Blocks.BRICKS); }
        h.setBlock(new BlockPos(7, 2, 8), net.minecraft.world.level.block.Blocks.BRICKS);
        h.setBlock(new BlockPos(8, 2, 6), net.minecraft.world.level.block.Blocks.BRICKS);
        HungryCow cow = TestWorld.cow(h, new BlockPos(7, 4, 7));
        cow.setAge(0);
        double[] turned = { 0 };
        Vec3[] lastF = { null };
        int[] t = { 0 }, downAt = { -1 };
        h.runAfterDelay(10, () -> cow.knockDown(new Vec3(0.25, 0.1, 0.05), 40));
        h.onEachTick(() -> {
            t[0]++;
            if (cow.ragdoll == null || cow.ragdollPhase != 1) { lastF[0] = null; return; }
            if (downAt[0] < 0) downAt[0] = t[0];
            Vec3 f = cow.ragdoll.frame().F();
            if (lastF[0] != null && t[0] - downAt[0] > 40) turned[0] += Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, f.dot(lastF[0])))));
            lastF[0] = f;
            int dt = t[0] - downAt[0];
            if ((t[0] - downAt[0]) % 20 == 0) LOG.info("[тест] spin t{} поворот {} F {} осіло {}", t[0] - downAt[0], Math.round(turned[0]), f, cow.ragdoll.settled);
        });
        h.runAfterDelay(300, () -> {
            LOG.info("[тест] spin: після приземлення повернулась на {}°, фаза {}", Math.round(turned[0]), cow.ragdollPhase);
            h.assertTrue(downAt[0] > 0, "не впала");
            h.assertTrue(turned[0] < 60, "лежачи крутилась: " + Math.round(turned[0]) + "°");
            cow.discard();
            h.succeed();
        });
    }
}
