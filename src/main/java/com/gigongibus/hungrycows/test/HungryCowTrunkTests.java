package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.Wind;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.fell.FellingCutBlockEntity;
import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.FallenLogs;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.Physics;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/** Дерево рубається де завгодно й скільки завгодно, обтесане — теж його частина, стовбур — одне ціле (Fij, 26.12) */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowTrunkTests {
    private static final Logger LOG = LogUtils.getLogger();
    private static final BlockPos BASE = new BlockPos(7, 2, 7);

    private static BlockPos start(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        HungryCowFellTests.clear(h);
        HungryCowFellTests.growOak(h, BASE, 7);
        return h.absolutePos(BASE);
    }

    /** Рубає місце pos справжніми ударами, поки не впаде (або n ударів); скільки ударів */
    private static int chop(ServerLevel lvl, Player p, BlockPos pos, int at, int n) {
        Direction.Axis axis = Felling.cutAxis(lvl, pos);
        p.moveTo(pos.getX() + 0.5 + (axis == Direction.Axis.Z ? 0 : 2.2), pos.getY() + (axis == Direction.Axis.Y ? 0 : 1), pos.getZ() + 0.5 + (axis == Direction.Axis.Z ? 2.2 : 0), axis == Direction.Axis.Z ? 180 : 90, 30);
        if (axis == Direction.Axis.X) p.moveTo(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 2.7, 180, 50);
        if (axis == Direction.Axis.Z) p.moveTo(pos.getX() + 2.7, pos.getY() + 1, pos.getZ() + 0.5, 90, 50);
        for (int i = 1; i <= n; i++) if (Chopping.chop(lvl, p, pos, 0, axis, at, 1F) == Chopping.Result.CLEAN) return i;
        return n;
    }

    private static boolean wood(BlockState s) {
        return s.is(Blocks.OAK_LOG) || s.is(Blocks.STRIPPED_OAK_LOG) || s.is(Blocks.SPRUCE_LOG) || s.is(Blocks.DARK_OAK_LOG) || s.is(Felling.FELLING_CUT.get());
    }

    private static int column(ServerLevel lvl, BlockPos base) {
        int n = 0;
        for (int y = 0; y < 30; y++) if (wood(lvl.getBlockState(base.above(y)))) n++;
        return n;
    }

    private static boolean felled(ServerLevel lvl, BlockPos p) {
        return lvl.getBlockEntity(p) instanceof FellingCutBlockEntity be && be.felled();
    }

    private static List<WoodBodyEntity> bodies(ServerLevel lvl, BlockPos c) {
        return lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(c).inflate(14, 24, 14));
    }

    private static double wood(List<WoodBodyEntity> l) {
        double v = 0;
        for (WoodBodyEntity e : l) for (Part p : e.body.parts) if (!p.gone && !p.leaf) v += p.hx * p.hy * p.hz * 8;
        return v;
    }

    private static void drop(ServerLevel lvl, BlockPos c) {
        bodies(lvl, c).forEach(WoodBodyEntity::discard);
    }

    @GameTest(template = "arena", batch = "trunk_strip", timeoutTicks = 100)
    public static void strippedFallsWithTree(GameTestHelper h) {
        BlockPos b = start(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        int tall = column(lvl, b);
        StringBuilder log = new StringBuilder();
        boolean ok = true;
        for (int k = 0; k < tall; k++) {                              // обтесати котрусь колоду — і звалити дерево
            HungryCowFellTests.clear(h);
            HungryCowFellTests.growOak(h, BASE, 7);
            BlockPos s = b.above(k);
            lvl.setBlock(s, Blocks.STRIPPED_OAK_LOG.withPropertiesOf(lvl.getBlockState(s)), 3);
            int hits = chop(lvl, p, b, 5, 90);
            int left = column(lvl, b);
            boolean bare = false;
            for (WoodBodyEntity e : bodies(lvl, b)) for (Part q : e.body.parts)
                bare |= q.kind == Part.BLOCK ? q.state.is(Blocks.STRIPPED_OAK_LOG) : !q.piece.anyBark();
            log.append(" ").append(k).append(": ударів ").append(hits).append(", лишилось ").append(left).append(", обтесана впала ").append(bare);
            ok &= left == 1 && bare && felled(lvl, b);
            drop(lvl, b);
        }
        LOG.info("[тест] strippedFallsWithTree: колод {};{}", tall, log);
        HungryCowFellTests.clear(h);
        h.assertTrue(tall >= 4 && ok, "обтесана лишилась висіти:" + log);
        h.succeed();
    }

    @GameTest(template = "arena", batch = "trunk_any", timeoutTicks = 100)
    public static void chopAnywhere(GameTestHelper h) {
        BlockPos b = start(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        int tall = column(lvl, b);
        StringBuilder log = new StringBuilder();
        boolean ok = true;
        for (int k = 0; k < tall; k++) {
            HungryCowFellTests.clear(h);
            HungryCowFellTests.growOak(h, BASE, 7);
            float dig = p.getDigSpeed(lvl.getBlockState(b.above(k)), b.above(k));       // просто зламати сокирою — не можна
            int hits = chop(lvl, p, b.above(k), 8, 90), left = column(lvl, b);
            double fell = wood(bodies(lvl, b));
            int air = HungryCowFellTests.floating(lvl, b, 7).size();
            drop(lvl, b);
            // те, що лишилось, — голий стовбур: теж рубається (з будь-якого місця)
            int low = k == 0 ? 0 : chop(lvl, p, b, 5, 90);
            double rest = wood(bodies(lvl, b));
            drop(lvl, b);
            log.append("\n  ").append(k).append(": ламається ").append(dig > 0).append(", ударів ").append(hits).append(", стоїть ").append(left).append(", упало ").append(fell)
                    .append(", листя в повітрі ").append(air).append("; далі низ: ударів ").append(low).append(", упало ").append(rest).append(", стоїть ").append(column(lvl, b));
            ok &= dig <= 0 && hits < 90 && left == k + 1 && Math.abs(fell - (tall - k - 0.5)) < 0.01 && air == 0
                    && (k == 0 || low < 90 && column(lvl, b) == 1 && Math.abs(rest - (k + 0.5 - 5 / 16.0)) < 0.01);
        }
        LOG.info("[тест] chopAnywhere: колод {}{}", tall, log);
        HungryCowFellTests.clear(h);
        h.assertTrue(ok, "не рубається де завгодно:" + log);
        h.succeed();
    }

    @GameTest(template = "arena", batch = "trunk_many", timeoutTicks = 100)
    public static void manyNotches(GameTestHelper h) {
        BlockPos b = start(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        int tall = column(lvl, b);
        // три зарубки одна над одною; дорубали нижню — падає все, з зарубками
        for (int k = 0; k < 3; k++) chop(lvl, p, b.above(k), 5, 8);
        boolean three = true;
        for (int k = 0; k < 3; k++) three &= lvl.getBlockEntity(b.above(k)) instanceof FellingCutBlockEntity be && !be.felled() && be.depth() > 2;
        chop(lvl, p, b, 5, 90);
        int left = column(lvl, b), notched = 0;
        for (WoodBodyEntity e : bodies(lvl, b)) for (Part q : e.body.parts) if (q.kind == Part.PIECE && q.piece.sy == 16 && q.piece.carve != null) notched++;
        double fell = wood(bodies(lvl, b));
        drop(lvl, b);
        HungryCowFellTests.clear(h);
        HungryCowFellTests.growOak(h, BASE, 7);
        // дорубали верхню — нижня зарубка лишається, потім падає й вона
        chop(lvl, p, b, 5, 8);
        chop(lvl, p, b.above(2), 5, 90);
        boolean low = lvl.getBlockEntity(b) instanceof FellingCutBlockEntity be && !be.felled() && be.depth() > 2;
        int stands = column(lvl, b);
        drop(lvl, b);
        chop(lvl, p, b, 5, 90);
        int end = column(lvl, b);
        LOG.info("[тест] manyNotches: три зарубки {}, після нижньої стоїть {}, упало {} з {}, із зарубками {}; верхня: нижня ціла {}, стоїть {}, потім {}",
                three, left, fell, tall, notched, low, stands, end);
        drop(lvl, b);
        HungryCowFellTests.clear(h);
        h.assertTrue(three && left == 1 && notched == 2 && Math.abs(fell - (tall - 5 / 16.0)) < 0.01, "зарубки вгорі загубились");
        h.assertTrue(low && stands == 3 && end == 1, "нижня зарубка: " + low + " " + stands + " " + end);
        h.succeed();
    }

    @GameTest(template = "arena", batch = "trunk_branch", timeoutTicks = 200)
    public static void branchesChop(GameTestHelper h) {
        BlockPos b = start(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        var feat = lvl.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getHolderOrThrow(TreeFeatures.FANCY_OAK).value();
        int cut = 0, bad = 0;
        StringBuilder log = new StringBuilder();
        for (int seed = 0; seed < 14; seed++) {
            HungryCowFellTests.clear(h);
            lvl.setBlock(b.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
            feat.place(lvl, lvl.getChunkSource().getGenerator(), RandomSource.create(seed), b);
            List<BlockPos> branch = new ArrayList<>();
            for (BlockPos q : BlockPos.betweenClosed(b.offset(-7, 0, -7), b.offset(7, 18, 7)))
                if (lvl.getBlockState(q).is(Blocks.OAK_LOG) && lvl.getBlockState(q).getValue(RotatedPillarBlock.AXIS) != Direction.Axis.Y) branch.add(q.immutable());
            if (branch.isEmpty()) continue;
            BlockPos c = branch.get(seed % branch.size());
            int tall = column(lvl, b), logs = logs(lvl, b);
            boolean can = Felling.isTrunk(lvl, c);
            int hits = chop(lvl, p, c, 8, 90);
            int now = logs(lvl, b), loose = loose(lvl, b), air = HungryCowFellTests.floating(lvl, b, 8).size();
            double fell = wood(bodies(lvl, b));
            boolean ok = can && hits < 90 && column(lvl, b) == tall && Math.abs(logs - now - fell + 0.5) < 0.01 && loose == 0 && air == 0 && felled(lvl, c);
            cut++;
            if (!ok) bad++;
            log.append("\n  ").append(seed).append(": ").append(can).append(" ударів ").append(hits).append(", стовбур ").append(tall).append("→").append(column(lvl, b)).append(", колод ").append(logs).append("→").append(now)
                    .append(", упало ").append(fell).append(", висить колод ").append(loose).append(", листя ").append(air);
            drop(lvl, b);
        }
        LOG.info("[тест] branchesChop: гілок {}, погано {}{}", cut, bad, log);
        HungryCowFellTests.clear(h);
        h.assertTrue(cut >= 6 && bad == 0, "гілки: " + cut + ", погано " + bad);
        h.succeed();
    }

    private static int logs(ServerLevel lvl, BlockPos b) {
        int n = 0;
        for (BlockPos q : BlockPos.betweenClosed(b.offset(-8, 0, -8), b.offset(8, 36, 8))) if (wood(lvl.getBlockState(q))) n++;
        return n;
    }

    private static List<String> hanging(ServerLevel lvl, BlockPos b) {
        List<String> l = new ArrayList<>();
        for (BlockPos q : BlockPos.betweenClosed(b.offset(-8, 0, -8), b.offset(8, 36, 8))) if (wood(lvl.getBlockState(q)))
            l.add(q.subtract(b).toShortString() + Felling.cutAxis(lvl, q) + (felled(lvl, q) ? "п" : ""));
        return l;
    }

    /** Колод, від яких колодами не дійти до низу стовбура */
    private static int loose(ServerLevel lvl, BlockPos b) {
        java.util.Set<BlockPos> seen = new java.util.HashSet<>(List.of(b));
        java.util.ArrayDeque<BlockPos> q = new java.util.ArrayDeque<>(seen);
        while (!q.isEmpty()) {
            BlockPos c = q.poll();
            for (BlockPos n : BlockPos.betweenClosed(c.offset(-1, -1, -1), c.offset(1, 1, 1))) if (wood(lvl.getBlockState(n)) && !seen.contains(n)) { seen.add(n.immutable()); q.add(n.immutable()); }
        }
        return logs(lvl, b) - seen.size();
    }

    /** Ряд колод на землі: перерубати дві сусідні посередині — між розрубами ціла колода */
    @GameTest(template = "arena", batch = "trunk_whole", timeoutTicks = 700)
    public static void twoHalvesMakeWholeLog(GameTestHelper h) {
        BlockPos b = start(h);
        HungryCowFellTests.clear(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        BlockState x = Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        BlockPos[] rows = { h.absolutePos(new BlockPos(4, 2, 3)), h.absolutePos(new BlockPos(4, 2, 7)), h.absolutePos(new BlockPos(4, 2, 11)) };
        // 1 — повалене дерево блоками; 2 — колоди, які поклав гравець; 3 — повалене, на початку обрубок зі зрубом (11 пікс.)
        for (int r = 0; r < 3; r++) for (int i = 0; i < 5; i++) {
            lvl.setBlock(rows[r].east(i), x, 3);
            if (r != 1) FallenLogs.get(lvl).mark(rows[r].east(i));
        }
        lvl.setBlock(rows[2], Felling.FELLING_CUT.get().defaultBlockState(), 3);
        FellingCutBlockEntity cut = (FellingCutBlockEntity) lvl.getBlockEntity(rows[2]);
        cut.start(Direction.NORTH, 5, "oak", 1, Direction.Axis.X, false);
        cut.deepen(12);
        WoodPiece butt = cut.part(true);
        lvl.setBlock(rows[2], Chopping.WOOD_PILE.get().defaultBlockState(), 3);
        ((WoodPileBlockEntity) lvl.getBlockEntity(rows[2])).setPieces(new ArrayList<>(List.of(butt)));
        FallenLogs.get(lvl).mark(rows[2]);
        String r0 = "", r1 = "";
        for (int r = 0; r < 3; r++) {
            p.moveTo(rows[r].getX() + 1, rows[r].getY(), rows[r].getZ() + 2);
            if (r < 2) r0 += Chopping.chop(lvl, p, rows[r], 0, Direction.Axis.X, 8, 1F) + " ";
            r1 += Chopping.chop(lvl, p, rows[r].east(), 0, Direction.Axis.X, r < 2 ? 8 : 5, 1F) + " ";
        }
        // фізичний стовбур: те саме
        BlockPos f = h.absolutePos(new BlockPos(4, 4, 5));
        WoodBodyEntity log = Physics.spawnLog(lvl, f, 0, 5);
        p.moveTo(log.getX() + 2, log.getY(), log.getZ() + 1);
        var c1 = BodyChop.chop(lvl, p, log, 0, Direction.Axis.X, 8, 1F);
        WoodBodyEntity big = lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(f).inflate(5, 0.9, 0.9)).stream().filter(e -> !e.isRemoved())
                .max(java.util.Comparator.comparingDouble(e -> e.body.mass)).orElseThrow();
        int from = big.body.parts.size();
        int second = 0;
        for (int i = 0; i < from; i++) if (big.body.parts.get(i).c.x < big.body.parts.get(second).c.x) second = i;
        for (int i = 0, first = second; i < from; i++) if (i != first && (second == first || big.body.parts.get(i).c.x < big.body.parts.get(second).c.x)) second = i;
        var c2 = BodyChop.chop(lvl, p, big, second, Direction.Axis.X, 8, 1F);
        int wholeBodies = 0;
        StringBuilder phys = new StringBuilder();
        for (WoodBodyEntity e : lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(f).inflate(5, 0.9, 0.9))) {
            if (e.isRemoved()) continue;
            phys.append(" [");
            for (Part q : e.body.parts) phys.append(q.kind == Part.BLOCK ? "B" : String.valueOf(q.piece.sx)).append(" ");
            phys.append("]");
            if (e.body.parts.size() == 1 && e.body.parts.get(0).kind == Part.BLOCK) wholeBodies++;
        }
        lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(f).inflate(5, 0.9, 0.9)).forEach(WoodBodyEntity::discard);
        final String cuts = r0 + "| " + r1 + "| " + c1 + " " + c2;
        final int wholeF = wholeBodies;
        h.runAfterDelay(30, () -> {
            StringBuilder s = new StringBuilder();
            boolean ok = true;
            for (int r = 0; r < 3; r++) {
                BlockPos c = rows[r];
                double v = 0;
                boolean whole = false, carved = false;
                s.append("\n  ряд ").append(r + 1).append(":");
                for (int i = -2; i < 8; i++) {
                    BlockState st = lvl.getBlockState(c.east(i));
                    if (st.is(Blocks.OAK_LOG)) { v++; s.append(" B").append(i); }
                    else if (lvl.getBlockEntity(c.east(i)) instanceof WoodPileBlockEntity pile) for (WoodPiece w : pile.pieces()) { v += w.fraction(); s.append(" ").append(w.sx).append("@").append(i); }
                }
                for (WoodBodyEntity e : lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(c).inflate(6, 1.5, 1.6))) {
                    s.append(" тіло[");
                    for (Part q : e.body.parts) {
                        v += q.hx * q.hy * q.hz * 8;
                        s.append(q.kind == Part.BLOCK ? "B" : q.piece.sx + (q.piece.carve != null ? "зруб" : "")).append(" ");
                        if (e.body.parts.size() == 1 && q.hx == 0.5 && q.hy == 0.5) whole = true;
                        if (q.kind == Part.PIECE && q.piece.carve != null) carved = true;
                    }
                    s.append("]");
                }
                double must = r < 2 ? 5 : 4 + 11 / 16.0;
                s.append(" разом ").append(v);
                ok &= Math.abs(v - must) < 0.01 && whole && (r < 2 || carved);
            }
            LOG.info("[тест] twoHalves: удари {}; фізичне:{}{}", cuts, phys, s);
            drop(lvl, b);
            HungryCowFellTests.clear(h);
            h.assertTrue(wholeF >= 1, "фізичне: між розрубами не ціла колода:" + phys);
            h.assertTrue(ok, "блоки: між розрубами не ціла колода:" + s);
            h.succeed();
        });
    }

    /** Відрубав кінець, він ліг упритул — другий розруб не «зрощує» перший */
    @GameTest(template = "arena", batch = "trunk_heal", timeoutTicks = 400)
    public static void cutNeverHeals(GameTestHelper h) {
        BlockPos b = start(h);
        HungryCowFellTests.clear(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        BlockPos[] rows = { h.absolutePos(new BlockPos(4, 2, 4)), h.absolutePos(new BlockPos(4, 2, 10)) };
        for (int r = 0; r < 2; r++) for (int i = 0; i < 5; i++) {
            lvl.setBlock(rows[r].east(i), Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X), 3);
            if (r == 0) FallenLogs.get(lvl).mark(rows[r].east(i));
        }
        for (BlockPos r : rows) { p.moveTo(r.getX() + 1, r.getY(), r.getZ() + 2); Chopping.chop(lvl, p, r, 0, Direction.Axis.X, 12, 1F); }
        h.runAfterDelay(100, () -> {
            StringBuilder s = new StringBuilder();
            for (BlockPos r : rows) { s.append(" до:").append(look(lvl, r)); p.moveTo(r.getX() + 1, r.getY(), r.getZ() + 2); Chopping.chop(lvl, p, r.east(), 0, Direction.Axis.X, 12, 1F); }
            h.runAfterDelay(20, () -> {
                boolean ok = true;
                for (BlockPos r : rows) {
                    String l = look(lvl, r);
                    s.append(" після:").append(l);
                    ok &= l.contains("12 ") && l.contains("[B]") && l.contains("4 ") && l.endsWith(" 5.0");
                }
                LOG.info("[тест] cutNeverHeals:{}", s);
                drop(lvl, b);
                HungryCowFellTests.clear(h);
                h.assertTrue(ok, "розруб зрісся:" + s);
                h.succeed();
            });
        });
    }

    private static String look(ServerLevel lvl, BlockPos r) {
        StringBuilder s = new StringBuilder();
        double v = 0;
        for (int i = -2; i < 8; i++) {
            if (lvl.getBlockState(r.east(i)).is(Blocks.OAK_LOG)) { v++; s.append("B "); }
            else if (lvl.getBlockEntity(r.east(i)) instanceof WoodPileBlockEntity pile) for (WoodPiece w : pile.pieces()) { v += w.fraction(); s.append(w.sx).append(" "); }
        }
        for (WoodBodyEntity e : lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(r).inflate(7, 1.5, 1.6))) {
            if (e.isRemoved() || e.left()) continue;
            s.append("[");
            for (int i = 0; i < e.body.parts.size(); i++) { Part q = e.body.parts.get(i); v += q.hx * q.hy * q.hz * 8; s.append(i > 0 ? " " : "").append(q.kind == Part.BLOCK ? "B" : q.piece.sx + " "); }
            s.append("]");
        }
        return s + " " + v;
    }

    /** Три колоди в ряд, перерубав середню (де попало): за 8 с усе лягло й нічого не пропало */
    @GameTest(template = "arena", batch = "trunk_three", timeoutTicks = 900)
    public static void threeInRowNothingLost(GameTestHelper h) {
        BlockPos b = start(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        int[] bad = new int[1];
        StringBuilder log = new StringBuilder();
        for (int round = 0; round < 5; round++) {
            int n = round;
            BlockPos[] rows = { h.absolutePos(new BlockPos(6, 2, 3)), h.absolutePos(new BlockPos(6, 2, 7)), h.absolutePos(new BlockPos(6, 2, 11)) };
            h.runAfterDelay(1 + n * 170, () -> {
                HungryCowFellTests.clear(h);
                for (int r = 0; r < 3; r++) {
                    for (int i = 0; i < 3; i++) lvl.setBlock(rows[r].east(i), Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X), 3);
                    p.moveTo(rows[r].getX() + 1.5, rows[r].getY() + 1, rows[r].getZ() - 1.5, 0, 30);
                    Chopping.chop(lvl, p, rows[r].east(), 0, Direction.Axis.X, 2 + n * 3 + r - (n == 4 ? 1 : 0), 0.97F);
                }
            });
            h.runAfterDelay(n * 170 + 165, () -> {
                for (BlockPos r : rows) {
                    String l = look(lvl, r);
                    if (!l.endsWith(" 3.0")) bad[0]++;
                    log.append(" | ").append(l);
                }
                log.append("\n");
            });
        }
        h.runAfterDelay(860, () -> {
            LOG.info("[тест] threeInRow: погано {}\n{}", bad[0], log);
            HungryCowFellTests.clear(h);
            h.assertTrue(bad[0] == 0, "дерево пропало: " + bad[0]);
            h.succeed();
        });
    }

    /** Дві зарубки на одній колоді, рубка біля самого стику колод, приціл через стик, розміри від краю стовбура (Fij, 26.12, «дерево — одне ціле») */
    @GameTest(template = "arena", batch = "trunk_free", timeoutTicks = 100)
    public static void noBlockLimits(GameTestHelper h) {
        BlockPos b = start(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        int tall = column(lvl, b);
        StringBuilder log = new StringBuilder();
        boolean ok = true;
        // кожен піксель висоти: падає рівно те, що вище
        for (int at : new int[]{ 1, 2, 8, 14, 15 }) {
            HungryCowFellTests.clear(h);
            HungryCowFellTests.growOak(h, BASE, 7);
            int hits = chop(lvl, p, b.above(), at, 90);
            double fell = wood(bodies(lvl, b));
            log.append("\n  висота ").append(at).append(": ударів ").append(hits).append(", упало ").append(fell);
            ok &= hits < 90 && Math.abs(fell - (tall - 1 - at / 16.0)) < 0.01;
            drop(lvl, b);
        }
        // дві на одній колоді: спершу падає по нижній (верхня їде з деревом), потім навпаки
        for (int first : new int[]{ 3, 12 }) {
            HungryCowFellTests.clear(h);
            HungryCowFellTests.growOak(h, BASE, 7);
            chop(lvl, p, b.above(), 15 - first, 9);
            chop(lvl, p, b.above(), first, 1);
            var be = (FellingCutBlockEntity) lvl.getBlockEntity(b.above());
            int two = be.cuts().size();
            be.load(be.saveWithoutMetadata());                              // і після збереження їх дві
            two = Math.min(two, be.cuts().size());
            chop(lvl, p, b.above(), first, 90);
            double fell = wood(bodies(lvl, b));
            boolean flies = false;
            for (WoodBodyEntity e : bodies(lvl, b)) for (Part q : e.body.parts) if (q.kind == Part.PIECE && q.piece.carve != null) flies |= q.piece.carve.other != null;
            boolean stays = be.felled() && be.rest().carve != null && be.rest().carve.other != null;
            log.append("\n  дві зарубки, падає по ").append(first).append(": зарубок ").append(two).append(", упало ").append(fell).append(", друга на дереві ").append(flies).append(", на пні ").append(stays);
            ok &= two == 2 && Math.abs(fell - (tall - 1 - first / 16.0)) < 0.01 && (first == 3 ? flies && !stays : stays && !flies);
            drop(lvl, b);
        }
        // приціл: зарубка під самим стиком — її бачить і сусідня колода; трохи далі — вже нова
        HungryCowFellTests.clear(h);
        HungryCowFellTests.growOak(h, BASE, 7);
        chop(lvl, p, b, 14, 5);
        Vec3 bark = new Vec3(b.getX() + 1, b.getY(), b.getZ() + 0.5);
        var above = Felling.nearCut(lvl, b.above(), bark.add(0, 17 / 16.0, 0));
        var far = Felling.nearCut(lvl, b.above(), bark.add(0, 23 / 16.0, 0));
        var below = Felling.nearCut(lvl, b, bark.add(0, 6 / 16.0, 0));
        log.append("\n  приціл: над стиком ").append(above).append(", вище ").append(far).append(", нижче ").append(below);
        ok &= new Felling.Near(b, 14).equals(above) && far == null && below == null;
        HungryCowFellTests.clear(h);
        // розміри — від краю ряду, а не блока
        BlockPos r = h.absolutePos(new BlockPos(3, 2, 3));
        for (int i = 0; i < 5; i++) lvl.setBlock(r.east(i), Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X), 3);
        WoodPiece w = Chopping.targetPieces(lvl, r.east()).get(0);
        int l = com.gigongibus.hungrycows.phys.BlockSeam.beyond(lvl, r.east(), w, Direction.Axis.X, -1), m = com.gigongibus.hungrycows.phys.BlockSeam.beyond(lvl, r.east(), w, Direction.Axis.X, 1);
        WoodBodyEntity body = Physics.spawnLog(lvl, r.above(3), 0, 5);
        int first = 0;
        for (int i = 0; i < 5; i++) if (body.body.parts.get(i).c.x < body.body.parts.get(first).c.x) first = i;
        int bl = BodyChop.beyond(body.body, first, Direction.Axis.X, -1), bm = BodyChop.beyond(body.body, first, Direction.Axis.X, 1);
        body.discard();
        log.append("\n  ряд: ").append(l).append(" / ").append(m).append(", фізичний: ").append(bl).append(" / ").append(bm);
        ok &= l == 16 && m == 48 && bl == 0 && bm == 64;
        LOG.info("[тест] noBlockLimits: колод {}{}", tall, log);
        HungryCowFellTests.clear(h);
        for (int i = 0; i < 5; i++) lvl.setBlock(r.east(i), Blocks.AIR.defaultBlockState(), 3);
        h.assertTrue(ok, "обмеження в рубці:" + log);
        h.succeed();
    }

    /** Зарубок на одній колоді — скільки завгодно; і від пня можна відрубувати далі (Fij, 26.12: «рубати можна скільки завгодно, не два») */
    @GameTest(template = "arena", batch = "trunk_unlimited", timeoutTicks = 100)
    public static void anyNumberOfNotches(GameTestHelper h) {
        BlockPos b = start(h), c = b.above();
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        int tall = column(lvl, b);
        int[] ats = { 2, 4, 6, 8, 10, 12, 14 };
        for (int at : ats) chop(lvl, p, c, at, 3);
        var be = (FellingCutBlockEntity) lvl.getBlockEntity(c);
        int many = be.cuts().size();
        be.load(be.saveWithoutMetadata());
        int saved = be.cuts().size();
        chop(lvl, p, c, 8, 90);                                             // дорубали середню: 3 лишились на пні, 3 поїхали з деревом
        double fell = wood(bodies(lvl, b));
        int onStump = 0, onTree = 0, loaded = 0;
        for (var k = be.rest().carve; k != null; k = k.other) onStump++;
        for (WoodBodyEntity e : bodies(lvl, b)) for (Part q : e.body.parts) if (q.kind == Part.PIECE && q.piece.sy < 16) {
            for (var k = q.piece.carve; k != null; k = k.other) onTree++;
            for (var k = WoodPiece.load(q.piece.save()).carve; k != null; k = k.other) loaded++;
        }
        drop(lvl, b);
        // пень 8 пікс. рубаємо далі: до 6, до 2, до 1
        StringBuilder log = new StringBuilder();
        boolean ok = true;
        for (int at : new int[]{ 6, 2, 1 }) {
            int from = be.to(), hits = chop(lvl, p, c, at, 90);
            double cut = wood(bodies(lvl, b));
            log.append(", пень ").append(from).append("→").append(be.to()).append(" ударів ").append(hits).append(" відрубано ").append(cut);
            ok &= hits < 90 && be.to() == at && Math.abs(cut - (from - at) / 16.0) < 0.01;
            drop(lvl, b);
        }
        boolean low = !Felling.isStump(lvl, c);
        LOG.info("[тест] anyNumberOfNotches: зарубок {} / після збереження {}, упало {} з {}, зрубів на пні {}, на дереві {} (збережено {}){}, низький уже ні {}", many, saved, fell, tall, onStump, onTree, loaded, log, low);
        HungryCowFellTests.clear(h);
        h.assertTrue(many == 7 && saved == 7 && Math.abs(fell - (tall - 1.5)) < 0.01 && onStump == 4 && onTree == 4 && loaded == 4, "зарубок не скільки завгодно: " + many + " " + saved + " " + onStump + " " + onTree);
        h.assertTrue(ok && low, "пень:" + log);
        h.succeed();
    }

    /** Зарубка на стику двох колод розкривається в обидві (Fij, 26.12: «рубиш на стику двох блоків — воно просто не робиться») */
    @GameTest(template = "arena", batch = "trunk_seam", timeoutTicks = 100)
    public static void notchCrossesSeam(GameTestHelper h) {
        BlockPos b = start(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        int tall = column(lvl, b);
        StringBuilder log = new StringBuilder();
        boolean ok = true;
        for (int at : new int[]{ 1, 15 }) {                                 // колода b.above(): стик під нею і над нею
            HungryCowFellTests.clear(h);
            HungryCowFellTests.growOak(h, BASE, 7);
            BlockPos c = b.above(), n = at == 1 ? b : c.above();
            chop(lvl, p, c, at, 12);
            var be = (FellingCutBlockEntity) lvl.getBlockEntity(c);
            boolean open = lvl.getBlockEntity(n) instanceof FellingCutBlockEntity o && !o.real() && o.spills().size() == 1 && o.rest().carve != null;
            // краї збігаються: висота в сусідній колоді — та сама поверхня, зсунута на 16
            float gap = 0, width = 0;
            if (lvl.getBlockEntity(n) instanceof FellingCutBlockEntity o && open) {
                o.load(o.saveWithoutMetadata());
                float[][] a = be.cuts().get(0).profile(), q = o.spills().get(0).profile();
                int k = at == 1 ? 0 : 1, sh = at == 1 ? 16 : -16;
                for (int i = 0; i < com.gigongibus.hungrycows.fell.Notch.CORNERS; i++) {
                    if (Math.abs(q[k][i]) < 17.9F && Math.abs(a[k][i]) < 17.9F) gap = Math.max(gap, Math.abs(a[k][i] + sh - q[k][i]));
                    width = Math.max(width, a[1][i] - a[0][i]);
                }
            }
            // приціл у розкритий край на сусідній колоді — та сама зарубка
            var near = Felling.nearCut(lvl, n, new Vec3(b.getX() + 1, c.getY() + at / 16.0 + (at == 1 ? -0.15 : 0.15), b.getZ() + 0.5));
            boolean whole = Felling.isTrunk(lvl, n);
            int more = chop(lvl, p, c, at, 90);
            double fell = wood(bodies(lvl, b));
            boolean goes = false;
            for (WoodBodyEntity e : bodies(lvl, b)) for (Part x : e.body.parts) if (x.kind == Part.PIECE && x.piece.sy == 16) goes |= x.piece.carve != null;
            log.append("\n  висота ").append(at).append(": сусідня відкрита ").append(open).append(", розбіжність ").append(gap).append(", ширина ").append(width)
                    .append(", приціл ").append(near).append(", ще ударів ").append(more).append(", упало ").append(fell).append(", край на дереві ").append(goes);
            ok &= open && gap < 0.01 && width > 4.5 && new Felling.Near(c, at).equals(near) && whole && more < 90 && Math.abs(fell - (tall - 1 - at / 16.0)) < 0.01 && goes == (at == 15);
            // колода, куди лише зайшов край, рубається далі, як звичайна
            if (at == 1) {
                drop(lvl, b);
                int hits = chop(lvl, p, b, 6, 90);
                double low = wood(bodies(lvl, b));
                log.append(", нижче: ударів ").append(hits).append(", упало ").append(low);
                ok &= hits < 90 && low >= 0.6;
            }
            drop(lvl, b);
        }
        LOG.info("[тест] notchCrossesSeam: колод {}{}", tall, log);
        HungryCowFellTests.clear(h);
        h.assertTrue(ok, "стик:" + log);
        h.succeed();
    }

    /** Частина стовбура вздовж не колеться — ні середня, ні крайня, ні цурпалок після розрубу посеред блока; відрубана — так (Fij, 26.12) */
    @GameTest(template = "arena", batch = "trunk_held", timeoutTicks = 100)
    public static void trunkNotSplitAlong(GameTestHelper h) {
        start(h);
        HungryCowFellTests.clear(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        BlockPos r = h.absolutePos(new BlockPos(5, 2, 7));
        for (int i = 0; i < 4; i++) lvl.setBlock(r.east(i), Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X), 3);
        p.moveTo(r.getX() + 1.5, r.getY(), r.getZ() - 1.5, 0, 30);
        var mid = Chopping.chop(lvl, p, r.east(), 0, Direction.Axis.Z, 8, 1F);
        var end = Chopping.chop(lvl, p, r, 0, Direction.Axis.Z, 8, 1F);
        // розрубали посеред блока: половинка, що лишилась на стовбурі, — теж його частина; відрубане — вже ні
        var across = Chopping.chop(lvl, p, r.east(1), 0, Direction.Axis.X, 8, 1F);
        var left = lvl.getBlockEntity(r.east(1)) instanceof com.gigongibus.hungrycows.chop.WoodPileBlockEntity ? Chopping.chop(lvl, p, r.east(1), 0, Direction.Axis.Z, 8, 1F) : null;
        for (WoodBodyEntity e : bodies(lvl, r)) e.discard();
        for (int i = 0; i < 4; i++) lvl.setBlock(r.east(i), Blocks.AIR.defaultBlockState(), 3);
        lvl.setBlock(r.east(), Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X), 3);
        var alone = Chopping.chop(lvl, p, r.east(), 0, Direction.Axis.Z, 8, 1F);
        for (WoodBodyEntity e : bodies(lvl, r)) e.discard();
        lvl.setBlock(r.east(), Blocks.AIR.defaultBlockState(), 3);
        WoodBodyEntity body = Physics.spawnLog(lvl, r, 0, 3);
        boolean held = true;
        for (int i = 0; i < 3; i++) held &= BodyChop.chop(lvl, p, body, i, Direction.Axis.Z, 8, 1F) == Chopping.Result.NONE && !body.isRemoved()
                && Chopping.onlyAcross(BodyChop.pieceOf(body.body.parts.get(i)), Direction.UP, Direction.Axis.Z, BodyChop.held(body.body, i), Chopping::unit) == Direction.Axis.X;
        body.discard();
        WoodBodyEntity one = Physics.spawnLog(lvl, r, 0, 1);
        var oneBody = BodyChop.chop(lvl, p, one, 0, Direction.Axis.Z, 8, 1F);
        LOG.info("[тест] trunkNotSplitAlong: середня {}, крайня {}, упоперек {}, половинка на стовбурі {}, сама {}; фізичний стовбур тримається {}, фізична сама {}", mid, end, across, left, alone, held, oneBody);
        for (WoodBodyEntity e : bodies(lvl, r)) e.discard();
        var no = Chopping.Result.NONE;
        h.assertTrue(mid == no && end == no && across != no && left == no && alone != no && held && oneBody != no, mid + " " + end + " " + across + " " + left + " " + alone + " " + held + " " + oneBody);
        h.succeed();
    }

    /** Справжній дуб зрубали посеред колоди: жодна частина стовбура не колеться вздовж — ні поки він фізичний, ні коли став блоками */
    @GameTest(template = "arena", batch = "trunk_held_tree", timeoutTicks = 900)
    public static void felledTrunkNotSplitAlong(GameTestHelper h) {
        BlockPos b = start(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        chop(lvl, p, b, 8, 90);
        StringBuilder log = new StringBuilder();
        boolean[] ok = { true };
        for (WoodBodyEntity e : bodies(lvl, b)) for (int i = 0; i < e.body.parts.size(); i++) {
            WoodPiece w = BodyChop.pieceOf(e.body.parts.get(i));
            if (w == null) continue;
            boolean held = BodyChop.held(e.body, i);
            log.append(" тіло ").append(w.size(w.grain)).append(held ? "+" : "−");
            ok[0] &= held;
        }
        p.moveTo(p.getX() + 6, p.getY(), p.getZ() + 6);
        h.runAfterDelay(690, () -> bodies(lvl, b).forEach(WoodBodyEntity::toBlocks));      // саме блоками вже не стає (Fij, 27.12)
        h.runAfterDelay(700, () -> {
            int n = 0;
            for (BlockPos q : BlockPos.betweenClosed(b.offset(-8, 0, -8), b.offset(8, 3, 8))) {
                if (Felling.isStump(lvl, q)) continue;
                List<WoodPiece> l = Chopping.targetPieces(lvl, q);
                if (l != null) for (WoodPiece w : l) {
                    boolean held = com.gigongibus.hungrycows.phys.BlockSeam.held(lvl, q, w);
                    log.append(" блок ").append(q.toShortString()).append(" ").append(w.size(w.grain)).append(w.grain).append(held ? "+" : "−");
                    ok[0] &= held;
                    n++;
                }
            }
            LOG.info("[тест] felledTrunkNotSplitAlong: лежить {}, тіл ще {}:{}", n, bodies(lvl, b).size(), log);
            for (WoodBodyEntity e : bodies(lvl, b)) e.discard();
            HungryCowFellTests.clear(h);
            h.assertTrue(ok[0] && n > 2, "колеться вздовж:" + log);
            h.succeed();
        });
    }

    /** Як не рубай — крізь дерево нічого не видно (Fij, 26.12): промінь ззовні завжди впирається в лицьовий бік грані, а не у вивернутий; на стику двох колод — ні щілин, ні торців */
    @GameTest(template = "arena", batch = "trunk_solid", timeoutTicks = 100)
    public static void noHolesInCutLog(GameTestHelper h) {
        var rnd = net.minecraft.util.RandomSource.create(7);
        int rays = 0, hits = 0, holes = 0, seams = 0, bad = 0, quads = 0, logs = 300;
        String worst = "";
        com.gigongibus.hungrycows.client.CarvedLog.LAP = 0;              // напуск граней зі звороту гра не малює, а промінь його бачить
        for (int k = 0; k < logs; k++) {
            int split = rnd.nextInt(4), first = 1 + rnd.nextInt(15), n = 1 + rnd.nextInt(6);      // 0 — ціла колода, 1 — пень, 2 — низ того, що впало, 3 — дві колоди одна на одній
            var one = new ArrayList<com.gigongibus.hungrycows.client.CarvedLog.Sec>();
            var two = new ArrayList<com.gigongibus.hungrycows.client.CarvedLog.Sec>();
            StringBuilder log = new StringBuilder("вид " + split);
            for (int i = 0; i < n; i++) {
                int at = i == 0 ? first : split == 3 ? 1 + rnd.nextInt(31) : rnd.nextInt(24) - 4;
                if (split == 3 && i > 0 && rnd.nextBoolean()) at = 12 + rnd.nextInt(9);
                if (i > 0 && (split == 1 && at >= first || split == 2 && at <= first) || at == 0 || at == 16) continue;
                var notch = new com.gigongibus.hungrycows.fell.Notch();
                boolean tall = rnd.nextInt(4) == 0;                  // вертикальні й скошені зруби (Fij, 27.12)
                float o6 = tall ? 11 : 6, tx = tall ? 0 : rnd.nextFloat() * 0.5F - 0.25F, tz = tall ? 0 : rnd.nextFloat() * 0.5F - 0.25F;
                double turn = rnd.nextDouble() * 6.28, spread = rnd.nextBoolean() ? 0.3 : 3;
                int strikes = i == 0 && split > 0 && split < 3 ? 26 : 1 + rnd.nextInt(26);
                for (int j = 0; j < strikes; j++) {
                    double a = turn + rnd.nextGaussian() * spread;
                    notch.strike(8 + Math.cos(a) * 40, 8 + Math.sin(a) * 40, -Math.cos(a), -Math.sin(a), 8, tall ? 0 : rnd.nextInt(3) - 1, tall, rnd);
                }
                int seed = 1 + rnd.nextInt(9999);
                float[][] pr = notch.profile(at, o6, o6, seed, tall, tx, tz), hi = split == 3 ? notch.profile(at - 16, o6, o6, seed, tall, tx, tz) : null;
                if (split < 3 || at <= 18) one.add(new com.gigongibus.hungrycows.client.CarvedLog.Sec(i == 0 && split == 2 ? null : pr[0], i == 0 && split == 1 ? null : pr[1], at));
                else { pr = notch.profile(16, o6, o6, seed, tall, tx, tz); for (int c = 0; c < com.gigongibus.hungrycows.fell.Notch.CORNERS; c++) { pr[0][c] += at - 16; pr[1][c] += at - 16; }
                    one.add(new com.gigongibus.hungrycows.client.CarvedLog.Sec(pr[0], pr[1], at)); }
                if (split == 3) {
                    float[][] lowest = notch.profile(0, o6, o6, seed, tall, tx, tz);
                    for (int c = 0; c < com.gigongibus.hungrycows.fell.Notch.CORNERS; c++) { lowest[0][c] += at - 16; lowest[1][c] += at - 16; }
                    two.add(new com.gigongibus.hungrycows.client.CarvedLog.Sec(lowest[0], lowest[1], at - 16));
                }
                log.append(", ").append(at).append("×").append(strikes);
            }
            int y0 = split == 2 ? rnd.nextInt(Math.max(1, first)) : 0, y1 = split == 1 ? 16 - rnd.nextInt(3) : 16;
            var mesh = new ArrayList<>(com.gigongibus.hungrycows.client.CarvedLog.build(one, new int[]{ 0, y0, 0, 16, y1, 16 }));
            quads += mesh.size();
            if (split == 3) {
                for (var q : com.gigongibus.hungrycows.client.CarvedLog.build(two, com.gigongibus.hungrycows.client.CarvedLog.ALL)) {
                    float[][] v = new float[4][];
                    for (int i = 0; i < 4; i++) v[i] = new float[]{ q.v()[i][0], q.v()[i][1] + 16, q.v()[i][2] };
                    mesh.add(new com.gigongibus.hungrycows.client.CarvedLog.Quad(q.d(), v, q.kind(), q.dim()));
                }
                y1 = 32;
            }
            int here = 0;
            for (int r = 0; r < 150; r++) {
                double a = rnd.nextDouble() * 6.283, up = rnd.nextDouble() * 2 - 1, c = Math.sqrt(1 - up * up);
                org.joml.Vector3d o = new org.joml.Vector3d(8 + Math.cos(a) * c * 70, 8 + up * 70, 8 + Math.sin(a) * c * 70);
                org.joml.Vector3d d = new org.joml.Vector3d(rnd.nextDouble() * 16, y0 + rnd.nextDouble() * (y1 - y0), rnd.nextDouble() * 16).sub(o).normalize();
                double best = 1e9, face = 1e9;
                boolean seam = false;
                for (var q : mesh) for (int t = 0; t < 2; t++) {
                    float[] p0 = q.v()[0], p1 = q.v()[1 + t], p2 = q.v()[2 + t];
                    org.joml.Vector3d v0 = new org.joml.Vector3d(p0[0], p0[1], p0[2]), v1 = new org.joml.Vector3d(p1[0], p1[1], p1[2]), v2 = new org.joml.Vector3d(p2[0], p2[1], p2[2]);
                    double at = org.joml.Intersectiond.intersectRayTriangle(o, d, v0, v1, v2, 1e-9);
                    if (at < 0) continue;
                    if (v1.sub(v0, new org.joml.Vector3d()).cross(v2.sub(v0, new org.joml.Vector3d())).dot(d) < 0) face = Math.min(face, at);
                    if (at >= best - 1e-4) continue;
                    best = at;
                    seam = split == 3 && q.kind() == 2 && p0[1] == 16;
                }
                rays++;
                if (best < 1e8) hits++;
                if (best < 1e8 && face > best + 1e-3) {  holes++; here++; }
                if (seam) { seams++; here++; }
            }
            if (here > bad) { bad = here; worst = log.toString(); }
        }
        com.gigongibus.hungrycows.client.CarvedLog.LAP = 0.015F;
        LOG.info("[тест] noHolesInCutLog: променів {}, у дерево {}, крізь нього {}, торець на стику {} (найгірша {}: {}), граней на колоду {}", rays, hits, holes, seams, bad, worst, quads / logs);
        h.assertTrue(hits > 20000 && holes <= 5 && seams <= 5, "дірок " + holes + ", торців на стику " + seams + ": " + worst);
        h.succeed();
    }

    /** Fij (27.12): два блоки від ніг — удар збоку; третій — згори вниз, зруб вертикальний, рубати довше; четвертого не дістає */
    @GameTest(template = "arena", batch = "trunk_high", timeoutTicks = 100)
    public static void thirdBlockVertical(GameTestHelper h) {
        BlockPos b = start(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        StringBuilder log = new StringBuilder();
        int[] hits = new int[4];
        float[][] size = new float[4][];
        boolean[] fell = new boolean[4];
        for (int k = 0; k < 4; k++) {
            HungryCowFellTests.clear(h);
            HungryCowFellTests.growOak(h, BASE, 7);
            BlockPos c = b.above(k);
            p.moveTo(b.getX() + 2.5, b.getY(), b.getZ() + 0.5, 90, 0);           // весь час стоїть на землі
            for (int i = 0; i < 6; i++) Chopping.chop(lvl, p, c, 0, Direction.Axis.Y, 8, 1F);
            size[k] = lvl.getBlockEntity(c) instanceof FellingCutBlockEntity be ? span(be) : new float[2];
            hits[k] = 6;
            while (hits[k] < 150 && !fell[k]) { hits[k]++; p.moveTo(b.getX() + 2.5, b.getY(), b.getZ() + 0.5, 78 + hits[k] * 7 % 25, 0); fell[k] = Chopping.chop(lvl, p, c, 0, Direction.Axis.Y, 8, 1F) == Chopping.Result.CLEAN; }
            log.append("\n  блок ").append(k + 1).append(": зруб заввишки ").append(size[k][0]).append(", завширшки ").append(size[k][1]).append(", впало ").append(fell[k]).append(" за ").append(hits[k]);
            drop(lvl, b);
        }
        // удари випадкові — середнє з 12 дерев
        double[] mean = new double[3];
        for (int k = 1; k < 3; k++) for (int n = 0; n < 12; n++) {
            HungryCowFellTests.clear(h);
            HungryCowFellTests.growOak(h, BASE, 7);
            int i = 0;
            do { p.moveTo(b.getX() + 2.5, b.getY(), b.getZ() + 0.5, 78 + i * 7 % 25, 0); i++; } while (Chopping.chop(lvl, p, b.above(k), 0, Direction.Axis.Y, 8, 1F) != Chopping.Result.CLEAN && i < 150);
            mean[k] += i / 12.0;
            drop(lvl, b);
        }
        log.append("\n  у середньому ударів: другий блок ").append(mean[1]).append(", третій ").append(mean[2]);
        LOG.info("[тест] thirdBlockVertical:{}", log);
        HungryCowFellTests.clear(h);
        h.assertTrue(fell[0] && fell[1] && fell[2] && !fell[3] && size[3][0] == 0, "висота:" + log);
        h.assertTrue(size[1][0] < size[1][1] && size[2][0] > size[2][1] * 1.4F, "зруб не вертикальний:" + log);
        h.assertTrue(mean[2] > mean[1] * 1.3, "над головою не довше:" + log);
        h.succeed();
    }

    /** Найбільша висота розкритого зрубу і ширина (клітинок по z — рубають зі сходу) */
    private static float[] span(FellingCutBlockEntity be) {
        var pr = be.cuts().get(0).profile();
        float high = 0;
        int z0 = 16, z1 = -1;
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) if (be.notch().isCut(x, z)) {
            z0 = Math.min(z0, z);
            z1 = Math.max(z1, z);
            for (int i : new int[]{ z * 17 + x, z * 17 + x + 1, z * 17 + x + 17, z * 17 + x + 18 }) high = Math.max(high, pr[1][i] - pr[0][i]);
        }
        return new float[]{ high, z1 - z0 + 1 };
    }

    /** Fij (27.12): сокира в правій руці б'є справа, у лівій — зліва: зруб глибший і вищий з боку руки */
    @GameTest(template = "arena", batch = "trunk_hands", timeoutTicks = 100)
    public static void handDecidesSide(GameTestHelper h) {
        BlockPos b = start(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        StringBuilder log = new StringBuilder();
        double[] side = new double[2], tilt = new double[2];
        int[] wear = new int[2];
        for (int k = 0; k < 2; k++) {
            HungryCowFellTests.clear(h);
            HungryCowFellTests.growOak(h, BASE, 7);
            var axe = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_AXE);
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, k == 0 ? axe : net.minecraft.world.item.ItemStack.EMPTY);
            p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, k == 0 ? net.minecraft.world.item.ItemStack.EMPTY : axe);
            p.moveTo(b.getX() + 0.5, b.getY(), b.getZ() - 1.5, 0, 0);            // дивиться на південь: праворуч — захід (−x)
            for (int i = 0; i < 10; i++) Chopping.chop(lvl, p, b, 0, Direction.Axis.Y, 8, 1F);
            var be = (FellingCutBlockEntity) lvl.getBlockEntity(b);
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) if (be.notch().isCut(x, z)) side[k] += (x - 7.5) / be.notch().removed();
            tilt[k] = be.cuts().get(0).tiltX();
            wear[k] = axe.getDamageValue();
            log.append(k == 0 ? " права" : "; ліва").append(": середина зрубу ").append(side[k]).append(", нахил ").append(tilt[k]).append(", знос ").append(wear[k]);
        }
        p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, net.minecraft.world.item.ItemStack.EMPTY);
        LOG.info("[тест] handDecidesSide:{}", log);
        HungryCowFellTests.clear(h);
        h.assertTrue(side[0] < -0.4 && side[1] > 0.4 && tilt[0] < -0.2 && tilt[1] > 0.2, "бік удару:" + log);
        h.assertTrue(wear[0] > 0 && wear[1] == wear[0], "знос:" + log);
        h.succeed();
    }

    /** Fij (27.12): «частина, яка ламається у дерева, що падає, — плоска»: злам нерівний і той самий на пні й на стовбурі */
    @GameTest(template = "arena", batch = "trunk_tear", timeoutTicks = 100)
    public static void brokenEndIsRough(GameTestHelper h) {
        BlockPos b = start(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        chop(lvl, p, b, 8, 90);
        var stump = ((FellingCutBlockEntity) lvl.getBlockEntity(b)).rest();
        WoodPiece top = null;
        for (WoodBodyEntity e : bodies(lvl, b)) for (Part q : e.body.parts) if (q.kind == Part.PIECE && q.piece.carve != null) top = WoodPiece.load(q.piece.save());
        h.assertTrue(top != null && stump.carve != null, "зрубу на шматках немає");
        float lo = 99, hi = -99, gap = 0;
        int n = 0;
        for (int z = 1; z < 16; z++) for (int x = 1; x < 16; x++) {
            boolean in = true;
            for (int k = 0; k < 4; k++) in &= com.gigongibus.hungrycows.fell.Notch.whole(top.carve.hi, x - k % 2, z - k / 2);
            if (!in) continue;
            float t = top.carve.hi[z * 17 + x], s = stump.carve.lo[z * 17 + x];
            lo = Math.min(lo, t);
            hi = Math.max(hi, t);
            gap = Math.max(gap, Math.abs(t - s));
            n++;
        }
        float low = 99;                                                          // чи видно це: грані йдуть нижче рівного краю
        for (var q : com.gigongibus.hungrycows.client.CarvedLog.build(List.of(new com.gigongibus.hungrycows.client.CarvedLog.Sec(null, top.carve.hi, top.carve.at)), top.carve.box))
            for (float[] v : q.v()) low = Math.min(low, v[1]);
        LOG.info("[тест] brokenEndIsRough: місць зламу {}, від {} до {} (лінія {}), розбіжність із пнем {}, найнижча грань {}", n, lo, hi, top.carve.at, gap, low);
        drop(lvl, b);
        HungryCowFellTests.clear(h);
        h.assertTrue(n >= 6 && hi - lo > 2 && gap < 0.2F && low < top.carve.at - 0.8F, "злам плоский: " + lo + "…" + hi + ", грань " + low);
        h.succeed();
    }

    private static final Direction[] SIDES = { Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST };

    /**
     * Fij (26.12): «на стику двох блоків неможливо рубати, також є місця, які не можливо розрубати». Б'ємо в кожну доступну точку дерева —
     * густо біля стиків, на будь-якій висоті, досяжній для руки, у цілому дереві, між старими зарубками й на голих пнях: кожен удар мусить щось вирубати.
     */
    private static void everywhere(GameTestHelper h, String kind, net.minecraft.resources.ResourceKey<net.minecraft.world.level.levelgen.feature.ConfiguredFeature<?, ?>> tree, int seeds) {
        BlockPos b = start(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        var rnd = RandomSource.create(5);
        int strikes = 0, lost = 0, falls = 0, spots = 0, seamHits = 0;
        java.util.Map<String, Integer> why = new java.util.TreeMap<>();
        for (int seed = 0; seed < seeds; seed++) {
            wipe(lvl, b);
            for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) lvl.setBlock(b.offset(x, -1, z), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
            lvl.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getHolderOrThrow(tree).value()
                    .place(lvl, lvl.getChunkSource().getGenerator(), RandomSource.create(seed), b);
            for (int round = 0; round < 200; round++) {
                p.getMainHandItem().setDamageValue(0);                       // ударів багато — сокира не мусить зламатись посеред тесту
                List<BlockPos> logs = new ArrayList<>();
                for (BlockPos q : BlockPos.betweenClosed(b.offset(-7, 0, -7), b.offset(7, 20, 7))) if (wood(lvl.getBlockState(q))) logs.add(q.immutable());
                if (logs.isEmpty()) break;
                // точка на бічній грані колоди: половина ударів — у межах 2 пікс. від стику
                BlockPos c = logs.get(rnd.nextInt(3) == 0 ? rnd.nextInt(logs.size()) : logs.size() - 1 - rnd.nextInt(Math.min(3, logs.size())));
                Direction.Axis axis = Felling.cutAxis(lvl, c);
                Direction side = SIDES[rnd.nextInt(4)];
                if (side.getAxis() == axis) continue;
                double along = rnd.nextBoolean() ? rnd.nextDouble() : rnd.nextBoolean() ? rnd.nextDouble() * 0.125 : 1 - rnd.nextDouble() * 0.125, over = 0.1 + rnd.nextDouble() * 0.8;
                double[] at = new double[3];
                at[side.getAxis().ordinal()] = side.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
                at[axis.ordinal()] = along;
                at[3 - side.getAxis().ordinal() - axis.ordinal()] = over;
                Vec3 hit = new Vec3(c.getX() + at[0], c.getY() + at[1], c.getZ() + at[2]);
                if (!lvl.getBlockState(c.relative(side)).isAir()) continue;
                // очі — збоку, до 4,4 бл. від точки (ноги можуть бути і значно нижче)
                double far = 1.2 + rnd.nextDouble() * 1.8, low = axis == Direction.Axis.Y ? rnd.nextDouble() * 1.3 : -rnd.nextDouble() * 2;
                Vec3 eye = hit.add(side.getStepX() * far, -low, side.getStepZ() * far), look = hit.subtract(eye).normalize();
                var ray = lvl.clip(new net.minecraft.world.level.ClipContext(eye, hit.add(look.scale(0.05)), net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, p));
                if (ray.getType() == net.minecraft.world.phys.HitResult.Type.MISS || !ray.getBlockPos().equals(c)) continue;
                if (ray.getDirection().getAxis() == axis) continue;          // зріз пня — ламається
                boolean thin = lvl.getBlockEntity(c) instanceof FellingCutBlockEntity be0 && be0.felled() && !be0.stumpChops() && Felling.aimAt(lvl, c, hit) == null;
                if (thin) { lvl.setBlock(c, Blocks.AIR.defaultBlockState(), 3); continue; }       // останній піксель (на землі чи гілки) ламається
                spots++;
                p.moveTo(eye.x, eye.y - p.getEyeHeight(), eye.z, (float) Math.toDegrees(Math.atan2(-look.x, look.z)), (float) -Math.toDegrees(Math.asin(look.y)));
                for (int again = rnd.nextInt(4) == 0 ? 45 : 1 + rnd.nextInt(6); again > 0 && !lvl.getBlockState(c).isAir(); again--) {
                    Felling.Near n = Felling.aimAt(lvl, c, ray.getLocation());
                    double was = n != null && lvl.getBlockEntity(n.pos()) instanceof FellingCutBlockEntity be ? be.cuts().stream().mapToDouble(FellingCutBlockEntity.Cut::depth).sum() : 0;
                    var stood = hanging(lvl, b);
                    var r = n == null ? Chopping.Result.NONE : Chopping.chop(lvl, p, n.pos(), 0, Felling.cutAxis(lvl, n.pos()), n.at(), 1F);
                    // велетень великий: удар над головою часом нічого не вибирає — кілька ударів
                    for (int k = 0; k < 8 && r == Chopping.Result.STUCK && lvl.getBlockEntity(n.pos()) instanceof FellingCutBlockEntity g && g.giant()
                            && g.cuts().stream().mapToDouble(FellingCutBlockEntity.Cut::depth).sum() <= was; k++)
                        r = Chopping.chop(lvl, p, n.pos(), 0, Felling.cutAxis(lvl, n.pos()), n.at(), 1F);
                    strikes++;
                    if (along < 0.13 || along > 0.87) seamHits++;
                    boolean done = r == Chopping.Result.CLEAN || r == Chopping.Result.STUCK && lvl.getBlockEntity(n.pos()) instanceof FellingCutBlockEntity be
                            && be.cuts().stream().mapToDouble(FellingCutBlockEntity.Cut::depth).sum() > was;
                    if (r == Chopping.Result.CLEAN) {
                        falls++;
                        drop(lvl, b);
                        if (loose(lvl, b) > 0) why.merge("висить після падіння: удар " + n + " " + axis + ", було " + stood + ", лишилось " + hanging(lvl, b), 1, Integer::sum);
                    }
                    if (!done && lvl.getBlockEntity(n == null ? c : n.pos()) instanceof FellingCutBlockEntity whole && whole.cuts().stream().anyMatch(q -> q.depth() >= 16)) break;   // велика ялина: цей стовбур перерубано, тримають інші
                    if (!done) {
                        lost++;
                        var be = lvl.getBlockEntity(c) instanceof FellingCutBlockEntity f ? f : null;
                        why.merge((n == null ? "нема куди" : String.valueOf(r)) + (be == null ? " колода" : be.felled() ? " пень" + (be.to() - be.from()) : " зарубка") + " вісь " + axis, 1, Integer::sum);
                    }
                    if (done && r == Chopping.Result.CLEAN || !done) break;
                }
            }
        }
        LOG.info("[тест] everywhere {}: точок {}, ударів {}, біля стиків {}, впало {}, пропало {} {}", kind, spots, strikes, seamHits, falls, lost, why);
        wipe(lvl, b);
        HungryCowFellTests.clear(h);
        h.assertTrue(strikes > 100 && (falls > 0 || kind.startsWith("велетень")) && lost == 0 && why.isEmpty(), kind + ": пропало ударів " + lost + " з " + strikes + " " + why);
        h.succeed();
    }

    /** Голий пень на 2–3 колоди (Fij, 26.12): сам від часу не падає (крони, що тягне вниз, немає); перерубав — верх злітає й лягає, а не зависає навскіс */
    @GameTest(template = "arena", batch = "trunk_bare", timeoutTicks = 700)
    public static void bareStumpFallsOnlyWhenCut(GameTestHelper h) {
        BlockPos b = start(h);
        HungryCowFellTests.clear(h);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        noWalls(h);
        var rnd = RandomSource.create(11);
        BlockPos[] at = { b.offset(-4, 0, -4), b.offset(4, 0, -4), b.offset(-4, 0, 4), b.offset(4, 0, 4) };
        int early = 0;
        for (int i = 0; i < 4; i++) {
            int tall = 2 + i % 2;
            // пень — як після падіння: дерево росло, верх зрубано; лишились голі колоди із зарубкою
            for (int y = 0; y < tall; y++) lvl.setBlock(at[i].above(y), Blocks.OAK_LOG.defaultBlockState(), 3);
            lvl.setBlock(at[i].below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
            lvl.setBlock(at[i], Felling.FELLING_CUT.get().defaultBlockState(), 3);
            var be = (FellingCutBlockEntity) lvl.getBlockEntity(at[i]);
            be.start(Direction.EAST, 8, "oak", 1, Direction.Axis.Y, false);
            while (be.depth() < 11.3F) {
                around(p, at[i], rnd.nextDouble() * 6.28);
                float was = be.depth();
                if (Chopping.chop(lvl, p, at[i], 0, Direction.Axis.Y, 8, 0.6F) == Chopping.Result.CLEAN || be.depth() <= was) { early++; break; }
            }
            be.standFor(1);
        }
        int early1 = early;
        h.runAfterDelay(100, () -> {
            int alone = 0;
            for (BlockPos q : at) if (felled(lvl, q)) alone++;
            for (BlockPos q : at) for (int k = 0; k < 40 && !felled(lvl, q); k++) { around(p, q, k); Chopping.chop(lvl, p, q, 0, Direction.Axis.Y, 8, 1F); }
            p.moveTo(b.getX() + 0.5, b.getY(), b.getZ() + 0.5);
            int before = early0(lvl, at);
            int al = alone;
            h.runAfterDelay(400, () -> {
                StringBuilder log = new StringBuilder();
                int hang = 0;
                for (WoodBodyEntity e : bodies(lvl, b)) {
                    double flat = 0, low = e.getY() - b.getY();                    // котрась грань рівно донизу — лежить чи стоїть
                    for (int k = 0; k < 3; k++) flat = Math.max(flat, Math.abs(e.body.q.transform(new org.joml.Vector3d(k == 0 ? 1 : 0, k == 1 ? 1 : 0, k == 2 ? 1 : 0)).y));
                    double tilt = Math.toDegrees(Math.acos(Math.min(1, flat)));
                    log.append(String.format(" [нахил %.0f°, висота %.2f, спить %s, місце %.1f %.1f, куди %.1f %.1f]", tilt, low, e.body.asleep, e.getX() - b.getX(), e.getZ() - b.getZ(), e.body.fallDir.x, e.body.fallDir.z));
                    if (tilt > 12) hang++;
                }
                LOG.info("[тест] bareStumpFallsOnlyWhenCut: зарано {}, саме впало {}, перерубано {}, косо лежать {}:{}", early1, al, before, hang, log);
                drop(lvl, b);
                HungryCowFellTests.clear(h);
                for (BlockPos q : at) for (int y = 0; y < 3; y++) lvl.setBlock(q.above(y), Blocks.AIR.defaultBlockState(), 3);
                h.assertTrue(early1 == 0 && al == 0 && before == 4, "пень упав сам: " + early1 + " " + al + " " + before);
                h.assertTrue(hang == 0, "висить навскіс:" + log);
                h.succeed();
            });
        });
    }

    private static int early0(ServerLevel lvl, BlockPos[] at) {
        int n = 0;
        for (BlockPos q : at) if (felled(lvl, q)) n++;
        return n;
    }

    private static void around(Player p, BlockPos c, double a) {
        p.moveTo(c.getX() + 0.5 + Math.cos(a) * 2, c.getY(), c.getZ() + 0.5 + Math.sin(a) * 2, (float) Math.toDegrees(Math.atan2(Math.cos(a), -Math.sin(a))), 30);
    }

    private static void wipe(ServerLevel lvl, BlockPos b) {
        drop(lvl, b);
        for (BlockPos q : BlockPos.betweenClosed(b.offset(-7, 0, -7), b.offset(7, 34, 7))) {
            BlockState s = lvl.getBlockState(q);
            if (wood(s) || s.is(net.minecraft.tags.BlockTags.LEAVES)) lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 18);
        }
    }

    @GameTest(template = "arena", batch = "trunk_all_oak", timeoutTicks = 200)
    public static void everywhereOak(GameTestHelper h) { everywhere(h, "дуб", TreeFeatures.OAK, 5); }

    @GameTest(template = "arena", batch = "trunk_all_fancy", timeoutTicks = 200)
    public static void everywhereFancyOak(GameTestHelper h) { everywhere(h, "великий дуб", TreeFeatures.FANCY_OAK, 5); }

    @GameTest(template = "arena", batch = "trunk_all_spruce", timeoutTicks = 200)
    public static void everywhereSpruce(GameTestHelper h) { everywhere(h, "ялина", TreeFeatures.SPRUCE, 5); }

    @GameTest(template = "arena", batch = "trunk_all_mega", timeoutTicks = 200)
    public static void everywhereBigSpruce(GameTestHelper h) { everywhere(h, "велетень-ялина", TreeFeatures.MEGA_SPRUCE, 2); }

    @GameTest(template = "arena", batch = "trunk_all_dark", timeoutTicks = 200)
    public static void everywhereDarkOak(GameTestHelper h) { everywhere(h, "велетень — темний дуб", TreeFeatures.DARK_OAK, 5); }

    /** Повалений стовбур рубається, хоч як він лежить: над ямкою, на гілках, похило; а стик, у який уже били, не губиться, коли приціл з'їхав */
    @GameTest(template = "arena", batch = "trunk_all_lying", timeoutTicks = 100)
    public static void lyingTrunkChopsAnywhere(GameTestHelper h) {
        BlockPos b = start(h);
        wipe(h.getLevel(), b);
        var lvl = h.getLevel();
        var p = HungryCowFellTests.axePlayer(h);
        BlockState x = Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        StringBuilder bad = new StringBuilder();
        var no = Chopping.Result.NONE;
        // кожен піксель ряду, що висить над порожнечею
        BlockPos r = b.offset(-2, 1, 0);
        for (int i = 0; i < 4; i++) for (int at = i == 0 ? 1 : 0; at <= 16; at++) {
            if (i == 3 && at == 16) continue;
            for (int k = 0; k < 4; k++) { lvl.setBlock(r.east(k), x, 3); FallenLogs.get(lvl).mark(r.east(k)); }
            p.moveTo(r.getX() + i + 0.5, r.getY() - 1, r.getZ() - 1.5, 0, 0);
            var res = Chopping.chop(lvl, p, r.east(i), 0, Direction.Axis.X, at, 1F);
            if (res == no || res == Chopping.Result.STUCK) bad.append(" висить ").append(i).append("/").append(at).append(" ").append(res);
            drop(lvl, b);
            for (int k = 0; k < 4; k++) lvl.setBlock(r.east(k), Blocks.AIR.defaultBlockState(), 3);
        }
        // два слабкі удари: у стик і за 2 пікс. від нього
        for (int k = 0; k < 4; k++) lvl.setBlock(r.east(k), x, 3);
        p.moveTo(r.getX() + 1.5, r.getY(), r.getZ() - 1.5, 0, 0);
        var w1 = Chopping.chop(lvl, p, r.east(), 0, Direction.Axis.X, 16, 0.6F);
        var w2 = Chopping.chop(lvl, p, r.east(2), 0, Direction.Axis.X, 2, 0.6F);
        if (w1 != Chopping.Result.STUCK || w2 != Chopping.Result.CLEAN) bad.append(" стик ").append(w1).append(" ").append(w2);
        drop(lvl, b);
        for (int k = 0; k < 4; k++) lvl.setBlock(r.east(k), Blocks.AIR.defaultBlockState(), 3);
        // фізичний стовбур за будь-якого нахилу, кожен піксель
        for (int tilt : new int[]{ 0, 30, 50, 70, 90 }) for (int at = 0; at <= 16; at++) {
            WoodBodyEntity body = Physics.spawnLog(lvl, r.above(2), 0, 3);
            body.body.q.rotateLocalZ(Math.toRadians(tilt));
            body.body.updateWorld();
            var c = body.body.toWorld(body.body.parts.get(1).c.x, body.body.parts.get(1).c.y, body.body.parts.get(1).c.z, new org.joml.Vector3d());
            p.moveTo(c.x, c.y - 1.6, c.z - 2, 0, 0);
            var res = BodyChop.chop(lvl, p, body, 1, Direction.Axis.X, at, 1F);
            var axis = Chopping.onlyAcross(BodyChop.pieceOf(Part.log(x, new org.joml.Vector3d(), null)), Direction.NORTH, null, true, Chopping::unit);
            if (res == no || res == Chopping.Result.STUCK || axis != Direction.Axis.X) bad.append(" нахил ").append(tilt).append("/").append(at).append(" ").append(res);
            drop(lvl, b);
            body.discard();
        }
        LOG.info("[тест] lyingTrunkChopsAnywhere: не рубається:{}", bad.isEmpty() ? " нічого" : bad);
        h.assertTrue(bad.isEmpty(), "не рубається:" + bad);
        h.succeed();
    }

    // ---- куди падає (Fij, 26.12): до зарубки, а штовхнули — куди штовхнули; не скаче й не перекидається назад ----

    private static final int DIR_TICKS = 130;

    /** Один випадок: дерево зрубали чи повалили кулаком; куди мало впасти, куди впало, чи скакало */
    private static final class Fall {
        WoodBodyEntity e;
        Vec3 want, center;
        String name;
        double plan, off, rise, bounce, low = 1e9, back;
        boolean flat, done;
        int age;
        double tall;
        org.joml.Vector3d axis;
        final StringBuilder trace = new StringBuilder();

        void look() {
            var b = e.body;
            if (e.isRemoved() || b.mass <= 0) { done = true; return; }
            var up = b.q.transform(new org.joml.Vector3d(0, 1, 0));
            var com = b.comWorld(new org.joml.Vector3d());
            if (tall == 0) { tall = com.y - center.y; axis = b.toLocal(new org.joml.Vector3d(center.x, center.y, center.z), new org.joml.Vector3d()); }
            var butt = b.toWorld(axis.x, axis.y, axis.z, new org.joml.Vector3d());         // середина стовбура на висоті зрубу
            low = Math.min(low, com.y);
            if (++age % 6 == 0) trace.append(String.format(" [%.0f°/%.0f низ %.1f центр %.1f/%.1f к%d%s]", Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, up.y)))), off, butt.y - center.y, com.y - center.y,
                    (com.x - center.x) * want.x + (com.z - center.z) * want.z, b.parts.stream().filter(q -> !q.gone && !q.leaf).count(), b.hinged ? " ш" : b.asleep ? " спить" : ""));
            bounce = Math.max(bounce, com.y - low);
            rise = Math.max(rise, butt.y - center.y);
            back = (com.x - center.x) * want.x + (com.z - center.z) * want.z;
            flat = up.y < 0.5;
            double k = Math.hypot(up.x, up.z);
            if (k > 0.05) off = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, (up.x * want.x + up.z * want.z) / k))));
        }
    }

    private static Fall falling(GameTestHelper h, int i, boolean push) {
        var lvl = h.getLevel();
        BlockPos b = h.absolutePos(BASE);
        wipe(lvl, b);
        HungryCowFellTests.clear(h);
        lvl.setBlock(b.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
        var key = i % 3 == 0 ? TreeFeatures.OAK : i % 3 == 1 ? TreeFeatures.FANCY_OAK : TreeFeatures.SPRUCE;
        lvl.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getHolderOrThrow(key).value()
                .place(lvl, lvl.getChunkSource().getGenerator(), RandomSource.create(500 + i), b);
        Wind.set(lvl, i * 1.7, i % 2 == 0);
        var p = HungryCowFellTests.axePlayer(h);
        double side = Math.toRadians(i * 45 + (i % 4) * 7);
        Fall f = new Fall();
        for (int k = 0; k < 120 && !felled(lvl, b); k++) {
            if (push && lvl.getBlockEntity(b) instanceof FellingCutBlockEntity be && be.depth() >= 8.3F) break;
            around(p, b, side);
            Chopping.chop(lvl, p, b, 0, Direction.Axis.Y, 5 + i % 7, push ? 0.5F : 1F);
        }
        f.want = new Vec3(Math.cos(side), 0, Math.sin(side));
        if (push && !felled(lvl, b)) {                                    // штовхає: навпроти зарубки, збоку, з другого боку, з боку зарубки
            double from = side + new double[]{ Math.PI, Math.PI / 2, -Math.PI / 2, 0, 2.4 }[i % 5];
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            around(p, b, from);
            f.want = new Vec3(-Math.cos(from), 0, -Math.sin(from));
            for (int k = 0; k < 200 && lvl.getBlockEntity(b) instanceof FellingCutBlockEntity be && !be.felled(); k++) { be.lastPush = -100; Felling.push(lvl, p, b); }
        }
        p.moveTo(b.getX() + 0.5, b.getY() + 40, b.getZ() + 0.5);
        f.name = new String[]{ "дуб", "великий", "ялина" }[i % 3] + (push ? " кулак" + i % 5 : "") + " " + (int) Math.toDegrees(side);
        for (WoodBodyEntity e : bodies(lvl, b)) if (e.body.hinged) f.e = e;
        if (f.e == null) return null;
        var d = f.e.body.fallDir;
        f.plan = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, d.x * f.want.x + d.z * f.want.z))));
        f.center = new Vec3(b.getX() + 0.5, f.e.body.pivot.y, b.getZ() + 0.5);
        return f;
    }

    /** Без скляної огорожі майданчика: дерево, що сперлось на неї, лежало б косо */
    private static void noWalls(GameTestHelper h) {
        for (int x = 0; x < 15; x++) for (int z = 0; z < 15; z++) if (x == 0 || z == 0 || x == 14 || z == 14) for (int y = 2; y < 5; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
    }

    private static void directions(GameTestHelper h, boolean push, int cases) {
        start(h);
        noWalls(h);
        List<BlockPos> floor = new ArrayList<>();                         // довге дерево падає за майданчик — там земля нижча: рівна підлога
        for (int x = -14; x < 29; x++) for (int z = -14; z < 29; z++) {
            BlockPos q = h.absolutePos(new BlockPos(x, 1, z));
            if (h.getLevel().getBlockState(q).isAir()) { floor.add(q); h.getLevel().setBlock(q, Blocks.STONE.defaultBlockState(), 2); }
        }
        List<Fall> all = new ArrayList<>();
        Fall[] now = new Fall[1];
        int[] n = { 0, 0 };
        h.onEachTick(() -> {
            if (now[0] != null) now[0].look();
            if (now[0] != null && !now[0].done && n[1]++ < DIR_TICKS) return;
            n[1] = 0;
            if (n[0] < cases) {
                now[0] = falling(h, n[0]++, push);
                if (now[0] != null) all.add(now[0]);
                return;
            }
            if (n[0]++ > cases) return;
            now[0] = null;
            int bad = 0;
            StringBuilder log = new StringBuilder();
            for (Fall f : all) {
                boolean wrong = f.plan > 20 || f.off > 35 || f.back < 0.5 || f.bounce > Math.max(0.5, f.tall * 0.15) || f.rise > Math.max(0.8, f.tall * 0.4) || !f.flat;
                if (wrong) bad++;
                log.append(String.format("%n   %s%s: задумано хибно на %.0f°, лягло на %.0f°, центр уперед %.1f, підскок %.2f, низ угору %.2f, лежить %s", wrong ? "! " : "", f.name, f.plan, f.off, f.back, f.bounce, f.rise, f.flat)).append(wrong ? f.trace : "");
            }
            LOG.info("[тест] directions {}: {} випадків, погано {}{}", push ? "кулак" : "сокира", all.size(), bad, log);
            wipe(h.getLevel(), h.absolutePos(BASE));
            HungryCowFellTests.clear(h);
            for (BlockPos q : floor) h.getLevel().setBlock(q, Blocks.AIR.defaultBlockState(), 2);
            Wind.set(h.getLevel(), 0, true);
            if (all.size() < cases || bad > cases / 10) h.fail("не туди чи скаче: " + bad + " з " + all.size());
            else h.succeed();
        });
    }

    @GameTest(template = "arena", batch = "trunk_dir", timeoutTicks = 6000)
    public static void fallsTowardNotch(GameTestHelper h) { directions(h, false, 32); }

    @GameTest(template = "arena", batch = "trunk_dir_push", timeoutTicks = 6000)
    public static void fallsWherePushed(GameTestHelper h) { directions(h, true, 30); }

    // Fij (30.12): удар — рівно під прицілом, хоч як навскіс стоїш; рубати можна лише приблизно за блок від стовбура
    @GameTest(template = "arena", batch = "trunk_aim", timeoutTicks = 60)
    public static void hitsWhereAimed(GameTestHelper h) {
        double worst = 0, drift = 0;
        String where = "";
        for (boolean big : new boolean[]{ false, true }) for (int hand = -1; hand <= 1; hand++) for (int deg = -60; deg <= 60; deg += 10) for (int k = 2; k <= 6; k++) {
            int s = big ? 32 : 16;
            double t = Math.toRadians(deg), dx = Math.cos(t), dz = Math.sin(t), z = s * k / 8.0, sum = 0;
            var notch = new com.gigongibus.hungrycows.fell.Notch();
            if (big) notch.load(new long[16], 0);
            var rnd = net.minecraft.util.RandomSource.create(deg * 31L + k);
            for (int i = 0; i < 6; i++) {
                var c = notch.strike(-dx * 30, z - dz * 30, dx, dz, big ? 3 : 8, hand, false, rnd);
                double off = c == null ? 0 : c.x * dz - (c.y - z) * dx;
                sum += off / 6;
                if (i == 0 && Math.abs(off) > worst) { worst = Math.abs(off); where = (big ? "велетень " : "") + deg + "°, місце " + z; }
            }
            if (k > 2 && k < 6) drift = Math.max(drift, Math.abs(sum));
        }
        // відстань: впритул, сусідній блок, за блок, далі
        var lvl = h.getLevel();
        BlockPos b = h.absolutePos(new BlockPos(7, 2, 7));
        HungryCowFellTests.clear(h);
        for (int i = 0; i < 4; i++) lvl.setBlock(b.offset(i & 1, 0, i >> 1), net.minecraft.world.level.block.Blocks.SPRUCE_LOG.defaultBlockState(), 2);
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(lvl, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "gap"));
        double[] gaps = new double[4];
        double[] xs = { 2.3, 2.5, 3.3, 4.5 };
        for (int i = 0; i < 4; i++) { p.moveTo(b.getX() + xs[i], b.getY(), b.getZ() + 0.5); gaps[i] = Felling.gap(p, lvl, b.east()); }
        // висота зрубу — точна там, де влучив, а не посередині стовбура
        double high = 0;
        for (int hand = -1; hand <= 1; hand += 2) for (int z = 2; z <= 14; z += 3) {
            lvl.setBlock(b, Felling.FELLING_CUT.get().defaultBlockState(), 2);
            var be = (com.gigongibus.hungrycows.fell.FellingCutBlockEntity) lvl.getBlockEntity(b);
            be.strike(-30, z, 1, 0, 8, hand, false, lvl.random);
            var c = be.cuts().get(0);
            float[][] f = c.profile();
            high = Math.max(high, Math.abs((f[0][z * 17] + f[1][z * 17]) / 2 - c.at()));
            lvl.setBlock(b, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
        }
        // що глибше вирубано, то ближче можна стояти (Fij, 31.12)
        lvl.setBlock(b, Felling.FELLING_CUT.get().defaultBlockState(), 2);
        var deep = (com.gigongibus.hungrycows.fell.FellingCutBlockEntity) lvl.getBlockEntity(b);
        double last = Felling.STAND_MIN;
        StringBuilder mins = new StringBuilder();
        for (int i = 0; i < 40 && (deep.cuts().isEmpty() || deep.cuts().get(0).depth() < 10); i++) {
            deep.strike(-30, 8, 1, 0, 8, 0, false, lvl.random);
            double m = Felling.standMin(lvl, b);
            if (i % 5 == 0) mins.append(String.format(java.util.Locale.ROOT, "%.1f → %.2f; ", deep.cuts().get(0).depth(), m));
            h.assertTrue(m <= last + 1e-9, "глибше, а стояти треба далі: " + m);
            last = m;
        }
        LOG.info("[тест] стояти ближче (вирубано з 16 → бл. до кори): {}", mins);
        h.assertTrue(last == Felling.STAND_DEEP && Felling.standMin(lvl, b.above(2)) == Felling.STAND_MIN, "глибокий зруб " + last);
        lvl.setBlock(b, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
        h.assertTrue(high < 1.6, "зруб вище чи нижче прицілу на " + high);
        HungryCowFellTests.clear(h);
        LOG.info("[тест] hitsWhereAimed: перший удар щонайбільше {} пікс. від прицілу ({}), за 6 ударів у середньому до {}; відстані {}", worst, where, drift, java.util.Arrays.toString(gaps));
        h.assertTrue(worst < 1.5 && drift < 4, "удар повз приціл: " + worst + " (" + where + "), " + drift);
        h.assertTrue(gaps[1] < Felling.STAND_MIN && gaps[2] > Felling.STAND_MIN && gaps[2] < Felling.STAND_MAX && gaps[3] > Felling.STAND_MAX, "відстань " + java.util.Arrays.toString(gaps));
        h.succeed();
    }
}
