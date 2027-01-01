package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.carry.Carrying;
import com.gigongibus.hungrycows.carve.Carving;
import com.gigongibus.hungrycows.carve.ChiselItem;
import com.gigongibus.hungrycows.chop.Chiseling;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.gigongibus.hungrycows.weight.WoodWeight;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/** Зубило по колодах і шматках (Fij, 1.01) */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowChiselTests {
    private static final Logger LOG = LogUtils.getLogger();

    private static FakePlayer player(GameTestHelper h, ItemStack held) {
        var p = new FakePlayer(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "[chisel]"));
        p.setItemInHand(InteractionHand.MAIN_HAND, held);
        return p;
    }

    /** Удар згори в точку (px, pz) пікселів шматка index */
    private static Chiseling.Cut down(WoodPiece w, int index, double px, double pz, ChiselItem c, boolean turned) {
        int[] hit = w.hit(new double[]{ w.x + px, 40, w.z + pz }, new double[]{ 0, -1, 0 }, 99);
        return hit == null ? null : Chiseling.cut(w, index, hit, px, hit[1] + 1, pz, c, turned);
    }

    // 1. Розміри, поворот леза, глибина, стінка; зістругав бік — шматок менший; прорізав наскрізь — два шматки; порожній бік — торець / розкол
    @GameTest(template = "platform", batch = "chisel", timeoutTicks = 20)
    public static void chiselRules(GameTestHelper h) {
        WoodPiece log = WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK);
        StringBuilder out = new StringBuilder();
        int[] want = { 1, 2, 3, 6 };
        int k = 0;
        for (var item : List.of(Carving.CHISEL_SMALL, Carving.CHISEL, Carving.CHISEL_LARGE, Carving.CHISEL_WIDE)) {
            ChiselItem c = (ChiselItem) item.get();
            var along = down(log, 0, 8.3, 8.3, c, false);
            var across = down(log, 0, 8.3, 8.3, c, true);
            int n = Chiseling.cells(log, along).size();
            out.append(n).append(" (").append(along.nu()).append("×").append(along.nv()).append(" / ").append(across.nu()).append("×").append(across.nv()).append(") ");
            h.assertTrue(n == want[k++] && along.nu() >= along.nv() && along.nu() == across.nv(), "розмір чи поворот: " + out);
        }
        ChiselItem small = (ChiselItem) Carving.CHISEL_SMALL.get(), wide = (ChiselItem) Carving.CHISEL_WIDE.get();
        // глибше й глибше в те саме місце — на 10 пікселів
        WoodPiece w = log;
        for (int i = 0; i < 10; i++) w = w.carved(Chiseling.cells(w, down(w, 0, 8.3, 8.3, small, false))).get(0);
        int[] deep = w.hit(new double[]{ 8.3, 40, 8.3 }, new double[]{ 0, -1, 0 }, 99);
        // широким біля самої ямки: там, де вже порожньо, нічого не зніме; сусіднє — так
        int beside = Chiseling.cells(w, down(w, 0, 9.5, 8.3, wide, false)).size();
        // зняти весь верх — шматок 15 заввишки, верх — розкол, вирізаного немає
        WoodPiece t = plane(log);
        boolean planed = t.sy == 15 && t.dug == null && t.faces[Direction.UP.get3DDataValue()] == WoodPiece.SPLIT && t.faces[Direction.DOWN.get3DDataValue()] == WoodPiece.BARK;
        // прорізати наскрізь упоперек
        List<int[]> slot = new ArrayList<>();
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) slot.add(new int[]{ 5, y, z });
        List<WoodPiece> two = log.carved(slot);
        boolean split = two.size() == 2 && two.get(0).sx + two.get(1).sx == 15 && two.stream().allMatch(p -> p.dug == null);
        LOG.info("[тест] chiselRules: {}; глибина {}; поруч {}; зістругав {}; наскрізь {}", out, deep == null ? "наскрізь" : 15 - deep[1], beside, planed, split);
        h.assertTrue(deep != null && deep[1] == 5, "не 10 пікселів углиб");
        h.assertTrue(beside == 5 || beside == 4, "біля ямки зняло " + beside);
        h.assertTrue(planed, "зістругав верх — не 15: " + t.sy);
        h.assertTrue(split, "прорізав наскрізь — не два шматки: " + two.size());
        h.succeed();
    }

    private static WoodPiece plane(WoodPiece w) {
        List<int[]> top = new ArrayList<>();
        for (int x = 0; x < w.sx; x++) for (int z = 0; z < w.sz; z++) top.add(new int[]{ x, w.sy - 1, z });
        return w.carved(top).get(0);
    }

    /** Несиметричний малюнок: літера «Г» на верху */
    private static WoodPiece letter(WoodPiece w) {
        List<int[]> l = new ArrayList<>();
        for (int i = 3; i < 11; i++) l.add(new int[]{ i, 15, 4 });
        for (int i = 5; i < 9; i++) l.add(new int[]{ 3, 15, i });
        return w.carved(l).get(0);
    }

    /** Чи той самий малюнок після якогось СПРАВЖНЬОГО повороту */
    private static boolean sameShape(WoodPiece a, WoodPiece b) {
        for (var q : WoodPiece.turnsNear(new org.joml.Quaterniond())) {
            WoodPiece r = a.rotated(new org.joml.Matrix3d().rotation(q));
            if (r.dug != null && r.dug.equals(b.dug) && r.grain == b.grain && java.util.Arrays.equals(r.faces, b.faces)) return true;
        }
        return false;
    }

    // 2. Вирізане не губиться й не стає дзеркальним: предмет, збереження, усі повороти, розруб сокирою; однакові складаються, різні — ні; легшає
    @GameTest(template = "platform", batch = "chisel", timeoutTicks = 20)
    public static void carvedStays(GameTestHelper h) {
        WoodPiece w = letter(WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK));
        ItemStack s = WoodPieceItem.of(w);
        WoodPiece back = WoodPieceItem.piece(s), saved = WoodPiece.load(w.save());
        boolean item = sameShape(w, back), save = w.dug.equals(saved.dug), log = Carrying.stackOf(w).is(Chopping.WOOD_PIECE.get());
        boolean perms = true;
        for (int[] p : new int[][]{ { 0, 1, 2 }, { 2, 1, 0 }, { 1, 0, 2 }, { 0, 2, 1 }, { 1, 2, 0 }, { 2, 0, 1 } }) perms &= sameShape(w, w.reoriented(p));
        // той самий шматок, хоч як повернутий, — той самий предмет
        boolean one = true;
        for (var q : WoodPiece.turnsNear(new org.joml.Quaterniond())) one &= WoodPieceItem.stacks(s, WoodPieceItem.of(w.rotated(new org.joml.Matrix3d().rotation(q))));
        boolean other = WoodPieceItem.stacks(s, WoodPieceItem.of(WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK)));
        WoodPiece[] half = w.split(Direction.Axis.X, 8, 0);
        int gone = 0;
        for (WoodPiece p : half) for (int y = 0; y < p.sy; y++) for (int z = 0; z < p.sz; z++) for (int x = 0; x < p.sx; x++) if (p.dug != null && p.dug.gone(x, y, z)) gone++;
        double lighter = WoodWeight.kg(WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK)) - WoodWeight.kg(w);
        LOG.info("[тест] carvedStays: предмет {}, збереження {}, не ціла колода {}, повороти {}, один предмет {}, з цілою {}, після розрубу пікселів {} (було 12), легший на {} кг",
                item, save, log, perms, one, other, gone, String.format("%.2f", lighter));
        h.assertTrue(item && save && log && perms && one && !other, "вирізане змінилось дорогою");
        h.assertTrue(gone == 12 && lighter > 0, "розруб чи вага: " + gone + " " + lighter);
        h.succeed();
    }

    // Команда /hungrycows hollow: одним ударом вся середина з того боку, куди б'є; стінки й дно цілі; удруге, замалий шматок — нічого; дерево — як звичайне зубило
    @GameTest(template = "arena", batch = "chisel_hollow", timeoutTicks = 40)
    public static void hollowCommand(GameTestHelper h) {
        TestWorld.calm(h);
        var p = player(h, ItemStack.EMPTY);
        var source = p.createCommandSourceStack().withPermission(4).withSuppressedOutput();
        for (int wall : new int[]{ 1, 3 }) for (Direction f : new Direction[]{ Direction.UP, Direction.NORTH }) {
            p.getInventory().clearContent();
            h.getLevel().getServer().getCommands().performPrefixedCommand(source, "hungrycows hollow" + (wall == 1 ? "" : " " + wall));
            ItemStack tool = p.getMainHandItem();
            h.assertTrue(ChiselItem.hollow(tool) == wall, "команда не дала зубила: " + tool);
            BlockPos at = new BlockPos(f == Direction.UP ? 4 : 9, 2, wall * 3 + 2), pos = h.absolutePos(at);
            h.setBlock(at, Blocks.OAK_LOG);
            p.setPos(Vec3.atBottomCenterOf(pos).add(0, 0, -2));
            WoodPiece w = Chiseling.targets(h.getLevel(), pos).get(0);
            int[] hit = f == Direction.UP ? w.hit(new double[]{ 8.3, 40, 8.3 }, new double[]{ 0, -1, 0 }, 99) : w.hit(new double[]{ 8.3, 8.3, -20 }, new double[]{ 0, 0, 1 }, 99);
            var cut = Chiseling.cut(w, 0, hit, 8.3, f == Direction.UP ? 16 : 8.3, f == Direction.UP ? 8.3 : 0, (ChiselItem) tool.getItem(), false);
            h.assertTrue(Chiseling.strike(h.getLevel(), p, pos, cut) && h.getLevel().getBlockEntity(pos) instanceof WoodPileBlockEntity, "удар " + f);
            var pieces = ((WoodPileBlockEntity) h.getLevel().getBlockEntity(pos)).pieces();
            WoodPiece r = pieces.get(0);
            int left = 0, in = 16 - 2 * wall;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) if (r.wood(x, y, z)) left++;
            boolean bottom = f == Direction.UP ? r.wood(8, wall - 1, 8) && !r.wood(8, wall, 8) && !r.wood(8, 15, 8) : r.wood(8, 8, 16 - wall) && !r.wood(8, 8, 15 - wall) && !r.wood(8, 8, 0);
            h.assertTrue(pieces.size() == 1 && left == 4096 - in * in * (16 - wall) && bottom, f + ", стінка " + wall + ": лишилось " + left);
            h.assertTrue(tool.getDamageValue() == Chiseling.WEAR && !Chiseling.strike(h.getLevel(), p, pos, cut), "удруге різати нічого");
            WoodPiece small = new WoodPiece(0, 0, 0, 2, 5, 9, Direction.Axis.Y);
var alone = new com.gigongibus.hungrycows.chop.Hollow.Member(0, null, small, 0, 0, 0);
            h.assertTrue(com.gigongibus.hungrycows.chop.Hollow.cells(List.of(alone), alone, wall, Direction.UP).isEmpty(), "замалий шматок");
        }
        h.succeed();
    }

    // 3. У світі: колода блоком → видовбане корито; зубило зношується; узяв і поклав — вирізане згори; сокирою рубається далі
    @GameTest(template = "arena", batch = "chisel", timeoutTicks = 60)
    public static void troughInWorld(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos at = new BlockPos(7, 2, 7), pos = h.absolutePos(at);
        h.setBlock(at, Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X));
        var p = player(h, new ItemStack(Carving.CHISEL_WIDE.get()));
        p.setPos(Vec3.atBottomCenterOf(pos).add(0, 0, 2));
        ChiselItem c = (ChiselItem) p.getMainHandItem().getItem();
        int hits = 0;
        for (int y = 0; y < 6; y++) for (int z = 4; z < 12; z += 2) for (int x = 2; x < 14; x += 3) {
            WoodPiece w = Chiseling.targets(h.getLevel(), pos).get(0);
            if (Chiseling.strike(h.getLevel(), p, pos, down(w, 0, x + 1.5, z + 1, c, false))) hits++;
        }
        h.assertTrue(h.getLevel().getBlockEntity(pos) instanceof WoodPileBlockEntity, "колода не стала вирізаним шматком");
        var pile = (WoodPileBlockEntity) h.getLevel().getBlockEntity(pos);
        WoodPiece w = pile.pieces().get(0);
        double bottom = pile.shape().max(Direction.Axis.Y, 0.5, 0.5);
        boolean room = !pile.shape().toAabbs().stream().anyMatch(b -> b.contains(0.5, 0.8, 0.5)) && pile.shape().toAabbs().stream().anyMatch(b -> b.contains(0.5, 0.3, 0.5));
        int wear = p.getMainHandItem().getDamageValue();
        // у руки й назад: 40 разів — завжди вирізаним догори
        ItemStack s = WoodPieceItem.of(w);
        int up = 0;
        BlockPos near = pos.west(3);
        for (int i = 0; i < 40; i++) {
            p.setItemInHand(InteractionHand.MAIN_HAND, s.copy());
            p.setPos(Vec3.atBottomCenterOf(near).add(0, 0, 2));
            p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, Vec3.atBottomCenterOf(near));
            com.gigongibus.hungrycows.phys.WoodPlacing.place(p, p.getMainHandItem(), new net.minecraft.world.phys.BlockHitResult(Vec3.atBottomCenterOf(near), Direction.UP, near.below(), false));
            if (h.getLevel().getBlockEntity(near) instanceof WoodPileBlockEntity b && b.pieces().size() == 1 && !b.pieces().get(0).wood(8, 12, 8) && b.pieces().get(0).wood(8, 3, 8)) up++;
            h.getLevel().setBlock(near, Blocks.AIR.defaultBlockState(), 3);
        }
        // сокирою навпіл
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.DIAMOND_AXE));
        p.setPos(Vec3.atBottomCenterOf(pos).add(0, 0, 2));
        var r = Chopping.chop(h.getLevel(), p, pos, 0, Direction.Axis.X, 8, 1F);
        LOG.info("[тест] troughInWorld: ударів {}, знос {}, дно на {}, порожньо всередині {}, догори {} з 40, сокира {}", hits, wear, bottom, room, up, r);
        h.assertTrue(hits == 96 && wear == 96, "ударів " + hits + ", знос " + wear);
        h.assertTrue(w.dug != null && w.dug.left() < 0.9 && room, "корита немає");
        h.assertTrue(up == 40, "не вирізаним догори: " + up);
        h.assertTrue(r == Chopping.Result.CLEAN || r == Chopping.Result.HARD, "сокира не бере: " + r);
        h.succeed();
    }

    // 4. Фізичне тіло: різьба не будить і не міняє його; прорізав наскрізь — два тіла; дерево, що росте, зубило поки не бере
    @GameTest(template = "arena", batch = "chisel_body", timeoutTicks = 200)
    public static void carveBody(GameTestHelper h) {
        TestWorld.calm(h);
        Vec3 o = Vec3.atLowerCornerOf(h.absolutePos(new BlockPos(6, 2, 6)));
        WoodPiece log = WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK);
        var e = WoodBodyEntity.spawnPiece(h.getLevel(), log, new org.joml.Vector3d(o.x, o.y, o.z), new org.joml.Vector3d(), new org.joml.Vector3d());
        var p = player(h, new ItemStack(Carving.CHISEL.get()));
        p.setPos(o.add(0.5, 0, 2.5));
        ChiselItem c = (ChiselItem) p.getMainHandItem().getItem();
        h.runAfterDelay(15, () -> {
            h.assertTrue(e != null && !e.isRemoved(), "тіла немає");
            double mass = e.body.mass;
            var at = new org.joml.Vector3d(e.body.pos);
            int hits = 0;
            for (int i = 0; i < 10; i++) if (Chiseling.strike(h.getLevel(), p, e, down(e.body.parts.get(0).piece, 0, 4 + i % 3 * 2 + 1, 8, c, false))) hits++;
            double moved = at.distance(e.body.pos), lost = mass - e.body.mass;
            boolean same = !e.isRemoved() && e.body.parts.get(0).piece.dug != null;
            List<int[]> slot = new ArrayList<>();
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) slot.add(new int[]{ 11, y, z });
            var w = e.body.parts.get(0).piece;
            com.gigongibus.hungrycows.phys.BodyChop.carved(h.getLevel(), e, 0, w.carved(slot), Direction.Axis.X);
            int bodies = h.getLevel().getEntitiesOfClass(WoodBodyEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(new BlockPos(6, 2, 6))).inflate(3), b -> !b.isRemoved()).size();
            LOG.info("[тест] carveBody: ударів {}, зсунулось {}, полегшало на {} т, те саме тіло {}, після прорізу тіл {}", hits, moved, String.format("%.4f", lost), same, bodies);
            h.assertTrue(hits == 10 && moved < 1e-6 && lost > 0 && same, "різьба по тілу");
            h.assertTrue(bodies == 2, "прорізав наскрізь — тіл " + bodies);
            h.succeed();
        });
    }

    // 5. Купа на вирізаному
    @GameTest(template = "platform", batch = "chisel", timeoutTicks = 20)
    public static void pileSettlesOnCarved(GameTestHelper h) {
        // у вирізаному жолобі брусочок лягає на дно, а не висить на рівні країв
        BlockPos at = new BlockPos(4, 2, 4);
        h.setBlock(at, Chopping.WOOD_PILE.get());
        var be = (WoodPileBlockEntity) h.getBlockEntity(at);
        WoodPiece log = WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK);
        List<int[]> l = new ArrayList<>();
        for (int y = 10; y < 16; y++) for (int z = 5; z < 11; z++) for (int x = 0; x < 16; x++) l.add(new int[]{ x, y, z });
        WoodPiece trough = log.carved(l).get(0), bar = new WoodPiece(4, 12, 6, 8, 2, 2, Direction.Axis.X);
        be.setPieces(new ArrayList<>(List.of(trough, bar)));
        int y = be.pieces().get(1).y, ty = be.pieces().get(0).y;
        LOG.info("[тест] pileSettlesOnCarved: брусок на {}, корито на {}", y, ty);
        h.assertTrue(y == 10 && ty == 0, "брусок не на дні: " + y);
        h.succeed();
    }

    /** Удар зубилом збоку по колоді дерева: бік side, висота y, місце уздовж боку a (пікс.) */
    private static boolean side(GameTestHelper h, FakePlayer p, BlockPos pos, Direction side, double a, double y, boolean turned) {
        WoodPiece w = Chiseling.living(h.getLevel(), pos);
        if (w == null) return false;
        double[] at = { side.getAxis() == Direction.Axis.X ? 8 + side.getStepX() * 30 : a, y, side.getAxis() == Direction.Axis.Z ? 8 + side.getStepZ() * 30 : a };
        double[] dir = { -side.getStepX(), 0, -side.getStepZ() };
        int[] hit = w.hit(at, dir, 99);
        if (hit == null) return false;
        double t = hit[4] / 1000.0;
        p.setPos(Vec3.atBottomCenterOf(pos).add(side.getStepX() * 1.5, -0.5, side.getStepZ() * 1.5));
        return Chiseling.strike(h.getLevel(), p, pos, Chiseling.cut(w, 0, hit, at[0] + dir[0] * t - w.x, at[1] - w.y, at[2] + dir[2] * t - w.z, (ChiselItem) p.getMainHandItem().getItem(), turned));
    }

    // 6. Живе дерево: 1 / 2 / 3 / 5 ударів на піксель, глибше 4 — ні; вирізане до стику; сокира рубає далі; обстругав з усіх боків — падає
    @GameTest(template = "arena", batch = "chisel_tree", timeoutTicks = 200)
    public static void livingTree(GameTestHelper h) {
        TestWorld.calm(h);
        var level = h.getLevel();
        BlockPos base = h.absolutePos(new BlockPos(7, 2, 7));
        level.setBlock(base.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
        level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.CONFIGURED_FEATURE).getHolderOrThrow(net.minecraft.data.worldgen.features.TreeFeatures.OAK).value()
                .place(level, level.getChunkSource().getGenerator(), level.random, base);
        h.assertTrue(level.getBlockState(base).is(Blocks.OAK_LOG), "дуб не виріс");
        BlockPos log = base.above();
        var p = player(h, new ItemStack(Carving.CHISEL_SMALL.get()));
        StringBuilder need = new StringBuilder();
        for (int d = 0; d < 5; d++) {
            int n = 0;
            while (n < 9 && side(h, p, log, Direction.NORTH, 8.5, 8.5, false)) {
                n++;
                if (!Chiseling.living(level, log).wood(8, 8, d)) break;
            }
            need.append(n).append(' ');
        }
        // до самого стику з верхньою колодою — вона теж малюється наша, але ціла
        side(h, p, log, Direction.SOUTH, 8.5, 15.5, false);
        var upper = level.getBlockEntity(log.above()) instanceof com.gigongibus.hungrycows.fell.FellingCutBlockEntity u ? u : null;
        boolean seam = upper != null && !upper.worked() && com.gigongibus.hungrycows.fell.Felling.isTrunk(level, log.above());
        LOG.info("[тест] livingTree: ударів на піксель {}; стик {}", need, seam);
        h.assertTrue(need.toString().equals("1 2 3 5 0 "), "ударів на піксель: " + need);
        h.assertTrue(seam, "сусідня колода на стику");
        // обстругати широким кільце 3 пікс. заввишки з усіх боків
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Carving.CHISEL_LARGE.get()));
        p.getMainHandItem().getOrCreateTag().putBoolean("Unbreakable", true);
        int hits = 0;
        java.util.function.Supplier<WoodBodyEntity> body = () -> level.getEntitiesOfClass(WoodBodyEntity.class, new net.minecraft.world.phys.AABB(base).inflate(8), b -> !b.isRemoved()).stream().findFirst().orElse(null);
        for (int round = 0; round < 60 && body.get() == null; round++) for (Direction d : Direction.Plane.HORIZONTAL) for (double a = 1.5; a < 16 && body.get() == null; a += 3) if (side(h, p, log, d, Math.min(a, 14.5), 4.5, true)) hits++;
        WoodBodyEntity e = body.get();
        boolean stump = level.getBlockEntity(log) instanceof com.gigongibus.hungrycows.fell.FellingCutBlockEntity f && f.felled();
        LOG.info("[тест] livingTree: обстругав за {} ударів, впало {}, пень {}, частин {}", hits, e != null, stump, e == null ? 0 : e.body.parts.size());
        h.assertTrue(e != null && stump, "обстругане дерево не впало за " + hits);
        h.assertTrue(hits > 60, "зубилом надто швидко: " + hits);
        h.succeed();
    }

    // 7. Три боки обстругано — стоїть; сокирі лишається менше; велетень від зубила не падає
    @GameTest(template = "arena", batch = "chisel_tree_axe", timeoutTicks = 200)
    public static void chiselThenAxe(GameTestHelper h) {
        TestWorld.calm(h);
        var level = h.getLevel();
        int[] hits = new int[2];
        for (int k = 0; k < 2; k++) {
            BlockPos base = h.absolutePos(new BlockPos(7, 2, 7));
            level.setBlock(base.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
            for (int y = 0; y < 5; y++) level.setBlock(base.above(y), Blocks.OAK_LOG.defaultBlockState(), 3);
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) for (int y = 3; y < 6; y++) if (level.getBlockState(base.offset(x, y, z)).isAir())
                level.setBlock(base.offset(x, y, z), Blocks.OAK_LEAVES.defaultBlockState(), 3);
            BlockPos log = base.above();
            var p = player(h, new ItemStack(Carving.CHISEL_WIDE.get()));
            p.getMainHandItem().getOrCreateTag().putBoolean("Unbreakable", true);
            if (k == 1) for (int i = 0; i < 40; i++) for (Direction d : new Direction[]{ Direction.NORTH, Direction.EAST, Direction.WEST }) for (double a = 1.5; a < 16; a += 3) side(h, p, log, d, Math.min(a, 14.5), 8, true);
            h.assertTrue(com.gigongibus.hungrycows.fell.Felling.isTrunk(level, log), "з трьох боків — уже впало");
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.IRON_AXE));
            p.setPos(Vec3.atBottomCenterOf(log).add(0, -1, 1.5));
            p.setYRot(180);
            for (int i = 0; i < 90 && com.gigongibus.hungrycows.fell.Felling.isTrunk(level, log); i++) { Chopping.chop(level, p, log, 0, Direction.Axis.Y, 8, 1F); hits[k]++; }
            for (WoodBodyEntity b : level.getEntitiesOfClass(WoodBodyEntity.class, new net.minecraft.world.phys.AABB(base).inflate(10))) b.discard();
            for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) for (int y = 0; y < 8; y++) level.setBlock(base.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
        }
        LOG.info("[тест] chiselThenAxe: сокирою ціле {} ударів, після зубила з трьох боків {}", hits[0], hits[1]);
        h.assertTrue(hits[1] < hits[0] * 0.7 && hits[1] > 0, "сокира не рахує вирізаного: " + hits[0] + " / " + hits[1]);
        h.succeed();
    }

    /** Промені з усіх боків: найближча намальована грань — там, де справді дерево (w.hit), і дивиться на гравця; скільки промахів */
    private static int holes(WoodPiece w, List<float[][]> quads, int rays) {
        var rnd = net.minecraft.util.RandomSource.create(3);
        int bad = 0;
        for (int n = 0; n < rays; n++) {
            Vec3 from = new Vec3(rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian()).normalize().scale(30).add(8, 8, 8);
            Vec3 d = new Vec3(rnd.nextDouble() * 16, rnd.nextDouble() * 16, rnd.nextDouble() * 16).subtract(from).normalize();
            int[] hit = w.hit(new double[]{ from.x, from.y, from.z }, new double[]{ d.x, d.y, d.z }, 99);
            double best = 99, front = 99;
            for (float[][] q : quads) for (int t = 0; t < 2; t++) {
                Vec3 a = new Vec3(q[0][0], q[0][1], q[0][2]), e1 = new Vec3(q[1 + t][0], q[1 + t][1], q[1 + t][2]).subtract(a), e2 = new Vec3(q[2 + t][0], q[2 + t][1], q[2 + t][2]).subtract(a);
                Vec3 p = d.cross(e2), o = from.subtract(a), c = o.cross(e1);
                double det = e1.dot(p);
                if (Math.abs(det) < 1e-9) continue;
                double u = o.dot(p) / det, v = d.dot(c) / det, k = e2.dot(c) / det;
                if (u < 0 || v < 0 || u + v > 1 || k < 0) continue;
                best = Math.min(best, k);
                if (det > 0) front = Math.min(front, k);          // грань обернена до ока
            }
            double want = hit == null ? 99 : hit[4] / 1000.0;
            if (Math.abs(front - want) > 0.05 || best < front - 0.05) bad++;
        }
        return bad;
    }

    // 8. Навскіс (Fij, 1.01): лише мале, пів пікселя, чотири боки; ще удар — решта; не губиться від повороту, предмета, розрубу; без щілин; дерево й тіло
    @GameTest(template = "arena", batch = "chisel_slant", timeoutTicks = 100)
    public static void slantedCut(GameTestHelper h) {
        TestWorld.calm(h);
        var level = h.getLevel();
        ChiselItem small = (ChiselItem) Carving.CHISEL_SMALL.get();
        WoodPiece log = WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK);
        // верхнє ребро: зрізати з півдня; промінь згори тепер упирається в скіс, нижче ніж верх
        int[] hit = log.hit(new double[]{ 8.3, 40, 15.7 }, new double[]{ 0, -1, 0 }, 99);
        var cut = Chiseling.cut(log, 0, hit, 8.3, 16, 15.7, small, false, Direction.SOUTH);
        int[] cell = Chiseling.cells(log, cut).get(0);
        int mask = Chiseling.slant(log, cut, cell);
        WoodPiece w = log.carved(List.of(cell), mask).get(0);
        int[] on = w.hit(new double[]{ 8.3, 40, 15.7 }, new double[]{ 0, -1, 0 }, 99);
        boolean half = w.wood(8, 15, 15) && w.slant(8, 15, 15) == mask && Math.abs(w.dug.left() - (1 - 0.5 / 4096)) < 1e-6 && on != null && Math.abs(on[4] / 1000.0 - 24.7) < 0.02;
        var again = Chiseling.cut(w, 0, on, 8.3, 15.3, 15.7, small, false, Direction.SOUTH);
        boolean rest = Chiseling.slant(w, again, cell) == 0 && !w.carved(Chiseling.cells(w, again)).get(0).wood(8, 15, 15);
        // купа випадкових скосів: поворот, предмет, збереження, розруб; поверхня замкнена
        var rnd = net.minecraft.util.RandomSource.create(7);
        WoodPiece m = letter(log);
        for (int i = 0; i < 300; i++) {
            double[] o = { rnd.nextDouble() * 16, rnd.nextDouble() * 16, rnd.nextDouble() * 16 }, d = new double[3];
            Direction f = Direction.from3DDataValue(rnd.nextInt(6)), s;
            do s = Direction.from3DDataValue(rnd.nextInt(6)); while (s.getAxis() == f.getAxis());
            o[f.getAxis().ordinal()] = 8 + 30 * f.getAxisDirection().getStep();
            d[f.getAxis().ordinal()] = -f.getAxisDirection().getStep();
            int[] at = m.hit(o, d, 99);
            if (at == null) continue;
            var c = Chiseling.cut(m, 0, at, o[0], o[1], o[2], small, false, rnd.nextInt(5) == 0 || Direction.from3DDataValue(at[3]).getAxis() == s.getAxis() ? null : s);
            var l = Chiseling.cells(m, c);
            h.assertTrue(l.size() == 1, "видно піксель, а зрізати не можна: " + c);
            m = m.carved(l, Chiseling.slant(m, c, l.get(0))).get(0);
        }
        WoodPiece back = WoodPieceItem.piece(WoodPieceItem.of(m));
        boolean keeps = sameShape(m, back) && m.dug.equals(WoodPiece.load(m.save()).dug);
        for (var q : WoodPiece.turnsNear(new org.joml.Quaterniond())) {
            WoodPiece r = m.rotated(new org.joml.Matrix3d().rotation(q));
            keeps &= WoodPieceItem.stacks(WoodPieceItem.of(m), WoodPieceItem.of(r));
        }
        WoodPiece[] two = m.split(Direction.Axis.X, 8, 0);
        double all = m.volume() * m.dug.left(), parts = two[0].volume() * two[0].dug.left() + two[1].volume() * two[1].dug.left();
        float lap = com.gigongibus.hungrycows.client.DugMesh.LAP, lap2 = com.gigongibus.hungrycows.client.CarvedLog.LAP;
        com.gigongibus.hungrycows.client.DugMesh.LAP = com.gigongibus.hungrycows.client.CarvedLog.LAP = 0;
        int rays = 6000, mesh = holes(m, com.gigongibus.hungrycows.client.DugMesh.of(m.copy()).stream().map(q -> q.v()).toList(), rays);
        boolean[] gone = new boolean[4096];
        byte[] slant = new byte[4096];
        for (int y = 0; y < m.sy; y++) for (int z = 0; z < m.sz; z++) for (int x = 0; x < m.sx; x++) {
            int i = (y * 16 + z) * 16 + x;
            gone[i] = m.dug.gone(x, y, z);
            slant[i] = (byte) m.slant(x, y, z);
        }
        int tree = holes(m, com.gigongibus.hungrycows.client.CarvedLog.build(List.of(), com.gigongibus.hungrycows.client.CarvedLog.ALL, gone, slant).stream().map(q -> q.v()).toList(), rays);
        com.gigongibus.hungrycows.client.DugMesh.LAP = lap;
        com.gigongibus.hungrycows.client.CarvedLog.LAP = lap2;
        LOG.info("[тест] slantedCut: половинка {}, решта {}, зберігається {}, дерева {} = {} після розрубу; промені повз: {} (шматок), {} (дерево) з {}", half, rest, keeps, all, parts, mesh, tree, rays);
        h.assertTrue(half && rest && keeps && Math.abs(all - parts) < 0.01, "скіс");
        h.assertTrue(mesh <= rays / 1000 && tree <= rays / 1000 && m.sy == 16, "щілини в малюнку: " + mesh + " / " + tree);
        // у світі: колода; тільки мале
        BlockPos pos = h.absolutePos(new BlockPos(7, 2, 7)), base = h.absolutePos(new BlockPos(3, 2, 3));
        level.setBlock(pos, Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X), 3);
        var p = player(h, new ItemStack(Carving.CHISEL.get()));
        p.setPos(Vec3.atBottomCenterOf(pos).add(0, 0, 2));
        boolean middle = Chiseling.strike(level, p, pos, cut);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(small));
        boolean ours = Chiseling.strike(level, p, pos, cut);
        h.assertTrue(!middle && ours && Chiseling.targets(level, pos).get(0).slant(8, 15, 15) == mask, "удар навскіс у світі: " + middle + " " + ours);
        // гілка (лежить уздовж X) дерева, що стоїть: бік зрізано той самий, хоч колода всередині «стоїть»
        level.setBlock(base.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
        for (int y = 0; y < 5; y++) level.setBlock(base.above(y), Blocks.OAK_LOG.defaultBlockState(), 3);
        BlockPos branch = base.above(4).east();
        level.setBlock(branch, Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X), 3);
        for (int x = -2; x <= 3; x++) for (int z = -2; z <= 2; z++) for (int y = 3; y < 7; y++) if (level.getBlockState(base.offset(x, y, z)).isAir())
            level.setBlock(base.offset(x, y, z), Blocks.OAK_LEAVES.defaultBlockState(), 3);
        StringBuilder got = new StringBuilder();
        for (BlockPos t : new BlockPos[]{ base.above(), branch }) {
            WoodPiece a = Chiseling.living(level, t);
            h.assertTrue(a != null, "не дерево: " + t);
            int[] k = a.hit(new double[]{ 8.5, 8.5, 40 }, new double[]{ 0, 0, -1 }, 99);
            var c = Chiseling.cut(a, 0, k, 8.5, 8.5, 16, small, false, Direction.EAST);
            p.setPos(Vec3.atBottomCenterOf(t).add(0, -1, 1.5));
            Chiseling.strike(level, p, t, c);
            got.append(Chiseling.living(level, t).slant(8, 8, 15)).append(' ');
        }
        int east = 1 << Direction.SOUTH.get3DDataValue() | 1 << Direction.EAST.get3DDataValue();
        LOG.info("[тест] slantedCut: дерево й гілка {} (треба {})", got, east);
        h.assertTrue(got.toString().equals(east + " " + east + " "), "дерево: " + got);
        h.succeed();
    }

    private static int wood(WoodPiece r) {
        int n = 0;
        for (int y = 0; y < r.sy; y++) for (int z = 0; z < r.sz; z++) for (int x = 0; x < r.sx; x++) if (r.wood(x, y, z)) n++;
        return n;
    }

    // Товстий стовбур 2 × 2 завдовжки 20 пікс. — 8 частин (16 + 4), але дерево одне: середину вибирає всю, стінки лише зовні, всередині не кора (Fij, 1.01)
    @GameTest(template = "arena", batch = "chisel_whole", timeoutTicks = 100)
    public static void hollowWholeTrunk(GameTestHelper h) {
        TestWorld.calm(h);
        var p = player(h, ((ChiselItem) Carving.CHISEL.get()).hollowing(1));
        ChiselItem item = (ChiselItem) p.getMainHandItem().getItem();
        for (int k = 0; k < 3; k++) {                        // з довшого кінця, з коротшого, збоку
            var b = new com.gigongibus.hungrycows.phys.RigidBody();
            for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) {
                b.parts.add(com.gigongibus.hungrycows.phys.Part.log(Blocks.SPRUCE_LOG.defaultBlockState(), new org.joml.Vector3d(x, 0, z), null));
                WoodPiece end = WoodPiece.whole(Direction.Axis.Y, true, false, "spruce");
                end.sy = 4;
                b.parts.add(com.gigongibus.hungrycows.phys.Part.piece(end, new org.joml.Vector3d(x, 1, z)));
            }
            Vec3 o = Vec3.atLowerCornerOf(h.absolutePos(new BlockPos(3 + k * 4, 2, 6)));
            b.pos.set(o.x, o.y, o.z);
            b.recompute();
            double mass = b.mass;
            var e = new WoodBodyEntity(h.getLevel(), b, WoodBodyEntity.PIECE);
            h.getLevel().addFreshEntity(e);
            p.setPos(o.add(1, 0, -1));
            Direction f = k == 0 ? Direction.DOWN : k == 1 ? Direction.UP : Direction.NORTH;
            int part = k == 1 ? 1 : 0;                       // знизу і збоку — ціла колода, згори — короткий шматок
            WoodPiece w = com.gigongibus.hungrycows.phys.BodyChop.pieceOf(b.parts.get(part));
            int[] hit = k == 0 ? new int[]{ 8, 0, 8, f.get3DDataValue() } : k == 1 ? new int[]{ 8, 3, 8, f.get3DDataValue() } : new int[]{ 8, 8, 0, f.get3DDataValue() };
            h.assertTrue(Chiseling.strike(h.getLevel(), p, e, Chiseling.cut(w, part, hit, 8.3, k == 1 ? 4 : 8.3, 8.3, item, false)), "удар " + f);
            int left = 0, bark = 0;
            for (var q : b.parts) {
                h.assertTrue(q.piece != null, "частина лишилась цілою колодою");
                left += wood(q.piece);
                for (Direction d : Direction.values()) if (d.getAxis() != Direction.Axis.Y && q.piece.faces[d.get3DDataValue()] == WoodPiece.BARK && !q.piece.inside(d)) bark++;
            }
            int want = 32 * 32 * 20 - (k < 2 ? 30 * 30 * 19 : 30 * 18 * 31);
            h.assertTrue(left == want && !e.isRemoved(), f + ": лишилось " + left + ", мало " + want);
            h.assertTrue(bark == 16, "кора має бути лише зовні: " + bark);
            h.assertTrue(Math.abs(b.mass / mass - want / (32.0 * 32 * 20)) < 0.01, "вага " + b.mass / mass);
            // зсередини, по дальній стінці — нічого: протилежна не зникає
            WoodPiece wall = b.parts.get(2).piece;
            h.assertTrue(!Chiseling.strike(h.getLevel(), p, e, Chiseling.cut(wall, 2, new int[]{ 8, 8, 15, Direction.NORTH.get3DDataValue() }, 8.3, 8.3, 15, item, false)), "зсередини вирізалась стінка навпроти, " + f);
            h.assertTrue(p.getMainHandItem().getDamageValue() == k + 1, "один удар — один знос");
            e.discard();
        }
        h.succeed();
    }

    // Те саме блоками: повалений стовбур 2 × 2 × 2 — велика діжка, вода в ній одна; звичайне зубило на стику показує дерево, а не кору; поставлені руками — кожна окремо
    @GameTest(template = "arena", batch = "chisel_whole", timeoutTicks = 100)
    public static void hollowWholeBlocks(GameTestHelper h) {
        TestWorld.calm(h);
        var level = h.getLevel();
        for (int k = 0; k < 2; k++) {
            List<BlockPos> all = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                BlockPos at = new BlockPos(3 + k * 6 + (i & 1), 2 + (i >> 2), 11 + (i >> 1 & 1));
                h.setBlock(at, Blocks.SPRUCE_LOG);
                all.add(h.absolutePos(at));
                if (k == 0) com.gigongibus.hungrycows.phys.FallenLogs.get(level).mark(h.absolutePos(at));
            }
            var p = player(h, ((ChiselItem) Carving.CHISEL.get()).hollowing(2));
            BlockPos top = all.get(4);
            p.setPos(Vec3.atBottomCenterOf(top).add(0, 0, -2));
            WoodPiece w = Chiseling.targets(level, top).get(0);
            h.assertTrue(Chiseling.strike(level, p, top, down(w, 0, 8, 8, (ChiselItem) p.getMainHandItem().getItem(), false)), "удар");
            int left = 0;
            for (BlockPos b : all) left += wood(com.gigongibus.hungrycows.chop.Hollow.pieces(level, b).get(0));
            int want = k == 0 ? 32 * 32 * 32 - 28 * 28 * 30 : 7 * 4096 + 4096 - 12 * 12 * 14;
            h.assertTrue(left == want, "стінки: " + left + ", мало " + want);
            if (k == 1) break;
            double in = 0;
            for (int i = 0; i < 30; i++) {
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.WATER_BUCKET));
                com.gigongibus.hungrycows.chop.Vessel.bucket(level, all.get(0), p, net.minecraft.world.InteractionHand.MAIN_HAND,
                        new net.minecraft.world.phys.BlockHitResult(Vec3.atLowerCornerOf(all.get(0)).add(0.8, 0.125, 0.8), Direction.UP, all.get(0), false));
            }
            for (BlockPos b : all) for (var q : ((WoodPileBlockEntity) level.getBlockEntity(b)).pools) in += q.litres;
            h.assertTrue(Math.abs(in - 300) < 1, "у діжці мало бути 300 л: " + in);
        }
        h.succeed();
    }
}
