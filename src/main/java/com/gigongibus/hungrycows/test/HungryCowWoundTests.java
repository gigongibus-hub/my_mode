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
            SeveredPartEntity leg = legList.get(0);
            h.assertTrue(leg.onGround() || leg.getDeltaMovement().lengthSqr() < 1e-4, "нога не лягла на землю: " + leg.position() + " v " + leg.getDeltaMovement() + " корова " + cow.position());
            h.assertTrue(stains >= 2, "мало плям крові: " + stains);
            h.assertTrue(now < speed[0] * 0.6, "без ноги не повільніша");
            h.assertTrue(cow.bleedTicks > 0 && cow.isAlive() && cow.bleeding(), "не кровить / загинула");
            cow.discard();
            // корова зникла — частини лишились (Fij: «пропадають не разом з основним тілом»); ПКМ — предмет
            h.runAfterDelay(5, () -> {
                h.assertTrue(!leg.isRemoved(), "нога зникла разом з коровою");
                var pl = h.makeMockPlayer();
                leg.interact(pl, net.minecraft.world.InteractionHand.MAIN_HAND);
                h.assertTrue(leg.isRemoved() && pl.getInventory().countItem(Wounds.COW_LEG.get()) == 1, "ПКМ не дав ногу");
                h.getLevel().getEntitiesOfClass(SeveredPartEntity.class, box).forEach(e -> e.discard());
                h.succeed();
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
}
