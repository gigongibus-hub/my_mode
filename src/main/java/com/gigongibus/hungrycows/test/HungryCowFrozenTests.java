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
            // удар збоку в середину стовбура
            Vector3d mid = log(e, 3);
            var up = e.body.rot.transform(new Vector3d(0, 1, 0));
            Vector3d side = new Vector3d(-up.z, 0, up.x).normalize();
            FakePlayer p = player(h, "nudge");
            p.setPos(mid.x - side.x * 1.8, abs.getY(), mid.z - side.z * 1.8);
            look(p, mid);
            Vector3d local = e.body.toLocal(mid, new Vector3d());
            Trunk.hit(p, e);
            Vector3d now = e.body.toWorld(local.x, local.y, local.z, new Vector3d());
            shift[0] = new Vector3d(now).sub(mid).dot(side) * 16;
            h.runAfterDelay(200, () -> {
                Vector3d later = e.body.toWorld(local.x, local.y, local.z, new Vector3d());
                shift[1] = new Vector3d(later).sub(mid).dot(side) * 16;
                shift[2] = e.frozen ? 1 : 0;
                // опора зникла без гравця (поршень, інший мод) — прокидається
                for (BlockPos q : BlockPos.betweenClosed(abs.offset(-3, -1, -4), abs.offset(11, -1, 10))) lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 3);
                h.runAfterDelay(12, () -> {
                    shift[3] = e.frozen ? 1 : 0;
                    double fell = at[1].y - e.getY();
                    for (BlockPos q : BlockPos.betweenClosed(abs.offset(-3, -1, -4), abs.offset(11, -1, 10))) lvl.setBlock(q, Blocks.STONE.defaultBlockState(), 3);
                    double moved = at[0].distanceTo(at[1]);
                    LOG.info("[тест] frozen: застигло на {} тіку, за 27 с зсунулось на {}, {}; удар: {} пікс., відлежалось {} пікс., застигло знову {}; без опори впало на {}",
                            froze[0], moved, note[0], shift[0], shift[1], shift[2], fell);
                    HungryCowFellTests.clear(h);
                    h.assertTrue(moved < 1e-9, "зсунулось саме " + moved);
                    h.assertTrue(shift[0] > 0.45 && shift[0] < 1.05, "удар зсунув на " + shift[0]);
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
            h.assertTrue(gone[2] > 15, "на землі не крутиться: " + gone[2]);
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
