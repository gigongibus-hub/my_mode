package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.Wind;
import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.phys.Physics;
import com.gigongibus.hungrycows.phys.PhysicsWorld;
import com.gigongibus.hungrycows.phys.Trunk;
import com.gigongibus.hungrycows.phys.Turning;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.UUID;

/** Fij (27.12): повалене дерево застигає так, як упало; від удару — на піксель; тягнути — лише по льоду чи снігу */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowFrozenTests {
    private static final Logger LOG = LogUtils.getLogger();

    private static FakePlayer player(GameTestHelper h, String name) {
        FakePlayer p = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), name));
        p.getInventory().clearContent();
        return p;
    }

    private static void look(FakePlayer p, Vector3d at) {
        double dx = at.x - p.getX(), dy = at.y - p.getEyeY(), dz = at.z - p.getZ();
        p.setYRot((float) Math.toDegrees(Math.atan2(dz, dx)) - 90);
        p.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
    }

    private static Vector3d log(WoodBodyEntity e, int n) {
        int k = 0;
        for (var p : e.body.parts) if (!p.leaf && !p.gone && k++ == n) return e.body.toWorld(p.c.x, p.c.y, p.c.z, new Vector3d());
        return null;
    }

    // Fij (27.12): «повалене дерево трохи утопає в блоках»: дуби падають на нерівну землю — наскільки глибоко лежать, коли застигли
    @GameTest(template = "arena", batch = "trunk_sunk1", timeoutTicks = 700)
    public static void fallenTreeNotSunkA(GameTestHelper h) { sunk(h, 1); }
    @GameTest(template = "arena", batch = "trunk_sunk2", timeoutTicks = 700)
    public static void fallenTreeNotSunkB(GameTestHelper h) { sunk(h, 2); }

    private static void sunk(GameTestHelper h, int seed) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        var lvl = h.getLevel();
        var r = new java.util.Random(seed);
        var out = new java.util.ArrayList<String>();
        double[] worst = { 0 };
        for (int k = 0; k < 6; k++) h.runAfterDelay(1 + k * 110, () -> {
            HungryCowFellTests.clear(h);
            for (int x = 3; x < 13; x++) for (int z = 0; z < 15; z++) h.setBlock(new BlockPos(x, 2, z), r.nextInt(6) == 0 ? Blocks.DIRT : Blocks.AIR);
            HungryCowFellTests.growOak(h, new BlockPos(2, 2, 7), 7);
            BlockPos abs = h.absolutePos(new BlockPos(2, 2, 7));
            HungryCowFellTests.cutTo(lvl, abs, 12);
            double a = Math.toRadians(r.nextInt(80) - 40);
            WoodBodyEntity e = Felling.collapse(lvl, abs, new Vec3(Math.cos(a), 0, Math.sin(a)));
            h.runAfterDelay(106, () -> {
                for (var t : HungryCowFellTests.trees(h, abs, 14)) {
                    double[] d = PhysicsWorld.of(lvl).sunk(t);
                    worst[0] = Math.max(worst[0], d[0]);
                    out.add(String.format("%.3f (%.1f %.1f %.1f)%s", d[0], d[1], d[2], d[3], t.frozen ? "" : " не застигло"));
                    t.discard();
                }
            });
        });
        h.runAfterDelay(670, () -> {
            for (int x = 3; x < 13; x++) for (int z = 0; z < 15; z++) h.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
            HungryCowFellTests.clear(h);
            LOG.info("[тест] sunk {}: {}", seed, out);
            h.assertTrue(worst[0] < 0.05, "утоплене на " + worst[0] + ": " + out);
            h.succeed();
        });
    }

    // Fij (27.12): «обрублене дерево не можна взяти»: пень після падіння й обрубок голого стовбура — присів + R; під стовбуром — ні
    @GameTest(template = "arena", batch = "trunk_stump", timeoutTicks = 200)
    public static void stumpToHands(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        var lvl = h.getLevel();
        HungryCowFellTests.clear(h);
        HungryCowFellTests.growOak(h, new BlockPos(3, 2, 7), 7);
        BlockPos abs = h.absolutePos(new BlockPos(3, 2, 7));
        HungryCowFellTests.cutTo(lvl, abs, 12);
        FakePlayer p = player(h, "stump");
        p.setPos(abs.getX() - 1.2, abs.getY(), abs.getZ() + 0.5);
        p.setShiftKeyDown(true);
        look(p, new Vector3d(abs.getX() + 0.5, abs.getY() + 0.2, abs.getZ() + 0.5));
        boolean early = com.gigongibus.hungrycows.carry.Carrying.take(p, abs);
        Felling.collapse(lvl, abs, new Vec3(1, 0, 0));
        h.runAfterDelay(120, () -> {
            boolean stump = lvl.getBlockState(abs).is(Felling.FELLING_CUT.get());
            boolean took = com.gigongibus.hungrycows.carry.Carrying.take(p, abs);
            var got = com.gigongibus.hungrycows.carry.Carrying.held(p);
            if (got.isEmpty()) got = p.getInventory().getItem(0);
            float part = com.gigongibus.hungrycows.carry.Carrying.fraction(got);
            boolean gone = lvl.getBlockState(abs).isAir();
            LOG.info("[тест] stump: під деревом {}, пень є {}, узяв {} — {} блока, місце порожнє {}", early, stump, took, part, gone);
            HungryCowFellTests.clear(h);
            h.assertTrue(!early && stump && took && gone && part > 0, "пень: " + early + stump + took + gone + part);
            h.succeed();
        });
    }

    // Fij (27.12): «штовхаєш дерево з обриву — поки штовхаєш, висить»: стовбур на краю; гравець б'є щопівсекунди — перехилився й упав, а не висить
    @GameTest(template = "arena", batch = "trunk_cliff", timeoutTicks = 500)
    public static void pushedOffCliffFalls(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        HungryCowFellTests.clear(h);
        for (int x = 3; x < 12; x++) for (int z = 3; z < 7; z++) for (int y = 2; y < 6; y++) h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
        WoodBodyEntity e = Physics.spawnLog(lvl, h.absolutePos(new BlockPos(5, 6, 6)), 0, 4);
        FakePlayer p = player(h, "cliff");
        int[] hits = { 0 }, air = { 0 }, most = { 0 };
        double top = h.absolutePos(new BlockPos(0, 6, 0)).getY(), edge = h.absolutePos(new BlockPos(0, 0, 7)).getZ();
        h.onEachTick(() -> {
            long t = h.getTick();
            if (t < 30 || e.isRemoved()) return;
            Vector3d c = e.body.comWorld(new Vector3d());
            if (c.z > edge + 0.05 && c.y > top + 0.3) most[0] = Math.max(most[0], ++air[0]);
            if (c.y > top - 1 && t % 6 == 0) {
                Trunk.nudge(lvl, e, new Vec3(c.x, c.y, c.z - 0.4), new Vec3(0, 0, 1), 1);
                hits[0]++;
            }
        });
        h.runAfterDelay(480, () -> {
            double y = e.body.comWorld(new Vector3d()).y - top;
            LOG.info("[тест] cliff: ударів {}, висіло за краєм {} тіків, тепер на {} від краю", hits[0], most[0], y);
            for (int x = 3; x < 12; x++) for (int z = 3; z < 7; z++) for (int q = 2; q < 6; q++) h.setBlock(new BlockPos(x, q, z), Blocks.AIR);
            HungryCowFellTests.clear(h);
            h.assertTrue(y < -2 && most[0] < 30, "висить: " + most[0] + " тіків, висота " + y);
            h.succeed();
        });
    }

    // Дуб упав навскіс: лежить косо й через 40 с, не рахується; удар зсуває місце удару на пів … піксель; зникла опора — прокидається
    @GameTest(template = "arena", batch = "trunk_frozen", timeoutTicks = 1400)
    public static void fallenTreeFreezesAsItFell(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        BlockPos abs = h.absolutePos(new BlockPos(3, 2, 4));
        var lvl = h.getLevel();
        HungryCowFellTests.clear(h);
        HungryCowFellTests.growOak(h, new BlockPos(3, 2, 4), 7);
        HungryCowFellTests.cutTo(lvl, abs, 12);
        double a = Math.toRadians(30 / Felling.STRAIGHT);
        WoodBodyEntity e = Felling.collapse(lvl, abs, new Vec3(Math.cos(a), 0, Math.sin(a)));
        int[] froze = { -1 };
        h.onEachTick(() -> { if (froze[0] < 0 && e.frozen) froze[0] = (int) h.getTick(); });
        Vec3[] at = new Vec3[3];
        double[] shift = new double[4];
        String[] note = { "" };
        h.runAfterDelay(260, () -> at[0] = e.position());
        h.runAfterDelay(800, () -> {
            at[1] = e.position();
            h.assertTrue(e.frozen && !e.isRemoved(), "не застигло: " + e.isRemoved() + " сон " + e.body.asleep);
            var copy = new WoodBodyEntity(Physics.WOOD_BODY.get(), lvl);
            copy.load(e.saveWithoutId(new CompoundTag()));
            note[0] = "збереження: застигле " + copy.frozen + ", частин " + copy.body.parts.size() + "/" + e.body.parts.size() + ", кут " + Math.round(e.turnToGrid());
            h.assertTrue(copy.frozen && copy.body.pos.distance(e.body.pos) < 1e-6, note[0]);
            // удар збоку в середину стовбура — звідти, звідки колоду не затуляє листок
            var up = e.body.rot.transform(new Vector3d(0, 1, 0));
            Vector3d side = new Vector3d(-up.z, 0, up.x).normalize(), mid = log(e, 3);
            FakePlayer p = player(h, "nudge");
            for (int k = 0; k < 8; k++) {
                mid = log(e, 3 - k / 2 % 4);
                if (k % 2 == 1) side.negate();
                p.setPos(mid.x - side.x * 1.8, abs.getY(), mid.z - side.z * 1.8);
                look(p, mid);
                double[] seen = Trunk.pick(e.body, p.getEyePosition(), p.getLookAngle(), 5.5);
                if (seen != null && !e.body.parts.get((int) seen[0]).leaf) break;
                if (k % 2 == 1) side.negate();
            }
            Vector3d aim = mid;
            Vector3d local = e.body.toLocal(mid, new Vector3d());
            double[] hit = Trunk.pick(e.body, p.getEyePosition(), p.getLookAngle(), 5.5);
            String aimed = hit == null ? "повз" : (e.body.parts.get((int) hit[0]).leaf ? "листок" : "колода") + ", середина " + aim;
            Trunk.hit(p, e);
            // зсувається плавно: за перший тік — лише краплю, за пів секунди — усе
            double[] first = new double[1];
            h.runAfterDelay(2, () -> first[0] = e.body.toWorld(local.x, local.y, local.z, new Vector3d()).sub(aim).dot(side) * 16);
            h.runAfterDelay(20, () -> {
                shift[0] = e.body.toWorld(local.x, local.y, local.z, new Vector3d()).sub(aim).dot(side) * 16;
                h.assertTrue(first[0] < shift[0] * 0.5, "стрибком: " + first[0] + " з " + shift[0] + ", удар: " + aimed);
            });
            h.runAfterDelay(200, () -> {
                Vector3d later = e.body.toWorld(local.x, local.y, local.z, new Vector3d());
                shift[1] = new Vector3d(later).sub(aim).dot(side) * 16;
                shift[2] = e.frozen ? 1 : 0;
                // опора зникла без гравця (поршень, інший мод) — прокидається; кінцем може спертись на пень, тож міряємо колоду, що опустилась найбільше
                double[] high = { log(e, 0).y, log(e, 1).y, log(e, 2).y, log(e, 3).y };
                for (BlockPos q : BlockPos.betweenClosed(abs.offset(-3, -1, -4), abs.offset(11, -1, 10))) lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 3);
                h.runAfterDelay(20, () -> {
                    shift[3] = e.frozen ? 1 : 0;
                    double fell = 0;
                    for (int k = 0; k < high.length; k++) fell = Math.max(fell, high[k] - log(e, k).y);
                    for (BlockPos q : BlockPos.betweenClosed(abs.offset(-3, -1, -4), abs.offset(11, -1, 10))) lvl.setBlock(q, Blocks.STONE.defaultBlockState(), 3);
                    double moved = at[0].distanceTo(at[1]);
                    LOG.info("[тест] frozen: застигло на {} тіку, за 27 с зсунулось на {}, {}; удар: {} пікс., відлежалось {} пікс., застигло знову {}; без опори впало на {}",
                            froze[0], moved, note[0], shift[0], shift[1], shift[2], fell);
                    HungryCowFellTests.clear(h);
                    h.assertTrue(moved < 1e-9, "зсунулось саме " + moved);
                    h.assertTrue(shift[0] > 0.45 && shift[0] < 1.05, "удар зсунув на " + shift[0] + ": " + aimed);
                    h.assertTrue(shift[1] > 0.2 && shift[1] < 1.6 && shift[2] == 1, "після удару: " + shift[1] + " " + shift[2]);
                    h.assertTrue(shift[3] == 0 && fell > 0.3, "висить без опори: " + fell);
                    h.succeed();
                });
            });
        });
    }

    // Стовбур з 5 колод: по льоду їде добре, по снігу значно повільніше, на камені й коли більше половини на камені — ні; на камені — крутиться по колу
    @GameTest(template = "arena", batch = "trunk_drag", timeoutTicks = 400)
    public static void dragOnIceAndSnow(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        HungryCowFellTests.clear(h);
        // чотири смуги вздовж z: лід, сніг, камінь, лід лише під двома з п'яти
        int[] xs = { 1, 5, 9, 12 };
        Block[] floor = { Blocks.ICE, Blocks.SNOW_BLOCK, null, Blocks.PACKED_ICE };
        double[] gone = new double[4], end = new double[4];
        boolean[] drags = new boolean[4];
        for (int i = 0; i < 4; i++) {
            if (floor[i] != null) for (int x = xs[i] - 1; x <= xs[i] + 1; x++) for (int z = 0; z < 15; z++)
                if (i != 3 || z < 7) h.setBlock(new BlockPos(x, 1, z), floor[i]);
            BlockPos at = h.absolutePos(new BlockPos(xs[i], 2, 7));
            WoodBodyEntity e = Physics.spawnLog(lvl, at.offset(-2, 0, 0), 90, 5);          // уздовж z: z 5…9
            int k = i;
            FakePlayer p = player(h, "drag" + i);
            Vec3[] from = new Vec3[1];
            h.onEachTick(() -> {
                long t = h.getTick();
                if (t == 40) {
                    Vector3d near = log(e, 0).z < log(e, 4).z ? log(e, 0) : log(e, 4);
                    p.setPos(near.x, at.getY(), near.z - 1.7);
                    p.setShiftKeyDown(true);
                    look(p, near);
                    Turning.hold(p, e);
                    drags[k] = e.draggerId(null) == p.getId();
                    p.setShiftKeyDown(false);
                    from[0] = new Vec3(near.x, near.y, near.z);
                    if (k == 2) { p.setShiftKeyDown(true); Turning.keys(p, Turning.LEFT); }
                }
                if (t > 40 && t <= 120 && e.draggerId(null) == p.getId()) {
                    Vector3d knot = new Vector3d();
                    e.draggerId(knot);
                    e.body.toWorld(knot.x, knot.y, knot.z, knot);
                    // відступає задом, скільки дає стовбур
                    if (knot.z - p.getZ() < 2.2 && p.getZ() > h.absolutePos(new BlockPos(0, 0, 0)).getZ() + 0.6) p.setPos(p.getX(), p.getY(), p.getZ() - 0.1);
                    gone[k] = from[0].z - 0.5 - knot.z;
                }
                if (t == 120) {
                    Turning.release(p);
                    if (k == 2) gone[2] = Math.toDegrees(Math.acos(Math.min(1, Math.abs(e.body.rot.transform(new Vector3d(1, 0, 0)).z))));
                    end[k] = p.getAttributeValue(Attributes.MOVEMENT_SPEED);
                }
            });
        }
        h.runAfterDelay(300, () -> {
            var l = HungryCowFellTests.trees(h, h.absolutePos(new BlockPos(7, 2, 7)), 12);
            int frozen = (int) l.stream().filter(e -> e.frozen).count();
            LOG.info("[тест] drag: лід {} бл., сніг {} бл., камінь — повернувся на {}° (тягне {}), 2 з 5 на льоду {} бл. (узявся {}); застигли {} з {}, хода {}",
                    gone[0], gone[1], gone[2], drags[2], gone[3], drags[3], frozen, l.size(), end[0]);
            for (int x = 0; x < 15; x++) for (int z = 0; z < 15; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            HungryCowFellTests.clear(h);
            h.assertTrue(drags[0] && drags[1] && !drags[2] && !drags[3], "узявся: " + java.util.Arrays.toString(drags));
            h.assertTrue(gone[0] > 1.5, "по льоду лише " + gone[0]);
            h.assertTrue(gone[1] > 0.3 && gone[1] < gone[0] * 0.5, "по снігу " + gone[1]);
            h.assertTrue(gone[2] < 3, "цілий стовбур крутиться руками: " + gone[2]);   // Fij, 28.12
            h.assertTrue(Math.abs(end[0] - 0.1) < 1e-6, "гравець лишився повільним " + end[0]);
            h.succeed();
        });
    }

    // Застигле дерево: рукою по листку — листок зривається; у творчому по колоді — ця колода зникає; удар у виживанні нічого не ламає
    @GameTest(template = "arena", batch = "trunk_frozen_hit", timeoutTicks = 300)
    public static void leafAndCreative(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        BlockPos abs = h.absolutePos(new BlockPos(3, 2, 6));
        var lvl = h.getLevel();
        HungryCowFellTests.clear(h);
        HungryCowFellTests.growOak(h, new BlockPos(3, 2, 6), 7);
        HungryCowFellTests.cutTo(lvl, abs, 12);
        WoodBodyEntity e = Felling.collapse(lvl, abs, new Vec3(1, 0, 0));
        h.runAfterDelay(220, () -> {
            h.assertTrue(e.frozen, "не застигло");
            FakePlayer p = player(h, "leaf");
            long leaves = e.body.parts.stream().filter(x -> x.leaf && !x.gone).count(), logs = e.body.parts.stream().filter(x -> !x.leaf && !x.gone).count();
            var leaf = e.body.parts.stream().filter(x -> x.leaf && !x.gone).max(java.util.Comparator.comparingDouble(x -> e.body.toWorld(x.c.x, x.c.y, x.c.z, new Vector3d()).y)).get();
            Vector3d c = e.body.toWorld(leaf.c.x, leaf.c.y, leaf.c.z, new Vector3d());
            p.setPos(c.x + 0.3, c.y + 0.8, c.z);
            look(p, c);
            Trunk.hit(p, e);
            long l1 = e.body.parts.stream().filter(x -> x.leaf && !x.gone).count();
            boolean still = e.frozen && e.body.asleep;
            Vector3d mid = log(e, 0);
            p.setPos(mid.x, abs.getY(), mid.z + 1.4);
            look(p, mid);
            p.gameMode.changeGameModeForPlayer(net.minecraft.world.level.GameType.CREATIVE);
            Trunk.hit(p, e);
            long after = HungryCowFellTests.bodies(h, abs, 14).stream().flatMap(x -> x.body.parts.stream()).filter(x -> !x.leaf && !x.gone).count();
            LOG.info("[тест] leafAndCreative: листя {} → {} (лежить {}), колод {} → {}", leaves, l1, still, logs, after);
            HungryCowFellTests.clear(h);
            h.assertTrue(l1 == leaves - 1 && still, "листок: " + leaves + " → " + l1 + " " + still);
            h.assertTrue(after == logs - 1, "колода у творчому: " + logs + " → " + after);
            h.succeed();
        });
    }

    // Косе дерево — не блоки, але корова прокладає дорогу довкола нього, а не крізь
    @GameTest(template = "arena", batch = "trunk_frozen_cow", timeoutTicks = 200)
    public static void cowPathsAroundTrunk(GameTestHelper h) {
        TestWorld.calm(h);
        HungryCowFellTests.clear(h);
        WoodBodyEntity e = Physics.spawnLog(h.getLevel(), h.absolutePos(new BlockPos(5, 2, 7)), 20, 5);
        h.runAfterDelay(80, () -> {
            var cow = TestWorld.cow(h, new BlockPos(7, 2, 3));
            h.runAfterDelay(5, () -> {
                var path = cow.getNavigation().createPath(h.absolutePos(new BlockPos(7, 2, 11)), 0);
                int inside = 0, n = path == null ? 0 : path.getNodeCount();
                for (int i = 0; i < n; i++) {
                    var q = path.getNode(i);
                    if (com.gigongibus.hungrycows.phys.BodyCollision.blocks(java.util.List.of(e), q.x, q.y, q.z)) inside++;
                }
                boolean there = path != null && path.canReach(), frozen = e.frozen;
                LOG.info("[тест] cowPathsAroundTrunk: застигле {}, дорога {} точок, доходить {}, крізь стовбур {}", frozen, n, there, inside);
                cow.discard();
                HungryCowFellTests.clear(h);
                h.assertTrue(frozen && there && inside == 0 && n > 9, "дорога: " + n + " " + there + " " + inside);
                h.succeed();
            });
        });
    }

    // Fij (27.12): «тягнути можна тільки з одної сторони», «камера трясеться»: дуб з кроною на льоду береться з чотирьох боків, їде рівно й не наїжджає на гравця
    @GameTest(template = "arena", batch = "trunk_drag_sides", timeoutTicks = 1500)
    public static void dragFromEverySide(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        var lvl = h.getLevel();
        HungryCowFellTests.clear(h);
        BlockPos abs = h.absolutePos(new BlockPos(5, 2, 7));
        for (BlockPos q : BlockPos.betweenClosed(abs.offset(-14, -1, -14), abs.offset(20, -1, 14))) lvl.setBlock(q, Blocks.PACKED_ICE.defaultBlockState(), 2);
        for (BlockPos q : BlockPos.betweenClosed(abs.offset(-14, 0, -14), abs.offset(20, 5, 14))) lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 2);
        HungryCowFellTests.growOak(h, new BlockPos(5, 2, 7), 7);
        HungryCowFellTests.cutTo(lvl, abs, 12);
        WoodBodyEntity e = Felling.collapse(lvl, abs, new Vec3(1, 0, 0));
        h.runAfterDelay(200, () -> lvl.setBlock(abs, Blocks.AIR.defaultBlockState(), 3));      // пень — не заважає
        double[] went = new double[4], near = { 9, 9, 9, 9 }, jerk = new double[4], sway = new double[4];
        boolean[] took = new boolean[4], kept = new boolean[4];
        FakePlayer[] pl = new FakePlayer[1];
        Vector3d[] from = new Vector3d[4];
        double[] last = new double[1];
        for (int i = 0; i < 4; i++) {
            int k = i, t0 = 240 + i * 260;
            h.runAfterDelay(t0, () -> {
                FakePlayer p = pl[0] = player(h, "side" + k);
                int logs = (int) e.body.parts.stream().filter(x -> !x.leaf && !x.gone).count();
                Vector3d along = e.body.rot.transform(new Vector3d(0, 1, 0)).setComponent(1, 0).normalize(), side = new Vector3d(-along.z, 0, along.x);
                Vector3d at = k == 0 ? log(e, 0) : k == 1 ? log(e, logs - 1) : log(e, 1), out = k == 0 ? new Vector3d(along).negate() : k == 1 ? along : k == 2 ? side : new Vector3d(side).negate();
                double d = 1.6;
                if (k == 1) for (var x : e.body.parts) if (x.leaf && !x.gone)          // за кроною
                    d = Math.max(d, e.body.toWorld(x.c.x, x.c.y, x.c.z, new Vector3d()).sub(at).dot(out) + 1.4);
                p.setPos(at.x + out.x * d, abs.getY(), at.z + out.z * d);
                p.setShiftKeyDown(true);
                look(p, at);
                Turning.hold(p, e);
                p.setShiftKeyDown(false);
                took[k] = e.draggerId(null) == p.getId();
                from[k] = e.body.comWorld(new Vector3d());
                last[0] = 0;
                p.setDeltaMovement(out.x, 0, out.z);
            });
            for (int j = 1; j <= 100; j++) {
                int n = j;
                h.runAfterDelay(t0 + j, () -> {
                    FakePlayer p = pl[0];
                    if (e.draggerId(null) != p.getId()) return;
                    Vec3 u = p.getDeltaMovement();
                    double step = n > 40 ? 0 : 0.2158 * p.getAttributeValue(Attributes.MOVEMENT_SPEED) / 0.1;      // іде задом, потім став
                    p.setPos(p.getX() + u.x * step, p.getY(), p.getZ() + u.z * step);
                    kept[k] = n == 100;
                    double v = Math.hypot(e.body.v.x, e.body.v.z);
                    if (n > 1) jerk[k] = Math.max(jerk[k], Math.abs(v - last[0]));
                    last[0] = v;
                    for (var x : e.body.parts) if (!x.leaf && !x.gone) {
                        Vector3d l = e.body.toLocal(new Vector3d(p.getX(), p.getY() + 0.5, p.getZ()), new Vector3d()).sub(x.c);
                        near[k] = Math.min(near[k], new Vector3d(Math.max(0, Math.abs(l.x) - x.hx), Math.max(0, Math.abs(l.y) - x.hy), Math.max(0, Math.abs(l.z) - x.hz)).length());
                    }
                    if (n == 100) sway[k] = v;
                });
            }
            h.runAfterDelay(t0 + 101, () -> {
                went[k] = e.body.comWorld(new Vector3d()).sub(from[k]).setComponent(1, 0).length();
                Turning.release(pl[0]);
            });
        }
        h.runAfterDelay(1300, () -> {
            for (int k = 0; k < 4; k++) LOG.info("[тест] sides {}: узявся {}, дотягнув {}, проїхало {} бл., найближче до гравця {}, ривок {} бл./с за тік, швидкість після зупинки {}",
                    new String[]{ "пень", "крона", "бік", "інший бік" }[k], took[k], kept[k], went[k], near[k], jerk[k], sway[k]);
            HungryCowFellTests.clear(h);
            for (BlockPos q : BlockPos.betweenClosed(abs.offset(-14, -1, -14), abs.offset(20, -1, 14))) lvl.setBlock(q, Blocks.STONE.defaultBlockState(), 2);
            for (int k = 0; k < 4; k++) h.assertTrue(took[k] && kept[k] && went[k] > 1.5 && near[k] > 0.35 && jerk[k] < 0.6 && sway[k] < 0.3, "бік " + k + ": узявся " + took[k] + ", дотягнув " + kept[k]
                    + ", " + went[k] + " бл., до гравця " + near[k] + ", ривок " + jerk[k] + ", не спинилось " + sway[k]);
            h.succeed();
        });
    }

    // Fij (27.12): «штовхає бревно — воно відводить убік», «сильно заносить», «гравець далеко відходить»: стовбур на льоду, узявся за кінець трохи збоку й
    // навскіс; штовхає 4 с туди, куди дивиться, потім тягне назад дугою
    @GameTest(template = "arena", batch = "trunk_push", timeoutTicks = 400)
    public static void pushStraightStayClose(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        HungryCowFellTests.clear(h);
        BlockPos abs = h.absolutePos(new BlockPos(2, 2, 7));
        for (BlockPos q : BlockPos.betweenClosed(abs.offset(-6, -1, -7), abs.offset(26, -1, 7))) lvl.setBlock(q, Blocks.PACKED_ICE.defaultBlockState(), 2);
        for (BlockPos q : BlockPos.betweenClosed(abs.offset(-6, 0, -7), abs.offset(26, 3, 7))) lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 2);
        WoodBodyEntity e = Physics.spawnLog(lvl, abs, 0, 5);
        FakePlayer p = player(h, "push");
        double[] yaw = { 0, 0, 0 }, gap = { 0 }, rate = { 0 }, x0 = new double[2];
        double[] dir = { Math.toRadians(8), 0 };
        h.runAfterDelay(40, () -> {
            Vector3d end = log(e, 0).x < log(e, 4).x ? log(e, 0) : log(e, 4);
            p.setPos(end.x - 2.2, abs.getY(), end.z - 0.2);
            p.setShiftKeyDown(true);
            look(p, end);
            Turning.hold(p, e);
            p.setShiftKeyDown(false);
            x0[0] = e.body.comWorld(new Vector3d()).x;
        });
        for (int j = 1; j <= 220; j++) {
            int n = j;
            h.runAfterDelay(40 + j, () -> {
                if (e.draggerId(null) != p.getId()) return;
                Vector3d local = new Vector3d(), a = e.body.rot.transform(new Vector3d(e.body.parts.get(4).c).sub(e.body.parts.get(0).c));
                e.draggerId(local);
                if (a.x < 0) a.negate();
                double off = Math.toDegrees(Math.atan2(a.z, a.x));
                if (n > 1) rate[0] = Math.max(rate[0], Math.abs(off - yaw[2]) * 20);
                yaw[2] = off;
                Vector3d k = e.body.toWorld(local.x, local.y, local.z, new Vector3d());
                double dist = Math.hypot(k.x - p.getX(), k.z - p.getZ()), far = dist - Trunk.near(e.body, local, p.position());
                double walk = 0.2158 * p.getAttributeValue(Attributes.MOVEMENT_SPEED) / 0.1;
                p.setYRot((float) Math.toDegrees(dir[0]) - 90);
                if (n <= 90) {                                         // вперед, куди дивиться; крізь стовбур не пройде
                    double step = Math.min(walk, far + Trunk.CLOSE - 0.32);
                    if (step > 0) p.setPos(p.getX() + Math.cos(dir[0]) * step, p.getY(), p.getZ() + Math.sin(dir[0]) * step);
                    yaw[0] = Math.max(yaw[0], Math.abs(off - 8));
                    if (n == 60) yaw[0] = 0;                           // спершу вирівнюється, далі має йти рівно
                    if (n == 90) x0[1] = e.body.comWorld(new Vector3d()).x;
                } else {                                               // задом, дугою; далі рук не відходить (як `TurnClient`)
                    double back = Math.PI + dir[0] + (n - 90) * 0.004, step = Math.min(walk, Math.max(Trunk.STRETCH_WALK, (Trunk.STRETCH * 2 - far) * 0.3));
                    p.setPos(p.getX() + Math.cos(back) * step, p.getY(), p.getZ() + Math.sin(back) * step);
                    gap[0] = Math.max(gap[0], far + Trunk.CLOSE);
                    yaw[1] = Math.max(yaw[1], Math.abs(off - Math.toDegrees(back - Math.PI)));
                }
                if (n == 220) {
                    double x = e.body.comWorld(new Vector3d()).x;
                    LOG.info("[тест] push: штовхнув на {} бл., відхилилось від дороги на {}°; тягне назад {} бл., від кори {} бл., від дороги {}°, найшвидший розворот {}°/с",
                            x0[1] - x0[0], yaw[0], x0[1] - x, gap[0], yaw[1], rate[0]);
                    Turning.release(p);
                    e.discard();
                    for (BlockPos q : BlockPos.betweenClosed(abs.offset(-6, -1, -7), abs.offset(26, -1, 7))) lvl.setBlock(q, Blocks.STONE.defaultBlockState(), 2);
                    h.assertTrue(x0[1] - x0[0] > 3 && yaw[0] < 6, "штовхає: " + (x0[1] - x0[0]) + " бл., вбік " + yaw[0]);
                    h.assertTrue(x0[1] - x > 3 && gap[0] < 1.4 && yaw[1] < 25, "тягне: " + (x0[1] - x) + " бл., далеко " + gap[0] + ", заносить " + yaw[1]);
                    h.succeed();
                }
            });
        }
        h.runAfterDelay(390, () -> h.fail("вислизнуло"));
    }

    // Fij (27.12): «хай на льоду дерево штовхається краще, і чим більше — тим слабкіше»: один удар по стовбуру з 1, 3 і 8 колод
    @GameTest(template = "arena", batch = "trunk_ice_hit", timeoutTicks = 200)
    public static void iceHitByWeight(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        HungryCowFellTests.clear(h);
        for (int x = 0; x < 15; x++) for (int z = 0; z < 15; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.PACKED_ICE);
        int[] len = { 1, 3, 8 };
        WoodBodyEntity[] e = new WoodBodyEntity[3];
        double[] z0 = new double[3], went = new double[3];
        for (int i = 0; i < 3; i++) e[i] = Physics.spawnLog(lvl, h.absolutePos(new BlockPos(i == 0 ? 1 : i == 1 ? 6 : 4, 2, i == 2 ? 9 : 2)), 0, len[i]);
        h.runAfterDelay(20, () -> {
            for (int i = 0; i < 3; i++) {
                Vector3d c = e[i].body.comWorld(new Vector3d());
                z0[i] = c.z;
                Trunk.nudge(lvl, e[i], new Vec3(c.x, c.y, c.z - 0.5), new Vec3(0, 0, 1), 1);
            }
        });
        h.runAfterDelay(150, () -> {
            for (int i = 0; i < 3; i++) { went[i] = e[i].body.comWorld(new Vector3d()).z - z0[i]; e[i].discard(); }
            LOG.info("[тест] iceHit: 1 колода {} бл., 3 — {}, 8 — {}", went[0], went[1], went[2]);
            for (int x = 0; x < 15; x++) for (int z = 0; z < 15; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            HungryCowFellTests.clear(h);
            h.assertTrue(went[0] > went[1] * 1.3 && went[1] > went[2] * 1.5 && went[2] > 0.05, "удар на льоду: " + java.util.Arrays.toString(went));
            h.succeed();
        });
    }

    // Fij (27.12, фото): «такі частини дерева надаються цілим блоком»: стійка, що падає на зрубаний пень, стоїть на самому дереві, а не над ним
    @GameTest(template = "arena", batch = "trunk_shape", timeoutTicks = 200)
    public static void stumpSolidAsItLooks(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        var lvl = h.getLevel();
        HungryCowFellTests.clear(h);
        HungryCowFellTests.growOak(h, new BlockPos(5, 2, 7), 7);
        BlockPos abs = h.absolutePos(new BlockPos(5, 2, 7));
        HungryCowFellTests.cutTo(lvl, abs, 12);
        Felling.collapse(lvl, abs, new Vec3(1, 0, 0));
        h.runAfterDelay(110, () -> {
            var be = (com.gigongibus.hungrycows.fell.FellingCutBlockEntity) lvl.getBlockEntity(abs);
            var shape = lvl.getBlockState(abs).getCollisionShape(lvl, abs);
            double sum = 0;
            for (var b : shape.toAabbs()) sum += b.getXsize() * b.getYsize() * b.getZsize();
            double looks = be.rest().carve == null ? be.rest().fraction() : be.rest().carve.filled() * be.rest().fraction();
            int parts = 0, extra = 0;
            for (var t : HungryCowFellTests.trees(h, abs, 14)) for (var x : t.body.parts) if (x.piece != null && x.piece.carve != null) { parts++; extra += x.piece.solids().size(); }
            LOG.info("[тест] shape: пень {} брусків, об'єм {} (виглядає {}), верх {}; на стовбурі зрубаних частин {}, брусків {}", shape.toAabbs().size(), sum, looks, shape.max(net.minecraft.core.Direction.Axis.Y), parts, extra);
            HungryCowFellTests.clear(h);
            h.assertTrue(Math.abs(sum - looks) < 0.12 && shape.toAabbs().size() > 1, "форма пня: " + sum + " проти " + looks);
            h.assertTrue(parts == 0 || extra > parts, "зрубаний кінець — рівний брусок");
            h.succeed();
        });
    }

    // Fij (27.12): «рубаєш дерево зі снігом — сніг лишається в небі»
    @GameTest(template = "arena", batch = "trunk_snow", timeoutTicks = 200)
    public static void snowFallsWithTree(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        BlockPos abs = h.absolutePos(new BlockPos(7, 2, 7));
        HungryCowFellTests.clear(h);
        HungryCowFellTests.growOak(h, new BlockPos(7, 2, 7), 7);
        int put = 0;
        for (BlockPos q : BlockPos.betweenClosed(abs.offset(-4, 2, -4), abs.offset(4, 12, 4)))
            if (lvl.getBlockState(q).isAir() && lvl.getBlockState(q.below()).is(net.minecraft.tags.BlockTags.LEAVES)) { lvl.setBlock(q, Blocks.SNOW.defaultBlockState(), 2); put++; }
        int all = put;
        Felling.collapse(lvl, abs, new Vec3(1, 0, 0));
        h.runAfterDelay(100, () -> {
            int left = 0;
            for (BlockPos q : BlockPos.betweenClosed(abs.offset(-6, 1, -6), abs.offset(6, 14, 6))) if (lvl.getBlockState(q).is(Blocks.SNOW)) left++;
            // земля під тонким снігом — теж сніг: стовбур по ній тягнеться, а поруч без снігу — ні
            boolean[] slides = new boolean[2];
            HungryCowFellTests.clear(h);
            for (int k = 0; k < 2; k++) {
                BlockPos at = h.absolutePos(new BlockPos(5, 2, 3 + k * 8));
                if (k == 0) for (BlockPos q : BlockPos.betweenClosed(at.offset(-3, 0, -2), at.offset(6, 0, 2))) if (q.getZ() != at.getZ()) lvl.setBlock(q, Blocks.SNOW.defaultBlockState(), 2);
                slides[k] = Trunk.slides(lvl, Physics.spawnLog(lvl, at, 0, 5).body);
            }
            LOG.info("[тест] snow: снігу на кроні {}, лишилось у небі {}; земля зі снігом — тягнеться {}, без — {}", all, left, slides[0], slides[1]);
            HungryCowFellTests.clear(h);
            for (int x = 0; x < 15; x++) for (int z = 0; z < 15; z++) h.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
            h.assertTrue(all > 5 && left == 0, "сніг у небі: " + left + " з " + all);
            h.assertTrue(slides[0] && !slides[1], "сніг на землі: " + java.util.Arrays.toString(slides));
            h.succeed();
        });
    }

    // Fij (27.12): «відрубана частина може поділитись на дві»: короткий кінець через стик двох колод лишається одним шматком
    @GameTest(template = "arena", batch = "trunk_one_piece", timeoutTicks = 900)
    public static void cutOffStaysOnePiece(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        HungryCowFellTests.clear(h);
        FakePlayer p = player(h, "one");
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NETHERITE_AXE));
        BlockPos at = h.absolutePos(new BlockPos(4, 2, 7));
        int[] bad = new int[1], cuts = new int[1];
        java.util.Random rnd = new java.util.Random(7);
        StringBuilder note = new StringBuilder();
        for (int round = 0; round < 40; round++) {
            WoodBodyEntity first = Physics.spawnLog(lvl, at, round % 2 * 25, 5);
            for (int c = 0; c < 5; c++) {
                WoodBodyEntity big = HungryCowFellTests.bodies(h, at, 12).stream().filter(x -> !x.isRemoved()).max(java.util.Comparator.comparingDouble(x -> x.body.mass)).get();
                int i = c == 0 ? 0 : rnd.nextInt(big.body.parts.size());
                var w = com.gigongibus.hungrycows.phys.BodyChop.pieceOf(big.body.parts.get(i));
                if (w == null || w.size(w.grain) < 3) continue;
                Vector3d mid = big.body.toWorld(big.body.parts.get(i).c.x, 0, 0, new Vector3d());
                p.setPos(mid.x, at.getY(), mid.z + 1.6);
                var r = com.gigongibus.hungrycows.phys.BodyChop.chop(lvl, p, big, i, w.grain, c == 0 ? 5 : 1 + rnd.nextInt(w.size(w.grain) - 1), 1);
                if (r != com.gigongibus.hungrycows.chop.Chopping.Result.NONE) cuts[0]++;
                for (WoodBodyEntity b : HungryCowFellTests.bodies(h, at, 12)) {
                    int len = 0, n = 0;
                    for (var x : b.body.parts) if (!x.gone) { len += (int) Math.round(x.hx * 32); n++; }
                    if (n > (len + 15) / 16) { bad[0]++; if (note.length() < 200) note.append(len).append(" пікс. з ").append(n).append(" частин; "); }
                }
            }
            for (WoodBodyEntity b : HungryCowFellTests.bodies(h, at, 12)) b.discard();
        }
        LOG.info("[тест] onePiece: розрубів {}, зайвих меж {}: {}", cuts[0], bad[0], note);
        HungryCowFellTests.clear(h);
        h.assertTrue(cuts[0] > 80 && bad[0] == 0, "зайвих меж " + bad[0] + ": " + note);
        h.succeed();
    }

    // Скільки коштують повалені дерева: 50 дубів — застиглі й (як було) просто сплячі
    @GameTest(template = "arena", batch = "trunk_frozen_perf", timeoutTicks = 100)
    public static void fiftyFallenTreesCostNothing(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        HungryCowFellTests.clear(h);
        HungryCowFellTests.growOak(h, new BlockPos(7, 2, 7), 7);
        WoodBodyEntity e = Felling.collapse(lvl, h.absolutePos(new BlockPos(7, 2, 7)), new Vec3(1, 0, 0));
        CompoundTag tag = e.saveWithoutId(new CompoundTag());
        tag.remove("UUID");
        tag.remove("Hinge");
        e.discard();
        var all = new java.util.ArrayList<WoodBodyEntity>();
        for (int i = 0; i < 50; i++) {
            var c = new WoodBodyEntity(Physics.WOOD_BODY.get(), lvl);
            c.load(tag);
            c.setPos(c.getX(), c.getY() + 12 * (i + 1), c.getZ());
            c.body.pos.y += 12 * (i + 1);
            c.body.asleep = c.frozen = true;
            lvl.addFreshEntity(c);
            all.add(c);
        }
        PhysicsWorld w = PhysicsWorld.of(lvl);
        double[] ms = new double[2];
        for (int mode = 0; mode < 2; mode++) {
            long t0 = 0;
            for (int i = 0; i < 300; i++) {
                if (i == 100) t0 = System.nanoTime();
                for (var c : all) { c.body.asleep = true; c.frozen = mode == 0; }
                w.tick();
            }
            ms[mode] = (System.nanoTime() - t0) / 200 / 1e6;
        }
        int parts = all.get(0).body.parts.size();
        all.forEach(WoodBodyEntity::discard);
        HungryCowFellTests.clear(h);
        LOG.info("[тест] perf: 50 дерев по {} частин — застиглі {} мс за тік, сплячі (як було) {} мс", parts, ms[0], ms[1]);
        h.assertTrue(ms[0] < 0.5, "застиглі коштують " + ms[0] + " мс");
        h.succeed();
    }
}
