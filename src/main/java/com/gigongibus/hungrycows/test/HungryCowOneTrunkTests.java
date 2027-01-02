package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.FallenLogs;
import com.gigongibus.hungrycows.phys.Giant;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.RigidBody;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/** Товстий стовбур 2×2 — одне дерево (Fij, 2.01): одна лінія на всю товщину, відпадає цілий кругляк, кільця спільні */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowOneTrunkTests {
    private static List<WoodBodyEntity> bodies(ServerLevel l, BlockPos o) {
        return l.getEntitiesOfClass(WoodBodyEntity.class, new AABB(o).inflate(9), e -> !e.isRemoved() && !e.left());
    }

    private static double wood(List<WoodBodyEntity> l) {
        double v = 0;
        for (WoodBodyEntity e : l) for (Part p : e.body.parts) if (!p.gone && !p.leaf) v += p.vol;
        return v;
    }

    /** Чверть (x, z) лежачого вздовж X стовбура: серцевина вгору-вниз і вздовж Z */
    private static int heart(int y, int z) {
        return 1 << (y == 0 ? Direction.UP : Direction.DOWN).get3DDataValue() | 1 << (z == 0 ? Direction.SOUTH : Direction.NORTH).get3DDataValue();
    }

    private static RigidBody trunk(int len) {
        RigidBody b = new RigidBody();
        var log = Blocks.SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        for (int x = 0; x < len; x++) for (int y = 0; y < 2; y++) for (int z = 0; z < 2; z++) {
            Part p = Part.log(log, new Vector3d(x, y, z), null);
            p.heart = (byte) heart(y, z);
            b.parts.add(p);
        }
        return b;
    }

    private static int part(RigidBody b, double x, double y, double z) {
        for (int i = 0; i < b.parts.size(); i++) if (!b.parts.get(i).gone && b.parts.get(i).contains(x, y, z, -0.01)) return i;
        return -1;
    }

    /** Кожен кругляк, половина, чверть — стільки чвертей, скільки треба, і вони тримаються разом */
    private static void whole(GameTestHelper h, WoodBodyEntity e, int quarters) {
        int n = (int) e.body.parts.stream().filter(p -> !p.gone && !p.leaf).count();
        h.assertTrue(n == quarters && Giant.members(e.body, 0).size() == n, "частин " + n + " замість " + quarters + ", разом " + Giant.members(e.body, 0).size());
    }

    @GameTest(template = "arena", batch = "trunk_one", timeoutTicks = 200)
    public static void oneLineThroughThickTrunk(GameTestHelper h) {
        TestWorld.calm(h);
        ServerLevel lvl = h.getLevel();
        Player p = HungryCowFellTests.axePlayer(h);
        BlockPos o = h.absolutePos(new BlockPos(5, 2, 6));
        RigidBody b = trunk(3);
        b.pos.set(o.getX(), o.getY(), o.getZ());
        b.recompute();
        WoodBodyEntity e = new WoodBodyEntity(lvl, b, WoodBodyEntity.TREE);
        lvl.addFreshEntity(e);
        p.setPos(o.getX() + 1.5, o.getY(), o.getZ() - 1.5);
        int i = part(b, 1.5, 1.5, 0.5);
        double[] r = Giant.bounds(b, i, Direction.Axis.X, 7);
        h.assertTrue(r != null && Math.abs(r[4] - r[1] - 2) < 0.01 && Math.abs(r[5] - r[2] - 2) < 0.01, "рамка не на всю товщину");
        for (int k = 0; k < 3; k++) {
            var s = BodyChop.chop(lvl, p, e, i, Direction.Axis.X, 7, 1F);
            h.assertTrue(s == Chopping.Result.STUCK && !e.isRemoved(), "удар " + (k + 1) + ": " + s);
            int notched = 0;
            for (Part q : b.parts) if (q.piece != null && q.piece.notchAt == 7) notched++;
            h.assertTrue(notched == 4, "засічка не на всіх чвертях: " + notched);
        }
        h.assertTrue(BodyChop.chop(lvl, p, e, i, Direction.Axis.X, 7, 1F) == Chopping.Result.CLEAN, "четвертий удар не дорубав");
        List<WoodBodyEntity> two = bodies(lvl, o);
        h.assertTrue(two.size() == 2 && Math.abs(wood(two) - 12) < 0.01, "кругляків " + two.size() + ", дерева " + wood(two));
        for (WoodBodyEntity q : two) whole(h, q, 8);
        two.forEach(WoodBodyEntity::discard);
        // по стику колод — теж одразу весь
        b = trunk(2);
        b.pos.set(o.getX(), o.getY(), o.getZ());
        b.recompute();
        e = new WoodBodyEntity(lvl, b, WoodBodyEntity.TREE);
        lvl.addFreshEntity(e);
        for (int k = 0; k < 4; k++) BodyChop.chop(lvl, p, e, part(b, 0.5, 1.5, 0.5), Direction.Axis.X, 16, 1F);
        two = bodies(lvl, o);
        h.assertTrue(two.size() == 2, "по стику: кругляків " + two.size());
        for (WoodBodyEntity q : two) whole(h, q, 4);
        // кругляк уздовж — на дві половини, половина — на чверті
        two.get(1).discard();
        e = two.get(0);
        p.setPos(e.body.comWorld(new Vector3d()).x, o.getY(), o.getZ() - 1.5);
        int hits = 0;
        int q0 = part(e.body, e.body.com.x, 1.5, 0.5);
        h.assertTrue(BodyChop.lineAt(e.body, q0, Direction.Axis.Z, 15.8) == 16, "лінія не стала на середину");
        while (!e.isRemoved() && hits < 9) { BodyChop.chop(lvl, p, e, q0, Direction.Axis.Z, 16, 1F); hits++; }
        two = bodies(lvl, o);
        h.assertTrue(two.size() == 2, "вздовж: " + two.size());
        for (WoodBodyEntity q : two) whole(h, q, 2);
        // не по середині: 10 пікселів від краю
        two.get(1).discard();
        e = two.get(0);
        BodyChop.chop(lvl, p, e, 0, Direction.Axis.Z, 10, 1F);
        BodyChop.chop(lvl, p, e, 0, Direction.Axis.Z, 10, 1F);
        two = bodies(lvl, o);
        h.assertTrue(two.size() == 2 && Math.abs(wood(two) - 2) < 0.01, "половина не розкололась не по середині: " + two.size());
        two.forEach(WoodBodyEntity::discard);
        h.succeed();
    }

    /** Лежить блоками: та сама одна лінія; чверть руками не витягти; поставлені руками колоди — окремі */
    @GameTest(template = "arena", batch = "trunk_one", timeoutTicks = 200)
    public static void oneLineThroughBlocks(GameTestHelper h) {
        TestWorld.calm(h);
        ServerLevel lvl = h.getLevel();
        Player p = HungryCowFellTests.axePlayer(h);
        BlockPos o = h.absolutePos(new BlockPos(5, 2, 6));
        for (BlockPos q : BlockPos.betweenClosed(o, o.offset(1, 1, 1))) {
            WoodPiece w = WoodPiece.whole(Direction.Axis.X, true, false, "spruce").heart(heart(q.getY() - o.getY(), q.getZ() - o.getZ()));
            lvl.setBlock(q, Chopping.WOOD_PILE.get().defaultBlockState(), 2 | 16);
            ((WoodPileBlockEntity) lvl.getBlockEntity(q)).setPieces(new ArrayList<>(List.of(w)));
            FallenLogs.get(lvl).mark(q);
        }
        BlockPos top = o.offset(0, 1, 0);
        WoodPiece w = ((WoodPileBlockEntity) lvl.getBlockEntity(top)).pieces().get(0);
        double[] r = Giant.bounds(lvl, top, w, Direction.Axis.X, 10);
        h.assertTrue(r != null && r[4] - r[1] == 32 && r[5] - r[2] == 32, "рамка не на всю товщину");
        p.setPos(o.getX() + 0.5, o.getY(), o.getZ() - 1.5);
        var first = Chopping.chop(lvl, p, top, 0, Direction.Axis.X, 10, 1F);
        List<WoodBodyEntity> l = bodies(lvl, o);
        h.assertTrue(first == Chopping.Result.STUCK && l.size() == 1, "перший удар: " + first + ", тіл " + l.size());
        WoodBodyEntity e = l.get(0);
        Vector3d in = e.body.toLocal(new Vector3d(o.getX() + 0.5, o.getY() + 1.5, o.getZ() + 0.5), new Vector3d());
        int i = part(e.body, in.x, in.y, in.z);
        for (int k = 0; k < 3; k++) BodyChop.chop(lvl, p, e, i, Direction.Axis.X, 10, 1F);
        l = bodies(lvl, o);
        h.assertTrue(l.size() == 2 && Math.abs(wood(l) - 8) < 0.01, "кругляків " + l.size() + ", дерева " + wood(l));
        for (WoodBodyEntity q : l) h.assertTrue(Giant.members(q.body, 0).size() == q.body.parts.size(), "кругляк не один");
        l.forEach(WoodBodyEntity::discard);
        // руками поставлені
        BlockPos m = o.offset(0, 0, 4);
        for (BlockPos q : BlockPos.betweenClosed(m, m.offset(0, 1, 1))) lvl.setBlock(q, Blocks.SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X), 3);
        p.setPos(m.getX() + 0.5, m.getY(), m.getZ() - 1.5);
        h.assertTrue(Chopping.chop(lvl, p, m.above(), 0, Direction.Axis.X, 8, 1F) == Chopping.Result.CLEAN, "поставлена колода рубається окремо");
        h.assertTrue(lvl.getBlockState(m).is(Blocks.SPRUCE_LOG), "сусідню зачепило");
        bodies(lvl, m).forEach(WoodBodyEntity::discard);
        h.succeed();
    }

    /** Голий товстий стовбур лягає блоками — і лишається одним: серцевина на місці, вдруге рубається так само */
    @GameTest(template = "arena", batch = "trunk_one_lands", timeoutTicks = 900)
    public static void landsAsOne(GameTestHelper h) {
        TestWorld.calm(h);
        ServerLevel lvl = h.getLevel();
        BlockPos o = h.absolutePos(new BlockPos(5, 2, 6));
        RigidBody b = trunk(3);
        b.pos.set(o.getX() + 0.1, o.getY() + 0.1, o.getZ());
        b.recompute();
        WoodBodyEntity e = new WoodBodyEntity(lvl, b, WoodBodyEntity.TREE);
        lvl.addFreshEntity(e);
        h.succeedWhen(() -> {
            h.assertTrue(e.isRemoved(), "ще не блоки");
            int n = 0, joined = 0;
            for (BlockPos q : BlockPos.betweenClosed(o.offset(-1, 0, -1), o.offset(4, 2, 3))) if (lvl.getBlockEntity(q) instanceof WoodPileBlockEntity pile) {
                n++;
                if (pile.pieces().size() == 1 && Giant.joined(lvl, q, pile.pieces().get(0)) && Giant.bounds(lvl, q.immutable(), pile.pieces().get(0), Direction.Axis.X, 5)[4] - Giant.bounds(lvl, q.immutable(), pile.pieces().get(0), Direction.Axis.X, 5)[1] == 32) joined++;
            }
            h.assertTrue(n == 12 && joined == 12, "блоків " + n + ", разом " + joined);
            BlockPos at = null;
            for (BlockPos q : BlockPos.betweenClosed(o.offset(-1, 1, -1), o.offset(4, 1, 3))) if (lvl.getBlockEntity(q) instanceof WoodPileBlockEntity) at = q.immutable();
            WoodBodyEntity again = Giant.raise(lvl, at, ((WoodPileBlockEntity) lvl.getBlockEntity(at)).pieces().get(0));
            boolean ok = again.kind == WoodBodyEntity.TREE && Giant.members(again.body, 0).size() == 12;
            again.discard();
            h.assertTrue(ok, "піднявся не тим самим стовбуром");
        });
    }

    private static void tree(GameTestHelper h, net.minecraft.resources.ResourceKey<net.minecraft.world.level.levelgen.feature.ConfiguredFeature<?, ?>> kind) {
        ServerLevel lvl = h.getLevel();
        BlockPos b = HungryCowGiantTests.grow(h, kind, 3);
        WoodBodyEntity e = com.gigongibus.hungrycows.fell.Felling.fellAt(lvl, b, Direction.EAST);
        h.assertTrue(e != null, "не впало");
        int logs = 0, big = 0, low = -1;
        for (int i = 0; i < e.body.parts.size(); i++) {
            Part p = e.body.parts.get(i);
            if (p.leaf) continue;
            logs++;
            if (BodyChop.pieceOf(p).heart != 0) big++;
            if (low < 0 || p.c.y < e.body.parts.get(low).c.y) low = i;
        }
        double up = e.body.parts.get(low).c.y + 1;
        int i = -1;
        for (int k = 0; k < e.body.parts.size(); k++) { Part p = e.body.parts.get(k); if (!p.leaf && BodyChop.pieceOf(p).heart != 0 && Math.abs(p.c.y - up) < 0.6 && p.kind == Part.BLOCK) { i = k; break; } }
        double[] r = Giant.bounds(e.body, i, Direction.Axis.Y, 8);
        com.mojang.logging.LogUtils.getLogger().info("[тест] {}: колод {}, чвертей {}", kind.location().getPath(), logs, big);
        boolean ok = big >= 16 && big > logs * 0.6 && r != null && Math.abs(r[3] - r[0] - 2) < 0.01 && Math.abs(r[5] - r[2] - 2) < 0.01;
        // збереження і передача гравцю тримають позначку
        byte kept = Part.load(e.body.parts.get(i).save(), lvl).heart;
        ok &= kept == e.body.parts.get(i).heart && kept != 0;
        e.discard();
        h.assertTrue(ok, "колод " + logs + ", чвертей " + big + ", рамка " + java.util.Arrays.toString(r));
        h.succeed();
    }

    @GameTest(template = "arena", batch = "trunk_one_spruce", timeoutTicks = 100)
    public static void fallenSpruceIsOne(GameTestHelper h) { tree(h, TreeFeatures.MEGA_SPRUCE); }

    @GameTest(template = "arena", batch = "trunk_one_dark", timeoutTicks = 100)
    public static void fallenDarkOakIsOne(GameTestHelper h) { tree(h, TreeFeatures.DARK_OAK); }
}
