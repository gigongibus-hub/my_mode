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

/** Розкладання шматків (Fij, 24.12): криво, куди дивиться; присівши — рівно й швидко. І що падаюче дерево не ламає камінь, цеглу, мідь */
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

    /** Поворот довгого боку від погляду, градуси −90…90 */
    private static double off(WoodBodyEntity e, float yRot) {
        WoodPiece w = e.body.parts.get(0).piece;
        Vector3d a = e.body.rot.transform(new Vector3d(w.sx >= w.sy && w.sx >= w.sz ? 1 : 0, w.sy > w.sx && w.sy >= w.sz ? 1 : 0, w.sz > w.sx && w.sz > w.sy ? 1 : 0));
        double d = Math.toDegrees(Math.atan2(-a.x, a.z)) - yRot;
        return d - 180 * Math.round(d / 180);
    }

    private static void clear(GameTestHelper h) {
        bodies(h).forEach(WoodBodyEntity::discard);
        for (int x = 1; x < 14; x++) for (int z = 1; z < 14; z++) for (int y = 2; y < 6; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
        h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(h.absolutePos(new BlockPos(7, 3, 7))).inflate(9)).forEach(net.minecraft.world.entity.Entity::discard);
    }

    // 1. Просто ПКМ: лежить, повернутий за поглядом (±8°), кожен інакше; і трава не заважає; за 4 с ніхто не вирівнявся й не поїхав
    @GameTest(template = "arena", batch = "chop_place", timeoutTicks = 140)
    public static void looseFollowsGaze(GameTestHelper h) {
        TestWorld.calm(h);
        var p = player(h, QUARTER, 12);
        h.setBlock(new BlockPos(11, 1, 7), Blocks.GRASS_BLOCK);
        h.setBlock(new BlockPos(11, 2, 7), Blocks.GRASS);
        List<Float> yaw = new ArrayList<>();
        int ok = 0;
        for (int i = 0; i < 6; i++) {
            Vec3 at = new Vec3(3.5 + i * 1.6, 2, 7.5);
            look(h, p, at.add(-1 + i * 0.4, 0, -1.5), at);
            yaw.add(p.getYRot());
            if (put(p, false)) ok++;
        }
        var l = bodies(h);
        List<Vector3d> was = l.stream().map(HungryCowPlaceTests::com).toList();
        StringBuilder sb = new StringBuilder();
        double worst = 0, lo = 99, hi = -99;
        for (int i = 0; i < l.size(); i++) {
            double o = off(l.get(i), yaw.get(i));
            worst = Math.max(worst, Math.abs(o)); lo = Math.min(lo, o); hi = Math.max(hi, o);
            sb.append(String.format("%.0f°%+.1f h%.2f %s; ", yaw.get(i), o, height(l.get(i)), l.get(i).body.asleep ? "спить" : "рухається"));
        }
        int n = l.size(), left = p.getMainHandItem().getCount(), placed = ok;
        double w = worst, spread = hi - lo;
        boolean flat = l.stream().allMatch(e -> height(e) < 0.52);
        h.runAfterDelay(80, () -> {
            double moved = 0;
            for (int i = 0; i < l.size(); i++) moved = Math.max(moved, l.get(i).isRemoved() ? 99 : com(l.get(i)).distance(was.get(i)));
            boolean grass = h.getBlockState(new BlockPos(11, 2, 7)).isAir();
            LOG.info("[тест] looseFollowsGaze: {} поклав {}, лишилось {}, розкид {}, зсув за 4 с {}, трава примнута {}", sb, placed, left, spread, moved, grass);
            clear(h);
            h.setBlock(new BlockPos(11, 1, 7), Blocks.STONE);
            h.assertTrue(placed == 6 && n == 6 && left == 6 && flat, "не всі лягли пласко: " + sb);
            h.assertTrue(w <= WoodPlacing.YAW_JITTER + 0.1 && spread > 0.5, "не за поглядом або однаково: " + sb);
            h.assertTrue(moved < 0.03 && grass, "зсунулись: " + moved);
            h.succeed();
        });
    }

    // 2. Присів на землю — стоїть (купа); без Shift на той, що стоїть, — теж стоїть; Shift на кривий лежачий — рівно за ним; Shift на купу — складає
    @GameTest(template = "arena", batch = "chop_place", timeoutTicks = 140)
    public static void sneakStacksNeatly(GameTestHelper h) {
        TestWorld.calm(h);
        var p = player(h, QUARTER, 64);
        // стоїть
        look(h, p, new Vec3(3.5, 2, 1.7), new Vec3(3.5, 2, 3.5));
        boolean a = put(p, true) && h.getBlockEntity(new BlockPos(3, 2, 3)) instanceof WoodPileBlockEntity b && b.pieces().size() == 1 && b.pieces().get(0).sy == 16;
        WoodPiece s = a ? ((WoodPileBlockEntity) h.getBlockEntity(new BlockPos(3, 2, 3))).pieces().get(0) : QUARTER;
        look(h, p, new Vec3(3.5, 2, 1.7), new Vec3(3 + (s.x + 4) / 16.0, 2.6, 3 + s.z / 16.0));
        boolean b = put(p, false);
        var l1 = bodies(h);
        boolean stands = l1.size() == 1 && height(l1.get(0)) > 0.98;
        // Shift, тримає на купі: чотири четвертинки заповнюють клітинку, далі — нова клітинка чи впритул
        l1.forEach(WoodBodyEntity::discard);
        look(h, p, new Vec3(3.5, 2, 1.7), new Vec3(3 + (s.x + 4) / 16.0, 2.6, 3 + s.z / 16.0));
        int fill = 0;
        for (int i = 0; i < 3; i++) if (put(p, true)) fill++;
        int inCell = ((WoodPileBlockEntity) h.getBlockEntity(new BlockPos(3, 2, 3))).pieces().size();
        // кривий лежачий, на нього й поруч — рівно
        look(h, p, new Vec3(9, 2, 5), new Vec3(9.6, 2, 7.5));
        boolean c = put(p, false);
        WoodBodyEntity first = bodies(h).get(bodies(h).size() - 1);
        int n0 = bodies(h).size(), neat = 0;
        Vector3d m = com(first);
        BlockPos o = h.absolutePos(BlockPos.ZERO);
        look(h, p, new Vec3(9, 2, 5), new Vec3(m.x - o.getX(), m.y - o.getY(), m.z - o.getZ()));
        for (int i = 0; i < 6; i++) if (put(p, true)) neat++;
        var row = bodies(h);
        double turn = 0;
        for (var e : row) if (e.getId() > first.getId())
            for (int k = 0; k < 3; k++) {                                    // осі збігаються (з точністю до знаку й порядку)
                Vector3d v = e.body.rot.transform(new Vector3d(k == 0 ? 1 : 0, k == 1 ? 1 : 0, k == 2 ? 1 : 0));
                double best = 0;
                for (int j = 0; j < 3; j++) best = Math.max(best, Math.abs(v.dot(first.body.rot.transform(new Vector3d(j == 0 ? 1 : 0, j == 1 ? 1 : 0, j == 2 ? 1 : 0)))));
                turn = Math.max(turn, Math.toDegrees(Math.acos(Math.min(1, best))));
            }
        long asleep = row.stream().filter(e -> e.body.asleep).count();
        List<Vector3d> was = row.stream().map(HungryCowPlaceTests::com).toList();
        int n1 = row.size(), done = neat, filled = fill;
        double t = turn;
        h.runAfterDelay(80, () -> {
            double moved = 0;
            for (int i = 0; i < row.size(); i++) moved = Math.max(moved, row.get(i).isRemoved() ? 99 : com(row.get(i)).distance(was.get(i)));
            LOG.info("[тест] sneakStacksNeatly: стоїть {}, на нього без Shift {} стоїть {}, у клітинці {} (доклав {}), криво {}, рівно до нього {} з 6 (тіл {} → {}), кут {}, спить {}, зсув {}",
                    a, b, stands, inCell, filled, c, done, n0, n1, t, asleep, moved);
            boolean inPlayer = row.stream().anyMatch(e -> e.isRemoved() || e.body.aabb()[2] < h.absolutePos(BlockPos.ZERO).getZ() + 5.3 && e.getId() > first.getId());
            clear(h);
            h.assertTrue(!inPlayer, "рівне росте гравцю під ноги");
            h.assertTrue(a && b && stands, "стоячи не так");
            h.assertTrue(filled == 3 && inCell == 4, "купа не складається: " + inCell);
            h.assertTrue(c && done == 6 && n1 == n0 + done && t < 0.5, "не рівно до кривого: " + done + ", кут " + t);
            h.assertTrue(moved < 0.05, "рівне розповзлось: " + moved);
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
        p.setItemInHand(InteractionHand.MAIN_HAND, WoodPieceItem.of(QUARTER));
        look(h, p, new Vec3(9, 2, 6), new Vec3(9.2, 2, 8));
        boolean low = put(p, false);
        p.getInventory().clearContent();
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

    // 4. Замір: 300 розкладених шматків — скільки це тіку сервера (нічого не вирівнюється само)
    @GameTest(template = "arena", batch = "chop_place_many", timeoutTicks = 200)
    public static void manyLaidPieces(GameTestHelper h) {
        TestWorld.calm(h);
        var p = player(h, new WoodPiece(0, 0, 0, 4, 16, 4, Direction.Axis.Y), 64);
        double[] base = new double[1];
        int[] ok = new int[1];
        h.runAfterDelay(20, () -> {
            base[0] = avg(h, 15);
            for (int i = 0; i < 360; i++) {
                p.getMainHandItem().setCount(64);
                Vec3 at = new Vec3(2.2 + i % 9 * 1.2, 2.01, 2.5 + i / 9 % 8 * 1.2);
                look(h, p, at.add(0, 0.5, -0.6), at);
                if (put(p, false)) ok[0]++;
            }
        });
        h.runAfterDelay(170, () -> {
            var l = bodies(h);
            long asleep = l.stream().filter(e -> e.body.asleep).count();
            LOG.info("[тест] manyLaidPieces: поклав {}, лежить {}, спить {}; тік сервера {} → {} мс", ok[0], l.size(), asleep, base[0], avg(h, 40));
            clear(h);
            h.assertTrue(l.size() == ok[0] && ok[0] > 200, "шматки зникли: " + l.size() + " з " + ok[0]);
            h.succeed();
        });
    }

    private static double avg(GameTestHelper h, int n) {
        var s = h.getLevel().getServer();
        long sum = 0;
        for (int i = 0; i < n; i++) sum += s.tickTimes[(s.getTickCount() - 1 - i + 200) % 100];
        return Math.round(sum / 1e4 / n) / 100.0;
    }
}
