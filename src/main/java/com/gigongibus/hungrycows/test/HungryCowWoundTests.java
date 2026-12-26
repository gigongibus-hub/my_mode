package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.wounds.BloodStainBlock;
import com.gigongibus.hungrycows.wounds.Wounds;
import com.gigongibus.hungrycows.wounds.SeveredPartEntity;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

/** Рани від вибуху (Fij, 29.11): відірвані частини, кров, корова на 3 ногах */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowWoundTests {
    private static final Logger LOG = LogUtils.getLogger();

    /** Відірвало ногу: її немає в моделі, нога лежить предметом, кров і плями, корова повільніша й жива */
    @GameTest(template = "arena", batch = "wounds", timeoutTicks = 200)
    public static void legSeveredLivesOnThree(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        HungryCow cow = TestWorld.cow(h, new BlockPos(7, 2, 7));
        cow.setAge(0);
        double[] speed = { 0 };
        h.runAfterDelay(5, () -> {
            speed[0] = cow.getAttributeValue(Attributes.MOVEMENT_SPEED);
            Wounds.sever(cow, Wounds.LEG0 << 2 | Wounds.TAIL, cow.position().add(0, -1, 0));
        });
        h.runAfterDelay(60, () -> {
            AABB box = cow.getBoundingBox().inflate(20);   // частини летять до ~8 бл. (і за скляну огорожу)
            var legList = h.getLevel().getEntitiesOfClass(SeveredPartEntity.class, box, e -> e.part() == (Wounds.LEG0 << 2));
            long legs = legList.size();
            long tails = h.getLevel().getEntitiesOfClass(SeveredPartEntity.class, box, e -> e.part() == Wounds.TAIL).size();
            int stains = 0;
            for (BlockPos p : BlockPos.betweenClosed(cow.blockPosition().offset(-4, -2, -4), cow.blockPosition().offset(4, 2, 4)))
                if (h.getLevel().getBlockState(p).getBlock() instanceof BloodStainBlock) stains++;
            double now = cow.getAttributeValue(Attributes.MOVEMENT_SPEED);
            LOG.info("[тест] wounds: немає {}, ніг-предметів {}, хвостів {}, плям {}, швидкість {} → {}, кровить {}, жива {}",
                    Integer.toBinaryString(cow.missing()), legs, tails, stains, speed[0], now, cow.bleedTicks, cow.isAlive());
            h.assertTrue((cow.missing() & (Wounds.LEG0 << 2)) != 0, "нога не відірвана");
            h.assertTrue(legs == 1 && tails == 1, "відірвані частини не лежать на землі (3D)");
            h.assertTrue(h.getLevel().getEntitiesOfClass(ItemEntity.class, box).isEmpty(), "частини стали предметами");
            SeveredPartEntity leg = legList.get(0);
            h.assertTrue(leg.onGround() || leg.getDeltaMovement().lengthSqr() < 1e-4, "нога не лягла на землю: " + leg.position() + " v " + leg.getDeltaMovement() + " корова " + cow.position());
            h.assertTrue(stains >= 2, "мало плям крові: " + stains);
            h.assertTrue(now < speed[0] * 0.6, "без ноги не повільніша");
            h.assertTrue(cow.bleedTicks > 0 && cow.isAlive() && cow.bleeding(), "не кровить / загинула");
            cow.discard();
            // корова зникла — частини лишились (Fij: «пропадають не разом з основним тілом»); предметом не стає — удар лише штовхає;
            // з часом зникає (димком)
            h.runAfterDelay(5, () -> {
                h.assertTrue(!leg.isRemoved(), "нога зникла разом з коровою");
                var pl = h.makeMockPlayer();
                Vec3 before = leg.position();
                leg.hurt(h.getLevel().damageSources().playerAttack(pl), 1);
                h.assertTrue(!leg.isRemoved() && leg.getDeltaMovement().y > 0.1, "удар не штовхнув / нога зникла");
                h.assertTrue(pl.getInventory().isEmpty(), "частина стала предметом");
                h.runAfterDelay(20, () -> {
                    LOG.info("[тест] wounds: удар зсунув ногу на {} бл.", String.format("%.2f", leg.position().distanceTo(before)));
                    leg.tickCount = SeveredPartEntity.LIFETIME;
                    h.runAfterDelay(3, () -> {
                        h.assertTrue(leg.isRemoved(), "з часом не зникла");
                        h.getLevel().getEntitiesOfClass(SeveredPartEntity.class, box).forEach(e -> e.discard());
                        h.succeed();
                    });
                });
            });
        });
    }

    /** Справжній сильний вибух поруч: корова гине, частини відірвані, лежать предметами */
    @GameTest(template = "arena", batch = "wounds_blast", timeoutTicks = 120)
    public static void blastTearsParts(GameTestHelper h) {
        h.getLevel().setDayTime(6000);
        TestWorld.calm(h);
        int[] lostTotal = { 0 }, items = { 0 };
        HungryCow[] cows = new HungryCow[6];
        for (int i = 0; i < cows.length; i++) { cows[i] = TestWorld.cow(h, new BlockPos(3 + i * 2, 2, 7)); cows[i].setAge(0); }
        h.runAfterDelay(10, () -> {
            for (HungryCow c : cows) {
                Vec3 at = c.position().add(0.5, 0.2, 0.5);
                h.getLevel().explode(null, at.x, at.y, at.z, 3.0F, Level.ExplosionInteraction.NONE);
            }
        });
        h.runAfterDelay(40, () -> {
            for (HungryCow c : cows) lostTotal[0] += Integer.bitCount(c.missing());
            items[0] = h.getLevel().getEntitiesOfClass(SeveredPartEntity.class, new AABB(h.absolutePos(new BlockPos(0, 0, 0))).inflate(20)).size();
            LOG.info("[тест] wounds blast: відірвано частин {}, предметів {}", lostTotal[0], items[0]);
            h.assertTrue(lostTotal[0] > 0, "вибух нічого не відірвав (6 корів)");
            h.assertTrue(items[0] > 0, "частин на землі немає");
            for (HungryCow c : cows) c.discard();
            h.getLevel().getEntitiesOfClass(SeveredPartEntity.class, new AABB(h.absolutePos(new BlockPos(0, 0, 0))).inflate(20)).forEach(e -> e.discard());
            h.succeed();
        });
    }

    /** Fij (29.11: «у воді дивно — їдуть на дно з крученням»): кинута у воду (глибина 3) нога спливає й лежить на поверхні, не крутиться */
    @GameTest(template = "arena", batch = "wounds", timeoutTicks = 200)
    public static void partFloats(GameTestHelper h) {
        TestWorld.calm(h, false);
        for (int x = 5; x <= 9; x++) for (int z = 5; z <= 9; z++) for (int y = 1; y <= 3; y++)
            h.setBlock(new BlockPos(x, y, z), net.minecraft.world.level.block.Blocks.WATER);
        Vec3 at = h.absoluteVec(new Vec3(7.5, 3.5, 7.5));
        SeveredPartEntity leg = SeveredPartEntity.of(h.getLevel(), Wounds.LEG0, false, 0, 0.85F, 0, 0, at, new Vec3(0, -0.4, 0));
        h.getLevel().addFreshEntity(leg);
        org.joml.Quaternionf[] last = { null };
        double[] turned = { 0 }, low = { 99 };
        h.onEachTick(() -> {
            if (leg.isRemoved()) return;
            low[0] = Math.min(low[0], leg.getY());
            if (h.getTick() > 100) {
                if (last[0] != null) turned[0] += Math.toDegrees(last[0].angle() > 0 ? new org.joml.Quaternionf(last[0]).conjugate().mul(leg.q).angle() : 0);
                last[0] = new org.joml.Quaternionf(leg.q);
            }
        });
        h.runAfterDelay(160, () -> {
            // на поверхні: у воді, але занурена менше ніж на свою висоту, і стоїть; до дна (нижче найглибшого) не лежить
            double fh = leg.getFluidHeight(net.minecraft.tags.FluidTags.WATER);
            LOG.info("[тест] у воді: занурена на {} бл., піднялась від найглибшого на {} бл., v {}, поворот за 3 с {}°", String.format("%.2f", fh),
                    String.format("%.2f", leg.getY() - low[0]), leg.getDeltaMovement().y, Math.round(turned[0]));
            h.assertTrue(leg.isInWater() && fh < leg.getBbHeight(), "не на поверхні: занурена на " + fh);
            h.assertTrue(leg.getY() - low[0] > 0.5 && Math.abs(leg.getDeltaMovement().y) < 0.02, "не спливла / гойдається");
            h.assertTrue(turned[0] < 10, "крутиться у воді: " + Math.round(turned[0]) + "°");
            leg.discard();
            for (int x = 5; x <= 9; x++) for (int z = 5; z <= 9; z++) for (int y = 1; y <= 3; y++)
                h.setBlock(new BlockPos(x, y, z), net.minecraft.world.level.block.Blocks.AIR);
            h.succeed();
        });
    }
}
