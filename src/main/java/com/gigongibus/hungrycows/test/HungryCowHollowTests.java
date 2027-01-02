package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.carve.Carving;
import com.gigongibus.hungrycows.carve.ChiselItem;
import com.gigongibus.hungrycows.chop.Chiseling;
import com.gigongibus.hungrycows.chop.Hollow;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.BodyCollision;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.RigidBody;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Видовбаний товстий стовбур (Fij, 2.01): не розривається, не сідає в землю, усередині можна ходити */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowHollowTests {
    /** Товстий стовбур уздовж осі a: len цілих колод і короткий кусок extra на початку (from) чи в кінці; видовбаний з боку open */
    private static WoodBodyEntity trunk(GameTestHelper h, Direction.Axis a, int len, int extra, boolean from, Direction open, Vec3 at) {
        RigidBody b = new RigidBody();
        for (int i = 0; i < len + (extra > 0 ? 1 : 0); i++) for (int u = 0; u < 2; u++) for (int v = 0; v < 2; v++) {
            boolean small = extra > 0 && i == (from ? 0 : len);
            double along = extra > 0 && from ? i == 0 ? 0 : i - 1 + extra / 16.0 : i;
            WoodPiece w = WoodPiece.whole(a, true, false, "spruce");
            Direction.Axis ua = a == Direction.Axis.X ? Direction.Axis.Y : Direction.Axis.X, va = a == Direction.Axis.Z ? Direction.Axis.Y : Direction.Axis.Z;
            w.heart(1 << Direction.fromAxisAndDirection(ua, u == 0 ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE).get3DDataValue()
                    | 1 << Direction.fromAxisAndDirection(va, v == 0 ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE).get3DDataValue());
            Vector3d c = new Vector3d();
            c.setComponent(a.ordinal(), along);
            c.setComponent(ua.ordinal(), u);
            c.setComponent(va.ordinal(), v);
            if (small) {
                int p = from ? 16 - extra : 0;
                if (a == Direction.Axis.X) { w.x = p; w.sx = extra; } else if (a == Direction.Axis.Y) { w.y = p; w.sy = extra; } else { w.z = p; w.sz = extra; }
                c.setComponent(a.ordinal(), along - p / 16.0);
            }
            b.parts.add(Part.piece(w, c));
        }
        b.pos.set(at.x, at.y, at.z);
        b.recompute();
        List<Hollow.Member> all = Hollow.of(b, 0);
        WoodBodyEntity e = new WoodBodyEntity(h.getLevel(), b, WoodBodyEntity.TREE);
        h.getLevel().addFreshEntity(e);
        h.assertTrue(all.size() == b.parts.size(), "не одне дерево: " + all.size());
        Map<Integer, WoodPiece> now = new HashMap<>();
        for (Hollow.Member m : all) {
            WoodPiece w = m.w().copy();
            List<int[]> l = Hollow.cells(all, m, 1, open);
            if (open == null) continue;
            w.sanded |= (byte) Hollow.inside(all, m);
            w = w.carved(l, 0, true).get(0);
            now.put(m.id(), w);
        }
        BodyChop.carved(e, now);
        return e;
    }

    // Фото 1: стоїть, 40 пікселів, короткий кусок знизу чи згори — частини лишаються впритул
    @GameTest(template = "arena", batch = "hollow_stands", timeoutTicks = 500)
    public static void shortPieceBelow(GameTestHelper h) {
        TestWorld.calm(h);
        WoodBodyEntity[] e = new WoodBodyEntity[2];
        BlockPos[] o = { h.absolutePos(new BlockPos(3, 2, 3)), h.absolutePos(new BlockPos(9, 2, 9)) };
        for (int i = 0; i < 2; i++) e[i] = trunk(h, Direction.Axis.Y, 2, 8, i == 0, Direction.UP, Vec3.atLowerCornerOf(o[i]));
        h.runAfterDelay(460, () -> {
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < 2; i++) {
                int gaps = 0;
                double top = 0;
                // стінка стовбура суцільна знизу догори: або тіло ціле, або блоки без щілин
                for (double y = 0.03; y < 2.5; y += 0.0625) {
                    Vec3 q = new Vec3(o[i].getX() + 0.5, o[i].getY() + y, o[i].getZ() + 0.03);
                    boolean wood = false;
                    if (!e[i].isRemoved()) {
                        Vector3d l = e[i].body.toLocal(new Vector3d(q.x, q.y, q.z), new Vector3d());
                        for (Part p : e[i].body.hard()) wood |= p.contains(l.x, l.y, l.z, 0.02);
                    } else {
                        BlockPos b = BlockPos.containing(q);
                        wood = h.getLevel().getBlockState(b).getCollisionShape(h.getLevel(), b).toAabbs().stream().anyMatch(x -> x.move(b).inflate(0.02).contains(q));
                    }
                    if (!wood) gaps++; else top = y;
                }
                s.append(i == 0 ? "короткий знизу" : ", згори").append(e[i].isRemoved() ? ": блоки" : ": тіло").append(", щілин ").append(gaps);
                h.assertTrue(gaps == 0, s.toString());
                e[i].discard();
            }
            LogUtils.getLogger().info("[тест] shortPieceBelow: {}", s);
            HungryCowFellTests.clear(h, 0);
            h.succeed();
        });
    }

    // Фото 2: видовбаний упав і лежить на нерівному, його штовхають — блоки не заходять крізь тонку стінку (стовбур не сідає в землю)
    @GameTest(template = "arena", batch = "hollow_sinks", timeoutTicks = 900)
    public static void hollowDoesNotSink(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        var r = new java.util.Random(5);
        double[] worst = { 0 };
        var out = new java.util.ArrayList<String>();
        int runs = 7;
        for (int k = 0; k < runs; k++) h.runAfterDelay(1 + k * 120, () -> {
            for (int x = 1; x < 14; x++) for (int z = 1; z < 14; z++) h.setBlock(new BlockPos(x, 2, z), r.nextInt(6) == 0 ? Blocks.DIRT : Blocks.AIR);
            WoodBodyEntity e = trunk(h, Direction.Axis.X, 7, 0, false, r.nextBoolean() ? Direction.EAST : Direction.WEST, Vec3.atLowerCornerOf(h.absolutePos(new BlockPos(4, 4, 6))));
            e.body.q.rotateY((r.nextDouble() - 0.5)).rotateZ(0.25 * (r.nextDouble() - 0.5)).rotateX(r.nextInt(3) * 0.4);
            e.body.updateWorld();
            for (int t = 60; t < 110; t += 12) h.runAfterDelay(t, () -> {                  // ударили — знову рахується
                e.body.asleep = false;
                e.body.still = 0;
                e.body.v.add(0.4 * (r.nextDouble() - 0.5), 0, 0.4 * (r.nextDouble() - 0.5));
            });
            h.runAfterDelay(117, () -> {
                double in = 0;
                for (int x = 0; x < 15; x++) for (int z = 0; z < 15; z++) for (int y = 1; y < 3; y++) {
                    BlockPos a = h.absolutePos(new BlockPos(x, y, z));
                    if (lvl.getBlockState(a).isAir()) continue;
                    for (double dx = 0.05; dx < 1; dx += 0.15) for (double dz = 0.05; dz < 1; dz += 0.15) for (double dy = 1; dy > 0; dy -= 0.02) {
                        Vector3d l = e.body.toLocal(new Vector3d(a.getX() + dx, a.getY() + dy, a.getZ() + dz), new Vector3d());
                        boolean inside = false;
                        for (Part q : e.body.parts) inside |= q.contains(l.x, l.y, l.z, 0);
                        if (!inside) break;
                        in = Math.max(in, 1 - dy);
                    }
                }
                worst[0] = Math.max(worst[0], in);
                out.add(String.format("%.2f", in));
                e.discard();
            });
        });
        h.runAfterDelay(runs * 120 + 5, () -> {
            for (int x = 1; x < 14; x++) for (int z = 1; z < 14; z++) h.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
            LogUtils.getLogger().info("[тест] hollowDoesNotSink: блоки в дереві на {}", out);
            h.assertTrue(worst[0] < 0.12, "сів у землю: " + out);
            h.succeed();
        });
    }

    /** Наскільки блоки землі зайшли в дерево (бл., від верху блока вниз) */
    private static double sunk(WoodBodyEntity e) {
        double in = 0;
        double[] bb = e.body.aabb();
        for (BlockPos a : BlockPos.betweenClosed((int) Math.floor(bb[0]), (int) Math.floor(bb[1]), (int) Math.floor(bb[2]), (int) Math.floor(bb[3]), (int) Math.floor(bb[4]), (int) Math.floor(bb[5]))) {
            if (!e.level().getBlockState(a).is(Blocks.DIRT)) continue;
            for (double dx = 0.1; dx < 1; dx += 0.2) for (double dz = 0.1; dz < 1; dz += 0.2) for (double dy = 1; dy > 0; dy -= 0.04) {
                Vector3d l = e.body.toLocal(new Vector3d(a.getX() + dx, a.getY() + dy, a.getZ() + dz), new Vector3d());
                boolean inside = false;
                for (Part q : e.body.parts) inside |= !q.leaf && !q.gone && q.contains(l.x, l.y, l.z, 0);
                if (!inside) break;
                in = Math.max(in, 1 - dy);
            }
        }
        return in;
    }

    // Велика ялина з кроною впала на горби, її видовбали з кінця — лежить там само
    @GameTest(template = "arena", batch = "hollow_giant", timeoutTicks = 900)
    public static void hollowGiantStays(GameTestHelper h) {
        BlockPos b = HungryCowGiantTests.spruce(h, true, 18, 3);
        var lvl = h.getLevel();
        Map<BlockPos, net.minecraft.world.level.block.state.BlockState> was = new HashMap<>();
        for (int x = 3; x < 30; x++) for (int z = -8; z < 10; z++) {
            int up = (int) (com.gigongibus.hungrycows.fell.Notch.noise(Math.floorDiv(x, 3), Math.floorDiv(z, 3), 5) * 2.6F);
            for (int y = 0; y < 4; y++) {
                BlockPos q = b.offset(x, y, z);
                was.put(q, lvl.getBlockState(q));
                lvl.setBlock(q, y < up ? Blocks.DIRT.defaultBlockState() : Blocks.AIR.defaultBlockState(), 2);
            }
        }
        WoodBodyEntity e = com.gigongibus.hungrycows.fell.Felling.fellAt(lvl, b, Direction.EAST);
        StringBuilder s = new StringBuilder();
        double[] v = new double[3];
        h.runAfterDelay(300, () -> {
            int i = 0;
            while (e.body.parts.get(i).leaf || BodyChop.pieceOf(e.body.parts.get(i)).heart == 0) i++;
            Map<Integer, WoodPiece> now = new HashMap<>();
            List<Hollow.Member> all = Hollow.of(e.body, i);
            v[0] = sunk(e);
            v[1] = e.body.comWorld(new Vector3d()).y;
            s.append(String.format("ціла %.1f т, колод %d, зайшло %.2f, спить %s;", e.body.mass, all.size(), v[0], e.body.asleep));
            for (Hollow.Member m : all) {
                WoodPiece w = m.w().copy();
                w.sanded |= (byte) Hollow.inside(all, m);
                List<int[]> l = Hollow.cells(all, m, 1, Direction.DOWN);
                now.put(m.id(), l.isEmpty() ? w : w.carved(l, 0, true).get(0));
            }
            BodyChop.carved(e, now);
        });
        Vector3d[] butt = new Vector3d[2];
        h.runAfterDelay(301, () -> { butt[0] = e.body.toWorld(0, 0, 0, new Vector3d()); butt[1] = e.body.toWorld(0, 15, 0, new Vector3d()); e.body.asleep = false; e.body.still = 0; });
        h.runAfterDelay(380, () -> s.append(String.format(" після видовбування: комель %.3f, верхівка %.3f бл. по висоті, спить %s;", e.body.toWorld(0, 0, 0, new Vector3d()).y - butt[0].y, e.body.toWorld(0, 15, 0, new Vector3d()).y - butt[1].y, e.body.asleep)));
        for (int t = 400; t < 700; t += 20) h.runAfterDelay(t, () -> {
            e.body.asleep = false;
            e.body.still = 0;
            if (e.body.mass > 0) e.body.v.add(0.3, 0, 0.1);
            if (h.getTick() % 3 == 0) s.append(String.format(" %.2f", sunk(e)));
        });
        h.runAfterDelay(760, () -> {
            double in = sunk(e);
            LogUtils.getLogger().info("[тест] hollowGiantStays: {} стало {} т, зайшло {}, спить {}", s, e.body.mass, in, e.body.asleep);
            e.discard();
            was.forEach((q, st) -> lvl.setBlock(q, st, 2));
            HungryCowGiantTests.wipe(lvl, b);
            HungryCowFellTests.clear(h);
            h.assertTrue(in < v[0] + 0.1, "сів у землю: " + in);
            h.succeed();
        });
    }

    // Крізь видовбаний стовбур (прохід 30 × 30 пікселів, зріст гравця 1,8): лежить майже ніколи не рівно — нахилений і прокручений теж прохідний
    @GameTest(template = "arena", batch = "hollow_walk", timeoutTicks = 200)
    public static void walkInside(GameTestHelper h) { walk(h, new double[][]{ { 0, 0 }, { 4, 0 }, { 0, 6 }, { -4, 4 } }); }

    @GameTest(template = "arena", batch = "hollow_walk_tilt", timeoutTicks = 200)
    public static void walkInsideTilted(GameTestHelper h) { walk(h, new double[][]{ { 8, 0 }, { 0, 10 }, { 6, 6 }, { -8, 3 } }); }

    /** tilt — нахил уздовж стовбура й поворот довкола нього, градуси; зайшов ззовні через поріг стінки й вийшов далеко всередині */
    private static void walk(GameTestHelper h, double[][] tilt) {
        TestWorld.calm(h);
        int n = tilt.length;
        WoodBodyEntity[] e = new WoodBodyEntity[n];
        LivingEntity[] s = new LivingEntity[n];
        Vector3d[] hold = new Vector3d[n];
        for (int i = 0; i < n; i++) {
            Vec3 at = Vec3.atLowerCornerOf(h.absolutePos(new BlockPos(4, 4, 1 + i * 3)));
            e[i] = trunk(h, Direction.Axis.X, 7, 0, false, Direction.WEST, at);
            e[i].body.q.rotateZ(Math.toRadians(tilt[i][0])).rotateX(Math.toRadians(tilt[i][1]));
            e[i].body.updateWorld();
            hold[i] = new Vector3d(at.x, at.y, at.z);
            e[i].body.pos.set(hold[i]);
            s[i] = new net.minecraft.world.entity.monster.Zombie(EntityType.ZOMBIE, h.getLevel()) {        // розміром із гравця
                @Override public net.minecraft.world.entity.EntityDimensions getDimensions(net.minecraft.world.entity.Pose p) { return net.minecraft.world.entity.EntityDimensions.scalable(0.6F, 1.8F); }
            };
            h.getLevel().addFreshEntity(s[i]);
            ((net.minecraft.world.entity.Mob) s[i]).setNoAi(true);
            s[i].setInvulnerable(true);
            s[i].refreshDimensions();
            // перед отвором: сходинка з блока під ногами, верх — біля порога
            Vector3d in = e[i].body.toWorld(0, 1, 1, new Vector3d());
            double low = in.y - 1 / Math.cos(Math.toRadians(tilt[i][1])) / Math.cos(Math.toRadians(tilt[i][0]));
            s[i].moveTo(in.x + 0.35, low + 0.35 * Math.tan(Math.toRadians(tilt[i][0])) + 0.08 + 0.3 * (Math.tan(Math.toRadians(Math.abs(tilt[i][0]))) + Math.tan(Math.toRadians(Math.abs(tilt[i][1])))), in.z);
        }
        double[] best = new double[n];
        for (int t = 1; t < 150; t++) h.runAfterDelay(t, () -> {
            for (int i = 0; i < n; i++) {
                e[i].body.asleep = true; e[i].body.asleepTicks = 0; e[i].body.v.zero(); e[i].body.w.zero();
                e[i].body.pos.set(hold[i]);
                best[i] = Math.max(best[i], e[i].body.toLocal(new Vector3d(s[i].getX(), s[i].getY() + 0.9, s[i].getZ()), new Vector3d()).x);
                if (best[i] > 6) continue;
                s[i].setDeltaMovement(0.12, -0.08, 0);
                s[i].move(net.minecraft.world.entity.MoverType.SELF, s[i].getDeltaMovement());
            }
        });
        h.runAfterDelay(152, () -> {
            String r = java.util.Arrays.toString(best);
            for (int i = 0; i < n; i++) { e[i].discard(); s[i].discard(); }
            LogUtils.getLogger().info("[тест] walkInside {}: {}", java.util.Arrays.deepToString(tilt), r);
            for (double b : best) h.assertTrue(b > 6, "не пройшов: " + r);
            h.succeed();
        });
    }
}
