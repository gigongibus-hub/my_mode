package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/** Як саме падає дерево (Fij, 1.01, відео): поволі відкривається зарубка → щораз швидше → гупнуло й лежить, не скаче */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowFallTests {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int WATCH = 260;                     // стільки тіків дивитись на кожне дерево

    @GameTest(template = "arena", batch = "fell_curve", timeoutTicks = 2400)
    public static void fallLikeVideo(GameTestHelper h) {
        var lvl = h.getLevel();
        for (int x = 0; x < 15; x++) for (int z = 0; z < 15; z++) if (x == 0 || z == 0 || x == 14 || z == 14) for (int y = 2; y < 5; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
        List<BlockPos> floor = new ArrayList<>();
        for (int x = -14; x < 42; x++) for (int z = -14; z < 29; z++) {
            BlockPos q = h.absolutePos(new BlockPos(x, 1, z));
            if (lvl.getBlockState(q).isAir()) { floor.add(q); lvl.setBlock(q, Blocks.STONE.defaultBlockState(), 2); }
        }
        String[] names = { "дуб", "ялина 8", "велика ялина 21", "темний дуб" };
        int[] n = { -1, 0 };
        WoodBodyEntity[] e = new WoodBodyEntity[1];
        double[] s = new double[6];                           // 0 — торкнулось (тік), 1 — найнижче після удару, 2 — найбільший підскок, 3 — 10°, 4 — 45°, 5 — найбільша швидкість
        StringBuilder log = new StringBuilder(), curve = new StringBuilder();
        List<String> bad = new ArrayList<>();
        BlockPos[] b = new BlockPos[1];
        h.onEachTick(() -> {
            if (n[0] >= names.length) return;
            if (e[0] != null) {
                var body = e[0].body;
                int t = n[1]++;
                double tilt = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, body.rot.get(1, 1)))));
                double high = body.toWorld(body.com.x, body.com.y, body.com.z, new Vector3d()).y - b[0].getY();
                if (s[3] == 0 && tilt > 10) s[3] = t;
                if (s[4] == 0 && tilt > 45) s[4] = t;
                s[5] = Math.max(s[5], body.w.length());
                if (s[0] == 0 && body.landed && tilt > 60) { s[0] = t; s[1] = high; }
                if (s[0] > 0) { s[1] = Math.min(s[1], high); s[2] = Math.max(s[2], high - s[1]); }
                if (t % 5 == 0 && (s[0] == 0 || t < s[0] + 50)) curve.append(String.format(" %.0f%s", tilt, body.hinged ? "" : "*"));
                if (t < WATCH && !e[0].isRemoved()) return;
                Vector3d butt = body.toWorld(0, 0, 0, new Vector3d());
                log.append(String.format("%n   %s (%.1f т): 10° за %.1f с, 45° за %.1f, на землі за %.1f; підскок %.2f; низ від пня %.1f бл. (висота %.1f); лежить %.0f°; найшвидше %.1f рад/с;%n      кожні 0,25 с:%s",
                        names[n[0]], body.mass, s[3] / 20, s[4] / 20, s[0] / 20, s[2], Math.hypot(butt.x - b[0].getX() - 0.5, butt.z - b[0].getZ() - 0.5), butt.y - b[0].getY(), tilt, s[5], curve));
                boolean giant = n[0] >= 2;
                double slow = s[3] / 20, half = s[4] / 20;
                if (slow < (giant ? 2.5 : 1.2) || slow > (giant ? 5 : 3)) bad.add(names[n[0]] + ": зруб відкривався " + slow + " с");
                if (half < (giant ? 4 : 2.2) || half > (giant ? 8 : 5)) bad.add(names[n[0]] + ": 45° за " + half + " с");
                if (s[2] > 0.15) bad.add(names[n[0]] + ": підскочило на " + s[2]);
                e[0] = null;
            }
            HungryCowGiantTests.wipe(lvl, h.absolutePos(new BlockPos(7, 2, 7)));
            if (++n[0] >= names.length) {
                LOG.info("[тест] fallLikeVideo:{}", log);
                HungryCowFellTests.clear(h);
                for (BlockPos q : floor) lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 2);
                if (bad.isEmpty()) h.succeed(); else h.fail(String.join("; ", bad));
                return;
            }
            n[1] = 0;
            java.util.Arrays.fill(s, 0);
            curve.setLength(0);
            b[0] = switch (n[0]) {
                case 0 -> HungryCowGiantTests.grow(h, TreeFeatures.OAK, 3);
                case 1 -> HungryCowGiantTests.spruce(h, false, 8, 3);
                case 2 -> HungryCowGiantTests.spruce(h, true, 21, 3);
                default -> HungryCowGiantTests.grow(h, TreeFeatures.DARK_OAK, 3);
            };
            e[0] = Felling.fellAt(lvl, b[0], Direction.EAST);
            if (e[0] == null) { bad.add(names[n[0]] + " не впало"); }
        });
    }

    private record Lane(String name, BlockPos b, WoodBodyEntity e, double[] s, StringBuilder way) {}

    private static final int ROLL_WATCH = 190, LANES = 4;

    @GameTest(template = "arena", batch = "fell_roll_flat", timeoutTicks = 1200)
    public static void heavyOnFlat(GameTestHelper h) { heavy(h, 0); }

    @GameTest(template = "arena", batch = "fell_roll_hills", timeoutTicks = 1200)
    public static void heavyOnHills(GameTestHelper h) { heavy(h, 1); }

    @GameTest(template = "arena", batch = "fell_roll_slope", timeoutTicks = 1200)
    public static void heavyOnSlope(GameTestHelper h) { heavy(h, 2); }

    /**
     * Fij (1.01): «додати тяжкість — іноді вони дивно котяться чи падають». Дерева падають на рівне, на горби, на схил (убік від себе): скільки після удару
     * перекотилось, розвернулось, проїхало, підскочило й коли лягло. ground: 0 — рівне, 1 — горби, 2 — схил
     */
    private static void heavy(GameTestHelper h, int ground) {
        var lvl = h.getLevel();
        TestWorld.calm(h);
        com.gigongibus.hungrycows.Wind.set(lvl, 0, true);
        BlockPos c = h.absolutePos(new BlockPos(7, 2, 7));
        java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> was = new java.util.HashMap<>();
        for (int x = -12; x < 31; x++) for (int z = -34; z < 35; z++) {
            int lane = Math.floorMod(z + 34, 17) - 8, up = 0;
            if (ground == 1) up = (int) (com.gigongibus.hungrycows.fell.Notch.noise(Math.floorDiv(x, 3), Math.floorDiv(z, 3), 5) * 2.6F);
            if (ground == 2) up = Math.max(0, (8 - lane) / 3);
            if (Math.abs(x) < 2 && (lane == 0 || lane == 1 || lane == -1)) up = ground == 2 ? 2 : 1;
            for (int y = -1; y < 9; y++) {
                BlockPos q = c.offset(x, y, z);
                var now = lvl.getBlockState(q);
                var to = y < up ? Blocks.DIRT.defaultBlockState() : Blocks.AIR.defaultBlockState();
                if (now != to) { was.put(q, now); lvl.setBlock(q, to, 2); }
            }
        }
        String[] names = { "дуб", "ялина 6", "ялина 9", "розлогий дуб", "дуб", "ялина 8", "велика 15", "темний дуб" };
        List<Lane> all = new ArrayList<>();
        int[] t = { 0, 0 };
        List<String> bad = new ArrayList<>();
        StringBuilder log = new StringBuilder();
        h.onEachTick(() -> {
            if (t[1] > 2) return;
            if (t[0]-- > 0) { for (Lane l : all) watch(l); return; }
            for (Lane l : all) {
                double[] s = l.s;
                log.append(String.format("%n   %s %.1f т: лягло %s, перекотилось %.0f°, розвернуло %.0f°, проїхало %.1f бл., підскок %.2f, заснуло через %.1f с; найшвидше котилось %.1f рад/с; нахил/висота:%s", l.name, s[8],
                        s[0] > 0 ? "за " + s[0] / 20 + " с" : "НІ", Math.toDegrees(s[1]), Math.toDegrees(s[2]), s[3], s[5], s[6] > 0 ? (s[6] - s[0]) / 20 : -1, s[7], l.way));
                if (Math.toDegrees(s[1]) > 45) bad.add(String.format("%s котилось на %.0f°", l.name, Math.toDegrees(s[1])));
                if (Math.toDegrees(s[2]) > 20) bad.add(String.format("%s розвернуло на %.0f°", l.name, Math.toDegrees(s[2])));
                if (s[5] > 0.35) bad.add(String.format("%s підскочило на %.2f", l.name, s[5]));
                if (s[0] > 0 && s[9] - s[0] > 75 && s[6] == 0) bad.add(l.name + " лежить і не заспокоюється");
                l.e.discard();
            }
            lvl.getEntitiesOfClass(WoodBodyEntity.class, new net.minecraft.world.phys.AABB(c).inflate(45)).forEach(WoodBodyEntity::discard);
            all.clear();
            if (t[1]++ == 2) {
                LOG.info("[тест] heavy {}:{}", new String[]{ "рівне", "горби", "схил" }[ground], log);
                was.forEach((q, st) -> lvl.setBlock(q, st, 2));
                HungryCowFellTests.clear(h);
                if (bad.isEmpty()) h.succeed(); else h.fail(String.join("; ", bad));
                return;
            }
            t[0] = ROLL_WATCH;
            for (int i = 0; i < LANES; i++) {
                int k = (t[1] - 1) * LANES + i;
                BlockPos b = c.offset(0, ground == 2 ? 2 : 1, -34 + 8 + 17 * i);
                for (BlockPos q : BlockPos.betweenClosed(b.offset(-9, 0, -8), b.offset(10, 30, 8))) if (HungryCowGiantTests.log(lvl.getBlockState(q)) || lvl.getBlockState(q).is(net.minecraft.tags.BlockTags.LEAVES)) lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 18);
                tree(lvl, b, names[k], k);
                WoodBodyEntity e = Felling.fellAt(lvl, b, Direction.EAST);
                if (e == null) { bad.add(names[k] + " не впало"); continue; }
                all.add(new Lane(names[k], b, e, new double[16], new StringBuilder()));
            }
        });
    }

    private static void watch(Lane l) {
        var b = l.e.body;
        double[] s = l.s;
        s[9]++;
        s[8] = Math.max(s[8], b.mass);
        if (l.e.isRemoved()) { if (s[6] == 0) s[6] = s[9]; return; }
        Vector3d trunk = new Vector3d(b.rot.getColumn(1, new Vector3d())), at = b.comWorld(new Vector3d());
        if (s[9] > 50 && s[9] % 4 == 0 && !b.asleep) l.way.append(String.format(" %.0f/%.1f%s", Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, trunk.y)))), at.y - l.b.getY(), b.hinged ? "" : "*"));
        if (s[0] == 0) {
            if (b.landed && b.rot.get(1, 1) < 0.5) { s[0] = s[9]; s[4] = at.y; s[10] = at.x; s[11] = at.z; }
            return;
        }
        s[1] += Math.abs(b.w.dot(trunk)) * 0.05;
        s[7] = Math.max(s[7], Math.abs(b.w.dot(trunk)));
        s[2] += Math.abs(b.w.y) * 0.05;
        s[3] = Math.max(s[3], Math.hypot(at.x - s[10], at.z - s[11]));
        s[4] = Math.min(s[4], at.y);
        s[5] = Math.max(s[5], at.y - s[4]);
        if (b.asleep) { if (s[6] == 0) s[6] = s[9]; } else s[6] = 0;
    }

    private static void tree(net.minecraft.server.level.ServerLevel lvl, BlockPos b, String name, int seed) {
        boolean big = name.startsWith("велика"), dark = name.startsWith("темний");
        for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) lvl.setBlock(b.offset(x, -1, z), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
        var key = big ? TreeFeatures.MEGA_SPRUCE : dark ? TreeFeatures.DARK_OAK : name.startsWith("ялина") ? TreeFeatures.SPRUCE : name.startsWith("розлогий") ? TreeFeatures.FANCY_OAK : TreeFeatures.OAK;
        var f = lvl.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.CONFIGURED_FEATURE).getHolderOrThrow(key).value();
        net.minecraft.world.level.levelgen.feature.ConfiguredFeature<?, ?> put = f;
        if (name.startsWith("ялина") || big) {
            int high = Integer.parseInt(name.substring(name.lastIndexOf(' ') + 1));
            var c = (net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration) f.config();
            put = new net.minecraft.world.level.levelgen.feature.ConfiguredFeature<>(net.minecraft.world.level.levelgen.feature.Feature.TREE, new net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration.TreeConfigurationBuilder(c.trunkProvider,
                    big ? new net.minecraft.world.level.levelgen.feature.trunkplacers.GiantTrunkPlacer(high, 0, 0) : new net.minecraft.world.level.levelgen.feature.trunkplacers.StraightTrunkPlacer(high, 0, 0), c.foliageProvider, c.foliagePlacer, c.minimumSize).ignoreVines().build());
        }
        for (int s = seed; s < seed + 30 && !HungryCowGiantTests.log(lvl.getBlockState(b)); s++) put.place(lvl, lvl.getChunkSource().getGenerator(), net.minecraft.util.RandomSource.create(s), b);
    }

    // Fij (1.01, фото): «блок чомусь здвинувся вперед» — товстий стовбур 2×2 рубають по колоді: лінія спільна, кінець рівний, нічого не стирчить
    @GameTest(template = "arena", batch = "trunk_thick", timeoutTicks = 200)
    public static void thickTrunkCutsEven(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(lvl, new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("thick".getBytes()), "thick"));
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_AXE));
        BlockPos a = h.absolutePos(new BlockPos(4, 2, 6));
        var X = Direction.Axis.X;
        var st = Blocks.SPRUCE_LOG.defaultBlockState().setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS, X);
        List<String> bad = new ArrayList<>();
        StringBuilder log = new StringBuilder();
        for (int mode = 0; mode < 3; mode++) {                    // 0 — фізичне, 1 — блоками, 2 — фізичне, одна колода зсунута (старий світ), розруб по стику
            var box = new net.minecraft.world.phys.AABB(a).inflate(10);
            lvl.getEntitiesOfClass(WoodBodyEntity.class, box).forEach(WoodBodyEntity::discard);
            WoodBodyEntity e;
            if (mode == 1) {
                for (int i = 0; i < 6; i++) for (int k = 0; k < 4; k++) { BlockPos q = a.offset(i, k / 2, k % 2); lvl.setBlock(q, st, 3); com.gigongibus.hungrycows.phys.FallenLogs.get(lvl).mark(q); }
                p.moveTo(a.getX() + 2.5, a.getY(), a.getZ() + 3.5);
                var r = com.gigongibus.hungrycows.chop.Chopping.chop(lvl, p, a.offset(2, 0, 1), 0, X, 7, 1F);
                var l = lvl.getEntitiesOfClass(WoodBodyEntity.class, box);
                l.removeIf(WoodBodyEntity::isRemoved);
                log.append(" блоками: перший удар ").append(r).append(", тіл ").append(l.size());
                if (l.size() != 1) { bad.add("блоками: після першого удару тіл " + l.size()); continue; }
                e = l.get(0);
            } else {
                var b = new com.gigongibus.hungrycows.phys.RigidBody();
                for (int i = 0; i < 6; i++) for (int k = 0; k < 4; k++)
                    b.parts.add(com.gigongibus.hungrycows.phys.Part.log(st, new Vector3d(i + (mode == 2 && k == 0 ? 0.25 : 0), k / 2, k % 2), null));
                b.pos.set(a.getX(), a.getY(), a.getZ());
                b.recompute();
                e = new WoodBodyEntity(lvl, b, WoodBodyEntity.TREE);
                lvl.addFreshEntity(e);
            }
            int[] aim = { 3, 11, 6, 14 };                         // куди цілиться на кожній колоді (пікс. третьої колоди ряду)
            for (int k = 0; k < (mode == 2 ? 1 : 4); k++) {
                var b = e.body;
                int part = -1;
                for (int i = 0; i < b.parts.size(); i++) {
                    var q = b.parts.get(i);
                    var at = b.toWorld(q.c.x, q.c.y, q.c.z, new Vector3d()).sub(a.getX(), a.getY(), a.getZ());
                    if (Math.abs(at.y - k / 2 - 0.5) < 0.2 && Math.abs(at.z - k % 2 - 0.5) < 0.2 && Math.abs(at.x - (mode == 2 ? 2.75 : 2 + aim[k] / 16.0)) <= q.h(0) + 1e-3) part = i;
                }
                if (part < 0) { bad.add("режим " + mode + ": не знайшлась колода " + k); break; }
                int[] same = com.gigongibus.hungrycows.phys.BodyChop.sameCut(b, part, X, aim[k]);
                if (mode == 1 && k == 1) { log.append(" (перша вже)"); if (same == null) continue; }
                int i = same == null ? part : same[0], at = mode == 2 ? 16 : same == null ? aim[k] : same[1];
                p.moveTo(a.getX() + 2.5, a.getY(), a.getZ() + 3.5);
                var r = com.gigongibus.hungrycows.phys.BodyChop.chop(lvl, p, e, i, X, at, 1F);
                log.append(String.format(" %d:%s@%d", k, r, at));
                var l = lvl.getEntitiesOfClass(WoodBodyEntity.class, box);
                l.removeIf(WoodBodyEntity::isRemoved);
                if (l.size() != 1) break;
                e = l.get(0);
            }
            var l = lvl.getEntitiesOfClass(WoodBodyEntity.class, box);
            l.removeIf(WoodBodyEntity::isRemoved);
            log.append("; тіл ").append(l.size());
            if (l.size() != 2) bad.add("режим " + mode + ": тіл " + l.size());
            double vol = 0;
            for (var b : l) {
                double[] lo = new double[4], hi = new double[4];
                java.util.Arrays.fill(lo, 99); java.util.Arrays.fill(hi, -99);
                double z0 = b.body.parts.stream().mapToDouble(q -> q.c.z).min().orElse(0), y0 = b.body.parts.stream().mapToDouble(q -> q.c.y).min().orElse(0);
                for (var q : b.body.parts) { int k = (int) (Math.round(q.c.y - y0) * 2 + Math.round(q.c.z - z0)); lo[k] = Math.min(lo[k], q.c.x - q.h(0)); hi[k] = Math.max(hi[k], q.c.x + q.h(0)); vol += q.vol; }
                log.append(String.format(" [%.2f…%.2f %.2f…%.2f %.2f…%.2f %.2f…%.2f]", lo[0], hi[0], lo[1], hi[1], lo[2], hi[2], lo[3], hi[3]));
                double dl = java.util.Arrays.stream(lo).max().getAsDouble() - java.util.Arrays.stream(lo).min().getAsDouble(), dh = java.util.Arrays.stream(hi).max().getAsDouble() - java.util.Arrays.stream(hi).min().getAsDouble();
                if (Math.min(dl, dh) > 0.01 || mode != 2 && Math.max(dl, dh) > 0.01) bad.add("режим " + mode + ": кінець нерівний " + dl + " " + dh);
            }
            if (Math.abs(vol - 24) > 0.01) bad.add("режим " + mode + ": дерева " + vol + " з 24");
        }
        LOG.info("[тест] thickTrunkCutsEven:{}", log);
        lvl.getEntitiesOfClass(WoodBodyEntity.class, new net.minecraft.world.phys.AABB(a).inflate(10)).forEach(WoodBodyEntity::discard);
        HungryCowFellTests.clear(h);
        if (bad.isEmpty()) h.succeed(); else h.fail(String.join("; ", bad));
    }

    // Fij (1.01): «і з малими» — відрубане не котиться схилом і довго не борсається
    @GameTest(template = "arena", batch = "fell_roll_small", timeoutTicks = 260)
    public static void smallPiecesDontRoll(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        for (int x = 1; x < 14; x++) for (int z = 1; z < 14; z++) for (int y = 2; y < 2 + (13 - z) / 3; y++) h.setBlock(new BlockPos(x, y, z), Blocks.DIRT);
        int[][] size = { { 16, 16, 16 }, { 16, 8, 16 }, { 16, 8, 8 }, { 8, 16, 16 }, { 16, 4, 4 } };
        record One(WoodBodyEntity e, double[] s, Vector3d from) {}
        List<One> all = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            BlockPos w = h.absolutePos(new BlockPos(2 + i * 5 / 2, 7, 2));
            var w0 = com.gigongibus.hungrycows.chop.WoodPiece.whole(Direction.Axis.X, true, false, "spruce");
            w0.sx = size[i][0]; w0.sy = size[i][1]; w0.sz = size[i][2];
            var e = WoodBodyEntity.spawnPiece(lvl, w0, new Vector3d(w.getX(), w.getY(), w.getZ()), new Vector3d(0, 0, 1.5), new Vector3d(5, 0, 0));
            all.add(new One(e, new double[4], new Vector3d(w.getX(), w.getY(), w.getZ())));
        }
        h.onEachTick(() -> {
            for (One o : all) {
                var b = o.e.body;
                if (o.e.isRemoved() || b.asleep) { if (o.s[1] == 0) o.s[1] = o.s[3]; continue; }
                o.s[3]++;
                if (b.landed) o.s[0] += Math.abs(b.w.dot(b.rot.getColumn(0, new Vector3d()))) / 20;
                o.s[2] = b.comWorld(new Vector3d()).z - o.from.z;
            }
        });
        h.runAfterDelay(200, () -> {
            StringBuilder log = new StringBuilder();
            List<String> bad = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                double[] s = all.get(i).s;
                log.append(String.format("%n   %d×%d×%d: перекотилось %.0f°, проїхало %.1f бл., лягло за %.1f с", size[i][0], size[i][1], size[i][2], Math.toDegrees(s[0]), s[2], s[1] / 20));
                if (Math.toDegrees(s[0]) > 200) bad.add("котиться " + i);
                if (s[1] == 0 || s[1] > 120) bad.add("не заспокоюється " + i);
                all.get(i).e.discard();
            }
            LOG.info("[тест] smallPiecesDontRoll:{}", log);
            HungryCowFellTests.clear(h);
            if (bad.isEmpty()) h.succeed(); else h.fail(String.join("; ", bad));
        });
    }
}
