package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.CowWheel;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.MilkQuality;
import com.gigongibus.hungrycows.QualityMilkBucketItem;
import com.gigongibus.hungrycows.carry.Carrying;
import com.gigongibus.hungrycows.chop.Basin;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.Vessel;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.phys.FallenLogs;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/** Виріб з дерева: посудина будь-якої форми (Fij, 1.01) */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowVesselTests {
    private static final Logger LOG = LogUtils.getLogger();

    static List<int[]> box(int x0, int y0, int z0, int x1, int y1, int z1) {
        List<int[]> l = new ArrayList<>();
        for (int y = y0; y < y1; y++) for (int z = z0; z < z1; z++) for (int x = x0; x < x1; x++) l.add(new int[]{ x, y, z });
        return l;
    }

    /** Брусок із порожниною: стінки й дно 1 */
    static WoodPiece tub(int sx, int sy, int sz) {
        WoodPiece w = new WoodPiece(0, 0, 0, sx, sy, sz, Direction.Axis.Y);
        w.wood = WoodPiece.OAK;
        for (int i = 0; i < 6; i++) w.faces[i] = WoodPiece.SPLIT;
        return w.carved(box(1, 1, 1, sx - 1, sy, sz - 1)).get(0);
    }

    private static boolean near(double a, double b) { return Math.abs(a - b) < 0.05 + Math.abs(b) * 0.001; }

    static FakePlayer player(GameTestHelper h, ItemStack held, Vec3 eye, Vec3 to) {
        var p = new FakePlayer(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "[vessel]"));
        p.setItemInHand(InteractionHand.MAIN_HAND, held);
        p.setPos(eye.x, eye.y - p.getEyeHeight(), eye.z);
        p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, to);
        return p;
    }

    static WoodPileBlockEntity pile(GameTestHelper h, BlockPos at, WoodPiece w) {
        h.setBlock(at, Chopping.WOOD_PILE.get().defaultBlockState());
        WoodPileBlockEntity be = (WoodPileBlockEntity) h.getBlockEntity(at);
        be.setPieces(new ArrayList<>(List.of(w)));
        return be;
    }

    static float water(WoodPileBlockEntity... all) {
        float l = 0;
        for (var b : all) for (Basin.Pool p : b.pools) l += p.litres;
        return l;
    }

    /** ПКМ головною рукою по дну купи */
    static void click(FakePlayer p, BlockPos pos, double x, double y, double z) {
        var hit = new BlockHitResult(new Vec3(pos.getX() + x / 16, pos.getY() + y / 16, pos.getZ() + z / 16), Direction.UP, pos, false);
        var r = p.level().getBlockState(pos).use(p.level(), p, InteractionHand.MAIN_HAND, hit);
        if (!r.consumesAction()) p.getMainHandItem().useOn(new UseOnContext(p.level(), p, InteractionHand.MAIN_HAND, p.getMainHandItem(), hit));
    }

    // 1. Літри за формою: з таблиці для Fij; як не поверни — те саме; дірка збоку, знизу; дві ямки; схована під краєм кишеня; назва
    @GameTest(template = "platform", batch = "vessel", timeoutTicks = 20)
    public static void litresByShape(GameTestHelper h) {
        WoodPiece cup = tub(3, 3, 3), bucket = tub(5, 6, 5), big = tub(16, 16, 16);
        float a = Vessel.info(cup).litres(), b = Vessel.info(bucket).litres(), c = Vessel.info(big).litres();
        h.assertTrue(near(a, 2 * Basin.LITRES) && near(b, 45 * Basin.LITRES) && near(c, 14 * 14 * 15 * Basin.LITRES), "літри: " + a + " " + b + " " + c);
        for (var q : WoodPiece.turnsNear(new org.joml.Quaterniond())) {
            WoodPiece r = bucket.rotated(new org.joml.Matrix3d().rotation(q));
            h.assertTrue(near(Vessel.info(r).litres(), b) && Vessel.upright(r).sy == 6, "повернутий: " + Vessel.info(r).litres());
        }
        WoodPiece side = big.carved(box(0, 6, 8, 1, 7, 9)).get(0), floor = big.carved(box(8, 0, 8, 9, 1, 9)).get(0);
        // дірка на висоті 6: тримає 5 шарів (1…5); можна покласти й на інший бік — більше не стане
        h.assertTrue(near(Vessel.info(side).litres(), 14 * 14 * 5 * Basin.LITRES), "дірка збоку: " + Vessel.info(side).litres());
        h.assertTrue(Vessel.info(floor).litres() < 1, "дірка в дні: " + Vessel.info(floor).litres());
        WoodPiece slab = WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.OAK);
        List<int[]> two = box(1, 10, 1, 7, 16, 15);
        two.addAll(box(8, 4, 1, 15, 16, 15));
        WoodPiece pits = slab.carved(two).get(0);
        // перегородка між ямками нижча за вінця: 13 — спершу окремо, потім разом
        WoodPiece low = pits.carved(box(7, 13, 1, 8, 16, 15)).get(0);
        float want = (6 * 6 * 14 + 7 * 12 * 14) * Basin.LITRES;
        h.assertTrue(near(Vessel.info(pits).litres(), want), "дві ямки: " + Vessel.info(pits).litres() + " / " + want);
        h.assertTrue(near(Vessel.info(low).litres(), want + 3 * 14 * Basin.LITRES), "дві ямки зі спільним верхом: " + Vessel.info(low).litres());
        // кишеня вбік під вінцями — теж вода
        List<int[]> l = box(6, 4, 6, 10, 16, 10);
        l.addAll(box(2, 4, 6, 6, 8, 10));
        h.assertTrue(near(Vessel.info(slab.carved(l).get(0)).litres(), (4 * 12 * 4 + 4 * 4 * 4) * Basin.LITRES), "кишеня");
        WoodPiece scratch = slab.carved(box(5, 15, 5, 7, 16, 6)).get(0);
        h.assertTrue(Vessel.product(cup) && Vessel.product(bucket) && Vessel.product(big) && !Vessel.product(scratch) && !Vessel.product(slab), "назва");
        LOG.info("[тест] litresByShape: {} / {} / {} л", a, b, c);
        h.succeed();
    }

    // 2. Відро: налив 10 л, скільки влізло — решта у відрі; молоко у воду не ллється; зачерпнув; прорізав дірку — витекло до неї
    @GameTest(template = "arena", batch = "vessel", timeoutTicks = 40)
    public static void bucketsAndHole(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos at = new BlockPos(7, 2, 7), pos = h.absolutePos(at);
        WoodPileBlockEntity be = pile(h, at, tub(6, 8, 6));                       // 4×4×7 = 27,3 л
        float cap = 112 * Basin.LITRES;
        Vec3 over = Vec3.atCenterOf(pos).add(0, 2, 0.1);
        FakePlayer p = player(h, new ItemStack(Items.WATER_BUCKET), over, Vec3.atCenterOf(pos));
        click(p, pos, 3, 1, 3);
        h.assertTrue(near(water(be), 10) && p.getMainHandItem().is(Items.BUCKET), "перше відро: " + water(be) + " " + p.getMainHandItem());
        p.setItemInHand(InteractionHand.MAIN_HAND, QualityMilkBucketItem.create(MilkQuality.A));
        click(p, pos, 3, 1, 3);
        h.assertTrue(near(water(be), 10) && p.getMainHandItem().getItem() instanceof QualityMilkBucketItem, "молоко полилось у воду");
        for (int i = 0; i < 2; i++) { p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET)); click(p, pos, 3, 1, 3); }
        int left = CowWheel.fill(p.getMainHandItem());
        h.assertTrue(near(water(be), cap) && p.getMainHandItem().is(Items.WATER_BUCKET) && Math.abs(left - (30 - cap) * 10) <= 1, "третє відро: " + water(be) + ", у відрі " + left + "%");
        float kg = Vessel.resting(be, be.pieces().get(0));
        h.assertTrue(near(kg, cap), "вода на шматку: " + kg);
        // рівень видно: повна — верхній шар
        Basin.Pool top = be.pools.get(0);
        h.assertTrue(top.top == 7 && top.part > 0.99F && top.surface.size() == 16, "рівень: " + top.top + " " + top.part);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BUCKET));
        click(p, pos, 3, 1, 3);
        h.assertTrue(near(water(be), cap - 10) && p.getMainHandItem().is(Items.WATER_BUCKET) && CowWheel.fill(p.getMainHandItem()) == 100, "зачерпнув: " + water(be));
        // дірка на висоті 2 — лишається один шар (1)
        be.setPieces(new ArrayList<>(be.pieces().get(0).carved(box(0, 2, 2, 1, 3, 3))));
        h.assertTrue(near(water(be), 16 * Basin.LITRES), "після дірки: " + water(be));
        LOG.info("[тест] bucketsAndHole: повна {} л, після дірки {}", cap, water(be));
        h.succeed();
    }

    // 3. Чотири колоди ПОВАЛЕНОГО велетня — одна діжка; окремо покладені — щілини, вода тікає; зламав колоду стінки — теж
    @GameTest(template = "arena", batch = "vessel", timeoutTicks = 60)
    public static void fourBlockBarrel(GameTestHelper h) {
        TestWorld.calm(h);
        WoodPileBlockEntity[] own = barrel(h, new BlockPos(3, 2, 3), true), apart = barrel(h, new BlockPos(9, 2, 9), false);
        BlockPos a = h.absolutePos(new BlockPos(3, 2, 3)), b = h.absolutePos(new BlockPos(9, 2, 9));
        FakePlayer p = player(h, new ItemStack(Items.WATER_BUCKET), Vec3.atCenterOf(a).add(0, 2, 0), Vec3.atCenterOf(a));
        click(p, a, 8, 1, 8);
        h.assertTrue(near(water(own), 10), "діжка на 4 блоки: " + water(own));
        for (int i = 0; i < 400; i++) { p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET)); click(p, a, 8, 1, 8); }
        float full = water(own), cap = 30 * 30 * 15 * Basin.LITRES;
        int cells = 0;
        for (var be : own) for (Basin.Pool q : be.pools) cells += q.surface.size();
        h.assertTrue(near(full, cap) && cells == 900, "повна діжка: " + full + " / " + cap + ", поверхня " + cells);
        p.setPos(b.getX() + 0.5, b.getY() + 1, b.getZ() + 0.5);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
        click(p, b, 8, 1, 8);
        h.assertTrue(water(apart) < 0.1F && p.getMainHandItem().is(Items.BUCKET), "окремі колоди тримають воду: " + water(apart));
        p.setItemInHand(InteractionHand.MAIN_HAND, Vessel.with(WoodPieceItem.of(tub(8, 8, 8)), new Vessel.Liquid(Vessel.WATER, 40)));
        click(p, b, 8, 1, 8);
        h.assertTrue(near(Vessel.litres(p.getMainHandItem()), 30) && h.getLevel().getBlockState(b.above()).isAir() && water(apart) < 0.1F, "з посудини в щілини: " + Vessel.litres(p.getMainHandItem()));
        p.setPos(a.getX() + 0.5, a.getY() + 1, a.getZ() + 0.5);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BUCKET));
        click(p, a, 8, 1, 8);
        p.setItemInHand(InteractionHand.MAIN_HAND, Vessel.with(WoodPieceItem.of(tub(8, 8, 8)), new Vessel.Liquid(Vessel.WATER, 40)));
        click(p, a, 8, 1, 8);
        h.assertTrue(near(Vessel.litres(p.getMainHandItem()), 30) && near(water(own), cap), "з посудини в діжку: " + Vessel.litres(p.getMainHandItem()) + " " + water(own));
        h.setBlock(new BlockPos(4, 2, 4), Blocks.AIR.defaultBlockState());
        h.runAfterDelay(5, () -> {
            h.assertTrue(water(own) < 0.1F, "чверті діжки немає, а вода є: " + water(own));
            LOG.info("[тест] fourBlockBarrel: {} л", full);
            h.succeed();
        });
    }

    static WoodPileBlockEntity[] barrel(GameTestHelper h, BlockPos at, boolean fallen) {
        WoodPileBlockEntity[] out = new WoodPileBlockEntity[4];
        for (int i = 0; i < 4; i++) {
            int x = i & 1, z = i >> 1;
            WoodPiece w = WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.SPRUCE).carved(box(1 - x, 1, 1 - z, 16 - x, 16, 16 - z)).get(0);
            out[i] = pile(h, at.offset(x, 0, z), w);
            if (fallen) FallenLogs.get(h.getLevel()).mark(h.absolutePos(at.offset(x, 0, z)));
        }
        return out;
    }

    // 4. Предмет: зачерпнув з водойми (від 10 л — джерело зникло, кружка — ні), поклав повну й забрав; вилив 10 л — блок води, менше — ні; важка — в руки
    @GameTest(template = "arena", batch = "vessel_item", timeoutTicks = 60)
    public static void inHand(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos pond = h.absolutePos(new BlockPos(4, 1, 4)), floor = h.absolutePos(new BlockPos(9, 1, 9));
        h.setBlock(new BlockPos(4, 1, 4), Blocks.WATER.defaultBlockState());
        Vec3 eye = Vec3.atCenterOf(pond).add(0, 2.5, 0.01);
        FakePlayer p = player(h, WoodPieceItem.of(tub(3, 3, 3)), eye, Vec3.atCenterOf(pond));
        h.assertTrue(p.getMainHandItem().getHoverName().getString().equals(net.minecraft.network.chat.Component.translatable("item.hungrycows.wood_piece.product").getString()), "назва");
        use(p);
        h.assertTrue(near(Vessel.litres(p.getMainHandItem()), 2 * Basin.LITRES) && h.getLevel().getFluidState(pond).isSource(), "кружка: " + Vessel.litres(p.getMainHandItem()));
        ItemStack two = WoodPieceItem.of(tub(8, 8, 8));
        two.setCount(2);
        p.getInventory().clearContent();
        p.setItemInHand(InteractionHand.MAIN_HAND, two);
        use(p);
        float cap = 36 * 7 * Basin.LITRES;
        ItemStack full = find(p);
        h.assertTrue(p.getMainHandItem().getCount() == 1 && Vessel.litres(p.getMainHandItem()) == 0 && near(Vessel.litres(full), cap) && full.getCount() == 1, "одна зі стосу: " + Vessel.litres(full));
        h.assertTrue(h.getLevel().getBlockState(pond).isAir(), "джерело лишилось");
        h.assertTrue(!WoodPieceItem.stacks(full, full.copy()) && !ItemStack.isSameItemSameTags(full, p.getMainHandItem()), "повні складаються");
        // поклав (присівши) — вода в ній; забрав — теж
        p.getInventory().clearContent();
        p.setItemInHand(InteractionHand.MAIN_HAND, full);
        p.setPos(floor.getX() + 0.5, floor.getY() + 1.2, floor.getZ() - 1);
        p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(floor).add(0, 0.5, 0));
        p.setShiftKeyDown(true);
        click(p, floor, 8, 16, 8);
        p.setShiftKeyDown(false);
        WoodPileBlockEntity be = h.getLevel().getBlockEntity(floor.above()) instanceof WoodPileBlockEntity x ? x : null;
        h.assertTrue(be != null && near(water(be), cap) && p.getMainHandItem().isEmpty(), "поклав: " + (be == null ? "немає" : water(be)));
        WoodPiece w = be.pieces().get(0);
        click(p, floor.above(), w.x + 4, 1, w.z + 4);
        full = find(p);
        h.assertTrue(near(Vessel.litres(full), cap) && h.getLevel().getBlockState(floor.above()).isAir(), "забрав: " + Vessel.litres(full));
        // вилив: 61,5 л — шість блоків води по одному, решта 1,5 — розхлюпується
        p.getInventory().clearContent();
        p.setItemInHand(InteractionHand.MAIN_HAND, full);
        int blocks = 0;
        for (int i = 0; i < 7; i++) {
            click(p, floor, 8, 16, 8);
            if (h.getLevel().getFluidState(floor.above()).isSource()) blocks++;
            h.getLevel().setBlock(floor.above(), Blocks.AIR.defaultBlockState(), 3);
        }
        h.assertTrue(blocks == 6 && Vessel.litres(p.getMainHandItem()) == 0, "вилив блоків " + blocks + ", лишилось " + Vessel.litres(p.getMainHandItem()));
        // велика: порожня в інвентарі, набрав — у руках; поставив — повна
        h.getLevel().setBlock(pond, Blocks.WATER.defaultBlockState(), 3);
        p.getInventory().clearContent();
        p.setItemInHand(InteractionHand.MAIN_HAND, WoodPieceItem.of(tub(16, 16, 16)));
        p.setPos(eye.x, eye.y - p.getEyeHeight(), eye.z);
        p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(pond));
        use(p);
        float big = 14 * 14 * 15 * Basin.LITRES;
        ItemStack held = Carrying.held(p);
        h.assertTrue(near(Vessel.litres(held), big) && p.getMainHandItem().isEmpty(), "велика в руках: " + Vessel.litres(held));
        double kg = com.gigongibus.hungrycows.weight.WoodWeight.kg(held);
        h.assertTrue(kg > 950 && kg < 1050, "вага " + kg);
        p.setPos(floor.getX() + 0.5, floor.getY() + 1, floor.getZ() - 1.5);
        boolean put = Carrying.place(p, new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false));
        be = h.getLevel().getBlockEntity(floor.above()) instanceof WoodPileBlockEntity y ? y : null;
        h.assertTrue(put && be != null && near(water(be), big), "поставив велику: " + put + " " + (be == null ? "-" : water(be)));
        // знову взяв (присів + R) — з водою
        p.setShiftKeyDown(true);
        p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(floor.above()));
        boolean took = Carrying.take(p, floor.above());
        h.assertTrue(took && near(Vessel.litres(Carrying.held(p)), big), "узяв у руки: " + took + " " + Vessel.litres(Carrying.held(p)));
        LOG.info("[тест] inHand: мала {} л, велика {} л, {} кг", cap, big, Math.round(kg));
        h.succeed();
    }

    private static void use(FakePlayer p) {
        var r = p.getMainHandItem().use(p.level(), p, InteractionHand.MAIN_HAND);
        if (r.getObject() != p.getMainHandItem()) throw new IllegalStateException("гра поклала б у руку інше");
    }

    private static ItemStack find(FakePlayer p) {
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) if (Vessel.litres(p.getInventory().getItem(i)) > 0) return p.getInventory().getItem(i);
        return ItemStack.EMPTY;
    }

    // 5. Дерев'яний виріб горить (Fij, 1.01), згорів — вода розлилась
    @GameTest(template = "arena", batch = "vessel_fire", timeoutTicks = 2400)
    public static void vesselBurns(GameTestHelper h) {
        TestWorld.calm(h);
        h.getLevel().getGameRules().getRule(GameRules.RULE_DOFIRETICK).set(true, h.getLevel().getServer());
        List<BlockPos> all = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            BlockPos at = new BlockPos(2 + i % 3 * 5, 2, 2 + i / 3 * 5);
            WoodPileBlockEntity be = pile(h, at, tub(16, 10, 16));
            Vessel.put(be, be.pieces().get(0), new Vessel.Liquid(Vessel.WATER, 50));
            FakePlayer p = player(h, new ItemStack(Items.FLINT_AND_STEEL), Vec3.atCenterOf(h.absolutePos(at)).add(0, 1, 0), Vec3.atCenterOf(h.absolutePos(at)));
            BlockPos pos = h.absolutePos(at);
            var hit = new BlockHitResult(new Vec3(pos.getX() + 0.5, pos.getY() + 1 / 16.0, pos.getZ() + 0.5), Direction.UP, pos, false);
            net.minecraftforge.common.ForgeHooks.onRightClickBlock(p, InteractionHand.MAIN_HAND, pos, hit);
            h.assertTrue(be.lit(), "не зайнялась");
            all.add(at);
        }
        h.succeedWhen(() -> h.assertTrue(all.stream().anyMatch(a -> h.getBlockState(a).isAir()), "жодна не згоріла"));
    }
}
