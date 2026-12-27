package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.phys.BlockSeam;
import com.gigongibus.hungrycows.phys.FallenLogs;
import com.gigongibus.hungrycows.phys.Physics;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import org.slf4j.Logger;

/** Фізика твердих тіл (Fij, 20.11): шматки падають, перекидаються, лягають купою; розрубані розлітаються; повалена колода від удару — знову фізична */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowPhysicsTests {
    private static final Logger LOG = LogUtils.getLogger();

    static WoodPiece half() {
        WoodPiece p = WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK);
        p.sz = 8;
        return p;
    }

    static double lowest(WoodBodyEntity e) {
        return e.body.aabb()[1];
    }

    // 1. Половинка падає з 3 бл. з обертанням: б'ється об підлогу, перекидається, лягає (нижче не провалюється), стає купою
    @GameTest(template = "arena", batch = "phys", timeoutTicks = 240)
    public static void pieceFallsAndRests(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos at = h.absolutePos(new BlockPos(7, 5, 7));
        double floor = h.absolutePos(new BlockPos(7, 2, 7)).getY();
        var e = WoodBodyEntity.spawnPiece(h.getLevel(), half(), new Vector3d(at.getX(), at.getY(), at.getZ()), new Vector3d(0.5, 0, 0), new Vector3d(1.5, 0.3, 2));
        double[] minY = { 99 };
        int[] sleptAt = { -1 };
        long start = h.getTick();
        h.onEachTick(() -> {
            if (e.isRemoved()) return;
            minY[0] = Math.min(minY[0], lowest(e));
            if (sleptAt[0] < 0 && e.body.asleep) sleptAt[0] = (int) (h.getTick() - start);
        });
        h.runAfterDelay(200, () -> {
            int pieces = 0;
            BlockPos pile = null;
            for (int x = 0; x < 15; x++) for (int z = 0; z < 15; z++) for (int y = 2; y < 4; y++)
                if (h.getLevel().getBlockEntity(h.absolutePos(new BlockPos(x, y, z))) instanceof WoodPileBlockEntity be) { pieces += be.pieces().size(); pile = new BlockPos(x, y, z); }
            boolean lies = e.isRemoved() ? pieces == 1 && pile.getY() == 2 : e.body.asleep && e.turnToGrid() > WoodBodyEntity.SETTLE_TURN_DEG;   // рівно — купа; косо (24.12) — лежить фізичною
            LOG.info("[тест] pieceFallsAndRests: найнижче {} (підлога {}), заснула за {} тіків, сутність {}, купа {} з {} шматків",
                    minY[0], floor, sleptAt[0], e.isRemoved() ? "зникла" : "є", pile, pieces);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(minY[0] > floor - 0.12, "провалилась у підлогу: " + minY[0]);
            h.assertTrue(sleptAt[0] > 5 && sleptAt[0] < 120, "не лягла: " + sleptAt[0]);
            h.assertTrue(lies, "не лягла на підлогу");
            h.succeed();
        });
    }

    // 2. Шматок на сходинці: сильний поштовх убік — центр ваги за краєм — падає нижче; легкий (зсув ~0,1 бл.) — лишається на ній
    //    (до 24.12 падав і від легкого: опора на краю блока губилась)
    @GameTest(template = "arena", batch = "phys", timeoutTicks = 200)
    public static void pieceTipsOffStep(GameTestHelper h) {
        TestWorld.calm(h);
        for (int x = 1; x <= 4; x++) for (int z = 1; z <= 4; z++) h.setBlock(new BlockPos(x, 2, z), Blocks.STONE);
        BlockPos at = h.absolutePos(new BlockPos(4, 3, 2));
        var e = WoodBodyEntity.spawnPiece(h.getLevel(), half(), new Vector3d(at.getX(), at.getY() + 0.01, at.getZ()), new Vector3d(4.5, 0, 0), new Vector3d());
        BlockPos at2 = h.absolutePos(new BlockPos(4, 3, 4));
        var weak = WoodBodyEntity.spawnPiece(h.getLevel(), half(), new Vector3d(at2.getX(), at2.getY() + 0.01, at2.getZ()), new Vector3d(1.5, 0, 0), new Vector3d());
        double top = at.getY();
        double[] low = { 99 };
        double[] last = { 99 };
        StringBuilder tr = new StringBuilder();
        h.onEachTick(() -> {
            if (!weak.isRemoved()) low[0] = Math.min(low[0], lowest(weak));
            if (e.isRemoved()) return;
            last[0] = lowest(e);
            if (e.tickCount % 5 == 0) tr.append(String.format(" [%d: %.2f %.2f %.2f]", e.tickCount, e.body.pos.x - at.getX(), last[0] - top, e.body.pos.z - at.getZ()));
        });
        h.runAfterDelay(100, () -> {
            LOG.info("[тест] pieceTipsOffStep: найнижча точка {} (сходинка {}){}", last[0], top, tr);
            HungryCowFellTests.clear(h, 0);
            for (int x = 1; x <= 4; x++) for (int z = 1; z <= 4; z++) h.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
            h.assertTrue(last[0] < top - 0.6, "не впала зі сходинки: " + last[0]);
            h.assertTrue(low[0] > top - 0.1, "від легкого поштовху впала: " + low[0]);
            h.succeed();
        });
    }

    // 3. Дві половинки одна на одну: верхня лягає на нижню (не провалюється крізь неї)
    @GameTest(template = "arena", batch = "phys", timeoutTicks = 200)
    public static void piecesStack(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos a = h.absolutePos(new BlockPos(10, 2, 10));
        WoodPiece flat = half();                              // пласкі: сторчма вони самі перекидаються вбік (23.12) і верхня чесно сповзає
        flat.sy = 8; flat.sz = 16;
        var low = WoodBodyEntity.spawnPiece(h.getLevel(), flat, new Vector3d(a.getX(), a.getY() + 0.02, a.getZ()), new Vector3d(), new Vector3d());
        var high = WoodBodyEntity.spawnPiece(h.getLevel(), flat, new Vector3d(a.getX() + 0.1, a.getY() + 2, a.getZ() + 0.05), new Vector3d(), new Vector3d(0, 0.5, 0));
        double[] hy = { 0 }, ly = { 0 };
        h.runAfterDelay(50, () -> { hy[0] = lowest(high); ly[0] = low.body.aabb()[4]; });
        h.runAfterDelay(160, () -> {
            LOG.info("[тест] piecesStack: верхня найнижче {}, нижня згори {}", hy[0], ly[0]);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(hy[0] > ly[0] - 0.12, "верхня провалилась крізь нижню: " + hy[0] + " < " + ly[0]);
            h.succeed();
        });
    }

    // 4. Розрубали колоду на землі: половинки розлітаються тілами (Fij «А»), потім лягають купою; ЛКМ по шматку — штовхає, ПКМ — забрати
    @GameTest(template = "arena", batch = "phys", timeoutTicks = 260)
    public static void chopFliesApart(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos log = new BlockPos(7, 2, 3);
        h.setBlock(log, Blocks.DARK_OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X));
        var p = net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(h.getLevel());
        Vec3 c = Vec3.atCenterOf(h.absolutePos(log));
        p.moveTo(c.x, c.y, c.z - 2.5, 0, 30);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        var r = Chopping.chop(h.getLevel(), p, h.absolutePos(log), 0, Direction.Axis.Z, 8, 1F);
        var bodies = h.getLevel().getEntitiesOfClass(WoodBodyEntity.class, new AABB(h.absolutePos(log)).inflate(3));
        Vec3 start = bodies.isEmpty() ? Vec3.ZERO : bodies.get(0).position();
        double[] spread = { 0 };
        h.runAfterDelay(15, () -> {
            if (bodies.size() == 2) spread[0] = bodies.get(0).position().distanceTo(bodies.get(1).position());
        });
        h.runAfterDelay(200, () -> {
            int piles = 0, pieces = 0;
            for (int x = 0; x < 15; x++) for (int z = 0; z < 15; z++)
                if (h.getLevel().getBlockEntity(h.absolutePos(new BlockPos(x, 2, z))) instanceof WoodPileBlockEntity be) { piles++; pieces += be.pieces().size(); }
            LOG.info("[тест] chopFliesApart: {}, тіл {}, розлетілись на {} бл. (за 0,75 с), куп {} з {} шматків, лишилось тіл {}",
                    r, bodies.size(), spread[0], piles, pieces, bodies.stream().filter(e -> !e.isRemoved()).count());
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(r == Chopping.Result.CLEAN || r == Chopping.Result.HARD, "не розрубалось: " + r);
            h.assertTrue(bodies.size() == 2 && spread[0] > 0.03, "не розлетілись (важкі — розходяться трохи): тіл " + bodies.size() + ", " + spread[0]);
            h.assertTrue(pieces == 2 && bodies.stream().allMatch(WoodBodyEntity::isRemoved), "не лягли купою: " + pieces);
            h.succeed();
        });
    }

    /** Скільки шматків у купах майданчика і як вони стоять */
    private static java.util.List<WoodPiece> piled(GameTestHelper h) {
        java.util.List<WoodPiece> l = new java.util.ArrayList<>();
        for (int x = 0; x < 15; x++) for (int z = 0; z < 15; z++) for (int y = 2; y < 5; y++)
            if (h.getLevel().getBlockEntity(h.absolutePos(new BlockPos(x, y, z))) instanceof WoodPileBlockEntity be) l.addAll(be.pieces());
        return l;
    }

    // 4б. Fij (24.12: «чому розрублене дерево розвертається саме, хоча не повинно?»): стоячу колоду розрубали — половинки, четвертинки
    // й вузькі скибки лишаються стояти, як стояли, і поки летять, і в купі
    @GameTest(template = "arena", batch = "phys_turn", timeoutTicks = 260)
    public static void choppedKeepsTurn(GameTestHelper h) {
        TestWorld.calm(h);
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("keep".getBytes()), "keep_tester"));
        int[] at = { 8, 4, 3, 13, 8, 5 };
        java.util.List<WoodBodyEntity> all = new java.util.ArrayList<>();
        for (int i = 0; i < at.length; i++) {
            BlockPos log = new BlockPos(2 + 5 * (i % 3), 2, 3 + 7 * (i / 3)), w = h.absolutePos(log);
            h.setBlock(log, Blocks.OAK_LOG);
            p.moveTo(w.getX() + 0.5, w.getY(), w.getZ() - 1.5, 0, 30);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
            var r = Chopping.chop(h.getLevel(), p, w, 0, i % 2 == 0 ? Direction.Axis.X : Direction.Axis.Z, at[i], 1F);
            h.assertTrue(r == Chopping.Result.HARD || r == Chopping.Result.CLEAN, "не розрубалось " + r);
            all.addAll(h.getLevel().getEntitiesOfClass(WoodBodyEntity.class, new AABB(w).inflate(0.5)));
        }
        double[] worst = { 0 };
        h.onEachTick(() -> { for (var e : all) if (!e.isRemoved() && !e.left()) worst[0] = Math.max(worst[0], Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(e.body.q.w))))); });
        h.runAfterDelay(200, () -> {
            var l = piled(h);
            long up = l.stream().filter(o -> o.sy == 16 && o.grain == Direction.Axis.Y).count();
            LOG.info("[тест] choppedKeepsTurn: шматків {}, у купах {}, стоять, як стояли {}, найбільший поворот {}°", all.size(), l.size(), up, String.format("%.1f", worst[0]));
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(all.size() == 8 && l.size() == 12 && up == 12, "у купах " + l.size() + ", стоять " + up);
            h.assertTrue(worst[0] < 5, "крутнулось на " + worst[0]);
            h.succeed();
        });
    }

    // 4б'. Fij (24.12): обрубана кора (1–2 пікс.) відпадає назовні й лягає, а колода лишається на місці й стоїть
    @GameTest(template = "arena", batch = "phys_turn_log", timeoutTicks = 200)
    public static void barkSlabFallsOff(GameTestHelper h) {
        TestWorld.calm(h);
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("bark".getBytes()), "bark_tester"));
        int[] at = { 1, 15, 1, 15, 2, 14 };
        java.util.List<WoodBodyEntity> slabs = new java.util.ArrayList<>(), cores = new java.util.ArrayList<>();
        java.util.Map<WoodBodyEntity, Vector3d> start = new java.util.HashMap<>();
        for (int i = 0; i < at.length; i++) {
            BlockPos log = new BlockPos(2 + 5 * (i % 3), 2, 3 + 7 * (i / 3)), w = h.absolutePos(log);
            h.setBlock(log, Blocks.OAK_LOG);
            p.moveTo(w.getX() + 0.5, w.getY(), w.getZ() - 1.5, 0, 30);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
            Chopping.chop(h.getLevel(), p, w, 0, i % 3 == 0 ? Direction.Axis.X : Direction.Axis.Z, at[i], 1F);
            for (var e : h.getLevel().getEntitiesOfClass(WoodBodyEntity.class, new AABB(w).inflate(0.5))) {
                (e.body.mass < 0.3 ? slabs : cores).add(e);
                start.put(e, e.body.comWorld(new Vector3d()));
            }
        }
        double[] moved = { 0 };
        h.onEachTick(() -> { for (var e : cores) if (!e.isRemoved()) moved[0] = Math.max(moved[0], e.body.comWorld(new Vector3d()).distance(start.get(e))); });
        h.runAfterDelay(160, () -> {
            var l = piled(h);
            long flat = l.stream().filter(o -> o.sy <= 2).count(), up = l.stream().filter(o -> o.sy == 16 && o.volume() > 3000).count();
            long crooked = slabs.stream().filter(e -> !e.isRemoved() && e.body.asleep && e.body.aabb()[4] - e.body.aabb()[1] < 0.4).count();
            LOG.info("[тест] barkSlabFallsOff: пластинок {} (лягли {} + косо {}), колоди стоять {}, зсунулись до {}", slabs.size(), flat, crooked, up, String.format("%.2f", moved[0]));
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(slabs.size() == 6 && flat + crooked == 6, "лягли " + flat + " + " + crooked);
            h.assertTrue(up == 6 && moved[0] < 0.12, "колоди " + up + ", зсув " + moved[0]);
            h.succeed();
        });
    }

    // 4б2. Fij (24.12): обрубуєш по пікселю з чотирьох боків — залишок стоїть рівно посередині, хоч який тонкий
    @GameTest(template = "arena", batch = "phys_turn_log", timeoutTicks = 420)
    public static void trimmedStaysInMiddle(GameTestHelper h) {
        TestWorld.calm(h);
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("trim".getBytes()), "trim_tester"));
        BlockPos log = new BlockPos(7, 2, 7), w = h.absolutePos(log);
        h.setBlock(log, Blocks.OAK_LOG);
        int cuts = 28;                                                         // 16×16 → 2×2
        for (int i = 0; i < cuts; i++) {
            int k = i;
            h.runAfterDelay(1 + 12L * i, () -> {
                p.moveTo(w.getX() + 0.5, w.getY(), w.getZ() - 1.5, 0, 30);
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
                var list = Chopping.targetPieces(h.getLevel(), w);
                int at = -1;
                for (int j = 0; list != null && j < list.size(); j++) if (list.get(j).sy == 16 && (at < 0 || list.get(j).volume() > list.get(at).volume())) at = j;
                h.assertTrue(at >= 0, "удар " + k + ": колода зникла");
                var c = list.get(at);
                var axis = k % 2 == 0 ? Direction.Axis.X : Direction.Axis.Z;
                var r = Chopping.chop(h.getLevel(), p, w, at, axis, k % 4 < 2 ? 1 : c.size(axis) - 1, 1F);
                h.assertTrue(r == Chopping.Result.CLEAN || r == Chopping.Result.HARD, "удар " + k + ": " + r + " " + c.save() + " з " + list.stream().map(o -> o.x + "," + o.y + "," + o.z + " " + o.sx + "×" + o.sy + "×" + o.sz).toList());
            });
        }
        h.runAfterDelay(12L * cuts + 60, () -> {
            var c = Chopping.targetPieces(h.getLevel(), w).stream().filter(o -> o.sy == 16).findFirst().orElse(null);
            double sum = piled(h).stream().mapToDouble(WoodPiece::fraction).sum();
            var area = new AABB(w).inflate(8);
            double lying = h.getLevel().getEntitiesOfClass(WoodBodyEntity.class, area).stream().filter(e -> !e.isRemoved() && !e.left())
                    .flatMap(e -> e.body.parts.stream()).filter(q -> q.piece != null).mapToDouble(q -> q.piece.fraction()).sum();
            double items = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, area).stream()
                    .filter(e -> e.getItem().getItem() instanceof com.gigongibus.hungrycows.chop.WoodPieceItem)
                    .mapToDouble(e -> com.gigongibus.hungrycows.chop.WoodPieceItem.piece(e.getItem()).fraction() * e.getItem().getCount()).sum();
            LOG.info("[тест] trimmedStaysInMiddle: залишок {}, дерева: купи {}, косі тіла {}, предмети {}", c == null ? "немає" : c.save(), sum, lying, items);
            long standing = piled(h).stream().filter(o -> o.sy > 4).count();
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(Math.abs(sum + lying + items - 1) < 0.001, "дерева стало " + (sum + lying + items));
            h.assertTrue(standing == 1, "пластинки стоять сторчма: " + (standing - 1));
            h.assertTrue(c != null && c.sx == 2 && c.sz == 2 && c.x == 7 && c.z == 7 && c.y == 0, "не посередині: " + (c == null ? "немає" : c.save()));
            h.succeed();
        });
    }

    // 4б3. Fij (24.12, відео): колода стоїть на колоді; обрубав з неї кору — вона не хилиться й не падає (звичайна й фізична)
    @GameTest(template = "arena", batch = "phys_turn_log", timeoutTicks = 200)
    public static void trimmedOnLogStands(GameTestHelper h) {
        TestWorld.calm(h);
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("stack".getBytes()), "stack_tester"));
        int[] at = { 15, 1, 3, 15, 1, 3 };
        double[] tilt = new double[6];
        java.util.List<WoodBodyEntity> bodies = new java.util.ArrayList<>();
        for (int i = 0; i < 6; i++) {
            BlockPos low = new BlockPos(2 + 5 * (i % 3), 2, 3 + 7 * (i / 3)), w = h.absolutePos(low.above());
            h.setBlock(low, Blocks.OAK_LOG);
            boolean body = i >= 3;
            if (body) bodies.add(WoodBodyEntity.spawnPiece(h.getLevel(), WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.OAK),
                    new Vector3d(w.getX(), w.getY(), w.getZ()), new Vector3d(), new Vector3d()));
            else h.setBlock(low.above(), Blocks.OAK_LOG);
        }
        h.runAfterDelay(10, () -> {
            for (int i = 0; i < 6; i++) {
                BlockPos w = h.absolutePos(new BlockPos(2 + 5 * (i % 3), 3, 3 + 7 * (i / 3)));
                p.moveTo(w.getX() + 0.5, w.getY() - 1, w.getZ() - 1.5, 0, 0);
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
                var r = i < 3 ? Chopping.chop(h.getLevel(), p, w, 0, Direction.Axis.X, at[i], 1F)
                        : com.gigongibus.hungrycows.phys.BodyChop.chop(h.getLevel(), p, bodies.get(i - 3), 0, Direction.Axis.X, at[i], 1F);
                h.assertTrue(r == Chopping.Result.HARD || r == Chopping.Result.CLEAN, i + ": " + r);
            }
        });
        h.onEachTick(() -> {
            for (int i = 0; i < 6; i++) {
                BlockPos w = h.absolutePos(new BlockPos(2 + 5 * (i % 3), 3, 3 + 7 * (i / 3)));
                for (var e : h.getLevel().getEntitiesOfClass(WoodBodyEntity.class, new AABB(w).inflate(1)))
                    if (!e.isRemoved() && e.body.mass > 0.5) tilt[i] = Math.max(tilt[i], Math.toDegrees(Math.acos(Math.min(1, e.body.rot.m11()))));
            }
        });
        h.runAfterDelay(150, () -> {
            StringBuilder st = new StringBuilder();
            boolean ok = true;
            for (int i = 0; i < 6; i++) {
                var list = Chopping.targetPieces(h.getLevel(), h.absolutePos(new BlockPos(2 + 5 * (i % 3), 3, 3 + 7 * (i / 3))));
                boolean stands = list != null && list.stream().anyMatch(o -> o.sy == 16 && o.volume() > 2500);
                st.append(String.format(" %s%d: нахил %.1f° %s;", i < 3 ? "блок " : "тіло ", at[i], tilt[i], stands ? "стоїть" : "НЕМАЄ"));
                ok &= stands && tilt[i] < 3;
            }
            LOG.info("[тест] trimmedOnLogStands:{}", st);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(ok, st.toString());
            h.succeed();
        });
    }

    // 4в. Косий шматок лишається лежати косо (фізичним), майже рівний — стає купою
    @GameTest(template = "arena", batch = "phys_turn", timeoutTicks = 360)
    public static void crookedPieceStays(GameTestHelper h) {
        TestWorld.calm(h);
        int[] deg = { 5, 20, 45 };
        java.util.List<WoodBodyEntity> all = new java.util.ArrayList<>();
        for (int i = 0; i < deg.length; i++) {
            BlockPos w = h.absolutePos(new BlockPos(2 + 5 * i, 2, 7));
            WoodPiece flat = WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK);
            flat.sy = 8;
            var e = WoodBodyEntity.spawnPiece(h.getLevel(), flat, new Vector3d(w.getX(), w.getY() + 0.02, w.getZ()), new Vector3d(), new Vector3d());
            var com = e.body.comWorld(new Vector3d());
            e.body.q.rotateY(Math.toRadians(deg[i]));
            e.body.pos.set(com).sub(e.body.q.transform(new Vector3d(e.body.com)));
            e.body.updateWorld();
            all.add(e);
        }
        h.runAfterDelay(300, () -> {
            String st = "";
            for (var e : all) st += e.isRemoved() ? " купа" : String.format(" %.1f° (спить %s)", e.turnToGrid(), e.body.asleep);
            LOG.info("[тест] crookedPieceStays: 5°/20°/45° →{}", st);
            boolean ok = all.get(0).isRemoved() && !all.get(1).isRemoved() && !all.get(2).isRemoved() && Math.abs(all.get(1).turnToGrid() - 20) < 2
                    && Math.abs(all.get(2).turnToGrid() - 45) < 2 && all.get(1).body.asleep && all.get(2).body.asleep;
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(ok, "було 5/20/45, стало" + st);
            h.succeed();
        });
    }

    // 4г. Fij (24.12): присів + ПКМ, далі клавіші — шматок із купи повертається на 90° довкола вертикалі й перекидається; сусід цілий
    @GameTest(template = "arena", batch = "phys_turn", timeoutTicks = 300)
    public static void turnByHand(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos at = new BlockPos(7, 2, 7), w = h.absolutePos(at);
        h.setBlock(at, Chopping.WOOD_PILE.get());
        var two = WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.OAK).split(Direction.Axis.Z, 8, 0);
        ((WoodPileBlockEntity) h.getBlockEntity(at)).setPieces(new java.util.ArrayList<>(java.util.List.of(two)));
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("turn".getBytes()), "turn_tester"));
        p.moveTo(w.getX() + 0.5, w.getY(), w.getZ() - 2, 0, 25);          // дивиться на південь (+z)
        p.getInventory().clearContent();
        h.assertTrue(com.gigongibus.hungrycows.phys.Turning.hold(p, w) == null, "узяв, не присівши");
        p.setShiftKeyDown(true);
        var e = com.gigongibus.hungrycows.phys.Turning.hold(p, w);
        h.assertTrue(e != null && e.holderId() == p.getId(), "не взяв");
        h.assertTrue(((WoodPileBlockEntity) h.getBlockEntity(at)).pieces().size() == 1, "у купі мав лишитись один");
        double[] yaw = { 0 }, tilt = { 0 }, inside = { 0 };
        com.gigongibus.hungrycows.phys.Turning.keys(p, com.gigongibus.hungrycows.phys.Turning.LEFT);
        h.runAfterDelay(40, () -> {
            com.gigongibus.hungrycows.phys.Turning.keys(p, (byte) 0);
            var x = e.body.rot.transform(new Vector3d(1, 0, 0));
            yaw[0] = Math.toDegrees(Math.atan2(-x.z, x.x));
            LOG.info("[тест] turnByHand: за 2 с ліворуч {}°, низ над підлогою {}", yaw[0], lowest(e) - w.getY());
        });
        h.runAfterDelay(45, () -> com.gigongibus.hungrycows.phys.Turning.keys(p, com.gigongibus.hungrycows.phys.Turning.AWAY));
        h.runAfterDelay(66, () -> {
            com.gigongibus.hungrycows.phys.Turning.keys(p, (byte) 0);
            var y = e.body.rot.transform(new Vector3d(0, 1, 0));
            tilt[0] = Math.toDegrees(Math.atan2(y.z, y.y));
            inside[0] = lowest(e) - w.getY();
            LOG.info("[тест] turnByHand: від себе {}° (верх {}), низ над підлогою {}", tilt[0], y, inside[0]);
        });
        h.runAfterDelay(100, () -> {
            h.assertTrue(e.holderId() == p.getId() && !e.isRemoved(), "випав з рук сам");
            p.setShiftKeyDown(false);
        });
        h.runAfterDelay(280, () -> {
            var l = piled(h);
            double sum = l.stream().mapToDouble(WoodPiece::fraction).sum() + (e.isRemoved() ? 0 : 0.5);
            LOG.info("[тест] turnByHand: відпустив — тримає {}, у купах {}, дерева {}, тіло {}", e.holderId(), l.size(), sum, e.isRemoved() ? "лягло купою" : "лежить " + e.turnToGrid() + "° " + e.body.asleep);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(yaw[0] > 120, "не повернулось: " + yaw[0]);
            h.assertTrue(tilt[0] > 60, "не нахилилось від гравця: " + tilt[0]);
            h.assertTrue(inside[0] < 0.2, "вилізло на сусіда " + inside[0]);
            h.assertTrue(inside[0] > -0.02, "зайшло в підлогу " + inside[0]);
            h.assertTrue(e.holderId() < 0 && Math.abs(sum - 1) < 1e-6, "дерева " + sum);
            h.succeed();
        });
    }

    // 4ґ. Fij (24.12): «я просив і цілі колоди» — поставлену колоду беруть сокирою, кладуть на бік → звичайна лежача колода; косо — лишається
    // косою; колоду з-під блока й стовбур дерева (під ним колода вище) не взяти
    @GameTest(template = "arena", batch = "phys_turn_log", timeoutTicks = 300)
    public static void turnWholeLog(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos[] at = { new BlockPos(3, 2, 5), new BlockPos(11, 2, 5) };
        BlockPos under = new BlockPos(7, 2, 11);
        h.setBlock(under, Blocks.OAK_LOG);
        h.setBlock(under.above(), Blocks.STONE);
        var ps = new net.minecraft.server.level.ServerPlayer[2];
        var es = new WoodBodyEntity[2];
        for (int i = 0; i < 2; i++) {
            BlockPos w = h.absolutePos(at[i]);
            h.setBlock(at[i], Blocks.OAK_LOG);
            var p = ps[i] = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes(("log" + i).getBytes()), "log_tester" + i));
            p.moveTo(w.getX() + 0.5, w.getY(), w.getZ() - 2, 0, 25);
            p.setItemInHand(InteractionHand.MAIN_HAND, i == 0 ? new ItemStack(Items.IRON_AXE) : ItemStack.EMPTY);
            p.setShiftKeyDown(true);
            es[i] = com.gigongibus.hungrycows.phys.Turning.hold(p, w);
            h.assertTrue(es[i] != null && h.getBlockState(at[i]).isAir(), "колоду не взяв " + i);
        }
        ps[1].moveTo(h.absolutePos(under).getX() + 0.5, h.absolutePos(under).getY(), h.absolutePos(under).getZ() - 2, 0, 25);
        h.assertTrue(com.gigongibus.hungrycows.phys.Turning.hold(ps[1], h.absolutePos(under)) == null, "витяг колоду з-під каменю");
        ps[1].moveTo(h.absolutePos(at[1]).getX() + 0.5, h.absolutePos(at[1]).getY(), h.absolutePos(at[1]).getZ() - 2, 0, 25);
        com.gigongibus.hungrycows.phys.Turning.keys(ps[0], com.gigongibus.hungrycows.phys.Turning.AWAY);     // на бік, 90°
        com.gigongibus.hungrycows.phys.Turning.keys(ps[1], com.gigongibus.hungrycows.phys.Turning.LEFT);     // косо, ~35°
        h.runAfterDelay(8, () -> ps[1].setShiftKeyDown(false));
        h.runAfterDelay(20, () -> ps[0].setShiftKeyDown(false));
        h.runAfterDelay(280, () -> {
            var found = new java.util.ArrayList<String>();
            boolean marked = false;
            for (BlockPos q : BlockPos.betweenClosed(at[0].offset(-2, 0, -2), at[0].offset(2, 1, 2)))
                if (h.getBlockState(q).is(Blocks.OAK_LOG)) {
                    found.add(h.getBlockState(q).getValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS).getName());
                    marked |= com.gigongibus.hungrycows.phys.FallenLogs.get(h.getLevel()).isFallen(h.getLevel(), h.absolutePos(q));
                }
            boolean stays = !es[1].isRemoved() && es[1].body.asleep;
            double deg = es[1].turnToGrid();
            LOG.info("[тест] turnWholeLog: лягла {} (позначка поваленої {}), коса лежить {} — {}°", found, marked, stays, String.format("%.1f", deg));
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(found.equals(java.util.List.of("z")) && !marked, "лягла " + found + " " + marked);
            h.assertTrue(stays && deg > 15, "коса: " + stays + " " + deg);
            h.succeed();
        });
    }

    // 5. ЛКМ штовхає шматок, ПКМ — забрати в руки
    @GameTest(template = "arena", batch = "phys", timeoutTicks = 100)
    public static void punchAndPickPiece(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos a = h.absolutePos(new BlockPos(3, 2, 11));
        var e = WoodBodyEntity.spawnPiece(h.getLevel(), half(), new Vector3d(a.getX(), a.getY() + 0.01, a.getZ()), new Vector3d(), new Vector3d());
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("punch".getBytes()), "punch_tester"));
        p.moveTo(a.getX() - 1.5, a.getY(), a.getZ() + 0.5, -90, 20);       // дивиться на схід
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        Vec3 before = e.position();
        String[] dbg = { "" };
        h.runAfterDelay(10, () -> { boolean ok = e.hurt(h.getLevel().damageSources().playerAttack(p), 1); dbg[0] = "hurt " + ok + " v " + e.body.v + " сон " + e.body.asleep; });
        h.runAfterDelay(12, () -> dbg[0] += " → v " + e.body.v + " pos " + e.position());
        h.runAfterDelay(50, () -> {
            Vec3 look = p.getLookAngle();
            double moved = (e.position().x - before.x) * look.x + (e.position().z - before.z) * look.z;
            int had = p.getInventory().countItem(Chopping.WOOD_PIECE.get());
            e.interact(p, InteractionHand.MAIN_HAND);
            int got = p.getInventory().countItem(Chopping.WOOD_PIECE.get()) - had;
            LOG.info("[тест] punchAndPickPiece: від удару туди, куди дивиться, {} бл., забрав {} ({})", moved, got, dbg[0]);
            p.getInventory().clearContent();
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(moved > 0.1, "не штовхнуло (шматок важкий — зсувається трохи): " + moved);
            h.assertTrue(got == 1 && e.isRemoved(), "не забрав");
            h.succeed();
        });
    }

    // 6. Повалена колода (блок) на стовпчику: удар — знову фізична, падає, лягає на підлогу блоком
    @GameTest(template = "arena", batch = "phys", timeoutTicks = 300)
    public static void fallenLogWakes(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos post = new BlockPos(11, 2, 7), log = post.above();
        h.setBlock(post, Blocks.STONE);
        h.setBlock(log, Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X));
        FallenLogs.get(h.getLevel()).mark(h.absolutePos(log));
        Vec3 hit = Vec3.atCenterOf(h.absolutePos(log)).add(-0.5, 0.3, 0);
        var body = Physics.wake(h.getLevel(), h.absolutePos(log), new Vec3(4.5, 0, 0), hit);
        boolean[] done = { false };
        h.onEachTick(() -> { if (body != null && !body.isRemoved() && body.body.asleep && !done[0]) { done[0] = true; body.toBlocks(); } });
        h.runAfterDelay(240, () -> {
            int onFloor = 0;
            for (int x = 8; x < 15; x++) for (int z = 4; z < 11; z++) if (h.getBlockState(new BlockPos(x, 2, z)).is(Blocks.OAK_LOG)) onFloor++;
            boolean stillUp = h.getBlockState(log).is(Blocks.OAK_LOG);
            LOG.info("[тест] fallenLogWakes: тіло {}, лягло {}, на підлозі {}, лишилась на стовпчику {}", body != null, done[0], onFloor, stillUp);
            h.setBlock(post, Blocks.AIR);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(body != null && done[0] && onFloor == 1 && !stillUp, "колода не впала зі стовпчика");
            h.succeed();
        });
    }

    // Fij (25.12): у творчому колода поваленого дерева ламається, як простий блок, і сусідні (й та, що зверху) не стають фізичними; у виживанні — штовхається
    @GameTest(template = "arena", batch = "phys_creative", timeoutTicks = 60)
    public static void creativeBreaksFallenLog(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        BlockPos a = h.absolutePos(new BlockPos(6, 2, 7));
        BlockPos[] logs = { a, a.east(), a.east(2), a.above() };
        for (BlockPos q : logs) {
            lvl.setBlock(q, Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X), 3);
            FallenLogs.get(lvl).mark(q);
        }
        for (BlockPos q : BlockPos.betweenClosed(a.offset(3, 0, -1), a.offset(4, 2, 1))) lvl.setBlock(q, Blocks.OAK_LEAVES.defaultBlockState(), 3);   // крона
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(lvl, new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("creative".getBytes()), "creative"));
        p.moveTo(a.getX() + 0.5, a.getY(), a.getZ() + 2.5, 180, 30);
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        p.gameMode.changeGameModeForPlayer(net.minecraft.world.level.GameType.CREATIVE);
        var action = net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK;
        p.gameMode.handleBlockBreakAction(a, action, Direction.SOUTH, lvl.getMaxBuildHeight(), 1);
        h.runAfterDelay(10, () -> {
            var box = new net.minecraft.world.phys.AABB(a).inflate(8);
            boolean gone = lvl.getBlockState(a).isAir(), rest = lvl.getBlockState(logs[1]).is(Blocks.OAK_LOG) && lvl.getBlockState(logs[2]).is(Blocks.OAK_LOG) && lvl.getBlockState(logs[3]).is(Blocks.OAK_LOG);
            int bodies = lvl.getEntitiesOfClass(WoodBodyEntity.class, box).size();
            p.gameMode.changeGameModeForPlayer(net.minecraft.world.level.GameType.SURVIVAL);
            p.gameMode.handleBlockBreakAction(logs[1], action, Direction.SOUTH, lvl.getMaxBuildHeight(), 2);
            int survival = lvl.getEntitiesOfClass(WoodBodyEntity.class, box).size();
            LOG.info("[тест] creativeBreaksFallenLog: зламано {}, решта лежить {}, тіл {}; у виживанні тіл {}", gone, rest, bodies, survival);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(gone && rest && bodies == 0, "у творчому не зламалось просто");
            h.assertTrue(survival == 1, "у виживанні має штовхатись: " + survival);
            h.succeed();
        });
    }

    // 7. Fij (20.11): «гравець відскакує при наближенні» — свиня поруч із колодою (не торкається) стоїть, ледь у ній — лише виштовхує
    //    на глибину, а не відкидає; сокирою по шматку — шматок одразу купою (рубати далі)
    @GameTest(template = "arena", batch = "phys", timeoutTicks = 120)
    public static void nearbyNotLaunchedAxeSnaps(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos a = h.absolutePos(new BlockPos(7, 2, 11));
        var log = WoodBodyEntity.spawnPiece(h.getLevel(), WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK),
                new Vector3d(a.getX(), a.getY() + 0.01, a.getZ()), new Vector3d(), new Vector3d());
        var near = h.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(9, 2, 11));   // за ~0,5 бл. від колоди
        var touching = h.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(5, 2, 11));
        near.setNoAi(true);
        touching.setNoAi(true);
        Vec3 n0 = near.position();
        touching.moveTo(a.getX() - 0.35, a.getY(), a.getZ() + 0.5);       // трохи влізла в колоду
        Vec3 t0 = touching.position();
        h.runAfterDelay(40, () -> {
            double nearMoved = near.position().distanceTo(n0), touchMoved = touching.position().distanceTo(t0);
            // свій гравець: FakePlayer «Minecraft» спільний для тестів партії, і сокира в його руці псувала тест штовхання
            var p = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("axe".getBytes()), "axe_tester"));
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
            log.hurt(h.getLevel().damageSources().playerAttack(p), 1);
            boolean pile = h.getLevel().getBlockEntity(log.blockPosition()) instanceof WoodPileBlockEntity
                    || h.getLevel().getBlockEntity(a) instanceof WoodPileBlockEntity;
            LOG.info("[тест] nearbyNotLaunchedAxeSnaps: свиня поруч зсунулась {}, свиня в колоді {}, сокирою — купа {} (тіло {})",
                    nearMoved, touchMoved, pile, log.isRemoved() ? "зникло" : "є");
            near.discard();
            touching.discard();
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(nearMoved < 0.05, "свиню поруч відкинуло: " + nearMoved);
            h.assertTrue(touchMoved < 1.2, "свиню в колоді відкинуло далеко: " + touchMoved);
            h.assertTrue(pile && log.isRemoved(), "сокирою шматок не ліг купою");
            h.succeed();
        });
    }

    // 8. Fij (20.11): «по фізичних блоках можна бігати» — свиня падає на колоду-тіло й стоїть на ній, а не проходить крізь
    @GameTest(template = "arena", batch = "phys", timeoutTicks = 120)
    public static void standOnBody(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos a = h.absolutePos(new BlockPos(3, 2, 3));
        var log = WoodBodyEntity.spawnPiece(h.getLevel(), WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK),
                new Vector3d(a.getX(), a.getY() + 0.01, a.getZ()), new Vector3d(), new Vector3d());
        // стійка для броні: без розуму, але падає (свиня з вимкненим розумом висить у повітрі)
        var pig = h.spawn(net.minecraft.world.entity.EntityType.ARMOR_STAND, new BlockPos(3, 5, 3));
        pig.moveTo(a.getX() + 0.5, a.getY() + 2.2, a.getZ() + 0.5);
        double startY = pig.getY();
        h.runAfterDelay(24, () -> {   // шматок за 1,5 с лягає купою — перевірити раніше
            double top = log.body.aabb()[4], feet = pig.getY();
            boolean on = com.gigongibus.hungrycows.phys.BodyCollision.standsOn(pig) == log;
            LOG.info("[тест] standOnBody: верх колоди {}, ноги стійки {} (почала з {}), стоїть на тілі {}", top, feet, startY, on);
            pig.discard();
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(on && feet > top - 0.1 && feet < top + 0.2, "стійка не стоїть на колоді: " + feet + ", верх " + top);
            h.succeed();
        });
    }

    // 9. Fij (20.11): «гравець в'язне в дереві» — колода навскіс (45°): стійка, що була в ній, виштовхнута одразу й не застрягла;
    //    рамки щільні — біля колоди за 0,4 бл. від її краю стійка стоїть на землі, а не «на невидимій стіні»
    @GameTest(template = "arena", batch = "phys", timeoutTicks = 100)
    public static void diagonalLogNotSticky(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos a = h.absolutePos(new BlockPos(10, 2, 3));
        var log = WoodBodyEntity.spawnPiece(h.getLevel(), WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK),
                new Vector3d(a.getX(), a.getY() + 0.01, a.getZ()), new Vector3d(), new Vector3d());
        // повернута навскіс довкола свого центру
        Vector3d mid = log.body.comWorld(new Vector3d());
        log.body.q.rotateY(Math.toRadians(45));
        log.body.updateWorld();
        log.body.pos.set(mid).sub(log.body.rot.transform(new Vector3d(log.body.com)));
        var inside = h.spawn(net.minecraft.world.entity.EntityType.ARMOR_STAND, new BlockPos(10, 2, 3));
        inside.moveTo(mid.x, a.getY(), mid.z);                                    // посередині колоди
        var nearCorner = h.spawn(net.minecraft.world.entity.EntityType.ARMOR_STAND, new BlockPos(10, 2, 3));
        // кут прямої рамки навколо повернутої колоди: колода туди не дістає (≈0,3 бл. від її грані)
        nearCorner.moveTo(mid.x + 0.75, a.getY() + 1.5, mid.z + 0.75);   // край стійки — за 0,2 бл. від колоди
        h.runAfterDelay(20, () -> {
            double top = log.body.aabb()[4], floor = a.getY();
            LOG.info("[тест] diagonalLogNotSticky: стійка з середини — ноги {} (верх колоди {}), стійка біля кута — ноги {} (підлога {})",
                    inside.getY(), top, nearCorner.getY(), floor);
            inside.discard();
            nearCorner.discard();
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(inside.getY() > top - 0.1, "з колоди не виштовхнуло на неї");
            h.assertTrue(nearCorner.getY() < floor + 0.2, "біля колоди «невидима стіна»: стоїть на висоті " + (nearCorner.getY() - floor));
            h.succeed();
        });
    }

    // 10. Fij (21.11): «гравця смикає, коли стоїть на дереві» — колода похило (25°): стійка стоїть на схилі рівно (висота не скаче,
    //     не з'їжджає), а колода, що їде, везе її з собою
    @GameTest(template = "arena", batch = "phys", timeoutTicks = 140)
    public static void slopeSteadyAndCarries(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos a = h.absolutePos(new BlockPos(7, 3, 9));
        var log = WoodBodyEntity.spawnPiece(h.getLevel(), WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK),
                new Vector3d(a.getX(), a.getY(), a.getZ()), new Vector3d(), new Vector3d());
        Vector3d mid = log.body.comWorld(new Vector3d());
        log.body.q.rotateZ(Math.toRadians(25));
        log.body.updateWorld();
        log.body.pos.set(mid).sub(log.body.rot.transform(new Vector3d(log.body.com)));
        log.body.asleep = true;
        Vector3d hold = new Vector3d(log.body.pos);
        var stand = h.spawn(net.minecraft.world.entity.EntityType.ARMOR_STAND, new BlockPos(7, 5, 9));
        stand.moveTo(mid.x, mid.y + 1.2, mid.z);
        double[] ys = new double[40], xs = new double[40];
        double[] carried = new double[2];
        for (int t = 0; t < 100; t++) {
            final int k = t;
            h.runAfterDelay(t + 1, () -> {
                log.body.asleep = true;             // фізика колоду не рухає: тест сам її тримає
                log.body.asleepTicks = 0;
                log.body.v.zero(); log.body.w.zero();
                log.body.pos.set(hold);             // висить у повітрі там, де поставили (фізика раз на 0,5 с її «відпускала»)
                if (k >= 20 && k < 60) { ys[k - 20] = stand.getY(); xs[k - 20] = stand.getX(); }
                if (k == 60) carried[0] = stand.getX();
                if (k >= 60 && k < 80) hold.add(0, 0, 0.08);
                log.body.pos.set(hold);   // колода їде вбік (уздовж z) 1,6 бл.
                if (k == 90) carried[1] = stand.getZ() - mid.z;
            });
        }
        h.runAfterDelay(95, () -> {
            double ymin = 1e9, ymax = -1e9;
            for (double y : ys) { ymin = Math.min(ymin, y); ymax = Math.max(ymax, y); }
            double slide = Math.abs(xs[39] - xs[0]);
            LOG.info("[тест] slopeSteadyAndCarries: на схилі висота скаче на {}, з'їхала на {}; колода проїхала 1,6 — стійка {} (на тілі {})",
                    ymax - ymin, slide, carried[1], com.gigongibus.hungrycows.phys.BodyCollision.standsOn(stand) == log);
            stand.discard();
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(ymax - ymin < 0.01, "на схилі смикає: " + (ymax - ymin));
            h.assertTrue(slide < 0.05, "з'їжджає зі схилу: " + slide);
            h.assertTrue(carried[1] > 1.4, "колода не везе: " + carried[1]);
            h.succeed();
        });
    }

    // 11. по похилій колоді (20°) можна йти вгору й униз: висота міняється плавно, без провалів і стрибків
    @GameTest(template = "arena", batch = "phys", timeoutTicks = 120)
    public static void walkUpSlope(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos a = h.absolutePos(new BlockPos(3, 3, 11));
        var log = Physics.spawnLog(h.getLevel(), a, 0, 6);
        Vector3d mid = log.body.comWorld(new Vector3d());
        log.body.q.rotateZ(Math.toRadians(20));
        log.body.updateWorld();
        log.body.pos.set(mid).sub(log.body.rot.transform(new Vector3d(log.body.com)));
        Vector3d hold = new Vector3d(log.body.pos);
        var stand = h.spawn(net.minecraft.world.entity.EntityType.ARMOR_STAND, new BlockPos(3, 6, 11));
        stand.moveTo(mid.x - 2, mid.y + 1.5, mid.z);
        java.util.List<double[]> path = new java.util.ArrayList<>();
        for (int t = 0; t < 90; t++) {
            final int k = t;
            h.runAfterDelay(t + 1, () -> {
                log.body.asleep = true;
                log.body.asleepTicks = 0;
                log.body.v.zero(); log.body.w.zero();
                log.body.pos.set(hold);
                if (k >= 15 && k < 45) stand.setDeltaMovement(0.12, stand.getDeltaMovement().y, 0);    // угору
                if (k >= 55 && k < 85) stand.setDeltaMovement(-0.12, stand.getDeltaMovement().y, 0);   // униз
                if (k >= 15) path.add(new double[]{ stand.getX(), stand.getY() });
            });
        }
        h.runAfterDelay(92, () -> {
            double worst = 0, climbed = 0, x0 = path.get(0)[0], y0 = path.get(0)[1];
            for (int i = 1; i < path.size(); i++) {
                double dx = path.get(i)[0] - path.get(i - 1)[0], dy = path.get(i)[1] - path.get(i - 1)[1];
                // на 20° висота на крок — tan20 × зсув; більше — ривок
                worst = Math.max(worst, Math.abs(dy) - Math.abs(dx) * Math.tan(Math.toRadians(20)));
            }
            double maxX = path.stream().mapToDouble(p -> p[0]).max().orElse(0);
            double topY = path.stream().mapToDouble(p -> p[1]).max().orElse(0);
            climbed = topY - y0;
            LOG.info("[тест] walkUpSlope: пройшла вгору {} бл., піднялась на {} (очікувано ~{}), найбільший ривок {}; кінець x {} y {}",
                    maxX - x0, climbed, (maxX - x0) * Math.tan(Math.toRadians(20)), worst, path.get(path.size() - 1)[0], path.get(path.size() - 1)[1]);
            stand.discard();
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(maxX - x0 > 2, "не йде вгору схилом: " + (maxX - x0));
            h.assertTrue(Math.abs(climbed - (maxX - x0) * Math.tan(Math.toRadians(20))) < 0.15, "висота не за схилом: " + climbed);
            h.assertTrue(worst < 0.05, "ривок висоти: " + worst);
            h.succeed();
        });
    }

    // 12. Fij (21.11): «дерево на воді не повинно тонути й лишатися фізичним» — колода падає в ставок, спливає (над водою
    //     ~третина), за 30 с не стає блоками; шматок теж пливе
    @GameTest(template = "arena", batch = "phys_water", timeoutTicks = 760)
    public static void logFloats(GameTestHelper h) {
        TestWorld.calm(h, false);
        for (int x = 2; x <= 12; x++) for (int z = 2; z <= 12; z++) {
            h.setBlock(new BlockPos(x, 0, z), Blocks.WATER);               // ставок 2 бл. замість підлоги
            h.setBlock(new BlockPos(x, 1, z), Blocks.WATER);
        }
        BlockPos a = h.absolutePos(new BlockPos(4, 5, 7));
        var log = Physics.spawnLog(h.getLevel(), a, 0, 5);
        var piece = WoodBodyEntity.spawnPiece(h.getLevel(), WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK).split(Direction.Axis.Z, 8, 0)[0],
                new Vector3d(a.getX() + 1, a.getY() + 1, a.getZ() + 3), new Vector3d(), new Vector3d());
        double surface = h.absolutePos(new BlockPos(0, 1, 0)).getY() + 8 / 9.0;   // верх джерела води
        double[] low = { 1e9 };
        for (int t = 0; t < 740; t += 5) h.runAfterDelay(t + 1, () -> { if (!log.isRemoved()) low[0] = Math.min(low[0], log.body.aabb()[1]); });
        h.runAfterDelay(740, () -> {
            double[] bb = log.body.aabb();
            double above = bb[4] - surface, below = surface - bb[1];
            double[] pb = piece.isRemoved() ? null : piece.body.aabb();
            LOG.info("[тест] logFloats: колода фізична {}, у воді {}, над водою {} / під водою {} (найнижче {} під водою), спить {}; шматок фізичний {}, над водою {}",
                    !log.isRemoved(), log.body.inWater, above, below, surface - low[0], log.body.asleep, !piece.isRemoved(), pb == null ? -1 : pb[4] - surface);
            boolean ok = !log.isRemoved() && log.body.inWater && above > 0.15 && above < 0.6 && !piece.isRemoved() && pb[4] - surface > 0;
            log.discard();
            piece.discard();
            for (int x = 2; x <= 12; x++) for (int z = 2; z <= 12; z++) for (int y = 0; y <= 1; y++)
                h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(ok, "колода не пливе або стала блоками: над водою " + above);
            h.succeed();
        });
    }

    // 14. Fij (21.11): «повідцем фізичне дерево можна прив'язати до коня» — кінь іде 6 бл., колода (3 бл.) волочиться за ним,
    //     мотузка не довша за 3 бл. (з запасом), кінь повільніший; відв'язав — повідець назад, кінь знову швидкий
    @GameTest(template = "arena", batch = "phys_rope", timeoutTicks = 200)
    public static void horseDragsLog(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(lvl, new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("rope".getBytes()), "rope_tester"));
        BlockPos a = h.absolutePos(new BlockPos(2, 2, 7));
        var log = Physics.spawnLog(lvl, a, 0, 3);
        var horse = h.spawn(net.minecraft.world.entity.EntityType.HORSE, new BlockPos(7, 2, 7));
        horse.setNoAi(true);
        double baseSpeed = horse.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        ItemStack lead = new ItemStack(Items.LEAD, 2);
        Vector3d knot = new Vector3d(2.9, 0.5, 0.5);                       // торець колоди, ближчий до коня
        com.gigongibus.hungrycows.phys.Rope.tie(log, horse, knot, p, lead);
        double startX = log.body.comWorld(new Vector3d()).x;
        double[] worst = { 0 }, slowSpeed = { 0 }, horseHurt = { 0 }, fastest = { 0 };
        for (int t = 0; t < 120; t++) {
            final int k = t;
            h.runAfterDelay(t + 2, () -> {
                if (k < 80) horse.setPos(horse.getX() + (k == 40 ? 1.5 : 0.075), horse.getY(), horse.getZ());   // кінь іде 1,5 бл./с; раз — ривок на 1,5 бл.
                horseHurt[0] = horse.getMaxHealth() - horse.getHealth();
                fastest[0] = Math.max(fastest[0], log.body.v.length());
                if (k > 10 && (k < 40 || k > 105)) {                      // після ривка мотузка вирівнюється м'яко (~2 с) — не міряти
                    Vector3d kw = log.body.toWorld(knot.x, knot.y, knot.z, new Vector3d());
                    Vector3d hw = com.gigongibus.hungrycows.phys.Rope.hitch(horse, new Vector3d());
                    worst[0] = Math.max(worst[0], kw.distance(hw));
                }
                if (k == 40) slowSpeed[0] = horse.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            });
        }
        h.runAfterDelay(125, () -> {
            double moved = log.body.comWorld(new Vector3d()).x - startX;
            boolean physical = !log.isRemoved();
            int leadsBefore = lead.getCount();
            p.getInventory().clearContent();
            com.gigongibus.hungrycows.phys.Rope.untie(log, p);
            boolean gotLead = p.getInventory().countItem(Items.LEAD) == 1;
            double after = horse.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            LOG.info("[тест] horseDragsLog: найшвидша колода {}, шкода коню {}", fastest[0], horseHurt[0]);
            LOG.info("[тест] horseDragsLog: колода проїхала {} бл. (кінь 6), мотузка найдовша {}, швидкість коня {} → {} → {}, повідців у руці лишилось {}, відв'язав — повідець {}, фізична {}",
                    moved, worst[0], baseSpeed, slowSpeed[0], after, leadsBefore, gotLead, physical);
            log.discard();
            horse.discard();
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(moved > 4.5, "колода не тягнеться: " + moved);
            h.assertTrue(worst[0] < com.gigongibus.hungrycows.phys.Rope.LENGTH + 0.8, "мотузка розтягнулась: " + worst[0]);
            h.assertTrue(slowSpeed[0] < baseSpeed * 0.8 && Math.abs(after - baseSpeed) < 1e-6, "кінь не сповільнився / не відновився");
            h.assertTrue(leadsBefore == 1 && gotLead && physical, "повідець не забрало / не повернуло");
            h.assertTrue(horseHurt[0] == 0 && fastest[0] < 4, "колода б'є коня / смикається: шкода " + horseHurt[0] + ", найшвидше " + fastest[0]);
            h.succeed();
        });
    }

    // 13. Fij (21.11): «фізичне дерево не можна розрубити» → «рубається фізичним»: колода-тіло (4 бл.) упоперек — два тіла,
    //     окрема колода вздовж — дві половинки, слабкий удар — засічка, тіло одне
    @GameTest(template = "arena", batch = "phys", timeoutTicks = 120)
    public static void chopPhysicalLog(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(lvl, new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("bodychop".getBytes()), "bodychop_tester"));
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        BlockPos a = h.absolutePos(new BlockPos(3, 2, 3));
        p.moveTo(a.getX() + 2, a.getY(), a.getZ() + 2.5);
        var log = Physics.spawnLog(lvl, a, 0, 4);
        BlockPos b = h.absolutePos(new BlockPos(3, 2, 9));
        var single = Physics.spawnLog(lvl, b, 0, 1);
        h.runAfterDelay(20, () -> {
            AABB area = new AABB(h.absolutePos(new BlockPos(0, 0, 0)), h.absolutePos(new BlockPos(14, 8, 14)));   // лише свій майданчик
            // 1) упоперек волокон (вісь X — уздовж колоди) посередині другої колоди, повна сила
            var r1 = com.gigongibus.hungrycows.phys.BodyChop.chop(lvl, p, log, 1, Direction.Axis.X, 8, 1F);
            int afterAcross = lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(a).inflate(5, 2, 1.5)).size();
            // 2) окрема колода — уздовж волокон (вісь Z) посередині
            p.moveTo(b.getX() + 0.5, b.getY(), b.getZ() + 2);
            var r2 = com.gigongibus.hungrycows.phys.BodyChop.chop(lvl, p, single, 0, Direction.Axis.Z, 8, 1F);
            var near = lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(b).inflate(2));
            // 3) слабкий удар по половинці — засічка, тіло одне
            var half = near.isEmpty() ? null : near.get(0);
            var r3 = half == null ? null : com.gigongibus.hungrycows.phys.BodyChop.chop(lvl, p, half, 0, Direction.Axis.X, 8, 0.2F);
            var afterStuck = lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(b).inflate(2));
            boolean notch = afterStuck.stream().anyMatch(e -> e.body.parts.stream().anyMatch(q -> !q.gone && q.piece != null && q.piece.notch > 0));
            LOG.info("[тест] chopPhysicalLog: упоперек {} → тіл {} (старе зникло {}); уздовж {} → тіл {}; слабко {} → тіл {}, засічка {}",
                    r1, afterAcross, log.isRemoved(), r2, near.size(), r3, afterStuck.size(), notch);
            lvl.getEntitiesOfClass(WoodBodyEntity.class, area).forEach(e -> e.discard());
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(r1 == com.gigongibus.hungrycows.chop.Chopping.Result.CLEAN && afterAcross == 2 && log.isRemoved(), "упоперек не розпалось на 2: " + afterAcross);
            h.assertTrue(r2 != com.gigongibus.hungrycows.chop.Chopping.Result.NONE && near.size() == 2, "уздовж не дві половинки: " + near.size());
            h.assertTrue(r3 == com.gigongibus.hungrycows.chop.Chopping.Result.STUCK && notch && afterStuck.size() == 2, "засічки немає");
            h.succeed();
        });
    }

    // Fij (25.12): «на зрубаному дереві не може зробити рівно блок» — лінія стає на стик колод, відрубане — цілі колоди
    @GameTest(template = "arena", batch = "phys", timeoutTicks = 100)
    public static void chopOnSeamGivesWholeLog(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(lvl, new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("seam".getBytes()), "seam_tester"));
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        BlockPos a = h.absolutePos(new BlockPos(5, 2, 7));
        p.moveTo(a.getX() + 1, a.getY(), a.getZ() + 2.5);
        var log = Physics.spawnLog(lvl, a, 0, 4);
        h.runAfterDelay(20, () -> {
            int end = com.gigongibus.hungrycows.phys.BodyChop.lineAt(log.body, 0, Direction.Axis.X, 15.7), free = com.gigongibus.hungrycows.phys.BodyChop.lineAt(log.body, 0, Direction.Axis.X, 0.2),
                    mid = com.gigongibus.hungrycows.phys.BodyChop.lineAt(log.body, 0, Direction.Axis.X, 9);
            // слабкі удари в той самий стик — з обох колод — додаються
            var r1 = com.gigongibus.hungrycows.phys.BodyChop.chop(lvl, p, log, 0, Direction.Axis.X, 16, 0.5F);
            var r2 = com.gigongibus.hungrycows.phys.BodyChop.chop(lvl, p, log, 1, Direction.Axis.X, 0, 0.6F);
            var l = lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(a).inflate(6, 2, 2));
            StringBuilder sizes = new StringBuilder();
            boolean whole = true;
            for (var e : l) { sizes.append(' ').append(e.body.parts.size()); for (var q : e.body.parts) if (q.piece != null || q.state == null) whole = false; }
            LOG.info("[тест] chopOnSeam: лінія {} / вільний край {} / посередині {}; удари {} {}; тіл {} (колод{}), цілі {}", end, free, mid, r1, r2, l.size(), sizes, whole);
            l.forEach(e -> e.discard());
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(end == 16 && free == 1 && mid == 9, "лінія не на стику: " + end + " " + free + " " + mid);
            h.assertTrue(r1 == com.gigongibus.hungrycows.chop.Chopping.Result.STUCK && r2 == com.gigongibus.hungrycows.chop.Chopping.Result.CLEAN, "удари: " + r1 + " " + r2);
            h.assertTrue(l.size() == 2 && whole && l.stream().anyMatch(e -> e.body.parts.size() == 1), "не цілий блок:" + sizes);
            h.succeed();
        });
    }

    // Fij (25.12, відео): повалене дерево вже стало блоками — рівну колоду 16×16 не відрубати, лінія не ставала на стик
    @GameTest(template = "arena", batch = "phys_seam", timeoutTicks = 600)
    public static void blockSeamGivesWholeLog(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(lvl, new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("seam2".getBytes()), "seam2"));
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        BlockPos a = h.absolutePos(new BlockPos(5, 2, 7));
        p.moveTo(a.getX() + 1, a.getY(), a.getZ() + 2.5);
        var log = Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        for (int i = 0; i < 5; i++) { lvl.setBlock(a.east(i), log, 3); FallenLogs.get(lvl).mark(a.east(i)); }
        WoodPiece whole = com.gigongibus.hungrycows.chop.Chopping.targetPieces(lvl, a).get(0);
        int end = BlockSeam.lineAt(lvl, a, whole, Direction.Axis.X, 15.7), free = BlockSeam.lineAt(lvl, a, whole, Direction.Axis.X, 0.2), mid = BlockSeam.lineAt(lvl, a, whole, Direction.Axis.X, 9),
                start = BlockSeam.lineAt(lvl, a.east(), whole, Direction.Axis.X, 0.3);
        var r1 = com.gigongibus.hungrycows.chop.Chopping.chop(lvl, p, a, 0, Direction.Axis.X, 16, 0.5F);
        var r2 = com.gigongibus.hungrycows.chop.Chopping.chop(lvl, p, a.east(), 0, Direction.Axis.X, 0, 0.6F);      // той самий стик з іншої колоди
        var l = lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(a).inflate(6, 2, 2));
        h.runAfterDelay(500, () -> {
            int blocks = 0;
            for (int i = 0; i < 5; i++) if (lvl.getBlockState(a.east(i)).is(Blocks.OAK_LOG)) blocks++;
            var e = l.isEmpty() ? null : l.get(0);
            double gap = e == null ? -1 : a.getX() + 1 - (e.body.comWorld(new Vector3d()).x + 0.5);
            LOG.info("[тест] blockSeam: лінія {} / вільний край {} / посередині {} / з другої колоди {}; удари {} {}; тіл {}, колод у ряду {}, щілина {} бл., лежить {}",
                    end, free, mid, start, r1, r2, l.size(), blocks, gap, e != null && !e.isRemoved());
            boolean lies = e != null && !e.isRemoved();
            l.forEach(x -> x.discard());
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(end == 16 && free == 1 && mid == 9 && start == 0, "лінія не на стику");
            h.assertTrue(r1 == com.gigongibus.hungrycows.chop.Chopping.Result.STUCK && r2 == com.gigongibus.hungrycows.chop.Chopping.Result.CLEAN, "удари: " + r1 + " " + r2);
            h.assertTrue(l.size() == 1 && e.body.parts.size() == 1 && blocks == 4 && gap > 0.05 && gap < 0.6 && lies, "не відділилась ціла колода");
            h.succeed();
        });
    }

    // 15. Fij (21.11): «дерево плаває — стою на ньому й іду, а стрибати не можна»: стійка на плавучій колоді стрибає
    @GameTest(template = "arena", batch = "phys_water", timeoutTicks = 260)
    public static void jumpOnFloatingLog(GameTestHelper h) {
        TestWorld.calm(h, false);
        for (int x = 2; x <= 12; x++) for (int z = 2; z <= 12; z++) {
            h.setBlock(new BlockPos(x, 0, z), Blocks.WATER);
            h.setBlock(new BlockPos(x, 1, z), Blocks.WATER);
        }
        BlockPos a = h.absolutePos(new BlockPos(4, 3, 7));
        var log = Physics.spawnLog(h.getLevel(), a, 0, 5);
        var stand = h.spawn(net.minecraft.world.entity.EntityType.ARMOR_STAND, new BlockPos(6, 6, 7));
        var ground = h.spawn(net.minecraft.world.entity.EntityType.ARMOR_STAND, new BlockPos(13, 2, 13));   // для порівняння — на камені
        double[] gBase = { 0 }, gPeak = { -1e9 };
        double[] onGround = { 0 }, seen = { 0 }, base = { 0 }, peak = { -1e9 };
        for (int t = 100; t < 240; t++) {
            final int k = t;
            h.runAfterDelay(t, () -> {
                if (k < 160) { seen[0]++; if (stand.onGround()) onGround[0]++; base[0] = stand.getY(); gBase[0] = ground.getY(); }
                else { ground.setJumping(k < 165); gPeak[0] = Math.max(gPeak[0], ground.getY());
                    stand.setJumping(k < 165); peak[0] = Math.max(peak[0], stand.getY());
 }
            });
        }
        h.runAfterDelay(245, () -> {
            LOG.info("[тест] jumpOnFloatingLog: на камені стрибок {}", gPeak[0] - gBase[0]);
            ground.discard();
            LOG.info("[тест] jumpOnFloatingLog: на землі {} з {} тіків, на тілі {}, колода у воді {} спить {}, стрибок {} бл.",
                    onGround[0], seen[0], com.gigongibus.hungrycows.phys.BodyCollision.standsOn(stand) == log, log.body.inWater, log.body.asleep, peak[0] - base[0]);
            stand.discard();
            log.discard();
            for (int x = 2; x <= 12; x++) for (int z = 2; z <= 12; z++) for (int y = 0; y <= 1; y++) h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(peak[0] - base[0] > 0.8, "не стрибає з плавучої колоди: " + (peak[0] - base[0]) + ", на землі " + onGround[0] + "/" + seen[0]);
            h.succeed();
        });
    }

    // Fij (27.12, відео): «впритул до дерева гравець не може на нього застрибнути»: повалене дерево лежить не зовсім рівно, стрибок обривався. Чотири колоди
    // (нахилені до стійки, від неї, повернуті, рівна): стійка стоїть упритул, тисне на колоду й стрибає — має опинитись зверху
    @GameTest(template = "arena", batch = "phys_jump", timeoutTicks = 120)
    public static void jumpOntoLogFromClose(GameTestHelper h) {
        TestWorld.calm(h);
        double[] tilt = { 3, -3, 1, 0 }, yaw = { 0, 0, 8, 0 };
        var logs = new WoodBodyEntity[4];
        var stands = new net.minecraft.world.entity.LivingEntity[4];
        Vector3d[] hold = new Vector3d[4];
        double[] peak = new double[4];
        boolean[] on = new boolean[4];
        double floor = h.absolutePos(new BlockPos(0, 2, 0)).getY();
        for (int i = 0; i < 4; i++) {
            BlockPos a = h.absolutePos(new BlockPos(3 + (i % 2) * 7, 2, 4 + (i / 2) * 6));
            var log = logs[i] = WoodBodyEntity.spawnPiece(h.getLevel(), WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK), new Vector3d(a.getX(), a.getY(), a.getZ()), new Vector3d(), new Vector3d());
            Vector3d mid = log.body.comWorld(new Vector3d());
            log.body.q.rotateY(Math.toRadians(yaw[i])).rotateX(Math.toRadians(tilt[i]));
            log.body.updateWorld();
            log.body.pos.set(mid).sub(log.body.rot.transform(new Vector3d(log.body.com)));
            hold[i] = new Vector3d(log.body.pos);
            stands[i] = h.spawn(net.minecraft.world.entity.EntityType.ARMOR_STAND, new BlockPos(3 + (i % 2) * 7, 2, 2 + (i / 2) * 6));
            stands[i].moveTo(mid.x, floor, mid.z - 1.2);
        }
        for (int t = 1; t < 90; t++) {
            int k = t;
            h.runAfterDelay(t, () -> {
                for (int i = 0; i < 4; i++) {
                    logs[i].body.asleep = true;                     // колоду тримає тест
                    logs[i].body.asleepTicks = 0;
                    logs[i].body.v.zero(); logs[i].body.w.zero();
                    logs[i].body.pos.set(hold[i]);
                    var s = stands[i];
                    peak[i] = Math.max(peak[i], s.getY() - floor);
                    on[i] |= s.onGround() && s.getY() > floor + 0.9 && com.gigongibus.hungrycows.phys.BodyCollision.standsOn(s) == logs[i];
                    if (on[i]) continue;
                    s.setDeltaMovement(s.getDeltaMovement().add(0, 0, s.onGround() ? 0.06 : 0.02));    // тисне на колоду, як гравець з W
                    s.setJumping(k > 30);
                }
            });
        }
        h.runAfterDelay(92, () -> {
            LOG.info("[тест] jumpOntoLogFromClose: вгорі {}, найвище {}", java.util.Arrays.toString(on), java.util.Arrays.toString(peak));
            for (int i = 0; i < 4; i++) { stands[i].discard(); logs[i].discard(); }
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(on[0] && on[1] && on[2] && on[3], "не застрибнув: " + java.util.Arrays.toString(on) + " " + java.util.Arrays.toString(peak));
            h.succeed();
        });
    }

    // Fij (27.12): «через два дерева не можна пригнути»: стійка між двома колодами (щілина 0,55…1,1; нахилені по-різному) тисне на одну й стрибає — має вийти нагору
    @GameTest(template = "arena", batch = "phys_jump_two", timeoutTicks = 140)
    public static void jumpBetweenTwoLogs(GameTestHelper h) {
        TestWorld.calm(h);
        double[] gap = { 0.55, 0.59, 0.61, 0.65, 0.8, 1.1 };
        double[][] tilt = { { 0, 0 }, { 3, -3 }, { -3, 3 }, { 4, 4 } };
        int n = gap.length * tilt.length;
        var logs = new WoodBodyEntity[n][2];
        var hold = new Vector3d[n][2];
        var stands = new net.minecraft.world.entity.LivingEntity[n];
        double[] peak = new double[n];
        boolean[] on = new boolean[n];
        double floor = h.absolutePos(new BlockPos(0, 2, 0)).getY();
        for (int i = 0; i < n; i++) {
            double x = h.absolutePos(new BlockPos(2 + (i % 6) * 2, 0, 0)).getX() + 0.5, z = h.absolutePos(new BlockPos(0, 0, 2 + (i / 6) * 3)).getZ() + 0.5;
            for (int k = 0; k < 2; k++) {
                var log = logs[i][k] = WoodBodyEntity.spawnPiece(h.getLevel(), WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK), new Vector3d(x, floor, z), new Vector3d(), new Vector3d());
                log.body.q.rotateX(Math.toRadians(tilt[i / 6][k]));
                log.body.updateWorld();
                hold[i][k] = new Vector3d(x, floor + 0.5, z + (k == 0 ? -1 : 1) * (0.5 + gap[i % 6] / 2)).sub(log.body.rot.transform(new Vector3d(log.body.com)));
                log.body.pos.set(hold[i][k]);
            }
            stands[i] = h.spawn(net.minecraft.world.entity.EntityType.ARMOR_STAND, new BlockPos(2 + (i % 6) * 2, 2, 2 + (i / 6) * 3));
            stands[i].moveTo(x, floor, z);
        }
        double wide = stands[0].getBbWidth();
        for (int t = 1; t < 110; t++) {
            int k = t;
            h.runAfterDelay(t, () -> {
                for (int i = 0; i < n; i++) {
                    for (int j = 0; j < 2; j++) {
                        var b = logs[i][j].body;
                        b.asleep = true; b.asleepTicks = 0; b.v.zero(); b.w.zero(); b.pos.set(hold[i][j]);
                    }
                    var s = stands[i];
                    // стійка вужча за гравця — рамку гравця ставить тест
                    if (s.getBbWidth() < 0.6) s.setBoundingBox(new net.minecraft.world.phys.AABB(s.getX() - 0.3, s.getY(), s.getZ() - 0.3, s.getX() + 0.3, s.getY() + 1.8, s.getZ() + 0.3));
                    peak[i] = Math.max(peak[i], s.getY() - floor);
                    on[i] |= s.onGround() && s.getY() > floor + 0.9;
                    if (on[i]) continue;
                    s.setDeltaMovement(s.getDeltaMovement().add(0, 0, s.onGround() ? 0.06 : 0.02));
                    s.setJumping(k > 20);
                }
            });
        }
        h.runAfterDelay(112, () -> {
            int bad = 0;
            var sb = new StringBuilder();
            for (int i = 0; i < n; i++) {
                if (!on[i]) { bad++; sb.append(String.format(" щілина %.2f нахил %.0f/%.0f: %.2f;", gap[i % 6], tilt[i / 6][0], tilt[i / 6][1], peak[i])); }
                stands[i].discard(); logs[i][0].discard(); logs[i][1].discard();
            }
            LOG.info("[тест] jumpBetweenTwoLogs: стійка {} бл., не вийшли {} з {}:{}", wide, bad, n, sb);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(bad == 0, "не вистрибнув: " + sb);
            h.succeed();
        });
    }

    // 16. Fij (21.11): «дерево падає на інше — не ламає листя, а підскакує доволі високо»: колода на крону (3×3×2 листя)
    //     ламає листя й лягає на землю, не відскакує вгору
    @GameTest(template = "arena", batch = "phys", timeoutTicks = 140)
    public static void logBreaksThroughLeaves(GameTestHelper h) {
        TestWorld.calm(h);
        for (int x = 9; x <= 13; x++) for (int z = 9; z <= 13; z++) for (int y = 2; y <= 3; y++)
            h.setBlock(new BlockPos(x, y, z), Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true));
        BlockPos a = h.absolutePos(new BlockPos(9, 8, 11));
        var log = Physics.spawnLog(h.getLevel(), a, 0, 4);
        double[] lowest = { 1e9 }, bounce = { 0 };
        for (int t = 1; t < 100; t++) h.runAfterDelay(t, () -> {
            if (log.isRemoved()) return;
            double y = log.body.aabb()[1];
            if (y < lowest[0]) lowest[0] = y; else bounce[0] = Math.max(bounce[0], y - lowest[0]);
        });
        h.runAfterDelay(110, () -> {
            int left = 0;
            for (int x = 9; x <= 13; x++) for (int z = 9; z <= 13; z++) for (int y = 2; y <= 3; y++) if (h.getBlockState(new BlockPos(x, y, z)).is(Blocks.OAK_LEAVES)) left++;
            double floor = h.absolutePos(new BlockPos(0, 2, 0)).getY();
            LOG.info("[тест] logBreaksThroughLeaves: листя лишилось {} з 50, найнижче {} (підлога {}), найбільший підскок {}", left, lowest[0], floor, bounce[0]);
            log.discard();
            for (int x = 9; x <= 13; x++) for (int z = 9; z <= 13; z++) for (int y = 2; y <= 3; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(left < 46 && lowest[0] < floor + 0.2 && bounce[0] < 0.5, "колода не пройшла крізь листя: лишилось " + left + ", низ " + (lowest[0] - floor) + ", підскок " + bounce[0]);
            h.succeed();
        });
    }

    // 17. Fij (21.11): «дерево ламає дерев'яні блоки, але не всі разом — один-два»: колода (4 бл.) падає з висоти на дощаний поміст
    @GameTest(template = "arena", batch = "phys", timeoutTicks = 120)
    public static void logBreaksFewPlanks(GameTestHelper h) {
        TestWorld.calm(h);
        for (int x = 2; x <= 7; x++) for (int z = 10; z <= 12; z++) h.setBlock(new BlockPos(x, 3, z), Blocks.OAK_PLANKS);
        var log = Physics.spawnLog(h.getLevel(), h.absolutePos(new BlockPos(3, 9, 11)), 0, 4);
        h.runAfterDelay(60, () -> {
            int left = 0;
            for (int x = 2; x <= 7; x++) for (int z = 10; z <= 12; z++) if (h.getBlockState(new BlockPos(x, 3, z)).is(Blocks.OAK_PLANKS)) left++;
            LOG.info("[тест] logBreaksFewPlanks: дощок лишилось {} з 18", left);
            log.discard();
            for (int x = 2; x <= 7; x++) for (int z = 10; z <= 12; z++) h.setBlock(new BlockPos(x, 3, z), Blocks.AIR);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(left >= 14 && left <= 17, "дощок зламано не 1–4: лишилось " + left);
            h.succeed();
        });
    }

    // 20. Fij (21.11): «ниткою об'єднати фізичні дерева, як повідцем, — і тоді вони не стануть блоками; прив'язувати до парканів;
    //     кінь тягає купу пов'язаних колод, і що більше — то важче; відчіпляти, як повідець»
    @GameTest(template = "arena", batch = "phys_tether", timeoutTicks = 760)
    public static void tetherLogs(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(lvl, new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("tether".getBytes()), "tether_tester"));
        ItemStack str = new ItemStack(Items.STRING, 8);
        // 1) дві колоди за 2 бл. одна від одної — нитка між боками
        var a = Physics.spawnLog(lvl, h.absolutePos(new BlockPos(2, 2, 2)), 0, 3);
        var b = Physics.spawnLog(lvl, h.absolutePos(new BlockPos(2, 2, 5)), 0, 3);
        // 2) колода за 2 бл. від паркану
        BlockPos fence = new BlockPos(11, 2, 2);
        h.setBlock(fence, Blocks.OAK_FENCE);
        var c = Physics.spawnLog(lvl, h.absolutePos(new BlockPos(7, 2, 2)), 0, 2);
        // 3) кінь тягне колоду d, до неї ниткою — колода e
        var d = Physics.spawnLog(lvl, h.absolutePos(new BlockPos(2, 2, 10)), 0, 2);
        var e = Physics.spawnLog(lvl, h.absolutePos(new BlockPos(2, 2, 12)), 0, 2);
        var horse = h.spawn(net.minecraft.world.entity.EntityType.HORSE, new BlockPos(6, 2, 10));
        horse.setNoAi(true);
        double base = horse.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        double[] slowed = { 0 }, eStart = { 0 };
        h.runAfterDelay(5, () -> {
            Vector3d ac = a.body.comWorld(new Vector3d()), bc = b.body.comWorld(new Vector3d());
            com.gigongibus.hungrycows.phys.Tether.tie(a, a.body.toLocal(new Vector3d(ac).add(0, 0, 0.5), new Vector3d()),
                    b, b.body.toLocal(new Vector3d(bc).add(0, 0, -0.5), new Vector3d()), null, p, str);
            Vector3d cc = c.body.comWorld(new Vector3d());
            com.gigongibus.hungrycows.phys.Tether.tie(c, c.body.toLocal(new Vector3d(cc).add(1, 0, 0), new Vector3d()), null, null, h.absolutePos(fence), p, str);
            Vector3d dc = d.body.comWorld(new Vector3d()), ec = e.body.comWorld(new Vector3d());
            com.gigongibus.hungrycows.phys.Tether.tie(d, d.body.toLocal(new Vector3d(dc).add(0, 0, 0.5), new Vector3d()),
                    e, e.body.toLocal(new Vector3d(ec).add(0, 0, -0.5), new Vector3d()), null, p, str);
            com.gigongibus.hungrycows.phys.Rope.tie(d, horse, d.body.toLocal(new Vector3d(dc).add(1, 0, 0), new Vector3d()), p, new ItemStack(Items.LEAD));
            eStart[0] = e.body.comWorld(new Vector3d()).x;
        });
        for (int t = 10; t < 90; t++) {
            final int k = t;
            h.runAfterDelay(t, () -> {
                horse.setPos(horse.getX() + 0.06, horse.getY(), horse.getZ());       // кінь іде 1,2 бл./с
                if (k == 60) slowed[0] = horse.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            });
        }
        // довше, ніж колода лежить до блоків (20 с)
        h.runAfterDelay(740, () -> {
            Vector3d ac = a.body.comWorld(new Vector3d()), bc = b.body.comWorld(new Vector3d());
            double gapAB = Math.abs(bc.z - ac.z) - 1;
            Vector3d cKnot = c.body.toWorld(c.ties.isEmpty() ? 0 : c.ties.get(0).la.x, c.ties.isEmpty() ? 0 : c.ties.get(0).la.y, c.ties.isEmpty() ? 0 : c.ties.get(0).la.z, new Vector3d());
            BlockPos fa = h.absolutePos(fence);
            double cGap = cKnot.distance(fa.getX() + 0.5, fa.getY() + 0.75, fa.getZ() + 0.5);
            double eMoved = e.body.comWorld(new Vector3d()).x - eStart[0];
            boolean physical = !a.isRemoved() && !b.isRemoved() && !c.isRemoved() && !d.isRemoved() && !e.isRemoved();
            // відв'язати, як повідець — нитка назад
            p.getInventory().clearContent();
            boolean untied = com.gigongibus.hungrycows.phys.Tether.untieAny(lvl, b, bc, p);
            boolean gotString = p.getInventory().countItem(Items.STRING) == 1;
            double expectSlow = 4.0 / (4.0 + com.gigongibus.hungrycows.phys.Rope.HORSE_PULL);
            LOG.info("[тест] tetherLogs: щілина між колодами {} (нитка {}), колода біля паркану {} бл., кінь {} → {} (чекали ×{}), друга колода проїхала {} бл., фізичні {}, відв'язав {} нитка {}, ниток витрачено {}",
                    gapAB, com.gigongibus.hungrycows.phys.Tether.LENGTH, cGap, base, slowed[0], 1 - expectSlow, eMoved, physical, untied, gotString, 8 - str.getCount());
            lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(h.absolutePos(new BlockPos(0, 0, 0)), h.absolutePos(new BlockPos(14, 8, 14)))).forEach(x -> x.discard());
            horse.discard();
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(physical, "пов'язані колоди стали блоками");
            h.assertTrue(gapAB < 1.0, "колоди не стягнулись: щілина " + gapAB);
            h.assertTrue(cGap < 1.0, "колода не підтягнулась до паркану: " + cGap);
            h.assertTrue(Math.abs(slowed[0] - base * (1 - expectSlow)) < 0.01, "кінь сповільнений не за купою: " + slowed[0]);
            h.assertTrue(eMoved > 2.5, "пов'язана колода не їде за конем: " + eMoved);
            h.assertTrue(untied && gotString && str.getCount() == 5, "нитка не відв'язалась / не повернулась");
            h.succeed();
        });
    }
}
