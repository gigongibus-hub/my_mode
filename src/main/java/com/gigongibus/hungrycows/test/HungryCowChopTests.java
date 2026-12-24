package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.carve.Carving;
import com.gigongibus.hungrycows.carve.WorkpieceBlock;
import com.gigongibus.hungrycows.carve.WorkpieceBlockEntity;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/** Розрубка дерева (Fij, 18.11): сила, волокна, засічка, кривий удар, 16 шматків, купи, різьба зі шматка */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowChopTests {
    private static final Logger LOG = LogUtils.getLogger();

    // 1. Правила: колоду вздовж волокон — потрібно 0,7 (половини, нова грань — розкол); упоперек 0,95 — слабкий удар застрягає,
    //    другий туди ж доповнює (грань — торець); забагато — криво, з трісками; з цілої — 16 шматків 4 × 16 × 4
    @GameTest(template = "arena", batch = "chop", timeoutTicks = 20)
    public static void chopRules(GameTestHelper h) {
        RandomSource rnd = RandomSource.create(1);
        List<WoodPiece> l = new ArrayList<>(List.of(WoodPiece.whole(Direction.Axis.Y, true, false)));
        float needAlong = Chopping.need(l.get(0), Direction.Axis.X), needAcross = Chopping.need(l.get(0), Direction.Axis.Y);
        var weak = Chopping.chopPieces(l, 0, Direction.Axis.X, 8, 0.3F, rnd);
        var clean = Chopping.chopPieces(l, 0, Direction.Axis.X, 8, 0.75F, rnd);   // 0,3 + 0,75 — засічка доповнює
        boolean halves = l.size() == 2 && l.get(0).sx == 8 && l.get(1).sx == 8 && l.get(1).x == 8;
        boolean splitFace = l.get(0).faces[Direction.EAST.get3DDataValue()] == WoodPiece.SPLIT && l.get(0).faces[Direction.WEST.get3DDataValue()] == WoodPiece.BARK;
        // поперек половинки: слабко — застрягла, ще раз — розрубана, торець
        List<WoodPiece> c = new ArrayList<>(List.of(l.get(0).copy()));
        var s1 = Chopping.chopPieces(c, 0, Direction.Axis.Y, 8, 0.4F, rnd);
        var s2 = Chopping.chopPieces(c, 0, Direction.Axis.Y, 8, 0.4F, rnd);
        boolean endFace = c.size() == 2 && c.get(0).faces[Direction.UP.get3DDataValue()] == WoodPiece.END;
        // засильно: половинка вздовж (треба 0,45) ударом 1,0 — розруб так само рівно по рамці, дерево не губиться
        List<WoodPiece> k = new ArrayList<>(List.of(l.get(0).copy()));
        int before = k.get(0).volume();
        var crooked = Chopping.chopPieces(k, 0, Direction.Axis.Z, 8, 1F, rnd);
        int after = k.stream().mapToInt(WoodPiece::volume).sum();
        // 16 шматків: кожен шматок навпіл уздовж волокон, поки ширший за 4
        List<WoodPiece> all = new ArrayList<>(List.of(WoodPiece.whole(Direction.Axis.Y, true, false)));
        int strikes = 0;
        for (boolean any = true; any; ) {
            any = false;
            for (int i = 0; i < all.size(); i++) {
                WoodPiece p = all.get(i);
                Direction.Axis ax = p.sx > 4 ? Direction.Axis.X : p.sz > 4 ? Direction.Axis.Z : null;
                if (ax == null) continue;
                Chopping.chopPieces(all, i, ax, p.size(ax) / 2, Chopping.need(p, ax) + 0.05F, rnd);
                strikes++;
                any = true;
                break;
            }
        }
        boolean sixteen = all.size() == 16 && all.stream().allMatch(p -> p.sx == 4 && p.sz == 4 && p.sy == 16);
        LOG.info("[тест] chopRules: треба вздовж {} / упоперек {}; слабко {} → потім {} (половини {}, розкол {}); поперек {} → {} (торець {}); "
                        + "засильно {} ({} → {} пікс.); 16 шматків {} за {} ударів", String.format("%.2f", needAlong), String.format("%.2f", needAcross),
                weak, clean, halves, splitFace, s1, s2, endFace, crooked, before, after, sixteen, strikes);
        h.assertTrue(weak == Chopping.Result.STUCK && clean == Chopping.Result.CLEAN && halves && splitFace, "колода не розкололась навпіл як слід");
        h.assertTrue(s1 == Chopping.Result.STUCK && s2 == Chopping.Result.CLEAN && endFace, "поперек: засічка не доповнила або не торець");
        boolean onLine = k.size() == 2 && k.get(0).sz == 8 && k.get(1).sz == 8 && k.get(1).z == 8;
        h.assertTrue(crooked == Chopping.Result.HARD && after == before && onLine, "засильно — не рівно по рамці: " + crooked + " " + after + " " + onLine);
        h.assertTrue(sixteen && strikes == 15, "не 16 шматків 4×16×4: " + all.size() + " за " + strikes);
        h.succeed();
    }

    // 1в. Fij (24.12): «обрубити всі сторони з корою — вона все одно проявляється, і так без кінця» — кільце кори на зрізі лише там, де на
    // боці справді кора: після кожного розрубу, повороту, збереження й у предметі
    @GameTest(template = "arena", batch = "chop", timeoutTicks = 20)
    public static void barkNeverReturns(GameTestHelper h) {
        var rnd = net.minecraft.util.RandomSource.create(7);
        int checked = 0;
        WoodPiece w = WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.OAK);
        for (var axis : new Direction.Axis[]{ Direction.Axis.X, Direction.Axis.Z })
            for (int side = 0; side < 2; side++) {
                w = w.split(axis, side == 0 ? 1 : w.size(axis) - 1, 0)[1 - side];
                w.x = w.z = 0;                                        // ліг до краю блока
                checked += ringsOk(h, w);
            }
        h.assertTrue(!w.anyBark() && w.sx == 14 && w.sz == 14, "чотири розруби — а кора лишилась: " + w.save());
        for (int run = 0; run < 400; run++) {
            WoodPiece p = WoodPiece.whole(Direction.Axis.values()[rnd.nextInt(3)], run % 5 != 0, false, WoodPiece.OAK);
            for (int k = 0; k < 7; k++) {
                var a = Direction.Axis.values()[rnd.nextInt(3)];
                if (p.size(a) > 1) p = p.split(a, 1 + rnd.nextInt(p.size(a) - 1), 0)[rnd.nextInt(2)];
                p = p.rotated(new org.joml.Matrix3d().rotation(WoodPiece.turnsNear(new org.joml.Quaterniond()).get(rnd.nextInt(24))));
                p = WoodPiece.load(p.save());
                checked += ringsOk(h, p) + ringsOk(h, WoodPieceItem.piece(WoodPieceItem.of(p)));
            }
        }
        LOG.info("[тест] barkNeverReturns: перевірено боків {}", checked);
        h.succeed();
    }

    private static int ringsOk(GameTestHelper h, WoodPiece p) {
        int n = 0;
        for (Direction d : Direction.values()) {
            if (d.getAxis() == p.grain) continue;
            boolean bark = p.faces[d.get3DDataValue()] == WoodPiece.BARK;
            h.assertTrue(p.ringAt(d) == bark, "бік " + d + ": кора " + bark + ", кільце " + p.ringAt(d) + " " + p.save());
            n++;
        }
        return n;
    }

    // 1б. Лінія за поглядом і без пласких розрубів (Fij, 23.12)
    @GameTest(template = "arena", batch = "chop", timeoutTicks = 20)
    public static void lineFollowsGaze(GameTestHelper h) {
        BlockPos o = BlockPos.ZERO;
        WoodPiece up = WoodPiece.whole(Direction.Axis.Y, true, false), lying = WoodPiece.whole(Direction.Axis.X, true, false);
        // дивиться збоку (з півночі) на точку x пікселів: лінія прямовисна й саме там
        StringBuilder bad = new StringBuilder();
        for (WoodPiece p : List.of(up, lying)) for (double x : new double[]{ 0.2, 3, 8, 12.4, 15.9 }) {
            var eye = new net.minecraft.world.phys.Vec3(0.3, 1.6, -2);
            var look = new net.minecraft.world.phys.Vec3(x / 16, 0.5, 0).subtract(eye).normalize();
            int[] hit = Chopping.pick(List.of(p), o, eye, look);
            Direction f = Direction.from3DDataValue(hit[1]);
            Direction.Axis a = Chopping.chooseAxis(p, f, null, look, Chopping::unit);
            var px = eye.scale(16).add(look.scale(hit[2] / 1000.0));
            int at = Chopping.lineAt(p, a, px.x);
            if (f != Direction.NORTH || a != Direction.Axis.X || at != Math.max(1, Math.min(15, Math.round(x)))) bad.append(p.grain).append(' ').append(x).append(" → ").append(a).append(at).append("; ");
        }
        // згори: стояча — лінія від гравця вперед; лежача — вздовж волокон; пласко — ніколи
        var south = new net.minecraft.world.phys.Vec3(0, -0.8, 0.6);
        var east = new net.minecraft.world.phys.Vec3(0.6, -0.8, 0);
        var topS = Chopping.chooseAxis(up, Direction.UP, null, south, Chopping::unit);
        var topE = Chopping.chooseAxis(up, Direction.UP, null, east, Chopping::unit);
        var topLying = Chopping.chooseAxis(lying, Direction.UP, null, south, Chopping::unit);
        boolean flat = false;
        for (Direction f : Direction.values()) for (WoodPiece p : List.of(up, lying)) flat |= Chopping.axisFits(p, f, Direction.Axis.Y, Chopping::unit);
        WoodPiece notched = up.copy();
        notched.notchAxis = Direction.Axis.X.ordinal();
        notched.notchAt = 6;
        notched.notch = 0.3F;
        int snap = Chopping.lineAt(notched, Direction.Axis.X, 7.6), away = Chopping.lineAt(notched, Direction.Axis.X, 11);
        LOG.info("[тест] lineFollowsGaze: мимо погляду «{}»; згори {} {} лежача {}; пласко {}; засічка 6: {} / {}", bad, topS, topE, topLying, flat, snap, away);
        h.assertTrue(bad.isEmpty(), "лінія не там, куди дивиться: " + bad);
        h.assertTrue(topS == Direction.Axis.X && topE == Direction.Axis.Z && topLying == Direction.Axis.Z, "згори лінія не так: " + topS + topE + topLying);
        h.assertTrue(!flat && snap == 6 && away == 11, "пласко " + flat + ", засічка " + snap + "/" + away);
        h.succeed();
    }

    // 2. У світі: колода темного дуба на камені — сокирою розколюється, лишається купою з двох половинок, сокира −1; присівши — ні;
    //    стовбур (колода над колодою) і дуб — ні
    @GameTest(template = "arena", batch = "chop", timeoutTicks = 20)
    public static void chopInWorld(GameTestHelper h) {
        BlockPos log = new BlockPos(4, 2, 4), trunk = new BlockPos(8, 2, 4), oak = new BlockPos(6, 2, 6);
        h.setBlock(log, Blocks.DARK_OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y));
        h.setBlock(trunk, Blocks.DARK_OAK_LOG);
        h.setBlock(trunk.above(), Blocks.DARK_OAK_LOG);
        h.setBlock(oak, Blocks.OAK_LOG);                 // дуб (Fij, 19.11) теж рубається
        BlockPos birch = new BlockPos(2, 2, 6);
        h.setBlock(birch, Blocks.BIRCH_LOG);              // береза — ні (поки)
        var p = net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(h.getLevel());
        var c = net.minecraft.world.phys.Vec3.atCenterOf(h.absolutePos(log));
        p.moveTo(c.x, c.y, c.z - 2, 0, 30);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        p.setShiftKeyDown(true);
        var sneak = Chopping.chop(h.getLevel(), p, h.absolutePos(log), 0, Direction.Axis.X, 8, 0.8F);
        p.setShiftKeyDown(false);
        h.assertTrue(Chopping.chop(h.getLevel(), p, h.absolutePos(log), 0, Direction.Axis.Y, 8, 1F) == Chopping.Result.NONE, "колода рубається пласко");
        var r = Chopping.chop(h.getLevel(), p, h.absolutePos(log), 0, Direction.Axis.X, 8, 0.8F);
        // Fij (20.11): половинки розлітаються фізичними тілами
        var flew = h.getLevel().getEntitiesOfClass(com.gigongibus.hungrycows.phys.WoodBodyEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(log)).inflate(1.5));
        int halves = flew.size();
        flew.forEach(net.minecraft.world.entity.Entity::discard);
        int wear = p.getMainHandItem().getDamageValue();
        var onTrunk = Chopping.chop(h.getLevel(), p, h.absolutePos(trunk), 0, Direction.Axis.X, 8, 0.8F);
        var onOak = Chopping.chop(h.getLevel(), p, h.absolutePos(oak), 0, Direction.Axis.X, 8, 0.8F);
        var oakFlew = h.getLevel().getEntitiesOfClass(com.gigongibus.hungrycows.phys.WoodBodyEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(oak)).inflate(1.5));
        String oakWood = oakFlew.isEmpty() ? "-" : oakFlew.get(0).body.parts.get(0).piece.wood;
        oakFlew.forEach(net.minecraft.world.entity.Entity::discard);
        var onBirch = Chopping.chop(h.getLevel(), p, h.absolutePos(birch), 0, Direction.Axis.X, 8, 0.8F);
        LOG.info("[тест] chopInWorld: присівши {}, удар {}, розлетілось {} половинок, знос сокири {}; стовбур {}, дуб {}", sneak, r,
                halves, wear, onTrunk, onOak + " (" + oakWood + "), береза " + onBirch);
        for (BlockPos b : new BlockPos[]{ log, trunk, trunk.above(), oak, birch }) h.setBlock(b, Blocks.AIR);
        h.assertTrue(sneak == Chopping.Result.NONE, "присівши теж рубає");
        h.assertTrue(r == Chopping.Result.CLEAN && halves == 2 && wear == 1, "колода не розлетілась на 2 половинки");
        h.assertTrue(onTrunk == Chopping.Result.NONE && onBirch == Chopping.Result.NONE, "рубає стовбур або березу");
        h.assertTrue(onOak == Chopping.Result.CLEAN && "oak".equals(oakWood), "дубова колода не рубається: " + onOak + " " + oakWood);
        h.succeed();
    }

    // 5. Нитка (Fij, 18.11): дві нитки — перев'язана; не рубається й шматки не забрати; зламав — одна в'язанка; поставив — та
    //    сама купа (ті самі шматки на тих самих місцях); присів + порожня рука — розв'язав, 2 нитки назад
    @GameTest(template = "arena", batch = "chop", timeoutTicks = 20)
    public static void tieAndCarry(GameTestHelper h) {
        var lvl = h.getLevel();
        BlockPos at = new BlockPos(4, 2, 4), to = new BlockPos(8, 2, 8);
        h.setBlock(at, Chopping.WOOD_PILE.get());
        var pile = (WoodPileBlockEntity) h.getBlockEntity(at);
        pile.add(new WoodPiece(0, 0, 0, 8, 16, 16, Direction.Axis.Y), false);
        pile.add(new WoodPiece(0, 0, 0, 4, 16, 8, Direction.Axis.Y), false);
        String before = describe(pile);
        var p = net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(lvl);
        BlockPos abs = h.absolutePos(at);
        p.moveTo(abs.getX() + 0.5, abs.getY() + 1, abs.getZ() - 1.5);
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(abs), Direction.UP, abs, false);
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STRING, 5));
        var st = lvl.getBlockState(abs);
        st.use(lvl, p, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        boolean oneNotTied = pile.strings() == 1 && !pile.tied();
        st.use(lvl, p, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        boolean third = st.use(lvl, p, net.minecraft.world.InteractionHand.MAIN_HAND, hit).consumesAction();
        int left = p.getMainHandItem().getCount();
        boolean addBlocked = !pile.add(new WoodPiece(0, 0, 0, 4, 16, 4, Direction.Axis.Y), false);
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_AXE));
        boolean chopBlocked = Chopping.chop(lvl, p, abs, 0, Direction.Axis.X, 4, 0.8F) == Chopping.Result.NONE;
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
        st.use(lvl, p, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        boolean takeBlocked = pile.pieces().size() == 2;
        var drops = net.minecraft.world.level.block.Block.getDrops(st, lvl, abs, pile);
        boolean oneBundle = drops.size() == 1 && drops.get(0).is(Chopping.WOOD_BUNDLE.get());
        h.setBlock(at, Blocks.AIR);
        BlockPos absTo = h.absolutePos(to);
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, drops.get(0));
        var ctx = new net.minecraft.world.item.context.UseOnContext(p, net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(absTo.below()), Direction.UP, absTo.below(), false));
        drops.get(0).useOn(ctx);
        var placed = lvl.getBlockEntity(absTo) instanceof WoodPileBlockEntity be ? be : null;
        String after = placed == null ? "немає" : describe(placed);
        boolean placedTied = placed != null && placed.tied();
        p.setShiftKeyDown(true);
        if (placed != null) lvl.getBlockState(absTo).use(lvl, p, net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(absTo), Direction.UP, absTo, false));
        p.setShiftKeyDown(false);
        int back = p.getInventory().countItem(net.minecraft.world.item.Items.STRING);
        boolean untied = placed != null && placed.strings() == 0;
        p.getInventory().clearContent();
        LOG.info("[тест] tieAndCarry: 1 нитка {}, третя {}, лишилось ниток {}, докласти/рубати/забрати заборонено {}/{}/{}, " +
                "в'язанка {}, до: {}, після: {}, перев'язана {}, розв'язав {} (ниток назад {})",
                oneNotTied, third, left, addBlocked, chopBlocked, takeBlocked, oneBundle, before, after, placedTied, untied, back);
        h.setBlock(to, Blocks.AIR);
        h.assertTrue(oneNotTied && !third && left == 3, "нитки: не 2 або взяло третю");
        h.assertTrue(addBlocked && chopBlocked && takeBlocked, "перев'язану можна змінити");
        h.assertTrue(oneBundle && before.equals(after) && placedTied, "в'язанка не та сама купа");
        h.assertTrue(untied && back == 2, "не розв'язалась");
        h.succeed();
    }

    // 7. Покласти з руки (Fij, 23.12): половинка — лежачи, пласко (8 заввишки), волокна за поглядом; друга лягає зверху; третя не влазить;
    //    присівши — стоячи (16 заввишки, волокна вгору)
    @GameTest(template = "arena", batch = "chop", timeoutTicks = 20)
    public static void layFlatSneakUpright(GameTestHelper h) {
        var lvl = h.getLevel();
        BlockPos a = new BlockPos(4, 2, 4), b = new BlockPos(8, 2, 4);
        var p = new net.minecraftforge.common.util.FakePlayer(lvl, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "pile"));
        p.setYRot(0);                                      // дивиться на південь — вісь z
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                WoodPieceItem.of(new WoodPiece(0, 0, 0, 8, 16, 16, Direction.Axis.Y)).copyWithCount(8));
        boolean first = place(h, p, a, false), second = place(h, p, a, false), third = place(h, p, a, false), up = place(h, p, b, true);
        String flat = boxes((WoodPileBlockEntity) h.getBlockEntity(a)), upright = boxes((WoodPileBlockEntity) h.getBlockEntity(b));
        int left = p.getMainHandItem().getCount();
        h.setBlock(a, Blocks.AIR);
        h.setBlock(b, Blocks.AIR);
        LOG.info("[тест] layFlatSneakUpright: лежачи {}, присівши {}, лишилось {}", flat, upright, left);
        h.assertTrue(first && second && !third && flat.equals("z 16x8x16@0 z 16x8x16@8 "), "лежачи не пласко: " + flat);
        h.assertTrue(up && upright.startsWith("y ") && upright.contains("x16x"), "присівши не стоїть: " + upright);
        // усі розміри, які виходять із розрубки (і короткі, відрубані впоперек): лежачи — найтонший бік угору, стоячи — найдовший
        int[] sz = { 2, 4, 6, 8, 12, 16 };
        BlockPos c = new BlockPos(6, 2, 8);
        StringBuilder bad = new StringBuilder();
        int checked = 0;
        for (int x : sz) for (int y : sz) for (int z : sz) for (Direction.Axis look : new Direction.Axis[]{ Direction.Axis.X, Direction.Axis.Z }) {
            for (boolean lie : new boolean[]{ true, false }) {
                h.setBlock(c, Chopping.WOOD_PILE.get());
                var be = (WoodPileBlockEntity) h.getBlockEntity(c);
                boolean ok = be.add(WoodPieceItem.piece(WoodPieceItem.of(new WoodPiece(0, 0, 0, x, y, z, Direction.Axis.Y))), lie, 8, 8, look);
                int want = lie ? Math.min(x, Math.min(y, z)) : Math.max(x, Math.max(y, z));
                if (!ok || be.pieces().get(0).sy != want || lie && be.pieces().get(0).size(look) != Math.max(x, Math.max(y, z)))
                    bad.append(x).append('x').append(y).append('x').append(z).append(lie ? " лежачи; " : " стоячи; ");
                h.setBlock(c, Blocks.AIR);
                checked++;
            }
        }
        LOG.info("[тест] layFlatSneakUpright: перевірено {} способів, не так: {}", checked, bad);
        h.assertTrue(bad.isEmpty(), "лягло не так: " + bad);
        h.assertTrue(left == 5, "забрало не 3 шматки: " + left);
        h.succeed();
    }

    private static boolean place(GameTestHelper h, net.minecraft.world.entity.player.Player p, BlockPos rel, boolean sneak) {
        BlockPos abs = h.absolutePos(rel);
        boolean pile = h.getLevel().getBlockEntity(abs) instanceof WoodPileBlockEntity;
        BlockPos on = pile ? abs : abs.below();
        p.setShiftKeyDown(sneak);
        var r = p.getMainHandItem().useOn(new net.minecraft.world.item.context.UseOnContext(p, net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(on), Direction.UP, on, false)));
        p.setShiftKeyDown(false);
        return r.consumesAction();
    }

    private static String boxes(WoodPileBlockEntity be) {
        StringBuilder sb = new StringBuilder();
        for (WoodPiece w : be.pieces()) sb.append(w.grain.getName()).append(' ').append(w.sx).append('x').append(w.sy).append('x').append(w.sz)
                .append('@').append(w.y).append(' ');
        return sb.toString();
    }

    private static String describe(WoodPileBlockEntity be) {
        StringBuilder sb = new StringBuilder();
        for (WoodPiece w : be.pieces()) sb.append(w.save()).append(';');
        return sb.toString();
    }

    // 3. Купи: 16 скіпок у купу влазять, 17-та — ні; різні разом (половинка + четвертинка + поліна); назви за розміром; однакові — стос
    @GameTest(template = "arena", batch = "chop", timeoutTicks = 20)
    public static void pilesAndItems(GameTestHelper h) {
        BlockPos at = new BlockPos(4, 2, 4), at2 = new BlockPos(8, 2, 4);
        h.setBlock(at, Chopping.WOOD_PILE.get());
        h.setBlock(at2, Chopping.WOOD_PILE.get());
        var pile = (WoodPileBlockEntity) h.getBlockEntity(at);
        var pile2 = (WoodPileBlockEntity) h.getBlockEntity(at2);
        WoodPiece splinter = new WoodPiece(0, 0, 0, 4, 16, 4, Direction.Axis.Y);
        int fitted = 0;
        for (int i = 0; i < 17; i++) if (pile.add(WoodPieceItem.piece(WoodPieceItem.of(splinter)), false)) fitted++;
        boolean mixed = pile2.add(new WoodPiece(0, 0, 0, 8, 16, 16, Direction.Axis.Y), false)
                && pile2.add(new WoodPiece(0, 0, 0, 8, 16, 8, Direction.Axis.Y), false)
                && pile2.add(new WoodPiece(0, 0, 0, 4, 16, 8, Direction.Axis.Y), false)
                && pile2.add(new WoodPiece(0, 0, 0, 4, 16, 8, Direction.Axis.Y), false);
        String[] names = new String[5];
        int[][] dims = { { 16, 16, 16 }, { 8, 16, 16 }, { 8, 16, 8 }, { 4, 16, 8 }, { 4, 16, 4 } };
        for (int i = 0; i < 5; i++) names[i] = WoodPieceItem.of(new WoodPiece(0, 0, 0, dims[i][0], dims[i][1], dims[i][2], Direction.Axis.Y)).getHoverName().getString();
        ItemStack a = WoodPieceItem.of(new WoodPiece(3, 0, 5, 4, 16, 8, Direction.Axis.Y)), b = WoodPieceItem.of(new WoodPiece(0, 0, 0, 8, 16, 4, Direction.Axis.Y));
        boolean stacks = ItemStack.isSameItemSameTags(a, b);
        // куди клацнув: половинка праворуч (x 8), друга — ліворуч (x 0); лежачи вздовж z — волокна по z
        BlockPos at4 = new BlockPos(4, 2, 8);
        h.setBlock(at4, Chopping.WOOD_PILE.get());
        var pile4 = (WoodPileBlockEntity) h.getBlockEntity(at4);
        WoodPiece half = new WoodPiece(0, 0, 0, 8, 16, 16, Direction.Axis.Y);
        pile4.add(half, false, 13, 8, Direction.Axis.X);
        pile4.add(half, false, 2, 8, Direction.Axis.X);
        int right = pile4.pieces().get(0).x, left = pile4.pieces().get(1).x;
        BlockPos at5 = new BlockPos(8, 2, 8);
        h.setBlock(at5, Chopping.WOOD_PILE.get());
        var pile5 = (WoodPileBlockEntity) h.getBlockEntity(at5);
        WoodPiece quarter = new WoodPiece(0, 0, 0, 8, 16, 8, Direction.Axis.Y);
        int q = 0;
        for (double[] c : new double[][]{ { 3, 3 }, { 12, 3 }, { 3, 12 }, { 12, 12 } }) if (pile5.add(quarter, false, c[0], c[1], Direction.Axis.X)) q++;
        boolean tidy = q == 4 && pile5.pieces().stream().allMatch(p -> p.x % 8 == 0 && p.z % 8 == 0 && p.y == 0);
        BlockPos at6 = new BlockPos(11, 2, 8);
        h.setBlock(at6, Chopping.WOOD_PILE.get());
        var pile6 = (WoodPileBlockEntity) h.getBlockEntity(at6);
        pile6.add(new WoodPiece(0, 0, 0, 4, 16, 4, Direction.Axis.Y), true, 8, 8, Direction.Axis.Z);
        WoodPiece lyingP = pile6.pieces().get(0);
        boolean lyingOk = lyingP.grain == Direction.Axis.Z && lyingP.sz == 16 && lyingP.y == 0;
        for (BlockPos bp : new BlockPos[]{ at4, at5, at6 }) h.setBlock(bp, Blocks.AIR);
        h.assertTrue(right == 8 && left == 0, "не кладеться туди, куди клацнув: " + right + " " + left);
        h.assertTrue(tidy, "четвертинки не лягли рівно 2×2: " + q);
        h.assertTrue(lyingOk, "не лягла вздовж погляду: " + lyingP.grain + " " + lyingP.sz);
        // забрали нижню половинку — верхня осідає
        BlockPos at3 = new BlockPos(11, 2, 4);
        h.setBlock(at3, Chopping.WOOD_PILE.get());
        var pile3 = (WoodPileBlockEntity) h.getBlockEntity(at3);
        List<WoodPiece> two = new ArrayList<>(List.of(WoodPiece.whole(Direction.Axis.Y, true, false)));
        Chopping.chopPieces(two, 0, Direction.Axis.Y, 8, 1F, RandomSource.create(2));
        pile3.setPieces(two);
        pile3.pieces().remove(0);
        pile3.changed();
        int fellTo = pile3.pieces().get(0).y;
        h.setBlock(at3, Blocks.AIR);
        LOG.info("[тест] pilesAndItems: скіпок влізло {} з 17, різні разом {}, назви {}, однакові складаються {}; верхня впала на {}", fitted, mixed,
                String.join(" / ", names), stacks, fellTo);
        h.assertTrue(fellTo == 0, "верхня половинка висить: " + fellTo);
        h.setBlock(at, Blocks.AIR);
        h.setBlock(at2, Blocks.AIR);
        h.assertTrue(fitted == 16, "у купу не 16 скіпок: " + fitted);
        h.assertTrue(mixed, "різні шматки разом не складаються");
        h.assertTrue(stacks, "однакові шматки не стосуються");
        h.succeed();
    }

    // 4. Різьба зі шматка: скіпку на креслення ручки — заготовка 3 × 12 × 3, місце ручки (лежачи) знайдене; не чіпав — назад та сама скіпка
    @GameTest(template = "arena", batch = "chop", timeoutTicks = 20)
    public static void carveFromPiece(GameTestHelper h) {
        BlockPos table = new BlockPos(5, 2, 5), top = table.above();
        h.setBlock(table, Blocks.CRAFTING_TABLE);
        var p = net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(h.getLevel());
        Carving.tryPlace(h.getLevel(), p, h.absolutePos(table), new ItemStack(Carving.BLUEPRINT_MUG_HANDLE.get()));
        ItemStack sp = WoodPieceItem.of(new WoodPiece(0, 0, 0, 4, 16, 4, Direction.Axis.Y));
        boolean placed = Carving.tryPlace(h.getLevel(), p, h.absolutePos(top), sp.copy());
        var be = (WorkpieceBlockEntity) h.getBlockEntity(top);
        int vox = be.voxels() == null ? -1 : be.voxels().count();
        int guide = be.guide() == null ? 0 : be.guide().count();
        ItemStack back = WorkpieceBlock.finish(h.getLevel(), be);
        boolean same = ItemStack.isSameItemSameTags(back, sp);
        LOG.info("[тест] carveFromPiece: поклалась {}, «пікселів» {}, місце ручки {} клітинок, не чіпав → {} (та сама {})", placed, vox, guide, back.getHoverName().getString(), same);
        h.setBlock(top, Blocks.AIR);
        h.setBlock(table, Blocks.AIR);
        h.assertTrue(placed && vox == 3 * 12 * 3, "скіпка — не заготовка 3×12×3: " + vox);
        h.assertTrue(guide == 14, "місце ручки в скіпці не знайдене: " + guide);
        h.assertTrue(same, "нечіпана скіпка повернулась не тією: " + back);
        h.succeed();
    }

    // Fij (23.12): «з двох сторін є два шматки, посередині розрубати — половинки пропадають»: дерева до і після порівну
    @GameTest(template = "arena", batch = "chop_between", timeoutTicks = 1500)
    public static void nothingLostBetweenTwoA(GameTestHelper h) { between(h); }

    @GameTest(template = "arena", batch = "chop_between", timeoutTicks = 1500)
    public static void nothingLostBetweenTwoB(GameTestHelper h) { between(h); }

    @GameTest(template = "arena", batch = "chop_between", timeoutTicks = 1500)
    public static void nothingLostBetweenTwoC(GameTestHelper h) { between(h); }

    private static final int ROUNDS = 8, ROUND_TICKS = 160;

    /** Колода, половинка лежачи (одна чи дві одна на одній) або четвертинка — у клітинку */
    private static void scenePiece(GameTestHelper h, BlockPos at, int kind, net.minecraft.util.RandomSource r) {
        Direction.Axis g = r.nextBoolean() ? Direction.Axis.X : Direction.Axis.Z;
        if (kind == 0) { h.setBlock(at, Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, r.nextInt(3) == 0 ? Direction.Axis.Y : g)); return; }
        h.setBlock(at, Chopping.WOOD_PILE.get());
        var be = (WoodPileBlockEntity) h.getBlockEntity(at);
        WoodPiece half = WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.OAK).split(Direction.Axis.X, 8, 0)[0];
        WoodPiece p = kind == 3 ? half.split(Direction.Axis.Z, 8, 0)[1] : half;
        for (int i = 0; i < (kind == 2 ? 2 : 1); i++) be.add(p, r.nextInt(4) != 0, 8, 8, g);
    }

    /** Усе дерево на майданчику (частки колоди): блоки, купи, фізичні тіла, предмети */
    private static double woodOn(GameTestHelper h, StringBuilder where) {
        double sum = 0;
        for (int x = -2; x < 17; x++) for (int z = -2; z < 17; z++) for (int y = 0; y < 8; y++) {
            BlockPos b = h.absolutePos(new BlockPos(x, y, z));
            if (h.getLevel().getBlockState(b).is(Blocks.OAK_LOG)) sum++;
            if (h.getLevel().getBlockEntity(b) instanceof WoodPileBlockEntity be) for (WoodPiece p : be.pieces()) sum += p.fraction();
        }
        var box = new net.minecraft.world.phys.AABB(h.absolutePos(new BlockPos(-2, -40, -2)), h.absolutePos(new BlockPos(17, 30, 17)));
        for (var e : h.getLevel().getEntitiesOfClass(com.gigongibus.hungrycows.phys.WoodBodyEntity.class, box)) {
            for (var p : e.body.parts) if (!p.gone && p.piece != null) sum += p.piece.fraction();
            where.append(" тіло ").append(h.relativeVec(e.position())).append(" спить ").append(e.body.asleep);
        }
        for (var e : h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box)) {
            if (e.getItem().is(Chopping.WOOD_PIECE.get())) {
                sum += WoodPieceItem.piece(e.getItem()).fraction() * e.getItem().getCount();
                where.append(" предмет ").append(h.relativeVec(e.position()));
            }
        }
        return sum;
    }

    private static void between(GameTestHelper h) {
        TestWorld.calm(h);
        var r = h.getLevel().random;
        var p = new net.minecraftforge.common.util.FakePlayer(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "[between]"));
        double[] before = new double[1];
        int[] chopped = new int[1], lost = new int[1], items = new int[1], stuck = new int[1];
        StringBuilder[] log = { new StringBuilder() };
        for (int round = 0; round < ROUNDS; round++) {
            int n = round;
            h.runAfterDelay(5 + n * ROUND_TICKS, () -> {
                HungryCowFellTests.clear(h, 0);
                h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(BlockPos.ZERO)).inflate(20))
                        .forEach(net.minecraft.world.entity.Entity::discard);
                log[0] = new StringBuilder();
                java.util.List<BlockPos> mids = new ArrayList<>();
                for (int i = 0; i < 6; i++) {
                    BlockPos mid = new BlockPos(3 + 8 * (i % 2), 2, 3 + 4 * (i / 2));
                    boolean alongX = r.nextBoolean();
                    int[] k = { r.nextInt(4), r.nextInt(4), r.nextInt(4) };
                    scenePiece(h, alongX ? mid.west() : mid.north(), k[0], r);
                    scenePiece(h, mid, k[1], r);
                    scenePiece(h, alongX ? mid.east() : mid.south(), k[2], r);
                    mids.add(mid);
                    log[0].append(" [").append(mid.toShortString()).append(alongX ? " X " : " Z ").append(k[0]).append(k[1]).append(k[2]);
                }
                before[0] = woodOn(h, new StringBuilder());
                for (BlockPos mid : mids) {
                    BlockPos at = h.absolutePos(mid);
                    p.moveTo(at.getX() + 0.5, at.getY() + 1, at.getZ() - 1.5, 0, 30);
                    p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_AXE));
                    var list = Chopping.targetPieces(h.getLevel(), at);
                    if (list == null) continue;
                    int idx = list.size() - 1;
                    Direction.Axis ax = r.nextBoolean() ? Direction.Axis.X : Direction.Axis.Z;
                    int size = list.get(idx).size(ax);
                    var res = Chopping.chop(h.getLevel(), p, at, idx, ax, r.nextInt(3) == 0 ? 2 + r.nextInt(Math.max(1, size - 3)) : size / 2, 0.95F + r.nextFloat() * 0.05F);
                    if (res == Chopping.Result.CLEAN || res == Chopping.Result.HARD) chopped[0]++;
                    log[0].append(" | ").append(mid.toShortString()).append(' ').append(ax).append(' ').append(res);
                }
            });
            h.runAfterDelay(5 + n * ROUND_TICKS + ROUND_TICKS - 5, () -> {
                StringBuilder where = new StringBuilder();
                double now = woodOn(h, where);
                if (where.indexOf("предмет") >= 0) items[0]++;
                if (where.indexOf("спить false") >= 0) stuck[0]++;       // косий може лишитись лежати фізичним (24.12) — головне, не тремтить
                if (Math.abs(now - before[0]) > 1e-3 || where.length() > 0) {
                    if (Math.abs(now - before[0]) > 1e-3) lost[0]++;
                    LOG.info("[тест] nothingLostBetweenTwo: {} майданчик {} було {} стало {}:{} //{}", h.getLevel().getGameTime(), h.absolutePos(BlockPos.ZERO), before[0], now, where, log[0]);
                }
            });
        }
        h.runAfterDelay(5 + ROUNDS * ROUND_TICKS + 2, () -> {
            LOG.info("[тест] nothingLostBetweenTwo: розрубів {}, раундів з утратою {}, з предметами {}, де шматок застряг {}", chopped[0], lost[0], items[0], stuck[0]);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(lost[0] == 0, "дерево пропало: " + lost[0] + " з " + ROUNDS);
            h.assertTrue(stuck[0] == 0, "за 8 с шматок не ліг: " + stuck[0] + " з " + ROUNDS);
            h.succeed();
        });
    }

    /** Скільки граней кори на всіх шматках стосів разом — розкладає їх по одному, як гравець */
    private static java.util.List<Integer> looksOf(net.minecraft.world.item.ItemStack stack) {
        java.util.List<Integer> l = new java.util.ArrayList<>();
        net.minecraft.world.item.ItemStack s = stack.copy();
        while (!s.isEmpty()) l.add(WoodPieceItem.piece(s.split(1)).look());
        java.util.Collections.sort(l);
        return l;
    }

    // Fij (23.12): складаються за розміром, хоч кора різна; але кожен у стосі лишається зі СВОЄЮ корою (обрубана не з'являється знову)
    @GameTest(template = "platform", batch = "chop")
    public static void equalPiecesStack(GameTestHelper h) {
        // 16 полін з однієї колоди: з кута, з краю, з середини
        java.util.List<net.minecraft.world.item.ItemStack> billets = new java.util.ArrayList<>();
        java.util.List<Integer> real = new java.util.ArrayList<>();
        for (WoodPiece slab : quarters(WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK), Direction.Axis.Y))
            for (WoodPiece q : quarters(slab, Direction.Axis.Z)) {
                billets.add(WoodPieceItem.of(q));
                real.add(q.canonical().look());
            }
        java.util.Collections.sort(real);
        int bark = real.stream().mapToInt(WoodPiece::barkSides).sum();
        h.assertTrue(real.stream().distinct().count() == 3 && bark == 16, "вигляди: " + real);
        // підібрав усі — один стос (у сумці гравця), кора кожного своя
        var player = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "stacker"));
        var inv = player.getInventory();
        billets.forEach(s -> h.assertTrue(inv.add(s.copy()), "не взяв"));
        var all = inv.getItem(0);
        h.assertTrue(all.getCount() == 16 && inv.getItem(1).isEmpty(), "не один стос: " + all.getCount());
        h.assertTrue(looksOf(all).equals(real), "кора змінилась після підбирання: " + looksOf(all) + " / " + real);
        // половину забрав мишкою, поклав назад (ЛКМ), потім shift + клац у скриню
        var half = all.split(8);
        java.util.List<Integer> both = new java.util.ArrayList<>(looksOf(all));
        both.addAll(looksOf(half));
        java.util.Collections.sort(both);
        h.assertTrue(all.getCount() == 8 && both.equals(real), "кора змінилась після поділу");
        int one = WoodPieceItem.merge(all, half, 1, 64), rest = WoodPieceItem.merge(all, half, 64, 64);
        h.assertTrue(one == 1 && rest == 7 && half.isEmpty() && looksOf(all).equals(real), "кора змінилась після складання");
        var chest = new net.minecraft.world.SimpleContainer(27);
        chest.setItem(0, inv.getItem(0).split(8));
        var menu = net.minecraft.world.inventory.ChestMenu.threeRows(1, inv, chest);
        for (var slot : menu.slots) if (slot.container == inv && slot.hasItem()) menu.quickMoveStack(player, slot.index);
        h.assertTrue(chest.getItem(0).getCount() == 16 && chest.getItem(1).isEmpty() && inv.getItem(0).isEmpty() && looksOf(chest.getItem(0)).equals(real),
                "shift + клац: " + chest.getItem(0) + ", " + chest.getItem(1) + ", " + inv.getItem(0));
        // обрубав кору з усіх боків, підібрав, поклав — і далі без кори
        WoodPiece core = WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.OAK);
        core = core.split(Direction.Axis.X, 4, 0)[1].split(Direction.Axis.X, 8, 0)[0].split(Direction.Axis.Z, 4, 0)[1].split(Direction.Axis.Z, 8, 0)[0];
        WoodPiece again = WoodPieceItem.piece(WoodPieceItem.of(core));
        h.assertTrue(WoodPiece.barkSides(again.look()) == 0 && again.volume() == 8 * 8 * 16, "кора з'явилась знову");
        // інше дерево, інший розмір, обтесана ціла — окремо
        WoodPiece oak = WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.OAK);
        for (WoodPiece o : new WoodPiece[]{ WoodPiece.whole(Direction.Axis.Y, false, false, WoodPiece.OAK), WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.SPRUCE),
                oak.split(Direction.Axis.X, 7, 0)[0], oak.split(Direction.Axis.Y, 8, 0)[0] })
            h.assertFalse(net.minecraft.world.item.ItemStack.isSameItemSameTags(WoodPieceItem.of(oak), WoodPieceItem.of(o)), "різне склалося разом");
        LOG.info("[тест] equalPiecesStack: 16 полін, 3 вигляди {} — один стос, кори {} до і після", real.stream().distinct().toList(), bark);
        h.succeed();
    }

    private static java.util.List<WoodPiece> quarters(WoodPiece p, Direction.Axis a) {
        java.util.List<WoodPiece> l = new java.util.ArrayList<>();
        for (int i = 0; i < 3; i++) { WoodPiece[] s = p.split(a, 4, 0); l.add(s[0]); p = s[1]; }
        l.add(p);
        return l;
    }

    // Fij (23.12: «дерево різко розвертається»): фізичний шматок лягає найменшим поворотом, кора лишається з того боку, де була,
    // а гравцю йде, звідки він приїхав (плавно довертається)
    @GameTest(template = "platform", batch = "chop")
    public static void pieceSettlesWithoutJump(GameTestHelper h) {
        BlockPos at = new BlockPos(4, 2, 4);
        BlockPos b = h.absolutePos(at);
        double worst = 0;
        for (int deg = 0; deg < 360; deg += 20)
            for (int flip = 0; flip < 2; flip++) {
                h.setBlock(at, Chopping.WOOD_PILE.get());
                WoodPileBlockEntity pile = (WoodPileBlockEntity) h.getBlockEntity(at);
                // четвертинка пласко: 16 уздовж x, 4 заввишки, 8 завширшки; кора лише з боку −z
                WoodPiece w = new WoodPiece(0, 0, 0, 16, 4, 8, Direction.Axis.X);
                w.wood = WoodPiece.OAK;
                java.util.Arrays.fill(w.faces, WoodPiece.SPLIT);
                w.faces[4] = w.faces[5] = WoodPiece.END;
                w.faces[Direction.NORTH.get3DDataValue()] = WoodPiece.BARK;
                var q = new org.joml.Quaterniond().rotateY(Math.toRadians(deg)).rotateX(flip * Math.PI);
                var c = new org.joml.Vector3d(b.getX() + 0.5, b.getY() + 0.125, b.getZ() + 0.5);
                var len = q.transform(new org.joml.Vector3d(1, 0, 0));
                h.assertTrue(pile.addBody(w, q, c, true, Math.abs(len.x) >= Math.abs(len.z) ? Direction.Axis.X : Direction.Axis.Z), "не ліг");
                WoodPiece p = pile.pieces().get(0);
                double angle = Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(p.fromTurn.w))));
                worst = Math.max(worst, angle);
                var side = q.transform(new org.joml.Vector3d(0, 0, -1));
                Direction want = Direction.getNearest(side.x, side.y, side.z);
                h.assertTrue(p.faces[want.get3DDataValue()] == WoodPiece.BARK, "кора перескочила: " + deg + "° " + flip);
                h.assertTrue(pile.getUpdateTag().getList("Pieces", 10).getCompound(0).contains("From"), "гравцю не сказано, звідки");
                h.setBlock(at, net.minecraft.world.level.block.Blocks.AIR);
            }
        LOG.info("[тест] pieceSettlesWithoutJump: найбільший доворот {}°", Math.round(worst));
        h.assertTrue(worst < 46, "розвернувся на " + worst);
        h.succeed();
    }

    // Fij (23.12): ріг низької купи рівно посередині половинки — фізика видавала NaN, і шматок зникав назавжди
    @GameTest(template = "arena", batch = "chop", timeoutTicks = 200)
    public static void cornerInMiddleKeepsPiece(GameTestHelper h) {
        TestWorld.calm(h);
        WoodPiece half = WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.OAK).split(Direction.Axis.X, 8, 0)[0];
        int was = com.gigongibus.hungrycows.phys.WoodBodyEntity.lostPlace, n = 9;
        for (int i = 0; i < n; i++) {
            BlockPos at = new BlockPos(2 + 5 * (i % 3), 2, 2 + 5 * (i / 3));
            h.setBlock(at, Chopping.WOOD_PILE.get());
            ((WoodPileBlockEntity) h.getBlockEntity(at)).add(half, true, 8, 8, Direction.Axis.X);
            BlockPos b = h.absolutePos(at);
            // середина половинки (завширшки 8 пікс.) по x — рівно на східному краю купи; вище — щоразу інакше
            com.gigongibus.hungrycows.phys.WoodBodyEntity.spawnPiece(h.getLevel(), half,
                    new org.joml.Vector3d(b.getX() + 0.75, b.getY() + i * 0.05, b.getZ() + 0.375), new org.joml.Vector3d(), new org.joml.Vector3d());
        }
        h.runAfterDelay(150, () -> {
            StringBuilder where = new StringBuilder();
            double now = woodOn(h, where);
            int nan = com.gigongibus.hungrycows.phys.WoodBodyEntity.lostPlace - was;
            LOG.info("[тест] cornerInMiddleKeepsPiece: NaN {}, дерева {} (треба {}){}", nan, now, n, where);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(nan == 0 && Math.abs(now - n) < 1e-6, "половинка пропала: " + now + ", NaN " + nan);
            h.succeed();
        });
    }
}
