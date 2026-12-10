package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModItems;
import com.gigongibus.hungrycows.VillageCows;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

/**
 * Рідкісні корови (етап 10). Ігрова логіка не змінюється: тест кличе те саме, що й гра (поява корови, корови для села, квиток-теля).
 */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowRareTests {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();

    // 1. Ванільна корова не з'являється
    @GameTest(template = "platform", batch = "rare", timeoutTicks = 40)
    public static void noVanillaCows(GameTestHelper h) {
        TestWorld.calm(h);
        h.spawn(EntityType.COW, new BlockPos(4, 2, 4));
        h.runAtTickTime(5, () -> {
            AABB box = new AABB(h.absolutePos(new BlockPos(0, 0, 0))).inflate(10);
            long n = h.getLevel().getEntities((net.minecraft.world.entity.Entity) null, box, e -> e.getType() == EntityType.COW).size();
            LOG.info("[тест] noVanillaCows: ванільних корів після появи {}", n);
            h.assertTrue(n == 0, "ванільна корова з'явилась");
            h.succeed();
        });
    }

    // 2. Корови для нового села: 1–6
    @GameTest(template = "arena", batch = "rare", timeoutTicks = 40)
    public static void villageGetsCows(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos center = h.absolutePos(new BlockPos(7, 2, 7));
        List<HungryCow> cows = VillageCows.spawnCows(h.getLevel(), center);
        int n = cows.size();
        boolean near = cows.stream().allMatch(c -> Math.abs(c.getX() - center.getX()) <= VillageCows.SPREAD + 1 && Math.abs(c.getZ() - center.getZ()) <= VillageCows.SPREAD + 1);
        LOG.info("[тест] villageGetsCows: поставлено {} (усі до {} бл. від середини: {})", n, VillageCows.SPREAD, near);
        cows.forEach(HungryCow::discard);
        h.assertTrue(n >= VillageCows.MIN_COWS && n <= VillageCows.MAX_COWS, "корів не 1–6: " + n);
        h.assertTrue(near, "корови далеко від села");
        h.succeed();
    }

    // 3. Теля від торговця: квиток у інвентарі — теля біля гравця, гравець — його «мама»
    @GameTest(template = "platform", batch = "rare", timeoutTicks = 40)
    public static void traderCalf(GameTestHelper h) {
        TestWorld.calm(h);
        FakePlayer p = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "buyer"));
        var at = h.absoluteVec(new net.minecraft.world.phys.Vec3(4.5, 2, 4.5));
        p.moveTo(at.x, at.y, at.z, 0, 0);
        ItemStack ticket = new ItemStack(ModItems.CALF_TICKET.get());
        ticket.getItem().inventoryTick(ticket, h.getLevel(), p, 0, false);
        List<HungryCow> calves = h.getLevel().getEntitiesOfClass(HungryCow.class, p.getBoundingBox().inflate(4), HungryCow::isBaby);
        LOG.info("[тест] traderCalf: квиток лишився {}, телят біля гравця {}", ticket.getCount(), calves.size());
        boolean ok = ticket.isEmpty() && calves.size() == 1 && calves.get(0).family.hasPlayerMother();
        calves.forEach(HungryCow::discard);
        h.assertTrue(ok, "теля не з'явилось або не вважає гравця мамою");
        h.succeed();
    }

    /** Fij (28.11): з яйця самці з'являються набагато частіше — має бути 50 на 50 */
    @GameTest(template = "platform", batch = "rare", timeoutTicks = 60)
    public static void sexIsHalfHalf(GameTestHelper h) {
        int females = 0, bulls = 0, babies = 0, n = 400;
        java.util.List<HungryCow> all = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) {
            HungryCow c = com.gigongibus.hungrycows.ModEntities.HUNGRY_COW.get().spawn(h.getLevel(), h.absolutePos(new net.minecraft.core.BlockPos(4, 2, 4)),
                    net.minecraft.world.entity.MobSpawnType.SPAWN_EGG);
            if (c == null) continue;
            all.add(c);
            if (c.repro.isFemale()) females++;
            if (c.isBaby()) babies++;
        }
        int[] late = { 0 };
        h.runAfterDelay(5, () -> {
            for (HungryCow c : all) if (c.bullModel()) late[0]++;
            int f = 0; for (HungryCow c : all) if (c.repro.isFemale()) f++;
            LOG.info("[тест] sexIsHalfHalf: одразу самок {}, через 5 тіків самок {}, биків (модель) {}, телят {} з {}", 0, f, late[0], 0, all.size());
            for (HungryCow c : all) c.discard();
            h.assertTrue(f > all.size() * 0.4 && f < all.size() * 0.6, "самок " + f + " з " + all.size());
            h.succeed();
        });
        LOG.info("[тест] sexIsHalfHalf: одразу самок {}, телят {} з {}", females, babies, n);
    }

    /** Fij (28.11): команди /hungrycows hungry [голод] і /hungrycows full */
    @GameTest(template = "platform", batch = "rare", timeoutTicks = 40)
    public static void hungryAndFullCommands(GameTestHelper h) {
        net.minecraft.world.phys.Vec3 at = h.absoluteVec(new net.minecraft.world.phys.Vec3(4.5, 2, 4.5));
        net.minecraft.commands.CommandSourceStack src = h.getLevel().getServer().createCommandSourceStack()
                .withLevel(h.getLevel()).withPosition(at).withPermission(4).withSuppressedOutput();
        var cmds = h.getLevel().getServer().getCommands();
        int[] hs = new int[3];
        String[] list = { "hungrycows hungry", "hungrycows hungry 80", "hungrycows full" };
        for (int i = 0; i < 3; i++) {
            cmds.performPrefixedCommand(src, list[i]);
            HungryCow newest = null;
            for (HungryCow c : h.getLevel().getEntitiesOfClass(HungryCow.class, new net.minecraft.world.phys.AABB(at, at).inflate(2)))
                if (newest == null || c.getId() > newest.getId()) newest = c;
            h.assertTrue(newest != null, "корова не з'явилась: " + list[i]);
            hs[i] = newest.hunger;
        }
        LOG.info("[тест] hungryAndFullCommands: голод {}, {}, {}", hs[0], hs[1], hs[2]);
        h.assertTrue(hs[0] == 55 && hs[1] == 80 && hs[2] == 0, "голод " + hs[0] + "/" + hs[1] + "/" + hs[2]);
        for (HungryCow c : h.getLevel().getEntitiesOfClass(HungryCow.class, new net.minecraft.world.phys.AABB(at, at).inflate(2))) c.discard();
        // спрагла, перегріта
        cmds.performPrefixedCommand(src, "hungrycows thirsty 70");
        cmds.performPrefixedCommand(src, "hungrycows heat");
        int thirst = -1; double heat = -1;
        for (HungryCow c : h.getLevel().getEntitiesOfClass(HungryCow.class, new net.minecraft.world.phys.AABB(at, at).inflate(2))) {
            if (c.thirst == 70) thirst = 70;
            if (c.heat.heat >= 59) heat = c.heat.heat;
            c.discard();
        }
        h.assertTrue(thirst == 70 && heat >= 59, "спрага " + thirst + ", спека " + heat);
        // теля з матір'ю
        cmds.performPrefixedCommand(src, "hungrycows calf");
        HungryCow mom = null, calf = null;
        for (HungryCow c : h.getLevel().getEntitiesOfClass(HungryCow.class, new net.minecraft.world.phys.AABB(at, at).inflate(3)))
            if (c.isBaby()) calf = c; else mom = c;
        h.assertTrue(mom != null && calf != null && mom.repro.isFemale() && mom.getUUID().equals(calf.family.motherIdOrNull()), "теля з матір'ю не вийшло");
        calf.discard(); mom.discard();
        // set і info — гравець дивиться на корову
        HungryCow target = TestWorld.cow(h, new BlockPos(4, 2, 7));
        target.goalSelector.removeAllGoals(g -> true);
        net.minecraft.server.level.ServerPlayer fp = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(),
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "set_tester"));
        net.minecraft.world.phys.Vec3 eyeAt = h.absoluteVec(new net.minecraft.world.phys.Vec3(4.5, 2, 2.5));
        fp.moveTo(eyeAt.x, eyeAt.y, eyeAt.z, 0, 0);
        fp.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, target.position().add(0, 0.7, 0));
        net.minecraft.commands.CommandSourceStack psrc = fp.createCommandSourceStack().withPermission(4).withSuppressedOutput();
        cmds.performPrefixedCommand(psrc, "hungrycows set thirst 42");
        cmds.performPrefixedCommand(psrc, "hungrycows set fear 33");
        int ok = cmds.performPrefixedCommand(psrc, "hungrycows info");
        LOG.info("[тест] hungryAndFullCommands: set → спрага {}, страх {}; info {}", target.thirst, target.fear, ok);
        h.assertTrue(target.thirst == 42 && target.fear >= 30, "set не спрацював: спрага " + target.thirst + ", страх " + target.fear);
        target.discard();
        for (HungryCow c : h.getLevel().getEntitiesOfClass(HungryCow.class, new net.minecraft.world.phys.AABB(at, at).inflate(2))) c.discard();
        h.succeed();
    }

    /** Fij (28.11): обличчя корови — сервер передає гравцеві звук (вухо), нюх, сон, страх і куди дивиться */
    @GameTest(template = "platform", batch = "rare", timeoutTicks = 60)
    public static void faceDataSynced(GameTestHelper h) {
        HungryCow c = TestWorld.cow(h, new BlockPos(4, 2, 4));
        c.goalSelector.removeAllGoals(g -> true);
        c.setYRot(0); c.yBodyRot = 0;
        int ear0 = c.earData();
        c.heardSound(c.position().add(5, 0, 0), true);          // звук з боку +x
        int ear1 = c.earData();
        c.sniff();
        c.sleeping = true;
        c.getLookControl().setLookAt(c.getX() + 3, c.getEyeY(), c.getZ());
        h.runAfterDelay(3, () -> {
            int rel = (ear1 & 0x1FF) - 180;
            boolean loud = (ear1 & (1 << 9)) != 0;
            LOG.info("[тест] faceDataSynced: вухо {} → {} (кут {}, гучний {}), нюхає {}, спить {}, погляд {}", ear0, ear1, rel, loud,
                    c.face(HungryCow.FACE_SNIFF), c.sleepingVisual(), c.lookData());
            h.assertTrue(ear1 != ear0 && loud && Math.abs(Math.abs(rel) - 90) < 5, "вухо: " + rel);
            h.assertTrue(c.face(HungryCow.FACE_SNIFF) && c.sleepingVisual(), "нюх/сон не передались");
            c.discard();
            h.succeed();
        });
    }
}
