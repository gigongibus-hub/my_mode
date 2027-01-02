package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.phys.Physics;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.gigongibus.hungrycows.phys.WoodPlacing;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Розкладання шматків (Fij, 24.12): звичайною купою, різними боками; присівши — стоячи або складає далі. І що падаюче дерево не ламає камінь, цеглу, мідь */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowPlaceTests {
    private static final Logger LOG = LogUtils.getLogger();
    private static final WoodPiece QUARTER = new WoodPiece(0, 0, 0, 8, 16, 8, Direction.Axis.Y);

    private static Player player(GameTestHelper h, WoodPiece w, int count) {
        var p = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "place"));
        p.getAbilities().instabuild = false;
        p.setItemInHand(InteractionHand.MAIN_HAND, WoodPieceItem.of(w).copyWithCount(count));
        return p;
    }

    /** Стає в from (координати майданчика) і дивиться в at */
    private static void look(GameTestHelper h, Player p, Vec3 from, Vec3 at) {
        BlockPos o = h.absolutePos(BlockPos.ZERO);
        Vec3 f = from.add(o.getX(), o.getY(), o.getZ());
        p.moveTo(f.x, f.y, f.z, 0, 0);
        p.lookAt(EntityAnchorArgument.Anchor.EYES, at.add(o.getX(), o.getY(), o.getZ()));
    }

    private static boolean put(Player p, boolean sneak) {
        p.setShiftKeyDown(sneak);
        boolean ok = WoodPlacing.place(p, p.getMainHandItem(), WoodPlacing.blockUnderLook(p));
        p.setShiftKeyDown(false);
        return ok;
    }

    private static List<WoodBodyEntity> bodies(GameTestHelper h) {
        var l = new ArrayList<>(h.getLevel().getEntitiesOfClass(WoodBodyEntity.class, new AABB(h.absolutePos(BlockPos.ZERO), h.absolutePos(new BlockPos(14, 10, 14)))));
        l.sort(java.util.Comparator.comparingInt(WoodBodyEntity::getId));
        return l;
    }

    private static Vector3d com(WoodBodyEntity e) { return e.body.comWorld(new Vector3d()); }

    private static double height(WoodBodyEntity e) { double[] b = e.body.aabb(); return b[4] - b[1]; }

    private static void clear(GameTestHelper h) {
        bodies(h).forEach(WoodBodyEntity::discard);
        for (int x = 1; x < 14; x++) for (int z = 1; z < 14; z++) for (int y = 2; y < 6; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
        h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(h.absolutePos(new BlockPos(7, 3, 7))).inflate(9)).forEach(net.minecraft.world.entity.Entity::discard);
    }

    private static WoodPileBlockEntity pile(GameTestHelper h, BlockPos b) { return h.getBlockEntity(b) instanceof WoodPileBlockEntity p ? p : null; }

    /** Де кора й розкол (щоб порівняти, котрим боком лежить) */
    private static String side(WoodPiece w) { return java.util.Arrays.toString(w.faces); }

    // 1. Просто ПКМ: звичайна купа (не фізичне тіло), лежачи вздовж погляду, рівно по сітці, а боки різні; трава не заважає
    @GameTest(template = "arena", batch = "chop_place", timeoutTicks = 60)
    public static void looseRandomSides(GameTestHelper h) {
        TestWorld.calm(h);
        // четвертинка: дві сусідні грані з корою, дві — розкол
        WoodPiece bark = WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.OAK).split(Direction.Axis.X, 8, 0)[0].split(Direction.Axis.Z, 8, 0)[0];
        var p = player(h, bark, 64);
        h.setBlock(new BlockPos(11, 1, 7), Blocks.GRASS_BLOCK);
        h.setBlock(new BlockPos(11, 2, 7), Blocks.GRASS);
        int ok = 0, bad = 0, n = 0;
        java.util.Map<String, Integer> sides = new java.util.TreeMap<>();
        for (int i = 0; i < 5; i++) {
            BlockPos cell = new BlockPos(3 + i * 2, 2, 7);
            boolean ew = i % 2 == 1;                                         // дивиться то на південь, то на схід
            for (int k = 0; k < 4; k++) {
                double side = k % 2 == 0 ? -0.25 : 0.25;                 // два на землю, два зверху на них
                Vec3 at = Vec3.atBottomCenterOf(cell).add(ew ? 0 : side, k < 2 ? 0 : 0.5, ew ? side : 0);
                look(h, p, ew ? at.add(-1.2, 0.6, 0) : at.add(0, 0.6, -1.2), at);
                if (put(p, false)) ok++;
            }
            var be = pile(h, cell);
            if (be == null) continue;
            for (WoodPiece w : be.pieces()) {
                n++;
                if (w.grain != (ew ? Direction.Axis.X : Direction.Axis.Z) || w.sy != 8 || w.x % 8 != 0 || w.y % 8 != 0 || w.z % 8 != 0) bad++;
                if (!ew) sides.merge(side(w), 1, Integer::sum);
            }
        }
        int phys = bodies(h).size(), left = p.getMainHandItem().getCount();
        boolean grass = pile(h, new BlockPos(11, 2, 7)) != null;
        LOG.info("[тест] looseRandomSides: поклав {}, у купах {}, криво {}, тіл {}, лишилось {}, різних боків {}: {}", ok, n, bad, phys, left, sides.size(), sides);
        clear(h);
        h.setBlock(new BlockPos(11, 1, 7), Blocks.STONE);
        h.assertTrue(ok == 20 && n == 20 && left == 44 && bad == 0 && phys == 0 && grass, "не так лягли: " + ok + "/" + n + ", криво " + bad + ", фізичних " + phys);
        h.assertTrue(sides.size() >= 3, "усі одним боком: " + sides);
        h.succeed();
    }

    // 1а. Fij: «туди, куди гравець дивиться»: навівся на верх — на нього; на бік — поруч із ним; на землю — там, де приціл; малюнок різний і без кори
    @GameTest(template = "arena", batch = "chop_place", timeoutTicks = 60)
    public static void goesWhereAimed(GameTestHelper h) {
        TestWorld.calm(h);
        WoodPiece plain = QUARTER.copy();
        for (int f = 0; f < 6; f++) if (plain.faces[f] == WoodPiece.BARK) plain.faces[f] = WoodPiece.SPLIT;
        var p = player(h, plain, 64);
        BlockPos c = new BlockPos(5, 2, 5);
        StringBuilder log = new StringBuilder();
        int bad = 0;
        // приціл → де має бути (клітинка, x, y)
        Object[][] steps = {
                { new Vec3(5.75, 2, 5.5), c, 8, 0 },                         // земля праворуч
                { new Vec3(5.75, 2.5, 5.5), c, 8, 8 },                       // верх покладеного — на нього, не на землю поруч
                { new Vec3(5.5, 2.25, 5.5), c, 0, 0 },                       // бік — поруч
                { new Vec3(6, 2.25, 5.5), c.east(), 0, 0 },                  // бік на краю блока — у сусідній
                { new Vec3(5.75, 3, 5.5), c.above(), 8, 0 } };               // верх стопки на пів блока завширшки — вище на неї
        for (int i = 0; i < steps.length; i++) {
            Vec3 at = (Vec3) steps[i][0];
            look(h, p, i == 2 ? new Vec3(4.4, 2, 3.8) : i == 3 ? new Vec3(7.6, 2, 5.4) : new Vec3(at.x, 2.6, 3.8), at);
            boolean ok = put(p, false);
            var be = pile(h, (BlockPos) steps[i][1]);
            WoodPiece w = be == null || be.pieces().isEmpty() ? null : be.pieces().get(be.pieces().size() - 1);
            log.append(i).append(ok ? ":" : ":ні ").append(w == null ? "-" : w.x + "," + w.y + "," + w.z + " " + w.grain).append("  ");
            if (!ok || w == null || w.y != (Integer) steps[i][3] || w.x != (Integer) steps[i][2]) bad++;
        }
        java.util.Set<String> looks = new java.util.TreeSet<>();
        var r = h.getLevel().random;
        for (int i = 0; i < 20; i++) { WoodPiece w = WoodPlacing.anySide(plain, r); looks.add(java.util.Arrays.toString(w.from) + (w.flip & 3) + w.shift(net.minecraft.core.Direction.Axis.X) + w.shift(net.minecraft.core.Direction.Axis.Y)); }
        // Fij, 1.01: торець у покладеного — як у руці: кільця там само (для будь-якої товщини)
        int moved = 0;
        for (int i = 0; i < 400; i++) {
            WoodPiece o = new WoodPiece(0, 0, 0, 2 + r.nextInt(15), 2 + r.nextInt(15), 4 + r.nextInt(13), net.minecraft.core.Direction.Axis.Z);
            for (int f = 0; f < 6; f++) o.faces[f] = WoodPiece.SPLIT;
            WoodPiece w = WoodPlacing.anySide(o, r);
            for (var a : net.minecraft.core.Direction.Axis.values()) {
                if (a != w.grain && w.origin(a) != o.origin(a)) moved++;
                int to = w.origin(a) + w.shift(a);
                if (to < 0 || to + w.size(a) > WoodPiece.FULL) moved++;
            }
        }
        h.assertTrue(moved == 0, "торець з'їхав: " + moved);
        LOG.info("[тест] goesWhereAimed: {} не так {}; різних малюнків без кори {}", log, bad, looks.size());
        clear(h);
        h.assertTrue(bad == 0, "лягли не туди: " + log);
        h.assertTrue(looks.size() >= 8, "без кори всі однакові: " + looks.size());
        h.succeed();
    }

    // 2. Присів на землю — стоїть; без Shift на той, що стоїть, — теж стоїть; Shift тримає — складає далі; усе купами. До косого фізичного — рівно за ним
    @GameTest(template = "arena", batch = "chop_place", timeoutTicks = 140)
    public static void sneakStacksNeatly(GameTestHelper h) {
        TestWorld.calm(h);
        var p = player(h, QUARTER, 64);
        BlockPos cell = new BlockPos(3, 2, 3), lie = new BlockPos(6, 2, 3), o = h.absolutePos(BlockPos.ZERO);
        look(h, p, new Vec3(3.5, 2, 1.7), new Vec3(3.5, 2, 3.5));
        boolean a = put(p, true) && pile(h, cell) != null && pile(h, cell).pieces().size() == 1;
        WoodPiece s = a ? pile(h, cell).pieces().get(0) : QUARTER;
        look(h, p, new Vec3(3.5, 2, 1.7), new Vec3(3 + (s.x + 4) / 16.0, 2.6, 3 + s.z / 16.0));
        boolean b = put(p, false);
        int fill = 0;
        for (int i = 0; i < 2; i++) if (put(p, true)) fill++;
        boolean stand = a && pile(h, cell).pieces().size() == 4 && pile(h, cell).pieces().stream().allMatch(w -> w.sy == 16);
        // лежача: Shift тримає — росте далі лежачими
        look(h, p, new Vec3(6.5, 2, 1.7), new Vec3(6.5, 2, 3.5));
        put(p, false);
        look(h, p, new Vec3(6.5, 2, 1.7), new Vec3(6 + (pile(h, lie).pieces().get(0).x + 4) / 16.0, 2.25, 3));
        int more = 0;
        for (int i = 0; i < 7; i++) if (put(p, true)) more++;
        int lying = 0;
        for (BlockPos q : BlockPos.betweenClosed(new BlockPos(5, 2, 2), new BlockPos(7, 4, 4)))
            if (pile(h, q) != null) lying += (int) pile(h, q).pieces().stream().filter(w -> w.sy == 8 && w.grain == Direction.Axis.Z).count();
        int phys = bodies(h).size(), filled = fill, moreN = more, lyingN = lying;
        // косий фізичний: рівно за ним
        WoodBodyEntity first = Physics.spawnLog(h.getLevel(), h.absolutePos(new BlockPos(10, 2, 9)), 0, 1);
        h.runAfterDelay(50, () -> {
            Vector3d m = com(first);
            look(h, p, new Vec3(m.x - o.getX(), 2, m.z - o.getZ() - 2.2), new Vec3(m.x - o.getX(), m.y - o.getY(), m.z - o.getZ()));
            boolean c = put(p, true);
            var l = bodies(h);
            int n = l.size();
            LOG.info("[тест] sneakStacksNeatly: стоїть {}, на нього {}, доклав {}, усі 4 стоять {}; лежачих доклав {}, лежить {}, фізичних {}; до фізичного {} (тіл {})",
                    a, b, filled, stand, moreN, lyingN, phys, c, n);
            clear(h);
            h.assertTrue(a && b && filled == 2 && stand, "стоячи не так");
            h.assertTrue(moreN == 7 && lyingN == 8 && phys == 0, "лежачі не складаються купою: " + moreN + "/" + lyingN + ", фізичних " + phys);
            h.assertTrue(c && n == 2, "до фізичного не кладе");
            h.succeed();
        });
    }

    // 2а. Важкий шматок (3/4 колоди) з рук — на фізичний шматок, на який дивиться: ліг зверху чи поруч, руки порожні
    @GameTest(template = "arena", batch = "chop_place_hands", timeoutTicks = 60)
    public static void heavyFromHandsOntoPiece(GameTestHelper h) {
        TestWorld.calm(h);
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes("place_hands".getBytes()), "place_hands"));
        p.getInventory().clearContent();
        p.getAbilities().instabuild = false;
        BlockPos at = new BlockPos(4, 2, 4), o = h.absolutePos(BlockPos.ZERO);
        h.setBlock(at, com.gigongibus.hungrycows.chop.Chopping.WOOD_PILE.get());
        ((WoodPileBlockEntity) h.getBlockEntity(at)).pieces().add(new WoodPiece(0, 0, 0, 12, 16, 16, Direction.Axis.Y));
        look(h, p, new Vec3(4.4, 2, 2.4), new Vec3(4.4, 2.5, 4));
        p.setShiftKeyDown(true);
        boolean took = com.gigongibus.hungrycows.carry.Carrying.take(p, h.absolutePos(at));
        boolean low = Physics.spawnLog(h.getLevel(), h.absolutePos(new BlockPos(9, 2, 8)), 0, 1) != null;
        Vector3d m = com(bodies(h).get(0));
        look(h, p, new Vec3(9, 2, 6), new Vec3(m.x - o.getX(), m.y - o.getY(), m.z - o.getZ()));
        p.setShiftKeyDown(false);
        boolean put = com.gigongibus.hungrycows.carry.Carrying.placeOnBody(p), empty = !com.gigongibus.hungrycows.carry.Carrying.busy(p);
        int n = bodies(h).size();
        LOG.info("[тест] heavyFromHandsOntoPiece: взяв {}, поклав {}, руки порожні {}, тіл {}", took, put, empty, n);
        clear(h);
        h.assertTrue(took && low && put && empty && n == 2, "важкий шматок не ліг на інший");
        h.succeed();
    }

    // 3. Fij: «дивно, що ламаються мідні, цегляні й кам'яні»: колода з висоти — вони цілі; скло й ліхтар — розбиті
    @GameTest(template = "arena", batch = "chop_place_hard", timeoutTicks = 100)
    public static void hardBlocksHold(GameTestHelper h) {
        TestWorld.calm(h);
        Block[] hard = { Blocks.BRICKS, Blocks.COPPER_BLOCK, Blocks.OXIDIZED_CUT_COPPER, Blocks.STONE_BRICKS, Blocks.COBBLESTONE, Blocks.CUT_COPPER_STAIRS, Blocks.BRICK_WALL, Blocks.IRON_BLOCK };
        Block[] soft = { Blocks.GLASS, Blocks.GLASS_PANE, Blocks.WHITE_STAINED_GLASS };
        List<WoodBodyEntity> logs = new ArrayList<>();
        // кожен блок — на стовпчику в 1 блок: колода б'є саме його
        for (int i = 0; i < hard.length + soft.length; i++) {
            BlockPos at = new BlockPos(2 + i % 4 * 3, 2, 2 + i / 4 * 4);
            h.setBlock(at, i < hard.length ? hard[i] : soft[i - hard.length]);
            logs.add(Physics.spawnLog(h.getLevel(), h.absolutePos(at.above(7)), 0, 2));
        }
        h.runAfterDelay(60, () -> {
            StringBuilder bad = new StringBuilder();
            for (int i = 0; i < hard.length + soft.length; i++) {
                Block b = i < hard.length ? hard[i] : soft[i - hard.length];
                boolean there = h.getBlockState(new BlockPos(2 + i % 4 * 3, 2, 2 + i / 4 * 4)).is(b);
                if (there != i < hard.length) bad.append(b.getName().getString()).append(there ? " цілий; " : " зламано; ");
            }
            LOG.info("[тест] hardBlocksHold: {} твердих, {} крихких, не так: «{}»", hard.length, soft.length, bad);
            logs.forEach(WoodBodyEntity::discard);
            clear(h);
            h.assertTrue(bad.isEmpty(), "не так: " + bad);
            h.succeed();
        });
    }
}
