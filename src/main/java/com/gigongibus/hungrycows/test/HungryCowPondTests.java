package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.WorldClock;
import com.gigongibus.hungrycows.carry.Armful;
import com.gigongibus.hungrycows.carry.Carrying;
import com.gigongibus.hungrycows.chop.Basin;
import com.gigongibus.hungrycows.chop.Ponds;
import com.gigongibus.hungrycows.chop.Vessel;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.Physics;
import com.gigongibus.hungrycows.phys.RigidBody;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.gigongibus.hungrycows.salt.Salt;
import com.gigongibus.hungrycows.salt.TubBlock;
import com.gigongibus.hungrycows.weight.WoodClock;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.List;

import static com.gigongibus.hungrycows.test.HungryCowVesselTests.box;
import static com.gigongibus.hungrycows.test.HungryCowVesselTests.pile;
import static com.gigongibus.hungrycows.test.HungryCowVesselTests.player;
import static com.gigongibus.hungrycows.test.HungryCowVesselTests.tub;
import static com.gigongibus.hungrycows.test.HungryCowVesselTests.water;

/** Рідина в кривих посудинах і дощ (Fij, 2.01) */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowPondTests {
    private static final Logger LOG = LogUtils.getLogger();

    private static RigidBody body(WoodPiece w, double x, double z) {
        RigidBody b = new RigidBody();
        b.parts.add(Part.piece(w, new Vector3d()));
        b.q.rotateX(Math.toRadians(x)).rotateZ(Math.toRadians(z));
        b.updateWorld();
        b.recompute();
        return b;
    }

    private static float litres(RigidBody b) { var l = Ponds.all(b); return l == null ? 0 : l.litres(); }

    private static WoodBodyEntity spawn(GameTestHelper h, WoodPiece w, Vec3 rel) {
        Vec3 a = h.absoluteVec(rel);
        return WoodBodyEntity.spawnPiece(h.getLevel(), w, new Vector3d(a.x, a.y, a.z), new Vector3d(), new Vector3d());
    }

    /** Скільки тримає порожнина a × a × d, нахилена на t градусів довкола однієї осі: чиста геометрія */
    private static double formula(double a, double d, double t) {
        double k = Math.tan(Math.toRadians(t));
        return (k * a <= d ? a * (a * d - a * a * k / 2) : a * d * d / (2 * k)) * Basin.LITRES;
    }

    // 1. Літри за нахилом — як за формулою; поверхня рівна; далі нахиляти — лише витікає; догори дном — порожня
    @GameTest(template = "platform", batch = "pond", timeoutTicks = 20)
    public static void tiltLikeFormula(GameTestHelper h) {
        StringBuilder s = new StringBuilder();
        WoodPiece w = tub(16, 16, 16);
        for (double t : new double[]{ 0, 1, 5, 15, 30, 45, 60, 80, 85 }) for (boolean x : new boolean[]{ true, false }) {
            RigidBody b = body(w, x ? t : 0, x ? 0 : -t);
            b.ponds.add(new Ponds.Pond(null, Vessel.WATER, 5000));
            Ponds.settle(b);
            double want = formula(14, 15, t), got = litres(b);
            s.append(String.format(" %.0f°: %.1f/%.1f", t, got, want));
            h.assertTrue(Math.abs(got - want) < 2 + want * 0.012, "нахил " + t + ": " + got + ", за формулою " + want);
            h.assertTrue(Math.abs(b.spilled + got - 5000) < 1, "вода зникла: " + got + " + " + b.spilled);
            h.assertTrue(Math.abs(b.mass - body(w, 0, 0).mass - got / 1000) < 1e-4, "вага води");
        }
        // поволі нахиляє повну навскіс — не більшає, на 180° порожня; потім назад — порожня
        RigidBody b = body(w, 0, 0);
        b.ponds.add(new Ponds.Pond(null, Vessel.WATER, 400));
        Ponds.settle(b);
        float had = litres(b);
        for (int i = 1; i <= 90; i++) {
            b.q.identity().rotateAxis(Math.toRadians(i * 2), 0.6, 0, 0.8);
            b.updateWorld();
            Ponds.settle(b);
            float now = litres(b);
            h.assertTrue(now <= had + 0.01F, "додалось води: " + had + " → " + now);
            if (i == 10) h.assertTrue(now > 395, "витекло зарано: " + now);
            had = now;
        }
        h.assertTrue(had == 0 && Math.abs(b.spilled - 400) < 0.5, "догори дном лишилось " + had + ", витекло " + b.spilled);
        // 300 випадкових форм і нахилів: вода не з'являється й не зникає
        var r = new java.util.Random(4);
        double worst = 0;
        for (int i = 0; i < 300; i++) {
            WoodPiece p = WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.OAK);
            for (int k = 0; k < 3 + r.nextInt(4); k++) {
                int x0 = r.nextInt(12), y0 = r.nextInt(12), z0 = r.nextInt(12);
                p = p.carved(box(x0, y0, z0, x0 + 2 + r.nextInt(14 - x0), y0 + 2 + r.nextInt(14 - y0), z0 + 2 + r.nextInt(14 - z0))).stream().max(java.util.Comparator.comparingDouble(WoodPiece::fraction)).orElse(p);
                if (p.dug == null) break;
            }
            RigidBody q = body(p, r.nextInt(360), r.nextInt(360));
            q.ponds.add(new Ponds.Pond(null, Vessel.WATER, 300));
            Ponds.settle(q);
            for (int k = 0; k < 4; k++) { q.q.rotateXYZ(r.nextDouble() - 0.5, r.nextDouble() - 0.5, r.nextDouble() - 0.5); q.updateWorld(); Ponds.settle(q); }
            worst = Math.max(worst, Math.abs(300 - litres(q) - q.spilled));
            float still = litres(q);
            q.settled = null;
            Ponds.settle(q);
            h.assertTrue(Math.abs(still - litres(q)) < 0.1, "сама витекла: " + still + " → " + litres(q));
        }
        h.assertTrue(worst < 0.5, "вода з'явилась чи зникла: " + worst);
        LOG.info("[тест] tiltLikeFormula:{}; найбільша похибка {} л", s, worst);
        h.succeed();
    }

    // 2. Купа → тіло → купа; зберегти; забрати в руки; відро по тілу; розрубати
    @GameTest(template = "arena", batch = "pond_moves", timeoutTicks = 260)
    public static void waterStaysWithWood(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        // під купою зник блок: падає на блок нижче разом із водою, лягає — вода та сама
        h.setBlock(new BlockPos(3, 2, 3), Blocks.STONE);
        WoodPileBlockEntity be = pile(h, new BlockPos(3, 3, 3), tub(16, 16, 16));
        Vessel.put(be, be.pieces().get(0), new Vessel.Liquid(Vessel.WATER, 300));
        h.assertTrue(Math.abs(water(be) - 300) < 0.1, "налив " + water(be));
        h.runAfterDelay(1, () -> { h.setBlock(new BlockPos(3, 2, 3), Blocks.AIR); lvl.scheduleTick(h.absolutePos(new BlockPos(3, 3, 3)), h.getBlockState(new BlockPos(3, 3, 3)).getBlock(), 1); });
        // тіло косо в повітрі — зберегти й завантажити
        WoodBodyEntity e = spawn(h, tub(16, 16, 16), new Vec3(10, 2.01, 10));
        Ponds.add(e, new Vessel.Liquid("milk:A", 200));
        CompoundTag t = e.saveWithoutId(new CompoundTag());
        WoodBodyEntity copy = new WoodBodyEntity(Physics.WOOD_BODY.get(), lvl);
        copy.load(t);
        h.assertTrue(Math.abs(litres(copy.body) - 200) < 0.1 && Ponds.all(copy.body).kind().equals("milk:A") && copy.pondsTag().size() == 1, "збережено: " + litres(copy.body));
        // відро: черпає, ллє, інше не змішує
        FakePlayer p = player(h, new ItemStack(Items.BUCKET), h.absoluteVec(new Vec3(10.5, 4.5, 10.5)), h.absoluteVec(new Vec3(10.5, 2, 10.5)));
        int[] at = Ponds.pick(e.body, p.getEyePosition(), p.getLookAngle(), 5);
        h.assertTrue(at != null && at[1] >= 0, "не влучив у порожнину");
        int cell = Ponds.unpack(Ponds.pack(at[0], at[1]));
        h.assertTrue(cell == at[1], "пакет");
        Vessel.body(p, e, at[0], cell, InteractionHand.MAIN_HAND);
        h.assertTrue(Math.abs(litres(e.body) - 190) < 0.1 && p.getMainHandItem().is(com.gigongibus.hungrycows.ModItems.QUALITY_MILK_BUCKET.get()), "зачерпнув: " + litres(e.body) + " " + p.getMainHandItem());
        Vessel.body(p, e, at[0], cell, InteractionHand.MAIN_HAND);
        h.assertTrue(Math.abs(litres(e.body) - 200) < 0.1 && p.getMainHandItem().is(Items.BUCKET), "вилив назад: " + litres(e.body) + " " + p.getMainHandItem());
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
        Vessel.body(p, e, at[0], cell, InteractionHand.MAIN_HAND);
        h.assertTrue(Math.abs(litres(e.body) - 200) < 0.1 && p.getMainHandItem().is(Items.WATER_BUCKET), "вода в молоко");
        // у руки й назад
        ItemStack s;
        {
            var q = new FakePlayer(lvl, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "[pond]"));
            q.setPos(h.absoluteVec(new Vec3(12, 2, 10.5)));
            q.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, h.absoluteVec(new Vec3(10.5, 2.3, 10.5)));
            q.setShiftKeyDown(true);
            h.assertTrue(Carrying.take(q, e), "не взяв у руки");
            s = Carrying.held(q);
            for (ItemStack x : q.getInventory().items) if (s.isEmpty() && !x.isEmpty()) s = x;      // легка — в інвентар
            h.assertTrue(e.isRemoved() && Math.abs(Vessel.litres(s) - 200) < 0.1, "у руках " + Vessel.litres(s));
            Carrying.give(q, ItemStack.EMPTY);
        }
        // розрубав корито впоперек: у кожній половинці порожнина відкрита збоку — витекло
        WoodPiece log = WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK);
        List<int[]> two = box(1, 6, 2, 7, 16, 14);
        two.addAll(box(9, 6, 2, 15, 16, 14));
        WoodBodyEntity c = spawn(h, log.carved(two).get(0), new Vec3(6, 2.01, 10));
        Ponds.add(c, new Vessel.Liquid(Vessel.WATER, 600));
        float both = litres(c.body);
        h.assertTrue(Math.abs(both - 2 * 6 * 10 * 12 * Basin.LITRES) < 0.2, "дві ямки: " + both);
        BodyChop.chop(lvl, player(h, new ItemStack(Items.NETHERITE_AXE), h.absoluteVec(new Vec3(6.5, 4, 12)), h.absoluteVec(new Vec3(6.5, 2, 10.5))), c, 0, Direction.Axis.X, 8, 1);
        float after = 0;
        int n = 0;
        for (var x : HungryCowFellTests.bodies(h, h.absolutePos(new BlockPos(6, 2, 10)), 2)) { after += litres(x.body); n++; }
        h.assertTrue(n == 2 && Math.abs(after - both) < 0.5, "розрубав між ямками: " + n + " частин, " + after + " з " + both);
        float[] last = { both };
        h.runAfterDelay(200, () -> {
            float fell = 0;
            String how = "";
            for (int y = 2; y < 4; y++) if (h.getLevel().getBlockEntity(h.absolutePos(new BlockPos(3, y, 3))) instanceof WoodPileBlockEntity q) { fell = water(q); how = "купа y=" + y; }
            for (var x : HungryCowFellTests.bodies(h, h.absolutePos(new BlockPos(3, 2, 3)), 2)) { fell += litres(x.body); how += " тіло"; }
            LOG.info("[тест] waterStaysWithWood: впала купа — {} л, {}; розрубав {} → {}", fell, how, last[0], "усе на місці");
            for (var x : HungryCowFellTests.bodies(h, h.absolutePos(new BlockPos(7, 2, 7)), 12)) x.discard();
            h.assertTrue(fell > 290 && how.startsWith("купа"), "після падіння " + fell + " л, " + how);
            HungryCowFellTests.clear(h, 0);
            h.succeed();
        });
    }

    // 3. Довга посудина (20 пікселів, два бруски): у руках з водою, покласти — отвором догори
    @GameTest(template = "arena", batch = "pond_long", timeoutTicks = 60)
    public static void longWareInHands(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        WoodPiece a = WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK).carved(box(1, 2, 2, 16, 16, 14)).get(0);
        WoodPiece b = new WoodPiece(0, 0, 0, 4, 16, 16, Direction.Axis.X);
        b.wood = WoodPiece.OAK;
        b = b.carved(box(0, 2, 2, 3, 16, 14)).get(0);
        for (WoodPiece w : List.of(a, b)) w.sanded |= 1 << (w == a ? Direction.EAST : Direction.WEST).get3DDataValue();
        Vec3 o = h.absoluteVec(new Vec3(5, 2.01, 5));
        WoodBodyEntity e = Physics.spawnParts(lvl, BlockPos.containing(o), List.of(Part.piece(a, new Vector3d()), Part.piece(b, new Vector3d(1, 0, 0))));
        Ponds.add(e, new Vessel.Liquid(Vessel.WATER, 1000));
        float want = 18 * 12 * 14 * Basin.LITRES, got = litres(e.body);
        h.assertTrue(Math.abs(got - want) < 0.5, "одна порожнина на два бруски: " + got + " з " + want);
        var q = new FakePlayer(lvl, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "[pond]"));
        Vector3d c = e.body.toWorld(0.6, 0.3, 1, new Vector3d());
        q.setPos(c.x, h.absoluteVec(new Vec3(0, 2, 0)).y, c.z + 1.5);
        q.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, new Vec3(c.x, c.y, c.z));
        q.setShiftKeyDown(true);
        h.assertTrue(Carrying.take(q, e), "не взяв " + e.isRemoved() + Armful.fits(e.body) + java.util.Arrays.toString(BodyChop.pick(e.body, q.getEyePosition(), q.getLookAngle(), 7)) + com.gigongibus.hungrycows.weight.WoodWeight.kg(Armful.write(Carrying.stackOf(a), e.body)) + " " + e.body.mass);
        ItemStack s = Carrying.held(q);
        h.assertTrue(Armful.ware(s) != null && Math.abs(Vessel.litres(s) - want) < 0.5, "у руках " + Vessel.litres(s));
        q.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, h.absoluteVec(new Vec3(9, 2, 9)));
        var hit = new net.minecraft.world.phys.BlockHitResult(h.absoluteVec(new Vec3(9, 2, 9)), Direction.UP, h.absolutePos(new BlockPos(9, 1, 9)), false);
        q.setPos(h.absoluteVec(new Vec3(7, 2, 7)));
        h.assertTrue(Carrying.place(q, hit), "не поклав");
        var l = HungryCowFellTests.bodies(h, h.absolutePos(new BlockPos(9, 2, 9)), 3);
        h.assertTrue(l.size() == 1, "тіл " + l.size());
        h.runAfterDelay(30, () -> {
            float left = litres(l.get(0).body);
            LOG.info("[тест] longWareInHands: {} л, після рук {}", want, left);
            l.get(0).discard();
            h.assertTrue(left > want * 0.97, "після рук " + left + " з " + want);
            h.succeed();
        });
    }

    // 4. Дощ: скільки випало, стільки й налилось — у купу, косе тіло, діжку; під дахом і з кришкою — ні; перелилось — не більше, ніж влазить
    @GameTest(template = "arena", batch = "pond_rain", timeoutTicks = 260)
    public static void rainFills(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        WoodPileBlockEntity open = pile(h, new BlockPos(2, 2, 2), tub(16, 16, 16)), roof = pile(h, new BlockPos(2, 2, 6), tub(16, 16, 16)), cup = pile(h, new BlockPos(2, 2, 10), tub(5, 6, 5));
        h.setBlock(new BlockPos(2, 5, 6), Blocks.STONE);
        // діжка на 2 блоки заввишки: верхня без дна
        WoodPiece pipe = WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.OAK).carved(box(1, 0, 1, 15, 16, 15)).get(0);
        WoodPileBlockEntity low = pile(h, new BlockPos(5, 2, 12), tub(16, 16, 16)), high = pile(h, new BlockPos(5, 3, 12), pipe);
        BlockPos t1 = new BlockPos(6, 2, 2), t2 = new BlockPos(6, 2, 5), t3 = new BlockPos(6, 2, 8);
        h.setBlock(t1, Salt.TUB.get());
        h.setBlock(t2, Salt.TUB.get().defaultBlockState().setValue(TubBlock.LID, true));
        h.setBlock(t3, Salt.TUB.get().defaultBlockState().setValue(TubBlock.LEVEL, 3).setValue(TubBlock.LIQUID, TubBlock.Liquid.BRINE));
        WoodBodyEntity e = spawn(h, tub(16, 16, 16), new Vec3(10, 4, 5)), up = spawn(h, tub(16, 16, 16), new Vec3(10, 4, 10));
        Runnable hold = () -> { for (var x : List.of(e, up)) { x.body.asleep = true; x.body.asleepTicks = 0; x.body.v.zero(); x.body.w.zero(); } };
        e.body.q.rotateZ(Math.toRadians(30));
        e.body.updateWorld();
        h.onEachTick(hold);
        h.runAfterDelay(45, () -> { lvl.setWeatherParameters(0, 24000, true, false); lvl.setRainLevel(1); });
        double[] mm = new double[2];
        h.runAfterDelay(50, () -> { mm[0] = WoodClock.rainMm(lvl); WoodClock.skip(lvl, 10000); });          // 50 мм
        h.runAfterDelay(130, () -> {
            double fell = WoodClock.rainMm(lvl) - mm[0], want = 196 * fell / 256, side = 14 * (14 * Math.cos(Math.toRadians(30)) - 1 * Math.sin(Math.toRadians(30)) * 0) * fell / 256;
            mm[1] = want;
            String s = String.format("випало %.1f мм; купа %.1f, кухоль %.2f (з %.2f), труба над діжкою %.1f, рівне тіло %.1f (треба %.1f), косе %.1f (≈%.1f); під дахом %.1f; діжка рівень %d", fell, water(open), water(cup), 9 * fell / 256,
                    water(low) + water(high), litres(up.body), want, litres(e.body), side, water(roof), h.getBlockState(t1).getValue(TubBlock.LEVEL));
            LOG.info("[тест] rainFills: {}", s);
            h.assertTrue(fell > 49 && fell < 52, "дощ " + s);
            for (float l : new float[]{ water(open), water(low) + water(high), litres(up.body) }) h.assertTrue(Math.abs(l - want) < 1, s);
            h.assertTrue(Math.abs(water(cup) - 9 * fell / 256) < 0.3, s);
            h.assertTrue(Math.abs(litres(e.body) - side) < side * 0.08, s);
            h.assertTrue(water(roof) == 0 && h.getBlockState(t2).getValue(TubBlock.LEVEL) == 0 && h.getBlockState(t3).getValue(TubBlock.LEVEL) == 3 && h.getBlockState(t3).getValue(TubBlock.LIQUID) == TubBlock.Liquid.BRINE, s);
            h.assertTrue(h.getBlockState(t1).getValue(TubBlock.LEVEL) == (int) (want / 10) && h.getBlockState(t1).getValue(TubBlock.LIQUID) == TubBlock.Liquid.WATER, s);
            WoodClock.skip(lvl, 2000000);
        });
        h.runAfterDelay(215, () -> {
            float full = 14 * 14 * 15 * Basin.LITRES;
            String s = String.format("злива: купа %.1f, тіло %.1f з %.1f, косе %.1f, діжка %d", water(open), litres(up.body), full, litres(e.body), h.getBlockState(t1).getValue(TubBlock.LEVEL));
            LOG.info("[тест] rainFills: {}", s);
            boolean ok = Math.abs(water(open) - full) < 1 && Math.abs(litres(up.body) - full) < 1 && Math.abs(litres(e.body) - formula(14, 15, 30)) < 8 && h.getBlockState(t1).getValue(TubBlock.LEVEL) == 10;
            lvl.setWeatherParameters(24000, 0, false, false);
            lvl.setRainLevel(0);
            e.discard();
            up.discard();
            for (BlockPos b : BlockPos.betweenClosed(new BlockPos(1, 2, 1), new BlockPos(13, 6, 13))) h.setBlock(b, Blocks.AIR);
            h.assertTrue(ok, s);
            h.succeed();
        });
    }

    // 5. На воді: порожня посудина плаває; налив — осіла; край нижче води — залило й не висить у воді дивно
    @GameTest(template = "arena", batch = "pond_float", timeoutTicks = 500)
    public static void floatsAndFloods(GameTestHelper h) {
        TestWorld.calm(h);
        for (int x = 1; x < 14; x++) for (int z = 1; z < 14; z++) for (int y = 2; y < 5; y++) h.setBlock(new BlockPos(x, y, z), x == 1 || z == 1 || x == 13 || z == 13 ? Blocks.STONE : Blocks.WATER);
        WoodBodyEntity a = spawn(h, tub(16, 16, 16), new Vec3(3.5, 4.6, 3.5)), b = spawn(h, tub(16, 16, 16), new Vec3(8.5, 4.6, 8.5));
        double[] y = new double[2];
        h.runAfterDelay(200, () -> { y[0] = a.body.comWorld(new Vector3d()).y; y[1] = litres(a.body); Ponds.add(a, new Vessel.Liquid(Vessel.WATER, 250)); a.body.asleep = false; });
        h.runAfterDelay(210, () -> { b.body.q.rotateX(Math.toRadians(100)); b.body.updateWorld(); b.body.asleep = false; });
        h.runAfterDelay(450, () -> {
            double now = a.body.comWorld(new Vector3d()).y;
            double lowest = h.absolutePos(BlockPos.ZERO).getY();
            LOG.info("[тест] floatsAndFloods: порожня {} (води {}), з водою нижче на {}, у ній {}; перекинута: води {}, вага {}, висота {}", y[0] - lowest, y[1], y[0] - now, litres(a.body), litres(b.body), b.body.mass, b.getY() - h.absolutePos(BlockPos.ZERO).getY());
            a.discard();
            b.discard();
            for (BlockPos q : BlockPos.betweenClosed(new BlockPos(1, 2, 1), new BlockPos(13, 5, 13))) h.setBlock(q, Blocks.AIR);
            h.assertTrue(y[1] < 5, "порожню залило: " + y[1]);
            h.assertTrue(y[0] - now > 0.1, "від води не осіла: " + (y[0] - now));
            h.assertTrue(Double.isFinite(b.body.mass), "NaN");
            h.succeed();
        });
    }

    // 6. Видовбана велика ялина лежить косо: одна порожнина на всі колоди, налити й перерахувати — швидко; не спить через воду без кінця
    @GameTest(template = "arena", batch = "pond_giant", timeoutTicks = 400)
    public static void giantTrough(GameTestHelper h) {
        TestWorld.calm(h);
        WoodBodyEntity e = HungryCowHollowTests.trunk(h, Direction.Axis.X, 7, 0, false, Direction.UP, Vec3.atLowerCornerOf(h.absolutePos(new BlockPos(3, 3, 6))));
        e.body.q.rotateX(0.05).rotateZ(0.06);
        e.body.updateWorld();
        long t0 = System.nanoTime();
        Ponds.add(e, new Vessel.Liquid(Vessel.WATER, 20000));
        long t1 = System.nanoTime();
        float full = litres(e.body);
        for (int i = 0; i < 20; i++) { e.body.q.rotateZ(0.004); e.body.updateWorld(); Ponds.settle(e.body); }
        long t2 = System.nanoTime();
        h.assertTrue(Ponds.tanks(e.body).size() == 1 && full > 5000, "порожнин " + Ponds.tanks(e.body).size() + ", " + full + " л");
        h.runAfterDelay(380, () -> {
            LOG.info("[тест] giantTrough: {} л; налити {} мс, перерахувати {} мс; потім {} л, спить {}, {} т", full, (t1 - t0) / 1000000, (t2 - t1) / 20000000.0, litres(e.body), e.body.asleep, e.body.mass);
            boolean ok = e.body.asleep || e.isRemoved();
            e.discard();
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(ok, "не заспокоїлась");
            h.succeed();
        });
    }
}
