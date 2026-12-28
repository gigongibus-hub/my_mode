package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.carry.Carrying;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.Physics;
import com.gigongibus.hungrycows.phys.Trunk;
import com.gigongibus.hungrycows.phys.Turning;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.gigongibus.hungrycows.weight.Moist;
import com.gigongibus.hungrycows.weight.WetLogs;
import com.gigongibus.hungrycows.weight.WoodClock;
import com.gigongibus.hungrycows.weight.WoodWeight;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.UUID;

/** Справжня вага дерева (Fij, 28.12): кілограми, сушіння, межа сили, тисне й ламає */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowWeightTests {
    private static final Logger LOG = LogUtils.getLogger();

    private static FakePlayer player(GameTestHelper h, String name) {
        FakePlayer p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        p.getInventory().clearContent();
        p.getAbilities().instabuild = false;
        return p;
    }

    private static void look(FakePlayer p, Vector3d at) {
        p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, new Vec3(at.x, at.y, at.z));
    }

    private static WoodBodyEntity log(GameTestHelper h, BlockState s, int x, int y, int z, int len, float wet) {
        WoodBodyEntity e = Physics.spawnLog(h.getLevel(), h.absolutePos(new BlockPos(x, y, z)), 0, len);
        for (int i = 0; i < len; i++) e.body.parts.set(i, Part.log(s.setValue(RotatedPillarBlock.AXIS, Direction.Axis.X), new Vector3d(i, 0, 0), Moist.of(wet)));
        e.body.recompute();
        return e;
    }

    // 1. Кілограми; сохне 3 доби під дахом, на сонці швидше; у дощ мокне; у стосі волога порівну; запис переживає збереження
    @GameTest(template = "arena", batch = "trunk_weight_dry", timeoutTicks = 60)
    public static void kilogramsAndDrying(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        BlockPos roof = new BlockPos(3, 2, 3), open = new BlockPos(9, 2, 9);
        for (int x = 1; x <= 5; x++) for (int z = 1; z <= 5; z++) h.setBlock(new BlockPos(x, 5, z), Blocks.STONE);
        h.setBlock(roof, Blocks.OAK_LOG);
        h.setBlock(open, Blocks.SPRUCE_LOG);
        WetLogs.put(lvl, h.absolutePos(roof), Moist.fresh());
        WetLogs.put(lvl, h.absolutePos(open), Moist.fresh());
        WoodPiece half = new WoodPiece(0, 0, 0, 8, 16, 16, Direction.Axis.Y);
        half.wood = WoodPiece.OAK;
        half.moist = Moist.fresh();
        double fresh = WoodWeight.kg(half);
        WoodClock.skip(lvl, 24000);                                    // доба ясної днини
        float r1 = WetLogs.get(lvl, h.absolutePos(roof)).wet(), o1 = WetLogs.get(lvl, h.absolutePos(open)).wet();
        WoodClock.skip(lvl, 48000);
        float r3 = WetLogs.get(lvl, h.absolutePos(roof)).wet();
        half.moist = WoodPiece.load(half.save()).moist.now(Moist.Place.ROOF);
        double dry = WoodWeight.kg(half);
        ItemStack a = WoodPieceItem.of(half);
        half.moist = Moist.fresh();
        ItemStack b = WoodPieceItem.of(half);
        int moved = WoodPieceItem.merge(a, b, 1, 64);
        float mixed = WoodPieceItem.piece(a).moist.wet();
        lvl.setWeatherParameters(0, 6000, true, false);
        lvl.setRainLevel(1);
        Moist m = Moist.of(0);
        WoodClock.skip(lvl, 12000);
        float rain = m.now(Moist.Place.OPEN).wet(), inside = m.now(Moist.Place.ROOF).wet(), water = m.now(Moist.Place.WATER).wet();
        lvl.setWeatherParameters(6000, 0, false, false);
        lvl.setRainLevel(0);
        for (int x = 1; x <= 5; x++) for (int z = 1; z <= 5; z++) h.setBlock(new BlockPos(x, 5, z), Blocks.AIR);
        h.setBlock(roof, Blocks.AIR);
        h.setBlock(open, Blocks.AIR);
        LOG.info("[тест] вага: половинка дуба {} → {} кг; за добу під дахом {}, на сонці {}; за 3 доби {}; стос {} шт. {}; пів доби дощу {} / під дахом {} / у воді {}",
                fresh, dry, r1, o1, r3, a.getCount(), mixed, rain, inside, water);
        h.assertTrue(Math.abs(fresh - 500) < 1 && Math.abs(dry - 335) < 3, "кілограми: " + fresh + " → " + dry);
        h.assertTrue(Math.abs(r1 - 0.667) < 0.02 && Math.abs(o1 - 0.333) < 0.02 && r3 < 0.01, "сохне: " + r1 + ", " + o1 + ", " + r3);
        h.assertTrue(moved == 1 && a.getCount() == 2 && Math.abs(mixed - 0.5) < 0.02, "у стосі порівну: " + mixed);
        h.assertTrue(Math.abs(rain - 0.5) < 0.02 && inside == 0 && water > 0.98, "мокне: " + rain + ", " + inside + ", " + water);
        h.succeed();
    }

    // Fij (28.12): «все одно не можу брати колоди»: відрубав від поваленого стовбура 14…22 пікселі — усе, що завбільшки з колоду, береться
    @GameTest(template = "arena", batch = "trunk_weight_take", timeoutTicks = 200)
    public static void cutLogsToHands(GameTestHelper h) {
        TestWorld.calm(h);
        HungryCowFellTests.clear(h);
        var lvl = h.getLevel();
        FakePlayer p = player(h, "take_cut");
        int[] cuts = { 14, 16, 17, 18, 20, 22 };
        StringBuilder out = new StringBuilder(), bad = new StringBuilder();
        for (int k = 0; k < cuts.length; k++) {
            int cut = cuts[k];
            h.runAfterDelay(1 + k * 30, () -> {
                BlockPos abs = h.absolutePos(new BlockPos(5, 2, 7));
                WoodBodyEntity log = Physics.spawnLog(lvl, abs, 0, 3);
                p.setPos(abs.getX() + 1, abs.getY(), abs.getZ() - 1.1);
                h.runAfterDelay(8, () -> {
                    p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_AXE));
                    for (int i = 0; i < 4; i++) {
                        if (log.isRemoved()) break;
                        com.gigongibus.hungrycows.phys.BodyChop.chop(lvl, p, log, (cut - 1) / 16, Direction.Axis.X, cut - (cut - 1) / 16 * 16, 1F);
                    }
                });
                h.runAfterDelay(20, () -> {
                    WoodBodyEntity e = null;
                    for (var x : lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(abs).inflate(6, 2, 4))) if (e == null || x.body.comWorld(new Vector3d()).x < e.body.comWorld(new Vector3d()).x) e = x;
                    Vector3d c = e.body.comWorld(new Vector3d());
                    p.setPos(c.x, abs.getY(), c.z - 1.6);
                    p.setShiftKeyDown(true);
                    look(p, c);
                    double wood = 0;
                    for (var x : lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(abs).inflate(8, 3, 6))) for (var q : x.body.parts) if (!q.gone) wood += q.vol;
                    long n = e.body.parts.stream().filter(q -> !q.gone && !q.leaf).count();
                    boolean took = Carrying.take(p, e) && Carrying.busy(p);
                    out.append(cut).append(" пікс.: частин ").append(n).append(", у руках ").append(took).append(took ? " " + Math.round(WoodWeight.kg(Carrying.held(p))) + " кг" : "").append("; ");
                    if (!took) bad.append(cut).append(' ');
                    p.setShiftKeyDown(false);
                    double left = took ? Carrying.fraction(Carrying.held(p)) : 0;
                    for (var x : lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(abs).inflate(8, 3, 6))) if (!x.isRemoved()) for (var q : x.body.parts) if (!q.gone) left += q.vol;
                    if (took && Math.abs(left - wood) > 0.01) bad.append(cut).append("(дерева ").append(wood).append(" → ").append(left).append(") ");
                    if (took) Carrying.drop(p);
                    Turning.release(p);
                    lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(abs).inflate(8, 3, 6)).forEach(WoodBodyEntity::discard);
                });
            });
        }
        h.runAfterDelay(190, () -> {
            LOG.info("[тест] cutLogsToHands: {}", out);
            p.setPos(0, -200, 0);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(bad.isEmpty(), "не взяв: " + bad + "| " + out);
            h.succeed();
        });
    }

    // 2. Цілу свіжу колоду піднімає (Fij, 28.12); волочити її по землі теж можна, відпустив — знову блок; суху піднімає теж
    @GameTest(template = "arena", batch = "trunk_weight_haul", timeoutTicks = 400)
    public static void freshLogDraggedDryLifted(GameTestHelper h) {
        TestWorld.calm(h);
        HungryCowFellTests.clear(h);
        var lvl = h.getLevel();
        BlockPos at = new BlockPos(9, 2, 7), abs = h.absolutePos(at);
        h.setBlock(at, Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X));
        WetLogs.put(lvl, abs, Moist.fresh());
        FakePlayer p = player(h, "haul");
        p.setPos(abs.getX() - 0.8, abs.getY(), abs.getZ() + 0.5);
        p.setShiftKeyDown(true);
        look(p, new Vector3d(abs.getX() + 0.5, abs.getY() + 0.5, abs.getZ() + 0.5));
        boolean fresh = Carrying.take(p, abs) && Carrying.busy(p);
        double full = WoodWeight.kg(Carrying.held(p)), laden = p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        Carrying.drop(p);
        HungryCowFellTests.clear(h, 0);
        h.assertTrue(fresh && Math.abs(full - WoodWeight.OAK_WET) < 2, "свіжу цілу не підняв: " + fresh + ", " + full + " кг, швидкість " + laden);
        h.setBlock(at, Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X));
        WetLogs.put(lvl, abs, Moist.fresh());
        WoodBodyEntity up = Turning.lift(p, abs);
        boolean took = up != null && Trunk.haul(p, up), hands = Carrying.busy(p);
        p.setShiftKeyDown(false);
        var l = lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(abs).inflate(1));
        h.assertTrue(took && !hands && l.size() == 1 && l.get(0).draggerId(null) == p.getId(), "свіжа колода: узяв " + took + ", у руках " + hands + ", тіл " + l.size());
        WoodBodyEntity e = l.get(0);
        double x0 = e.body.comWorld(new Vector3d()).x, slow = p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        float food = p.getFoodData().getExhaustionLevel();
        for (int j = 1; j <= 120; j++) h.runAfterDelay(j, () -> {
            Vector3d k = new Vector3d();
            if (!e.gripOf(p.getId(), k)) return;
            e.body.toWorld(k.x, k.y, k.z, k);
            if (Math.hypot(k.x - p.getX(), k.z - p.getZ()) - Trunk.near(e.body, dragLocal(e), p.position()) < Trunk.STRETCH) p.setPos(p.getX() - 0.05, p.getY(), p.getZ());
        });
        double[] moved = { 0 };
        h.runAfterDelay(121, () -> { moved[0] = x0 - e.body.comWorld(new Vector3d()).x; Turning.release(p); });
        h.runAfterDelay(200, () -> {
            BlockPos lies = null;
            for (int x = 0; x < 15; x++) for (int z = 0; z < 15; z++) if (h.getBlockState(new BlockPos(x, 2, z)).is(Blocks.OAK_LOG)) lies = new BlockPos(x, 2, z);
            float tired = p.getFoodData().getExhaustionLevel() - food;
            LOG.info("[тест] волочить: за 6 с {} бл., втома {}, швидкість гравця {}, стала блоком {}", moved[0], tired, slow, lies);
            h.assertTrue(moved[0] > 2 && moved[0] < 6 && tired > 0.05, "волочить: " + moved[0] + " бл., втома " + tired);
            h.assertTrue(lies != null, "не стала знову блоком");
            BlockPos w = h.absolutePos(lies);
            float wet = WetLogs.get(lvl, w).wet();
            WetLogs.put(lvl, w, Moist.of(0));
            p.setPos(w.getX() - 1.2, w.getY(), w.getZ() + 0.5);
            p.setShiftKeyDown(true);
            look(p, new Vector3d(w.getX() + 0.5, w.getY() + 0.5, w.getZ() + 0.5));
            boolean dry = Carrying.take(p, w) && Carrying.busy(p);
            double kg = WoodWeight.kg(Carrying.held(p));
            Carrying.drop(p);
            p.setPos(0, -200, 0);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(wet > 0.95 && dry && Math.abs(kg - WoodWeight.OAK_DRY) < 2, "суха: " + dry + ", " + kg + " кг, волога була " + wet);
            h.succeed();
        });
    }

    private static Vector3d dragLocal(WoodBodyEntity e) {
        Vector3d k = new Vector3d();
        e.draggerId(k);
        return k;
    }

    // 3. Дві колоди (2 т) один по землі не зрушить, удвох — зрушать; по льоду й один; 20 т по льоду один — ні
    @GameTest(template = "arena", batch = "trunk_weight_two", timeoutTicks = 200)
    public static void twoPlayersStronger(GameTestHelper h) {
        TestWorld.calm(h);
        HungryCowFellTests.clear(h);
        WoodBodyEntity e = log(h, Blocks.OAK_LOG.defaultBlockState(), 7, 2, 7, 2, 1);
        FakePlayer a = player(h, "two_a"), b = player(h, "two_b");
        double[] x = new double[3];
        h.runAfterDelay(30, () -> {
            Vector3d c = e.body.comWorld(new Vector3d());
            x[0] = c.x;
            a.setPos(c.x - 1.7, h.absolutePos(new BlockPos(0, 2, 0)).getY(), c.z - 0.25);
            b.setPos(c.x - 1.7, a.getY(), c.z + 0.25);
            for (FakePlayer p : new FakePlayer[]{ a, b }) { p.setShiftKeyDown(true); look(p, new Vector3d(c.x - 0.9, c.y, p.getZ())); }
            boolean alone = Trunk.haul(a, e);
            boolean turning = Turning.hold(a, e);                      // крутити по колу можна
            Turning.release(a);
            h.assertTrue(!alone && turning, "2 т сам: " + alone + ", крутити " + turning);
            double[] ground = { 0, 0, 1 }, ice = { 1, 0, 0 };
            h.assertTrue(Trunk.pace(ground, 2, 1) == 0 && Trunk.pace(ground, 2, 2) > 0.2 && Trunk.pace(ice, 2, 1) > 1 && Trunk.pace(ice, 20, 1) == 0 && Trunk.pace(ice, 20, 2) > 0,
                    "сила: " + Trunk.pace(ground, 2, 2) + ", " + Trunk.pace(ice, 2, 1) + ", " + Trunk.pace(ice, 20, 2));
            // на землі вдвох: перший береться за лід-правилом не може, тож тримає вже зрушене — друге тіло легше
            e.discard();
            WoodBodyEntity one = log(h, Blocks.OAK_LOG.defaultBlockState(), 7, 2, 7, 1, 1);
            Vector3d o = one.body.comWorld(new Vector3d());
            for (FakePlayer p : new FakePlayer[]{ a, b }) { p.setPos(o.x - 1.3, a.getY(), p.getZ()); look(p, new Vector3d(o.x - 0.4, o.y, p.getZ())); }
            boolean first = Trunk.haul(a, one), second = Trunk.haul(b, one);
            boolean both = one.gripOf(a.getId(), null) && one.gripOf(b.getId(), null);
            Turning.release(b);
            boolean left = one.gripOf(a.getId(), null) && !one.gripOf(b.getId(), null);
            Turning.release(a);
            one.discard();
            a.setPos(0, -200, 0);
            b.setPos(0, -200, 0);
            LOG.info("[тест] удвох: {} {} {} {}", first, second, both, left);
            h.assertTrue(first && second && both && left, "удвох: " + first + second + both + left);
            h.succeed();
        });
    }

    // 4. Лягла колода: скло тріщить і ламається, паркан і цілий камінь тримають; дошки над порожнечею тримають одну тонну, півблок — ні
    @GameTest(template = "arena", batch = "trunk_weight_press", timeoutTicks = 300)
    public static void heavyLogCracksWeakBlocks(GameTestHelper h) {
        TestWorld.calm(h);
        HungryCowFellTests.clear(h);
        BlockState[] under = { Blocks.GLASS.defaultBlockState(), Blocks.OAK_FENCE.defaultBlockState(), Blocks.OAK_PLANKS.defaultBlockState(),
                Blocks.OAK_SLAB.defaultBlockState(), Blocks.OAK_SLAB.defaultBlockState() };
        WoodBodyEntity[] e = new WoodBodyEntity[5];
        BlockPos[] at = new BlockPos[5];
        for (int i = 0; i < 5; i++) {
            at[i] = new BlockPos(3 + i % 3 * 4, 4, 4 + i / 3 * 6);
            h.setBlock(at[i], under[i]);
            if (i == 1) for (int d = -1; d <= 1; d++) { h.setBlock(at[i].east(d), under[i]); for (int y = 2; y < 4; y++) h.setBlock(at[i].east(d).atY(y), Blocks.STONE); }
            double top = i == 1 ? 1.5 : i >= 3 ? 0.5 : 1;
            e[i] = log(h, i == 4 ? Blocks.SPRUCE_LOG.defaultBlockState() : Blocks.OAK_LOG.defaultBlockState(), at[i].getX() - (i == 1 ? 1 : 0), 5, at[i].getZ(), i == 1 ? 3 : 1, i == 4 ? 0 : 1);
            e[i].body.pos.y = h.absolutePos(at[i]).getY() + top + 0.002;
            e[i].body.updateWorld();
        }
        boolean[] stood = new boolean[5];
        h.runAfterDelay(30, () -> { for (int i = 0; i < 5; i++) stood[i] = h.getBlockState(at[i]).is(under[i].getBlock()); });
        h.runAfterDelay(200, () -> {
            boolean[] left = new boolean[5];
            for (int i = 0; i < 5; i++) left[i] = h.getBlockState(at[i]).is(under[i].getBlock());
            LOG.info("[тест] тисне: за 1,5 с стоять {}, за 10 с {} (скло, паркан, дошки, півблок під свіжим дубом, півблок під сухою ялиною)", stood, left);
            for (WoodBodyEntity x : e) x.discard();
            for (BlockPos q : at) for (int y = 2; y < 6; y++) for (int d = -1; d <= 1; d++) h.setBlock(q.east(d).atY(y), Blocks.AIR);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(!left[0] && left[1] && left[2] && !left[3] && left[4], "лишились: " + java.util.Arrays.toString(left));
            h.succeed();
        });
    }

    // 5. Свіжий дуб ледь не тоне, суха ялина пливе високо
    @GameTest(template = "arena", batch = "trunk_weight_float", timeoutTicks = 500)
    public static void dryFloatsHigher(GameTestHelper h) {
        TestWorld.calm(h, false);
        for (int x = 2; x <= 12; x++) for (int z = 2; z <= 12; z++) for (int y = 0; y <= 1; y++) h.setBlock(new BlockPos(x, y, z), Blocks.WATER);
        WoodBodyEntity oak = log(h, Blocks.OAK_LOG.defaultBlockState(), 4, 3, 5, 3, 1), spruce = log(h, Blocks.SPRUCE_LOG.defaultBlockState(), 4, 3, 9, 3, 0);
        double surface = h.absolutePos(new BlockPos(0, 1, 0)).getY() + 8 / 9.0;
        h.runAfterDelay(400, () -> {
            double o = oak.body.aabb()[4] - surface, s = spruce.body.aabb()[4] - surface, wet = spruce.body.parts.get(0).moist().wet();
            LOG.info("[тест] пливуть: свіжий дуб {} над водою, суха ялина {} (намокла до {})", o, s, wet);
            oak.discard();
            spruce.discard();
            for (int x = 2; x <= 12; x++) for (int z = 2; z <= 12; z++) for (int y = 0; y <= 1; y++) h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
            h.assertTrue(o > 0 && o < 0.15 && s > 0.4 && wet > 0, "над водою: дуб " + o + ", ялина " + s);
            h.succeed();
        });
    }

    // 6. Важке впало — дернина збита, глибокий сніг примʼятий; поклав тихо — ні
    @GameTest(template = "arena", batch = "trunk_weight_dent", timeoutTicks = 100)
    public static void heavyFallLeavesDent(GameTestHelper h) {
        TestWorld.calm(h);
        HungryCowFellTests.clear(h);
        for (int x = 2; x <= 12; x++) for (int z = 2; z <= 12; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.GRASS_BLOCK);
        WoodBodyEntity fell = log(h, Blocks.OAK_LOG.defaultBlockState(), 3, 5, 4, 5, 1), laid = log(h, Blocks.OAK_LOG.defaultBlockState(), 3, 2, 10, 5, 1);
        h.runAfterDelay(60, () -> {
            int a = 0, b = 0;
            for (int x = 2; x <= 12; x++) for (int z = 2; z <= 12; z++) if (h.getBlockState(new BlockPos(x, 1, z)).is(Blocks.DIRT)) { if (z < 7) a++; else b++; }
            LOG.info("[тест] слід: упала — {} дернин, лягла тихо — {}", a, b);
            fell.discard();
            laid.discard();
            for (int x = 2; x <= 12; x++) for (int z = 2; z <= 12; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            h.assertTrue(a >= 1 && a <= 6 && b == 0, "слід: " + a + " / " + b);
            h.succeed();
        });
    }
}
