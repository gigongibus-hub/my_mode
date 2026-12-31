package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.fell.FellingCutBlockEntity;
import com.gigongibus.hungrycows.fell.TreeShape;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/** Велетні (Fij, 30.12): велика ялина й темний дуб — стовбур 2×2 рубається сокирою як один */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowGiantTests {
    private static final Logger LOG = LogUtils.getLogger();

    static BlockPos grow(GameTestHelper h, ResourceKey<ConfiguredFeature<?, ?>> kind, int seed) {
        TestWorld.calm(h);
        com.gigongibus.hungrycows.Wind.set(h.getLevel(), 0, true);
        HungryCowFellTests.clear(h);
        BlockPos b = h.absolutePos(new BlockPos(7, 2, 7));
        ServerLevel lvl = h.getLevel();
        wipe(lvl, b);
        for (int x = -1; x < 3; x++) for (int z = -1; z < 3; z++) lvl.setBlock(b.offset(x, -1, z), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
        for (int s = seed; s < seed + 30 && !log(lvl.getBlockState(b)); s++)
            lvl.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getHolderOrThrow(kind).value().place(lvl, lvl.getChunkSource().getGenerator(), RandomSource.create(s), b);
        return b;
    }

    /** Смерека з рівно таким стовбуром: велика (2 × 2, у грі 13–29 колод) або звичайна (5–10) */
    static BlockPos spruce(GameTestHelper h, boolean big, int high, int seed) {
        BlockPos b = grow(h, big ? net.minecraft.data.worldgen.features.TreeFeatures.MEGA_SPRUCE : net.minecraft.data.worldgen.features.TreeFeatures.SPRUCE, seed);
        ServerLevel lvl = h.getLevel();
        wipe(lvl, b);
        var was = (net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration) lvl.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                .getHolderOrThrow(big ? net.minecraft.data.worldgen.features.TreeFeatures.MEGA_SPRUCE : net.minecraft.data.worldgen.features.TreeFeatures.SPRUCE).value().config();
        var trunk = big ? new net.minecraft.world.level.levelgen.feature.trunkplacers.GiantTrunkPlacer(high, 0, 0) : new net.minecraft.world.level.levelgen.feature.trunkplacers.StraightTrunkPlacer(high, 0, 0);
        var now = new net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration.TreeConfigurationBuilder(was.trunkProvider, trunk, was.foliageProvider, was.foliagePlacer, was.minimumSize).ignoreVines().build();
        for (int s = seed; s < seed + 30 && !log(lvl.getBlockState(b)); s++)
            new ConfiguredFeature<>(net.minecraft.world.level.levelgen.feature.Feature.TREE, now).place(lvl, lvl.getChunkSource().getGenerator(), RandomSource.create(s), b);
        return b;
    }

    static boolean log(BlockState s) { return s.is(Blocks.SPRUCE_LOG) || s.is(Blocks.DARK_OAK_LOG) || s.is(Blocks.OAK_LOG) || s.is(Felling.FELLING_CUT.get()); }

    static int logs(ServerLevel lvl, BlockPos b) {
        int n = 0;
        for (BlockPos q : BlockPos.betweenClosed(b.offset(-7, 0, -7), b.offset(8, 34, 8))) if (log(lvl.getBlockState(q))) n++;
        return n;
    }

    static List<WoodBodyEntity> bodies(ServerLevel lvl, BlockPos b) { return lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(b).inflate(34, 40, 34)); }

    static void wipe(ServerLevel lvl, BlockPos b) {
        bodies(lvl, b).forEach(WoodBodyEntity::discard);
        for (BlockPos q : BlockPos.betweenClosed(b.offset(-9, 0, -9), b.offset(10, 36, 10))) {
            BlockState s = lvl.getBlockState(q);
            if (log(s) || s.is(net.minecraft.tags.BlockTags.LEAVES)) lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 18);
        }
    }

    /** Стає за 2,2 бл. від середини стовбура й дивиться в неї */
    static void around(Player p, BlockPos b, double a) {
        p.moveTo(b.getX() + 1 + Math.cos(a) * 2.2, b.getY(), b.getZ() + 1 + Math.sin(a) * 2.2, (float) Math.toDegrees(Math.atan2(Math.cos(a), -Math.sin(a))), 30);
    }

    /** Колода велетня, найближча до гравця */
    static BlockPos nearest(Player p, BlockPos b) {
        BlockPos best = b;
        for (int i = 1; i < 4; i++) if (b.offset(i & 1, 0, i >> 1).getCenter().distanceToSqr(p.position()) < best.getCenter().distanceToSqr(p.position())) best = b.offset(i & 1, 0, i >> 1);
        return best;
    }

    static FellingCutBlockEntity be(ServerLevel lvl, BlockPos p) { return lvl.getBlockEntity(p) instanceof FellingCutBlockEntity f ? f : null; }

    /** Різниця поверхні зрубу на стику сусідніх колод (пікс.) — має бути 0 */
    static float seam(ServerLevel lvl, BlockPos b) {
        float worst = 0;
        FellingCutBlockEntity[] q = new FellingCutBlockEntity[4];
        for (int i = 0; i < 4; i++) q[i] = be(lvl, b.offset(i & 1, 0, i >> 1));
        for (int part = 0; part < 2; part++) for (int k = 0; k <= 16; k++) for (int j = 0; j < 2; j++) {
            float[] w = q[j * 2].cuts().get(0).profile()[part], e = q[j * 2 + 1].cuts().get(0).profile()[part], n = q[j].cuts().get(0).profile()[part], s = q[j + 2].cuts().get(0).profile()[part];
            worst = Math.max(worst, Math.max(Math.abs(w[k * 17 + 16] - e[k * 17]), Math.abs(n[16 * 17 + k] - s[k])));
        }
        return worst;
    }

    /** Рубає залізною сокирою повними ударами: з одного боку, з двох і по колу */
    private static void chop(GameTestHelper h, ResourceKey<ConfiguredFeature<?, ?>> kind, String name) {
        ServerLevel lvl = h.getLevel();
        Player p = HungryCowFellTests.axePlayer(h);
        StringBuilder out = new StringBuilder();
        boolean ok = true;
        for (int way = 0; way < 3; way++) {
            BlockPos b = grow(h, kind, 1 + way);
            int all = logs(lvl, b), hits = 0;
            float seam = 0;
            long t0 = System.nanoTime();
            Chopping.Result r = Chopping.Result.NONE;
            float at100 = 0;
            while (hits < 700 && r != Chopping.Result.CLEAN) {
                double a = way == 0 ? 0 : way == 1 ? hits % 120 < 80 ? 0 : Math.PI : hits * 0.15;
                around(p, b, a);
                r = Chopping.chop(lvl, p, nearest(p, b), 0, Direction.Axis.Y, 8, 1F);
                hits++;
                if (hits % 50 == 0 && r != Chopping.Result.CLEAN) seam = Math.max(seam, seam(lvl, b));
                if (hits == 100 && be(lvl, b) != null) at100 = be(lvl, b).depth();
            }
            double ms = (System.nanoTime() - t0) / 1e6 / hits;
            int left = logs(lvl, b), stumps = 0, leaves = 0;
            for (int i = 0; i < 4; i++) { var f = be(lvl, b.offset(i & 1, 0, i >> 1)); if (f != null && f.felled()) stumps++; }
            for (BlockPos q : BlockPos.betweenClosed(b.offset(-9, 0, -9), b.offset(10, 36, 10))) if (lvl.getBlockState(q).is(net.minecraft.tags.BlockTags.LEAVES)) leaves++;
            var l = bodies(lvl, b);
            int whole = 0, butts = 0;                                    // жодна чверть над зарубкою не лишилась цілою (без зрубу)
            for (WoodBodyEntity e : l) for (Part q : e.body.parts) if (q.kind != Part.BLOCK) { butts++; if (q.piece.carve == null && q.piece.sy < 16) whole++; }
            double dir = l.isEmpty() ? -9 : l.get(0).body.fallDir.x;
            out.append(String.format("%n  %s: колод %d, ударів %d (~%.1f хв), після 100 — %.1f з 12, лишилось колод %d (пнів %d), листя %d, тіл %d, падає по x %.2f, обрубків %d (цілих %d), стик %.3f, %.1f мс/удар",
                    new String[]{ "з одного боку", "з двох", "по колу" }[way], all, hits, hits * 1.7 / 60, at100, left, stumps, leaves, l.size(), dir, butts, whole, seam, ms));
            ok &= r == Chopping.Result.CLEAN && hits > 170 && hits < 420 && stumps == 4 && left == 4 && l.size() == 1 && leaves == 0 && whole == 0 && butts >= 1 && seam < 0.001 && (way > 1 || dir > 0.8);
            wipe(lvl, b);
        }
        LOG.info("[тест] велетень {}:{}", name, out);
        HungryCowFellTests.clear(h);
        h.assertTrue(ok, name + out);
        h.succeed();
    }

    @GameTest(template = "arena", batch = "giant_spruce", timeoutTicks = 100)
    public static void giantSpruceByAxe(GameTestHelper h) { chop(h, TreeFeatures.MEGA_SPRUCE, "ялина"); }

    @GameTest(template = "arena", batch = "giant_dark", timeoutTicks = 100)
    public static void giantDarkOakByAxe(GameTestHelper h) { chop(h, TreeFeatures.DARK_OAK, "темний дуб"); }

    /** Пень велетня рубається далі одним кругляком; зламали одну колоду з 4 — дерево стоїть; збереження тримає зарубку; наполовину підрубане не падає за 4 хв */
    @GameTest(template = "arena", batch = "giant_rest", timeoutTicks = 400)
    public static void giantStumpAndHold(GameTestHelper h) {
        ServerLevel lvl = h.getLevel();
        Player p = HungryCowFellTests.axePlayer(h);
        BlockPos b = grow(h, TreeFeatures.MEGA_SPRUCE, 3);
        // одну з 4 зламали
        var gone = new net.minecraftforge.event.level.BlockEvent.BreakEvent(lvl, b, lvl.getBlockState(b), p);
        p.getAbilities().instabuild = true;
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(gone);
        lvl.setBlock(b, Blocks.AIR.defaultBlockState(), 3);
        p.getAbilities().instabuild = false;
        WoodBodyEntity[] falling = { null };
        int[] ticks = { 0 };
        h.onEachTick(() -> { if (falling[0] != null && ticks[0] == 0 && falling[0].body.landed) ticks[0] = (int) h.getTick(); });
        h.runAfterDelay(5, () -> {
            boolean stands = bodies(lvl, b).isEmpty();
            around(p, b, 0);
            for (int i = 0; i < 60; i++) Chopping.chop(lvl, p, nearest(p, b), 0, Direction.Axis.Y, 9, 1F);
            FellingCutBlockEntity f = be(lvl, b.offset(1, 0, 0));
            float d = f == null ? 0 : f.depth();
            var copy = new FellingCutBlockEntity(b, Felling.FELLING_CUT.get().defaultBlockState());
            copy.load(f.getUpdateTag());
            boolean saved = copy.quadrant() == f.quadrant() && copy.depth() == d && java.util.Arrays.equals(copy.cuts().get(0).profile()[0], f.cuts().get(0).profile()[0]);
            WoodBodyEntity tree = Felling.fellAt(lvl, b.offset(1, 0, 0), Direction.EAST);
            int stumps = 0;
            for (int i = 0; i < 4; i++) { var g = be(lvl, b.offset(i & 1, 0, i >> 1)); if (g != null && g.felled()) stumps++; }
            int st = stumps;
            falling[0] = tree;
            long t0 = h.getTick();
            h.runAfterDelay(240, () -> {
                double tilt = tree == null ? 0 : Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, tree.body.rot.get(1, 1)))));
                bodies(lvl, b).forEach(WoodBodyEntity::discard);
                BlockPos s = b.offset(1, 0, 0);
                int hits = 0;
                Chopping.Result r = Chopping.Result.NONE;
                around(p, b, 0);
                int was = be(lvl, s).to();
                while (hits < 500 && r != Chopping.Result.CLEAN) { hits++; r = Chopping.chop(lvl, p, s, 0, Direction.Axis.Y, 4, 1F); }
                var l = bodies(lvl, b);
                int parts = l.isEmpty() ? 0 : l.get(0).body.parts.size();
                LOG.info("[тест] giantStumpAndHold: без однієї колоди стоїть {}, глибина після 60 ударів {}, збереглось {}, пнів {}, торкнулось землі через {} тіків, нахил {}, пень {} → {} за {} ударів, кругляк з {} частин ({} тіл)",
                        stands, d, saved, st, ticks[0] - t0, (int) tilt, was, be(lvl, s).to(), hits, parts, l.size());
                wipe(lvl, b);
                HungryCowFellTests.clear(h);
                h.assertTrue(stands && saved && st == 3 && tilt > 60 && r == Chopping.Result.CLEAN && parts >= 1 && parts <= 3 && l.size() == 1, "велетень: стоїть " + stands + ", збереглось " + saved + ", пнів " + st + ", нахил " + tilt + ", пень " + r + " " + parts);
                h.succeed();
            });
        });
    }

    /** Fij (31.12): «у креативі прибрав блоки знизу — дірка крізь дерево», «зрубати рукою — розпадається на пару міні-дерев» */
    private static void byHand(GameTestHelper h, ResourceKey<ConfiguredFeature<?, ?>> kind, String name) {
        ServerLevel lvl = h.getLevel();
        Player p = HungryCowFellTests.axePlayer(h);
        BlockPos b = grow(h, kind, 5);
        int all = logs(lvl, b);
        int[] stands = new int[4];
        for (int i = 0; i < 4; i++) {                                    // по одній колоді знизу, раз на 5 тіків
            int k = i;
            h.runAfterDelay(1 + i * 5, () -> { if (log(lvl.getBlockState(b.offset(k & 1, 0, k >> 1)))) byCreative(lvl, p, b.offset(k & 1, 0, k >> 1)); });
            h.runAfterDelay(5 + i * 5, () -> stands[k] = bodies(lvl, b).size());
        }
        h.runAfterDelay(200, () -> {
            var l = bodies(lvl, b);
            int up = 0, most = 0, sum = 0;
            for (BlockPos q : BlockPos.betweenClosed(b.offset(-7, 1, -7), b.offset(8, 34, 8))) if (log(lvl.getBlockState(q))) up++;
            for (WoodBodyEntity e : l) { int n = 0; for (Part q : e.body.parts) if (q.kind == Part.BLOCK && !q.leaf && !q.gone) n++; most = Math.max(most, n); sum += n; }
            String msg = String.format("%s руками: колод %d, тіл після кожної зламаної %s, наприкінці тіл %d, найбільше — %d колод, разом %d, у світі вище лишилось %d", name, all, java.util.Arrays.toString(stands), l.size(), most, sum, up);
            LOG.info("[тест] {}", msg);
            // з двома вибраними колодами рубають усе ще один стовбур
            wipe(lvl, b);
            grow(h, kind, 5);
            for (int k = 0; k < 2; k++) lvl.setBlock(b.offset(k, 0, 0), Blocks.AIR.defaultBlockState(), 3);
            BlockPos at = b.offset(0, 0, 1);
            p.moveTo(at.getX() - 1.2, at.getY(), at.getZ() + 0.5, -90, 30);
            Chopping.Result r = Chopping.Result.NONE;
            int hits = 0, giants = 0;
            while (hits < 6) { hits++; r = Chopping.chop(lvl, p, at, 0, Direction.Axis.Y, 13, 1F); }
            for (int k = 0; k < 2; k++) { var f = be(lvl, at.offset(k, 0, 0)); if (f != null && f.giant() && f.depth() > 8) giants++; }
            while (hits < 500 && r != Chopping.Result.CLEAN) { hits++; r = Chopping.chop(lvl, p, at, 0, Direction.Axis.Y, 13, 1F); }
            var two = bodies(lvl, b);
            int rest = 0;
            for (BlockPos q : BlockPos.betweenClosed(b.offset(-7, 1, -7), b.offset(8, 34, 8))) if (log(lvl.getBlockState(q))) rest++;
            String m2 = String.format("%s без 2 колод: одна зарубка на обох %d, упало за %d ударів, тіл %d, вище лишилось колод %d", name, giants, hits, two.size(), rest);
            LOG.info("[тест] {}", m2);
            wipe(lvl, b);
            HungryCowFellTests.clear(h);
            h.assertTrue(stands[0] == 0 && stands[1] == 0 && stands[2] == 1 && l.size() == 1 && up == 0, msg);
            h.assertTrue(giants == 2 && r == Chopping.Result.CLEAN && two.size() == 1 && rest == 0, m2);
            h.succeed();
        });
    }

    private static void byCreative(ServerLevel lvl, Player p, BlockPos q) {
        p.getAbilities().instabuild = true;
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new net.minecraftforge.event.level.BlockEvent.BreakEvent(lvl, q, lvl.getBlockState(q), p));
        lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 3);
        p.getAbilities().instabuild = false;
    }

    @GameTest(template = "arena", batch = "giant_hand_spruce", timeoutTicks = 260)
    public static void spruceByHand(GameTestHelper h) { byHand(h, TreeFeatures.MEGA_SPRUCE, "ялина"); }

    @GameTest(template = "arena", batch = "giant_hand_dark", timeoutTicks = 260)
    public static void darkOakByHand(GameTestHelper h) { byHand(h, TreeFeatures.DARK_OAK, "темний дуб"); }

    /** Fij (31.12): «таке дерево чомусь не рушить цілі дома, а воно гігантське — і кам'яний розіб'є»; звичайний дуб — камінь ні, як і було */
    private static void house(GameTestHelper h, ResourceKey<ConfiguredFeature<?, ?>> kind, String name, boolean giant) {
        ServerLevel lvl = h.getLevel();
        BlockPos b = grow(h, kind, giant ? 5 : 1);
        List<BlockPos> floor = new ArrayList<>(), house = new ArrayList<>();
        for (int x = -9; x < 34; x++) for (int z = -14; z < 16; z++) {
            for (int y = 0; y < 4; y++) if (lvl.getBlockState(b.offset(x, y, z)).is(Blocks.GLASS)) lvl.setBlock(b.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
            BlockPos q = b.offset(x, -1, z);
            if (lvl.getBlockState(q).isAir()) { floor.add(q); lvl.setBlock(q, Blocks.STONE.defaultBlockState(), 2); }
        }
        int x0 = kind == TreeFeatures.MEGA_SPRUCE ? 7 : 3, x1 = x0 + 7;
        for (BlockPos q : BlockPos.betweenClosed(b.offset(x0, 0, -4), b.offset(x1, giant ? 4 : 7, 5))) if (lvl.getBlockState(q).is(net.minecraft.tags.BlockTags.LEAVES)) lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 18);
        for (int x = x0; x <= x1; x++) for (int z = -3; z <= 4; z++) for (int y = 0; y < 5; y++) {
            boolean ex = x == x0 || x == x1, ez = z == -3 || z == 4;
            BlockState s = y == 4 ? Blocks.OAK_PLANKS.defaultBlockState() : ex && ez ? Blocks.OAK_LOG.defaultBlockState() : ex || ez ? Blocks.COBBLESTONE.defaultBlockState() : null;
            if (s == null) continue;
            BlockPos q = b.offset(x, y, z);
            lvl.setBlock(q, s, 2);
            house.add(q);
        }
        WoodBodyEntity tree = Felling.fellAt(lvl, b, Direction.EAST);
        long[] worst = { 0, System.nanoTime() };
        h.onEachTick(() -> { long t = System.nanoTime(); worst[0] = Math.max(worst[0], t - worst[1]); worst[1] = t; });
        h.runAfterDelay(330, () -> {
            int stone = 0, stones = 0, roof = 0, roofs = 0, post = 0;
            for (BlockPos q : house) {
                BlockState s = lvl.getBlockState(q);
                int y = q.getY() - b.getY();
                boolean corner = (q.getX() == b.getX() + x0 || q.getX() == b.getX() + x1) && (q.getZ() == b.getZ() - 3 || q.getZ() == b.getZ() + 4);
                if (y == 4) { roofs++; if (!s.is(Blocks.OAK_PLANKS)) roof++; }
                else if (corner) { if (!s.is(Blocks.OAK_LOG)) post++; }
                else { stones++; if (!s.is(Blocks.COBBLESTONE)) stone++; }
            }
            double tilt = tree == null ? 0 : Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, tree.body.rot.get(1, 1)))));
            int falling = lvl.getEntitiesOfClass(net.minecraft.world.entity.item.FallingBlockEntity.class, new AABB(b).inflate(34)).size();
            String msg = String.format("%s на хату: маса %.0f, зламано каменю %d/%d, даху %d/%d, колод-стовпів %d/16, нахил %.0f, тіл %d, ще падає %d, найдовший тік %d мс", name, tree == null ? 0 : tree.body.mass,
                    stone, stones, roof, roofs, post, tilt, bodies(lvl, b).size(), falling, worst[0] / 1000000);
            LOG.info("[тест] {}", msg);
            for (BlockPos q : BlockPos.betweenClosed(b.offset(-9, 0, -14), b.offset(34, 36, 16))) if (!lvl.getBlockState(q).isAir()) lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 18);
            floor.forEach(q -> lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 2));
            bodies(lvl, b).forEach(WoodBodyEntity::discard);
            lvl.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(b).inflate(40)).forEach(net.minecraft.world.entity.Entity::discard);
            // велика ялина прорубує смугу до землі, але не всю хату; темний дуб (легший і низький) на кам'яну лише спирається
            boolean spruce = kind == TreeFeatures.MEGA_SPRUCE;
            h.assertTrue(!giant ? stone == 0 : spruce ? stone * 10 >= stones && stone * 2 <= stones && roof * 5 >= roofs && tilt > 75 : stone * 4 <= stones && tilt > 5, msg);
            h.succeed();
        });
    }

    @GameTest(template = "arena", batch = "giant_house_spruce", timeoutTicks = 400)
    public static void spruceCrushesHouse(GameTestHelper h) { house(h, TreeFeatures.MEGA_SPRUCE, "ялина", true); }

    @GameTest(template = "arena", batch = "giant_house_dark", timeoutTicks = 400)
    public static void darkOakCrushesHouse(GameTestHelper h) { house(h, TreeFeatures.DARK_OAK, "темний дуб", true); }

    @GameTest(template = "arena", batch = "giant_house_oak", timeoutTicks = 400)
    public static void oakSparesStoneHouse(GameTestHelper h) { house(h, TreeFeatures.OAK, "звичайний дуб", false); }

    /** Fij (31.12): команда «сила сокири» — 100 валить будь-що одним ударом, 1 — як у виживанні */
    @GameTest(template = "arena", batch = "giant_power", timeoutTicks = 100)
    public static void axeStrength(GameTestHelper h) throws Exception {
        ServerLevel lvl = h.getLevel();
        Player p = HungryCowFellTests.axePlayer(h);
        StringBuilder out = new StringBuilder();
        boolean ok = true;
        var kinds = List.of(TreeFeatures.OAK, TreeFeatures.FANCY_OAK, TreeFeatures.SPRUCE, TreeFeatures.MEGA_SPRUCE, TreeFeatures.DARK_OAK);
        for (int strong : new int[]{ 1, 10, 50, 100 }) for (int i = 0; i < kinds.size(); i++) {
            if (strong == 1 && i >= 3) continue;                         // велетні по-виживанському — окремі тести
            BlockPos b = grow(h, kinds.get(i), 3);
            lvl.getServer().getCommands().getDispatcher().execute("hungrycows axe " + strong, p.createCommandSourceStack().withPermission(4).withSuppressedOutput());
            Chopping.Result r = Chopping.Result.NONE;
            int hits = 0;
            while (hits < 300 && r != Chopping.Result.CLEAN) { hits++; around(p, b, 0); r = Chopping.chop(lvl, p, nearestLog(lvl, p, b), 0, Direction.Axis.Y, 8, strong == 100 ? 0.1F : 1F); }
            var l = bodies(lvl, b);
            out.append(String.format("сила %d, дерево %d: %d уд., тіл %d; ", strong, i, hits, l.size()));
            ok &= l.size() == 1 && (strong == 100 ? hits == 1 : strong > 1 || hits > 12);
            wipe(lvl, b);
        }
        HungryCowFellTests.clear(h);
        LOG.info("[тест] axeStrength: {}", out);
        h.assertTrue(ok, out.toString());
        h.succeed();
    }

    private static BlockPos nearestLog(ServerLevel lvl, Player p, BlockPos b) {
        BlockPos n = nearest(p, b);
        return log(lvl.getBlockState(n)) ? n : b;
    }
}
