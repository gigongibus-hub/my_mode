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
        lvl.setDayTime(6000);                                          // довгі тести перед цим могли дотягти до ночі — тоді сонця немає
        lvl.updateSkyBrightness();                                     // «день» гра рахує раз на тік — інакше ще пам'ятає ніч від попереднього тесту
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

    // Fij (28.12): у руки — до 20 пікселів завдовжки, цілою, і чим довша, тим важча; 22 — уже ні. Випала — та сама довжина
    @GameTest(template = "arena", batch = "trunk_weight_take", timeoutTicks = 200)
    public static void cutLogsToHands(GameTestHelper h) {
        TestWorld.calm(h);
        HungryCowFellTests.clear(h);
        var lvl = h.getLevel();
        FakePlayer p = player(h, "take_cut");
        int[] cuts = { 14, 16, 17, 18, 20, 22 };
        double[] last = { 0 };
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
                    if (took != cut <= 20) bad.append(cut).append(' ');
                    double kg = took ? WoodWeight.kg(Carrying.held(p)) : 1e9;
                    if (kg <= last[0]) bad.append(cut).append("(не важча) ");
                    last[0] = kg;
                    p.setShiftKeyDown(false);
                    double left = took ? Carrying.fraction(Carrying.held(p)) : 0;
                    for (var x : lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(abs).inflate(8, 3, 6))) if (!x.isRemoved()) for (var q : x.body.parts) if (!q.gone) left += q.vol;
                    if (took && Math.abs(left - wood) > 0.01) bad.append(cut).append("(дерева ").append(wood).append(" → ").append(left).append(") ");
                    if (took) {
                        Carrying.drop(p);
                        double vol = 0;
                        for (var x : lvl.getEntitiesOfClass(WoodBodyEntity.class, p.getBoundingBox().inflate(3))) if (!x.isRemoved() && x != log && x.tickCount == 0) for (var q : x.body.parts) vol += q.vol;
                        if (Math.abs(vol - cut / 16.0) > 0.01) bad.append(cut).append("(випало ").append(vol).append(") ");
                    }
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

    /** Колода 20 пікселів у руках гравця */
    private static void give20(GameTestHelper h, FakePlayer p, BlockPos abs) {
        WoodBodyEntity log = Physics.spawnLog(h.getLevel(), abs, 0, 2);
        p.setPos(abs.getX() + 1, abs.getY(), abs.getZ() - 1.1);
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_AXE));
        for (int i = 0; i < 4 && !log.isRemoved(); i++) com.gigongibus.hungrycows.phys.BodyChop.chop(h.getLevel(), p, log, 1, Direction.Axis.X, 4, 1F);
        WoodBodyEntity big = null;
        for (var x : h.getLevel().getEntitiesOfClass(WoodBodyEntity.class, new AABB(abs).inflate(5))) if (!x.isRemoved() && (big == null || x.body.mass > big.body.mass)) big = x;
        p.setShiftKeyDown(true);
        look(p, big.body.comWorld(new Vector3d()));
        h.assertTrue(Carrying.take(p, big) && Carrying.busy(p), "20 пікс. не взяв");
        p.setShiftKeyDown(false);
    }

    // Fij (28.12): упав у воду — колода випала з рук; а в мілкій воді на дні — ні; покладена довга колода лишається цілою
    @GameTest(template = "arena", batch = "trunk_weight_water", timeoutTicks = 200)
    public static void waterTakesLog(GameTestHelper h) {
        TestWorld.calm(h, false);
        HungryCowFellTests.clear(h);
        var lvl = h.getLevel();
        FakePlayer p = player(h, "water20");
        BlockPos at = h.absolutePos(new BlockPos(5, 2, 7));
        give20(h, p, at);
        lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(at).inflate(8)).forEach(WoodBodyEntity::discard);
        // покласти на підлогу
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        BlockPos floor = h.absolutePos(new BlockPos(5, 1, 9));
        boolean put = Carrying.place(p, new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false));
        h.runAfterDelay(60, () -> {
            var l = lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(at).inflate(8));
            double vol = l.stream().flatMap(x -> x.body.parts.stream()).mapToDouble(x -> x.vol).sum();
            boolean flat = l.size() == 1 && l.get(0).body.aabb()[4] - l.get(0).body.aabb()[1] < 1.05;
            boolean again = false;
            if (l.size() == 1) {
                Vector3d c = l.get(0).body.comWorld(new Vector3d());
                p.setPos(c.x, at.getY(), c.z - 1.8);
                p.setShiftKeyDown(true);
                look(p, c);
                again = Carrying.take(p, l.get(0)) && Carrying.busy(p);
                p.setShiftKeyDown(false);
            }
            // мілко й на дні → несе далі; глибоко → випало
            for (int y = 2; y <= 3; y++) h.setBlock(new BlockPos(11, y, 11), Blocks.WATER);
            BlockPos w = h.absolutePos(new BlockPos(11, 2, 11));
            p.setPos(w.getX() + 0.5, w.getY(), w.getZ() + 0.5);
            p.updateFluidHeightAndDoFluidPushing(net.minecraft.tags.FluidTags.WATER, 0.014);
            Carrying.onPlayerTick(new net.minecraftforge.event.TickEvent.PlayerTickEvent(net.minecraftforge.event.TickEvent.Phase.END, p));
            boolean lost = !Carrying.busy(p);
            for (int y = 2; y <= 3; y++) h.setBlock(new BlockPos(11, y, 11), Blocks.AIR);
            p.setPos(0, -200, 0);
            HungryCowFellTests.clear(h);
            LOG.info("[тест] waterTakesLog: поклав {}, лежить {} шт. {} бл. рівно {}, узяв знову {}, у воді випала {}", put, l.size(), vol, flat, again, lost);
            h.assertTrue(put && l.size() == 1 && Math.abs(vol - 1.25) < 0.01 && flat && again && lost, "поклав " + put + ", тіл " + l.size() + ", " + vol + ", рівно " + flat + ", знову " + again + ", випала " + lost);
            h.succeed();
        });
    }

    // Fij (28.12): сніг лягає й на косий стовбур — на верхній бік кожної колоди; зрушили — осипався
    @GameTest(template = "arena", batch = "trunk_snow_tilt", timeoutTicks = 300)
    public static void snowOnCrookedTrunk(GameTestHelper h) {
        TestWorld.calm(h);
        HungryCowFellTests.clear(h);
        var lvl = h.getLevel();
        BlockPos a = h.absolutePos(new BlockPos(0, 0, 0)), b = h.absolutePos(new BlockPos(14, 8, 14));
        String box = " " + Math.min(a.getX(), b.getX()) + " " + a.getY() + " " + Math.min(a.getZ(), b.getZ()) + " " + Math.max(a.getX(), b.getX()) + " " + b.getY() + " " + Math.max(a.getZ(), b.getZ());
        var src = lvl.getServer().createCommandSourceStack().withLevel(lvl).withSuppressedOutput();
        WoodBodyEntity e = Physics.spawnLog(lvl, h.absolutePos(new BlockPos(5, 2, 5)), 30, 4);
        h.runAfterDelay(100, () -> {
            boolean asleep = e.body.asleep;
            com.gigongibus.hungrycows.phys.SnowOnWood.step(lvl, e, 1);
            int warm = snowy(e);
            lvl.getServer().getCommands().performPrefixedCommand(src, "fillbiome" + box + " minecraft:snowy_plains");
            com.gigongibus.hungrycows.phys.SnowOnWood.step(lvl, e, 1);
            int cold = snowy(e);
            boolean top = e.body.parts.stream().allMatch(x -> faces(x) == 1);
            boolean up1 = e.body.parts.stream().allMatch(x -> { for (Direction d : Direction.values()) if (x.snowOn(d) && e.body.rot.transform(new Vector3d(d.getStepX(), d.getStepY(), d.getStepZ())).y < 0.8) return false; return true; });
            var tag = new net.minecraft.nbt.CompoundTag();
            e.saveWithoutId(tag);
            int saved = 0;
            for (var t : tag.getList("Parts", 10)) if (((net.minecraft.nbt.CompoundTag) t).getByte("Snowy") != 0) saved++;
            e.body.asleep = false;
            e.body.v.set(3, 0, 0);
            com.gigongibus.hungrycows.phys.SnowOnWood.step(lvl, e, 0);
            int after = snowy(e);
            lvl.getServer().getCommands().performPrefixedCommand(src, "fillbiome" + box + " minecraft:plains");
            // рівна колода: сніг переходить на блок і назад на тіло
            WoodBodyEntity flat = Physics.spawnLog(lvl, h.absolutePos(new BlockPos(10, 2, 11)), 0, 1);
            flat.body.parts.get(0).snow = 1 << 1;
            flat.toBlocks();
            BlockPos at = BlockPos.betweenClosedStream(new AABB(h.absolutePos(new BlockPos(10, 2, 11))).inflate(1)).map(BlockPos::immutable)
                    .filter(x -> lvl.getBlockState(x).is(Blocks.OAK_LOG)).findFirst().orElse(BlockPos.ZERO);
            boolean layer = lvl.getBlockState(at.above()).is(Blocks.SNOW);
            WoodBodyEntity up = com.gigongibus.hungrycows.phys.Physics.wake(lvl, at, net.minecraft.world.phys.Vec3.ZERO, net.minecraft.world.phys.Vec3.atCenterOf(at));
            boolean back = up != null && snowy(up) == 1 && lvl.getBlockState(at.above()).isAir();
            h.assertTrue(layer && back, "сніг на блок " + layer + ", назад на тіло " + back);
            LOG.info("[тест] snowOnCrookedTrunk: спить {}, тепло {}, холодно {} (угорі {}), збережено {}, зрушили {}", asleep, warm, cold, top, saved, after);
            HungryCowFellTests.clear(h);
            h.assertTrue(asleep && warm == 0 && cold == 4 && top && up1 && saved == 4 && after == 0, "спить " + asleep + ", тепло " + warm + ", холодно " + cold + " угорі " + top + ", збережено " + saved + ", зрушили " + after);
            h.succeed();
        });
    }

    private static int snowy(WoodBodyEntity e) { return (int) e.body.parts.stream().filter(x -> x.snow != 0).count(); }

    private static int faces(com.gigongibus.hungrycows.phys.Part p) { return Integer.bitCount(p.snow & 63); }

    // Fij (28.12): колода лежить ребром угору — сніг на обох верхніх боках; і на пеньку теж, від удару осипається
    @GameTest(template = "arena", batch = "trunk_snow_sides", timeoutTicks = 200)
    public static void snowOnBothSidesAndStump(GameTestHelper h) {
        TestWorld.calm(h);
        HungryCowFellTests.clear(h);
        var lvl = h.getLevel();
        BlockPos a = h.absolutePos(new BlockPos(0, 0, 0)), b = h.absolutePos(new BlockPos(14, 8, 14));
        String box = " " + Math.min(a.getX(), b.getX()) + " " + a.getY() + " " + Math.min(a.getZ(), b.getZ()) + " " + Math.max(a.getX(), b.getX()) + " " + b.getY() + " " + Math.max(a.getZ(), b.getZ());
        var src = lvl.getServer().createCommandSourceStack().withLevel(lvl).withSuppressedOutput();
        WoodBodyEntity e = log(h, Blocks.SPRUCE_LOG.defaultBlockState().setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS, Direction.Axis.X), 4, 3, 5, 4, 1);
        e.body.q.identity().rotateX(Math.PI / 4);
        e.body.updateWorld();
        e.body.asleep = true;
        BlockPos s = h.absolutePos(new BlockPos(10, 2, 11));
        lvl.setBlock(s, com.gigongibus.hungrycows.fell.Felling.FELLING_CUT.get().defaultBlockState(), 3);
        var be = (com.gigongibus.hungrycows.fell.FellingCutBlockEntity) lvl.getBlockEntity(s);
        be.start(Direction.WEST, 8, "oak", 1, Direction.Axis.Y, false);
        be.deepen(12);
        be.fell();
        com.gigongibus.hungrycows.phys.SnowOnWood.stump(lvl, s, be, 1);
        boolean warm = be.snow();
        lvl.getServer().getCommands().performPrefixedCommand(src, "fillbiome" + box + " minecraft:snowy_plains");
        e.body.asleep = true;
        com.gigongibus.hungrycows.phys.SnowOnWood.step(lvl, e, 1);
        com.gigongibus.hungrycows.phys.SnowOnWood.stump(lvl, s, be, 1);
        String got = e.body.parts.stream().map(x -> "" + faces(x)).toList().toString();
        boolean two = e.body.parts.stream().allMatch(x -> faces(x) == 2), cold = be.snow(), saved = be.saveWithoutMetadata().getBoolean("Snow");
        be.strike(1, 8, 1, 0, 1, 1, false, lvl.random);
        boolean hit = be.snow();
        lvl.getServer().getCommands().performPrefixedCommand(src, "fillbiome" + box + " minecraft:plains");
        LOG.info("[тест] snowOnBothSidesAndStump: боків {}, пень: тепло {}, холодно {}, ударили {}", got, warm, cold, hit);
        HungryCowFellTests.clear(h);
        h.assertTrue(two && !warm && cold && saved && !hit, "боків " + got + ", пень: тепло " + warm + ", холодно " + cold + ", збережено " + saved + ", ударили " + hit);
        h.succeed();
    }

    /** Точка (пікс.) не лежить на жодній намальованій грані снігу */
    private static boolean faceless(java.util.List<com.gigongibus.hungrycows.client.SnowShape.Face> mesh, Vec3 at) {
        double[] q = { at.x, at.y, at.z };
        for (var f : mesh) {
            int n = f.d().getAxis().ordinal();
            boolean on = true;
            for (int i = 0; i < 3 && on; i++) if (i != n) on = q[i] > f.lo()[i] - 0.1 && q[i] < f.hi()[i] + 0.1;
            if (on && Math.abs(q[n] - (f.d().getAxisDirection().getStep() > 0 ? f.hi()[n] : f.lo()[n])) < 0.15) return false;
        }
        return true;
    }

    // Fij (28.12): сніг лягає й на купки шматків; ЛКМ по снігу — спершу зникає сніг, лопатою — сніжка; дерево не чіпає
    @GameTest(template = "arena", batch = "trunk_snow_sweep", timeoutTicks = 200)
    public static void sweepSnow(GameTestHelper h) {
        TestWorld.calm(h);
        HungryCowFellTests.clear(h);
        var lvl = h.getLevel();
        BlockPos a = h.absolutePos(new BlockPos(0, 0, 0)), b = h.absolutePos(new BlockPos(14, 8, 14));
        String box = " " + Math.min(a.getX(), b.getX()) + " " + a.getY() + " " + Math.min(a.getZ(), b.getZ()) + " " + Math.max(a.getX(), b.getX()) + " " + b.getY() + " " + Math.max(a.getZ(), b.getZ());
        var src = lvl.getServer().createCommandSourceStack().withLevel(lvl).withSuppressedOutput();
        FakePlayer p = player(h, "sweep");
        // купа: дві половинки поруч, на лівій — ще одна
        BlockPos s = h.absolutePos(new BlockPos(4, 2, 4));
        lvl.setBlock(s, com.gigongibus.hungrycows.chop.Chopping.WOOD_PILE.get().defaultBlockState(), 3);
        var pile = (com.gigongibus.hungrycows.chop.WoodPileBlockEntity) lvl.getBlockEntity(s);
        var whole = com.gigongibus.hungrycows.chop.WoodPiece.whole(Direction.Axis.X, true, false, "spruce");
        var half = whole.split(Direction.Axis.Y, 8, 0)[0].split(Direction.Axis.Z, 8, 0);
        var up = half[0].copy();
        up.y = 8;
        pile.setPieces(new java.util.ArrayList<>(java.util.List.of(half[0], half[1], up)));
        lvl.getServer().getCommands().performPrefixedCommand(src, "fillbiome" + box + " minecraft:snowy_plains");
        com.gigongibus.hungrycows.phys.SnowOnWood.pile(lvl, s, pile, 1);
        String lies = pile.pieces().get(0).snow + " " + pile.pieces().get(1).snow + " " + pile.pieces().get(2).snow;
        int faces = com.gigongibus.hungrycows.client.SnowShape.pile(pile.pieces()).size();
        int saved = pile.saveWithoutMetadata().getIntArray("Snowy").length;
        boolean item = com.gigongibus.hungrycows.chop.WoodPieceItem.of(pile.pieces().get(1)).getTag().toString().contains("now");
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_SHOVEL));
        p.setPos(s.getX() + 0.5, s.getY() + 1, s.getZ() + 2);
        look(p, new Vector3d(s.getX() + 0.5, s.getY() + 1, s.getZ() + 0.25));
        var ev = new net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock(p, s, Direction.UP, net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock.Action.START);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(ev);
        boolean swept = ev.isCanceled() && !pile.snow() && pile.pieces().size() == 3;
        // пеньки: дивиться на сніг під різними кутами й у різні місця — прибирається щоразу; на кору нижче — ні
        int cleaned = 0, bark = 0, tries = 0;
        var rnd = net.minecraft.util.RandomSource.create(3);
        BlockPos st = h.absolutePos(new BlockPos(11, 2, 11));
        for (int n = 0; n < 40; n++) {
            lvl.setBlock(st, com.gigongibus.hungrycows.fell.Felling.FELLING_CUT.get().defaultBlockState(), 3);
            var be = (com.gigongibus.hungrycows.fell.FellingCutBlockEntity) lvl.getBlockEntity(st);
            be.start(Direction.WEST, 6 + rnd.nextInt(6), "oak", 1, Direction.Axis.Y, false);
            for (int k = 0; k < 25; k++) { double r = rnd.nextDouble() * 6.3; be.strike(8 - 8 * Math.cos(r), 8 - 8 * Math.sin(r), Math.cos(r), Math.sin(r), 1, 1, false, rnd); }
            be.fell();
            be.snow(true);
            var mesh = be.snowMesh();
            double high = be.snowShape().max(Direction.Axis.Y);
            for (int k = 0; k < 2; k++) {
                be.snow(true);
                double r = rnd.nextDouble() * 6.3, far = 1 + rnd.nextDouble() * 1.5;
                p.setPos(st.getX() + 0.5 + Math.cos(r) * far, st.getY(), st.getZ() + 0.5 + Math.sin(r) * far);
                look(p, k == 0 ? new Vector3d(st.getX() + 0.3 + rnd.nextDouble() * 0.4, st.getY() + high - 0.01, st.getZ() + 0.3 + rnd.nextDouble() * 0.4) : new Vector3d(st.getX() + 0.5, st.getY() + 0.02, st.getZ() + 0.5));
                if (!(p.pick(p.getBlockReach(), 1, false) instanceof net.minecraft.world.phys.BlockHitResult hit) || !hit.getBlockPos().equals(st)) continue;
                var px = hit.getLocation().subtract(st.getX(), st.getY(), st.getZ()).scale(16);
                if (k == 1 && !(faceless(mesh, px) && faceless(mesh, px.add(0, 0.7, 0)))) continue;        // сніг звисає аж сюди
                var click = new net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock(p, st, hit.getDirection(), net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock.Action.START);
                com.gigongibus.hungrycows.phys.SnowOnWood.forgetClick(p);
                com.gigongibus.hungrycows.phys.SnowOnWood.onLeftClick(click);
                if (k == 0) {
                    if (faceless(mesh, px)) continue;                      // тут у шапці дірка — видно дерево
                }
                if (k == 0) { tries++; if (!be.snow()) cleaned++; } else if (!be.snow()) bark++;
            }
        }
        lvl.setBlock(st, Blocks.AIR.defaultBlockState(), 3);
        lvl.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(st).inflate(1.5)).forEach(net.minecraft.world.entity.Entity::discard);
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_SHOVEL));
        java.util.function.IntSupplier balls = () -> lvl.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(a, b), i -> i.getItem().is(net.minecraft.world.item.Items.SNOWBALL)).size();
        int first = balls.getAsInt();
        // повалена колода ребром угору: рукою — без сніжки, лише той бік, на який дивиться; удруге — інший, лопатою; колода не зрушила
        WoodBodyEntity e = log(h, Blocks.SPRUCE_LOG.defaultBlockState(), 6, 3, 9, 3, 1);
        e.body.q.identity().rotateX(Math.PI / 4);
        e.body.updateWorld();
        e.body.asleep = true;
        com.gigongibus.hungrycows.phys.SnowOnWood.step(lvl, e, 1);
        int was = e.body.parts.stream().mapToInt(x -> faces(x)).sum();
        Vector3d c = e.body.toWorld(1, 0, 0, new Vector3d()), pos0 = new Vector3d(e.body.pos);
        int[] left = new int[3];
        for (int k = 0; k < 2; k++) {
            int side = k == 0 ? 1 : -1;
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, k == 0 ? net.minecraft.world.item.ItemStack.EMPTY : new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_SHOVEL));
            p.setPos(c.x, c.y - 0.5, c.z + 1.8 * side);
            look(p, new Vector3d(c.x, c.y + 0.35, c.z + 0.35 * side));
            Trunk.hit(p, e);
            left[k] = e.body.parts.stream().mapToInt(x -> faces(x)).sum();
        }
        int second = balls.getAsInt();
        boolean still = e.body.pos.distance(pos0) < 1e-6 && e.body.asleep;
        int wear = p.getMainHandItem().getDamageValue();
        lvl.getServer().getCommands().performPrefixedCommand(src, "fillbiome" + box + " minecraft:plains");
        lvl.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(a, b)).forEach(net.minecraft.world.entity.Entity::discard);
        HungryCowFellTests.clear(h);
        String got = "пеньки: сніг " + cleaned + " з " + tries + ", від кори " + bark + "; купа " + lies + ", граней " + faces + ", збережено " + saved + ", прибрано " + swept + ", сніжок " + first + "; колода: боків " + was + " → " + left[0] + " → " + left[1] + ", сніжок " + second + ", на місці " + still + ", знос " + wear;
        LOG.info("[тест] sweepSnow: {}", got);
        h.assertTrue(tries >= 25 && cleaned == tries && bark == 0 && lies.equals("false true true") && faces == 10 && saved == 2 && !item && swept && first == 1 && was == 6 && left[0] == 5 && left[1] == 4 && second == 2 && still && wear == 1, got);
        h.succeed();
    }

    // Fij (28.12): «на зрубі сніг заходить не туди» — на зрубаних колодах, хоч як повернутих, шар лежить рівно на дереві й не виходить за нього
    @GameTest(template = "arena", batch = "trunk_snow_shape", timeoutTicks = 100)
    public static void snowFollowsCut(GameTestHelper h) {
        var rnd = net.minecraft.util.RandomSource.create(5);
        int faces = 0, bad = 0, most = 0;
        for (int n = 0; n < 60; n++) {
            var be = new com.gigongibus.hungrycows.fell.FellingCutBlockEntity(BlockPos.ZERO, com.gigongibus.hungrycows.fell.Felling.FELLING_CUT.get().defaultBlockState());
            be.start(Direction.WEST, 4 + rnd.nextInt(8), "oak", 1, Direction.Axis.Y, false);
            for (int k = 0; k < 25; k++) { double r = rnd.nextDouble() * 6.3; be.strike(8 - 8 * Math.cos(r), 8 - 8 * Math.sin(r), Math.cos(r), Math.sin(r), 1, 1, false, rnd); }
            var w = be.part(rnd.nextBoolean());
            if (w.carve == null) continue;
            var secs = new java.util.ArrayList<com.gigongibus.hungrycows.client.CarvedLog.Sec>();
            for (var c = w.carve; c != null; c = c.other) secs.add(new com.gigongibus.hungrycows.client.CarvedLog.Sec(c.lo, c.hi, c.at));
            var quads = com.gigongibus.hungrycows.client.CarvedLog.build(secs, w.carve.box).stream().map(q -> q.v()).toList();
            Direction up = Direction.values()[rnd.nextInt(6)];
            int[] lo = { w.x, w.y, w.z }, hi = { w.x + w.sx, w.y + w.sy, w.z + w.sz };
            int g = up.getAxis().ordinal(), sg = up.getAxisDirection().getStep();
            var tops = new java.util.HashSet<Float>();
            for (var f : com.gigongibus.hungrycows.client.SnowShape.rough(quads, lo, hi, up, java.util.List.of(), up.getAxis() == w.grain)) {
                if (f.d() != up) continue;
                faces++;
                float top = sg > 0 ? f.hi()[g] : -f.lo()[g];
                double[] c = { (f.lo()[0] + f.hi()[0]) / 2 + 0.01, (f.lo()[1] + f.hi()[1]) / 2 + 0.013, (f.lo()[2] + f.hi()[2]) / 2 + 0.017 };
                double wood = -99;                                     // промінь згори: найвище дерево під серединою плитки снігу
                int u = g == 0 ? 1 : 0, v = g == 2 ? 1 : 2;
                for (float[][] q : quads) for (int t = 0; t < 2; t++) {
                    float[] p0 = q[0], p1 = q[1 + t], p2 = q[2 + t];
                    double det = (p1[u] - p0[u]) * (p2[v] - p0[v]) - (p2[u] - p0[u]) * (p1[v] - p0[v]);
                    if (Math.abs(det) < 1e-6) continue;
                    double x = c[u] - p0[u], y = c[v] - p0[v], k = (x * (p2[v] - p0[v]) - (p2[u] - p0[u]) * y) / det, m = ((p1[u] - p0[u]) * y - x * (p1[v] - p0[v])) / det;
                    if (k >= 0 && m >= 0 && k + m <= 1) wood = Math.max(wood, sg * (p0[g] + (p1[g] - p0[g]) * k + (p2[g] - p0[g]) * m));
                }
                if (wood > -99 && (top - wood < -4 || top - wood > 13)) bad++;     // під серединою плитки: тріска стирчить або глибока яма
                tops.add(top);
            }
            most = Math.max(most, tops.size());
        }
        LOG.info("[тест] snowFollowsCut: плиток {}, не на дереві {}, найбільше рівнів {}", faces, bad, most);
        h.assertTrue(faces > 100 && bad <= faces / 20 && most == 1, "плиток " + faces + ", не на дереві " + bad + ", рівнів " + most);
        h.succeed();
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
            boolean turning = Turning.hold(a, e);                      // і крутити — теж ні (Fij, 28.12)
            Turning.release(a);
            h.assertTrue(!alone && !turning, "2 т сам: " + alone + ", крутити " + turning);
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
