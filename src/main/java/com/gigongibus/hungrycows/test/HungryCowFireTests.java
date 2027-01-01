package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.fell.FellingCutBlockEntity;
import com.gigongibus.hungrycows.phys.Burning;
import com.gigongibus.hungrycows.phys.FallenLogs;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.Physics;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.List;
import java.util.UUID;

/** Fij (1.01): «щоб такі дерева могли горіти» */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowFireTests {
    private static final Logger LOG = LogUtils.getLogger();

    private static void rules(GameTestHelper h) {
        TestWorld.calm(h);
        h.getLevel().getGameRules().getRule(GameRules.RULE_DOFIRETICK).set(true, h.getLevel().getServer());
    }

    private static FakePlayer player(GameTestHelper h, Vec3 at, ItemStack hand) {
        FakePlayer p = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "fire"));
        p.getInventory().clearContent();
        p.setPos(at.x, at.y, at.z);
        p.setItemInHand(InteractionHand.MAIN_HAND, hand);
        return p;
    }

    private static int lit(WoodBodyEntity e, boolean leaf) {
        int n = 0;
        for (Part p : e.body.parts) if (!p.gone && p.lit() && p.leaf == leaf) n++;
        return n;
    }

    private static int count(WoodBodyEntity e, boolean leaf) {
        int n = 0;
        for (Part p : e.body.parts) if (!p.gone && p.leaf == leaf) n++;
        return n;
    }

    private static List<WoodBodyEntity> bodies(GameTestHelper h) {
        return h.getLevel().getEntitiesOfClass(WoodBodyEntity.class, new AABB(h.absolutePos(BlockPos.ZERO)).inflate(20));
    }

    private static int first(WoodBodyEntity e, boolean leaf) {
        for (int i = 0; i < e.body.parts.size(); i++) if (!e.body.parts.get(i).gone && e.body.parts.get(i).leaf == leaf) return i;
        return -1;
    }

    /** Повалений дуб: кресалом по листку — крона згоряє за хвилину, колода займається, дерево не стає блоками; відро гасить */
    @GameTest(template = "arena", batch = "trunk_fire1", timeoutTicks = 3600)
    public static void fallenOakBurns(GameTestHelper h) {
        rules(h);
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(7, 2, 7));
        level.setBlock(at.below(), Blocks.DIRT.defaultBlockState(), 3);
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withSuppressedOutput(),
                "place feature minecraft:oak " + at.getX() + " " + at.getY() + " " + at.getZ());
        WoodBodyEntity[] e = { Felling.fellAt(level, at, Direction.EAST) };
        if (e[0] == null) { h.fail("дерево не впало"); return; }
        int[] leaves = { 0 }, when = { 0, 0, 0 };
        h.onEachTick(() -> {
            long t = h.getTick();
            if (when[0] == 0 && e[0].frozen) {
                Part p = e[0].body.parts.get(first(e[0], true));
                Vector3d c = e[0].body.toWorld(p.c.x, p.c.y, p.c.z, new Vector3d());
                FakePlayer pl = player(h, new Vec3(c.x + 1, c.y - 1, c.z), new ItemStack(Items.FLINT_AND_STEEL));
                leaves[0] = count(e[0], true);
                if (!Burning.use(pl, e[0], e[0].body.parts.indexOf(p))) h.fail("кресало не запалило листок");
                if (pl.getMainHandItem().getDamageValue() != 1) h.fail("кресало не зносилось");
                when[0] = (int) t;
            }
            if (when[0] > 0 && when[1] == 0 && count(e[0], true) == 0) {
                when[1] = (int) t;
                LOG.info("[тест] крона {} листків згоріла за {} с, колод горить {}", leaves[0], (when[1] - when[0]) / 20, lit(e[0], false));
                if (lit(e[0], false) == 0) { e[0].body.parts.get(first(e[0], false)).lit(true); }
            }
            if (when[1] > 0 && when[2] == 0 && t > when[1] + 200) {
                when[2] = (int) t;
                if (e[0].isRemoved()) { h.fail("тіло зникло"); return; }
                int logs = count(e[0], false), on = lit(e[0], false);
                int i = first(e[0], false);
                while (!e[0].body.parts.get(i).lit()) i++;
                Part p = e[0].body.parts.get(i);
                Vector3d c = e[0].body.toWorld(p.c.x, p.c.y, p.c.z, new Vector3d());
                boolean light = false;
                for (BlockPos q : BlockPos.betweenClosed(BlockPos.containing(c.x - 4, c.y - 1, c.z - 4), BlockPos.containing(c.x + 4, c.y + 3, c.z + 4))) light |= level.getBlockState(q).is(Blocks.LIGHT);
                for (int k = 0; k < 6; k++) Burning.use(player(h, new Vec3(c.x + 1, c.y - 1, c.z), new ItemStack(Items.WATER_BUCKET)), e[0], i);
                LOG.info("[тест] колод {}, горіло {}, світло {}, після відра горить {}", logs, on, light, lit(e[0], false));
                if (!light) h.fail("полум'я не світить");
                if (p.lit()) h.fail("відро не погасило");
                if (p.burn() <= 0) h.fail("не обвуглилось");
                for (Part o : e[0].body.parts) o.lit(false);
                level.getGameRules().getRule(GameRules.RULE_DOFIRETICK).set(false, level.getServer());       // вогонь гри поруч підпалив би знову
                for (BlockPos q : BlockPos.betweenClosed(at.offset(-16, -3, -16), at.offset(16, 10, 16))) if (level.getBlockState(q).is(Blocks.FIRE)) level.removeBlock(q.immutable(), false);
            }
            if (when[2] > 0 && t > when[2] + 480) {
                if (e[0].isRemoved()) h.fail("обвуглене стало блоками — чорне зникло б");
                for (BlockPos q : BlockPos.betweenClosed(h.absolutePos(new BlockPos(0, 1, 0)), h.absolutePos(new BlockPos(14, 9, 14)))) if (level.getBlockState(q).is(Blocks.LIGHT)) { int fires = 0; for (BlockPos z : BlockPos.betweenClosed(h.absolutePos(new BlockPos(0, 1, 0)), h.absolutePos(new BlockPos(14, 9, 14)))) if (level.getBlockState(z).is(Blocks.FIRE)) fires++; h.fail("світло лишилось після пожежі: " + h.relativePos(q) + " горить " + lit(e[0], false) + "/" + lit(e[0], true) + " вогню у світі " + fires + " тіл " + bodies(h).stream().map(x -> x.position() + " горить " + lit(x, false)).toList()); return; }
                e[0].discard();
                h.succeed();
            }
        });
    }

    /** Колода посеред стовбура перегоріла — стовбур розпався на два; стріла, що горить, запалює */
    @GameTest(template = "arena", batch = "trunk_fire2", timeoutTicks = 400)
    public static void burntThroughSplits(GameTestHelper h) {
        rules(h);
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(5, 2, 7));
        WoodBodyEntity e = Physics.spawnLog(level, at, 20, 5);
        h.runAfterDelay(30, () -> {
            Part mid = e.body.parts.get(2);
            Vector3d c = e.body.toWorld(mid.c.x, mid.c.y, mid.c.z, new Vector3d());
            Arrow a = EntityType.ARROW.create(level);
            a.setPos(c.x, c.y + 3, c.z);
            a.setDeltaMovement(0, -1.5, 0);
            a.setSecondsOnFire(100);
            level.addFreshEntity(a);
        });
        h.runAfterDelay(50, () -> {
            if (lit(e, false) == 0) { h.fail("стріла не запалила"); return; }
            for (Part p : e.body.parts) p.lit(false);
            e.body.parts.get(2).lit(true);
            e.body.parts.get(2).burn(0.995F);
        });
        h.runAfterDelay(160, () -> {
            List<WoodBodyEntity> all = bodies(h);
            LOG.info("[тест] після перегоряння тіл {}: {}", all.size(), all.stream().map(x -> count(x, false)).toList());
            if (all.size() != 2 || all.stream().mapToInt(x -> count(x, false)).sum() != 4) h.fail("мало лишитись два стовбури по 2 колоди");
            all.forEach(x -> x.discard());
            h.succeed();
        });
    }

    /** Купа: кресалом — горить шматок, вогонь іде на сусідній, згоріло — купи немає. Вогонь поруч із поваленою колодою-блоком — вона знову тіло й горить */
    @GameTest(template = "arena", batch = "trunk_fire3", timeoutTicks = 2400)
    public static void pileAndFallenBlocksBurn(GameTestHelper h) {
        rules(h);
        ServerLevel level = h.getLevel();
        BlockPos at = h.absolutePos(new BlockPos(3, 2, 3));
        level.setBlock(at, Chopping.WOOD_PILE.get().defaultBlockState(), 3);
        WoodPileBlockEntity be = (WoodPileBlockEntity) level.getBlockEntity(at);
        WoodPiece[] two = WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK).split(Direction.Axis.Z, 8, 0);
        WoodPiece[] a = two[0].split(Direction.Axis.Y, 8, 0), b = two[1].split(Direction.Axis.Y, 8, 0);
        be.setPieces(List.of(a[0], b[0], a[1], b[1]));
        FakePlayer p = player(h, Vec3.atCenterOf(at.offset(2, 0, 0)), new ItemStack(Items.FLINT_AND_STEEL));
        var hit = new BlockHitResult(Vec3.atCenterOf(at).add(0, 0.5, 0.2), Direction.UP, at, false);
        net.minecraftforge.common.ForgeHooks.onRightClickBlock(p, InteractionHand.MAIN_HAND, at, hit);
        if (!be.lit()) h.fail("кресало не запалило купу");
        if (level.getBlockState(at.above()).is(Blocks.FIRE)) h.fail("над купою зайвий блок вогню");
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

        BlockPos log = h.absolutePos(new BlockPos(9, 2, 9));
        for (int i = 0; i < 3; i++) {
            BlockPos q = log.offset(i, 0, 0);
            level.setBlock(q, Blocks.OAK_LOG.defaultBlockState().setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS, Direction.Axis.X), 3);
            FallenLogs.get(level).mark(q);
        }
        level.setBlock(log.offset(1, 1, 0), net.minecraft.world.level.block.BaseFireBlock.getState(level, log.offset(1, 1, 0)), 3);
        h.runAfterDelay(30, () -> {
            List<WoodBodyEntity> all = bodies(h);
            if (all.size() != 1 || lit(all.get(0), false) == 0) h.fail("повалена колода від вогню не загорілась тілом: " + all.size());
            if (level.getBlockState(log.offset(1, 1, 0)).is(Blocks.FIRE)) h.fail("блок вогню лишився висіти");
            all.forEach(x -> x.discard());
        });
        int[] most = { 0 };
        h.onEachTick(() -> {
            if (h.getTick() < 40) return;
            int on = 0;
            for (WoodPiece w : be.pieces()) if (w.lit) on++;
            most[0] = Math.max(most[0], on);
            if (on >= 2) for (WoodPiece w : be.pieces()) { w.lit = true; w.burn = Math.max(w.burn, 0.97F); }
            if (!level.getBlockState(at).isAir() && !level.getBlockState(at).is(Blocks.LIGHT)) return;
            LOG.info("[тест] купа згоріла за {} с, найбільше горіло {}", h.getTick() / 20, most[0]);
            if (most[0] < 2) h.fail("вогонь не пішов на сусідній шматок");
            h.succeed();
        });
    }

    /** Підпалена зарубка перегоріла — дерево падає; вогонь гри спалив колоду стовбура — теж (mixin) */
    @GameTest(template = "arena", batch = "trunk_fire4", timeoutTicks = 1200)
    public static void burntTrunkFalls(GameTestHelper h) {
        rules(h);
        ServerLevel level = h.getLevel();
        BlockPos[] at = { h.absolutePos(new BlockPos(3, 2, 3)), h.absolutePos(new BlockPos(11, 2, 11)) };
        for (BlockPos q : at) {
            level.setBlock(q.below(), Blocks.DIRT.defaultBlockState(), 3);
            level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withSuppressedOutput(),
                    "place feature minecraft:oak " + q.getX() + " " + q.getY() + " " + q.getZ());
        }
        FakePlayer p = player(h, Vec3.atBottomCenterOf(at[0].offset(2, 0, 0)), new ItemStack(Items.IRON_AXE));
        Felling.cut(level, p, at[0], 6, 1F);
        if (!(level.getBlockEntity(at[0]) instanceof FellingCutBlockEntity cut)) { h.fail("немає зарубки"); return; }
        cut.fire(true, 0.99F);
        // вогонь гри: тікає примусово, поки не спалить колоду
        BlockPos f = at[1].offset(1, 1, 0);
        boolean[] fell = { false, false };
        h.onEachTick(() -> {
            if (!fell[1] && level.getBlockState(at[1].above()).is(Blocks.OAK_LOG)) {
                if (!level.getBlockState(f).is(Blocks.FIRE)) level.setBlock(f, net.minecraft.world.level.block.BaseFireBlock.getState(level, f), 3);
                for (int i = 0; i < 5 && level.getBlockState(f).is(Blocks.FIRE); i++) level.getBlockState(f).tick(level, f, level.random);
            }
            for (WoodBodyEntity e : bodies(h)) for (int i = 0; i < 2; i++) if (e.position().distanceTo(Vec3.atCenterOf(at[i])) < 5) fell[i] = true;
            if (fell[0] && fell[1]) {
                LOG.info("[тест] обидва дерева впали за {} с", h.getTick() / 20);
                bodies(h).forEach(x -> x.discard());
                h.succeed();
            }
        });
    }

    /** Від палаючої колоди займаються дошки поруч і сусіднє повалене дерево; дощ гасить */
    @GameTest(template = "arena", batch = "trunk_fire5", timeoutTicks = 1600)
    public static void spreadsAndRainStops(GameTestHelper h) {
        rules(h);
        ServerLevel level = h.getLevel();
        WoodBodyEntity a = Physics.spawnLog(level, h.absolutePos(new BlockPos(5, 2, 7)), 0, 4), b = Physics.spawnLog(level, h.absolutePos(new BlockPos(5, 2, 8)), 0, 4);
        for (int i = 0; i < 4; i++) h.setBlock(new BlockPos(5 + i, 2, 6), Blocks.OAK_PLANKS);
        for (Part p : a.body.parts) { p.lit(true); p.burn(0.1F); }
        boolean[] got = { false, false };
        long[] rain = { 0 };
        h.onEachTick(() -> {
            for (Part p : a.body.parts) if (rain[0] == 0) p.burn(Math.min(p.burn(), 0.5F));
            got[0] |= lit(b, false) > 0;
            for (int x = 3; x < 11; x++) for (int y = 2; y < 6; y++) got[1] |= level.getBlockState(h.absolutePos(new BlockPos(x, y, 5))).is(Blocks.FIRE) || level.getBlockState(h.absolutePos(new BlockPos(x, y, 6))).is(Blocks.FIRE);
            if (h.getTick() % 300 == 0) LOG.info("[тест] сусідня {} дошки {}", got[0], got[1]);
            if (rain[0] == 0 && got[0] && got[1]) {
                LOG.info("[тест] сусідня колода й дошки зайнялись за {} с", h.getTick() / 20);
                rain[0] = h.getTick();
                level.setWeatherParameters(0, 100000, true, false);
                level.setRainLevel(1F);
            }
            if (rain[0] > 0 && h.getTick() > rain[0] + 20 && lit(a, false) + lit(b, false) == 0) {
                LOG.info("[тест] дощ погасив за {} с", (h.getTick() - rain[0]) / 20);
                TestWorld.calm(h);
                a.discard();
                b.discard();
                h.succeed();
            }
        });
    }
}
