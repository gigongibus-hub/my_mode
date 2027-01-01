package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.Wind;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.fell.AxeStuck;
import net.minecraft.server.level.ServerLevel;
import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.fell.FellingCutBlockEntity;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

/** Падіння дерева (Fij, 19.11): зарубка, падіння в бік зарубки, руйнування за вагою, удар по істотах, колоди на землі */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowFellTests {
    private static final Logger LOG = LogUtils.getLogger();

    /** Справжній дуб, як росте у світі (ванільне «дерево дуба»), на траві */
    static boolean growOak(GameTestHelper h, BlockPos rel, long seed) {
        BlockPos abs = h.absolutePos(rel);
        h.getLevel().setBlock(abs.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
        var feat = h.getLevel().registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getHolderOrThrow(TreeFeatures.OAK).value();
        return feat.place(h.getLevel(), h.getLevel().getChunkSource().getGenerator(), RandomSource.create(seed), abs);
    }

    // 1. Дуб: удари сокирою по стовбуру (горизонтально) — зарубка; ~¾ — падає в бік гравця (зарубки), ламає паркан на шляху,
    //    б'є свиню, лягає: колоди лежать на землі, лишився пень
    @GameTest(template = "arena", batch = "fell", timeoutTicks = 700)
    public static void oakFallsTowardNotch(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        BlockPos base = new BlockPos(3, 2, 7);
        boolean grown = growOak(h, base, 7);
        var p = net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(h.getLevel());
        Vec3 c = Vec3.atCenterOf(h.absolutePos(base));
        p.moveTo(c.x + 2.5, c.y, c.z, 90, 10);                         // гравець на схід від дерева — зарубка зі сходу
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        boolean trunk = Felling.isTrunk(h.getLevel(), h.absolutePos(base));
        BlockPos fence = new BlockPos(7, 2, 7);
        for (int dz = -3; dz <= 3; dz++) h.setBlock(fence.offset(0, 0, dz), Blocks.OAK_FENCE);   // паркан упоперек падіння (дуб лягає ±1,5 бл. убік)
        var pig = h.spawn(EntityType.PIG, new BlockPos(6, 2, 7));
        pig.setNoAi(true);
        float pigHp = pig.getHealth();
        var cow = TestWorld.cow(h, new BlockPos(2, 2, 13));              // корова неподалік — гуркіт лякає
        cow.fear = 0;
        int[] cowFear = { 0 };
        int hits = 0;
        Chopping.Result r = Chopping.Result.NONE;
        for (; hits < 90 && r != Chopping.Result.CLEAN; hits++)
            r = Chopping.chop(h.getLevel(), p, h.absolutePos(base), 0, Direction.Axis.Y, Felling.DEFAULT_AT, 0.8F);
        boolean sideways = Chopping.chop(h.getLevel(), p, h.absolutePos(base), 0, Direction.Axis.X, 8, 1F) == Chopping.Result.NONE;
        var cut = h.getLevel().getBlockEntity(h.absolutePos(base)) instanceof FellingCutBlockEntity be ? be : null;
        var trees = trees(h, h.absolutePos(base), 4);
        final int hitsF = hits;
        final Chopping.Result rF = r;
        final Vec3 dir = trees.isEmpty() ? Vec3.ZERO : new Vec3(trees.get(0).body.fallDir.x, 0, trees.get(0).body.fallDir.z);
        long start = h.getTick();
        int[] fallTicks = { -1 }, restTicks = { -1 };
        StringBuilder tr0 = new StringBuilder();
        h.onEachTick(() -> {
            if ((h.getTick() - start) % 40 == 0) tr0.append(" ").append(h.getTick() - start).append(trace(h, h.absolutePos(new BlockPos(7, 2, 7))));
            cowFear[0] = Math.max(cowFear[0], cow.fear);
            var list = bodies(h, h.absolutePos(base), 24);
            WoodBodyEntity main = list.stream().max(java.util.Comparator.comparingDouble(e -> e.body.mass)).orElse(null);
            if (main != null) {
                var up = main.body.q.transform(new org.joml.Vector3d(0, 1, 0));
                if (fallTicks[0] < 0 && up.y < 0.35) fallTicks[0] = (int) (h.getTick() - start);
            }
            if (restTicks[0] < 0 && !list.isEmpty() && list.stream().allMatch(e -> e.body.asleep)) {
                restTicks[0] = (int) (h.getTick() - start);
                list.forEach(WoodBodyEntity::toBlocks);                  // не чекати 20 с — лягли, хай стають блоками
            }
        });
        h.runAfterDelay(560, () -> {
            int lying = 0, standing = 0, leaves = 0, piles = 0;
            StringBuilder where = new StringBuilder();
            for (int x = -2; x < 17; x++) for (int y = 1; y < 9; y++) for (int z = -2; z < 17; z++) {
                var s = h.getBlockState(new BlockPos(x, y, z));
                if (s.is(Blocks.OAK_LOG)) { where.append(" ").append(x).append(",").append(y).append(",").append(z); if (s.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y) standing++; else lying++; }
                if (s.is(Blocks.OAK_LEAVES)) leaves++;
                if (s.is(Chopping.WOOD_PILE.get())) {
                    piles++;
                    if (h.getBlockEntity(new BlockPos(x, y, z)) instanceof com.gigongibus.hungrycows.chop.WoodPileBlockEntity pe)
                        for (var w : pe.pieces()) where.append(" купа ").append(x).append(",").append(y).append(",").append(z)
                                .append(" ").append(w.sx).append("x").append(w.sy).append("x").append(w.sz).append(" волокна ").append(w.grain);
                }
            }
            int fences = 0;
            for (int dz = -3; dz <= 3; dz++) if (h.getBlockState(fence.offset(0, 0, dz)).is(Blocks.OAK_FENCE)) fences++;
            boolean fenceGone = fences < 7;
            float pigDmg = pig.isAlive() ? pigHp - pig.getHealth() : pigHp;
            boolean stump = cut != null && cut.felled();
            int left = bodies(h, h.absolutePos(base), 30).size();
            cow.discard();
            LOG.info("[тест] oakFallsTowardNotch: корова злякалась {}, дуб виріс {}, стовбур {}, ударів {} → {}, поперек не рубається {}, напрям {}, впало за {} тіків, лягло за {}, колод лежить {} / стоїть {}, листя лишилось {}, купа з обрубком {}, паркан зламано {}, свиня −{}, пень {}, тіл лишилось {}",
                    cowFear[0], grown, trunk, hitsF, rF, sideways, dir, fallTicks[0], restTicks[0], lying, standing, leaves, piles, fenceGone, pigDmg, stump, left);
            LOG.info("[тест] oakFallsTowardNotch, тіла:{}; колоди:{}", tr0, where);
            pig.discard();
            clear(h);
            h.assertTrue(grown && trunk, "дуб не виріс або не визнано стовбуром");
            h.assertTrue(rF == Chopping.Result.CLEAN && hitsF >= 22 && hitsF <= 50 && sideways, "зарубка не та: " + hitsF + " " + rF);
            h.assertTrue(dir.x > 0.7, "впало не в бік зарубки (схід): " + dir);
            h.assertTrue(fallTicks[0] > 20 && fallTicks[0] < 140, "падало не 1–7 с: " + fallTicks[0]);
            h.assertTrue(restTicks[0] > 0 && left == 0, "не лягло");
            h.assertTrue(lying >= 3 && standing == 0, "колоди не лягли: лежить " + lying + ", стоїть " + standing);
            h.assertTrue(leaves >= 5, "листя не лишилось: " + leaves);
            h.assertTrue(piles >= 1, "обрубок над зарубкою зник");
            h.assertTrue(fenceGone && pigDmg > 2 && stump, "паркан цілий / свиня ціла / немає пня");
            h.assertTrue(cowFear[0] >= 10, "корову не налякав гуркіт: " + cowFear[0]);
            h.succeed();
        });
    }

    // Fij (25.12): «ходити вкруг дерева і довго його рубати» — скільки ударів з одного боку, з двох, по колу; якою сокирою; куди падає
    @GameTest(template = "arena", batch = "fell_notch", timeoutTicks = 100)
    public static void chopAround(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        BlockPos base = new BlockPos(7, 2, 7);
        // {боки по черзі (градуси; 0 — південь), сокира}
        int[] one = around(h, base, new ItemStack(Items.IRON_AXE), 1F, 0), two = around(h, base, new ItemStack(Items.IRON_AXE), 1F, 0, 180),
                four = around(h, base, new ItemStack(Items.IRON_AXE), 1F, 0, 90, 180, 270), wood = around(h, base, new ItemStack(Items.WOODEN_AXE), 1F, 0, 180),
                diamond = around(h, base, new ItemStack(Items.DIAMOND_AXE), 1F, 0, 180), weak = around(h, base, new ItemStack(Items.IRON_AXE), 0.3F, 0, 180),
                deep = around(h, base, new ItemStack(Items.IRON_AXE), 1F, 90, 90, 90, 90, 270);      // чотири удари зі сходу(+x), один із заходу
        LOG.info("[тест] chopAround: ударів з одного боку {}, з двох {}, по колу {}, дерев'яна {}, алмазна {}, слабко {}; рубав більше зі сходу → падає x {} z {} (ударів {}); знос {} голод {}",
                one[0], two[0], four[0], wood[0], diamond[0], weak[0], deep[1], deep[2], deep[0], two[3], two[4]);
        clear(h);
        h.assertTrue(two[0] >= 18 && two[0] <= 30 && four[0] >= 16 && four[0] <= 28, "звичайний дуб — не близько 23 ударів: " + two[0] + " / " + four[0]);
        h.assertTrue(one[0] > two[0] && one[0] < 45, "з одного боку має бути довше: " + one[0]);
        h.assertTrue(wood[0] > two[0] && diamond[0] < two[0] && weak[0] > two[0] * 1.8, "сокира чи сила не впливає");
        h.assertTrue(deep[1] > 60, "впало не до глибшої зарубки: " + deep[1] + " " + deep[2]);
        h.succeed();
    }

    // Fij (25.12, 1.0.9): сокира інколи застрягає; наполовину дорубане дерево з часом падає саме; тріски — справжні шматки
    @GameTest(template = "arena", batch = "fell_weak", timeoutTicks = 500)
    public static void halfCutFallsAxeSticksChips(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        ServerLevel lvl = h.getLevel();
        BlockPos base = new BlockPos(7, 2, 7), abs = h.absolutePos(base);
        clear(h);
        growOak(h, base, 7);
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(lvl, new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("weak".getBytes()), "weak"));
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        Vec3 c = Vec3.atCenterOf(abs);
        p.moveTo(c.x, c.y - 0.5, c.z + 2, 180, 30);
        // застрягла: наступний удар не рубає, а смикає; за кілька разів виходить
        AxeStuck.testChance = 1;
        Chopping.chop(lvl, p, abs, 0, Direction.Axis.Y, Felling.DEFAULT_AT, 1);
        AxeStuck.testChance = -1;
        boolean stuck = AxeStuck.is(p);
        float d0 = depth(lvl, abs);
        Chopping.chop(lvl, p, abs, 0, Direction.Axis.Y, Felling.DEFAULT_AT, 1);
        float d1 = depth(lvl, abs);
        int[] tugs = { 0 }, fellAt = { -1 };
        h.onEachTick(() -> {
            long t = h.getTick();
            if (t < 60 && AxeStuck.is(p) && t % 8 == 0) { tugs[0]++; AxeStuck.tug(p); }
            if (t == 60 && lvl.getBlockEntity(abs) instanceof FellingCutBlockEntity) {
                while (depth(lvl, abs) < 9) Chopping.chop(lvl, p, abs, 0, Direction.Axis.Y, Felling.DEFAULT_AT, 1);
            }
            if (t == 65 && lvl.getBlockEntity(abs) instanceof FellingCutBlockEntity be) { stand[0] = be.standFor(); be.standFor(100); }
            if (fellAt[0] < 0 && t > 65 && lvl.getBlockEntity(abs) instanceof FellingCutBlockEntity be && be.felled()) fellAt[0] = (int) t;
        });
        // купка трісок там, де ляже стовбур: колода має лягти на землю, а не на блок вище
        BlockPos under = abs.south(3);
        lvl.setBlock(under, Chopping.WOOD_PILE.get().defaultBlockState(), 3);
        if (lvl.getBlockEntity(under) instanceof com.gigongibus.hungrycows.chop.WoodPileBlockEntity be)
            be.pieces().add(new com.gigongibus.hungrycows.chop.WoodPiece(6, 0, 6, 4, 2, 6, Direction.Axis.Z));
        h.runAfterDelay(255, () -> trees(h, abs, 24).forEach(WoodBodyEntity::toBlocks));
        h.runAfterDelay(260, () -> {
            boolean onGround = lvl.getBlockState(under).is(Blocks.OAK_LOG);
            StringBuilder logs = new StringBuilder();
            for (BlockPos q : BlockPos.betweenClosed(abs.offset(-8, 0, -8), abs.offset(8, 5, 8))) if (lvl.getBlockState(q).is(Blocks.OAK_LOG)) logs.append(' ').append(q.subtract(abs).toShortString());
            LOG.info("[тест] halfCut: колода на місці трісок {}; колоди:{}", onGround, logs);
            int chips = 0, small = 0, upright = 0;
            for (var e : bodies(h, abs, 8)) for (var q : e.body.parts) if (q.piece != null && q.piece.volume() < 60) chips++;
            for (BlockPos q : BlockPos.betweenClosed(abs.offset(-5, -1, -5), abs.offset(5, 3, 5)))
                if (lvl.getBlockEntity(q) instanceof com.gigongibus.hungrycows.chop.WoodPileBlockEntity be) for (var w : be.pieces()) if (w.volume() < 60) { small++; if (w.sy > Math.min(w.sx, w.sz)) upright++; }
            LOG.info("[тест] halfCut: застрягла {}, глибина {} → {} (смикав {} разів, вийшла {}), мало стояти {} тіків, впало саме на тіку {}, трісок тілами {} і в купах {}",
                    stuck, d0, d1, tugs[0], !AxeStuck.is(p), stand[0], fellAt[0], chips, small);
            clear(h);
            h.assertTrue(stuck && d0 == d1 && !AxeStuck.is(p) && tugs[0] <= AxeStuck.MAX_TUGS + 2, "сокира не так застрягла");
            h.assertTrue(stand[0] > 400 && stand[0] < Felling.WEAK_TICKS * 1.5, "час стояння: " + stand[0]);
            h.assertTrue(fellAt[0] > 140 && fellAt[0] < 220, "наполовину дорубане не впало саме: " + fellAt[0]);
            h.assertTrue(onGround, "колода лягла не на місце трісок:" + logs);
            h.assertTrue(upright == 0, "тріски стоять сторчма: " + upright);
            h.assertTrue(chips + small == 0, "тріски досі випадають шматками: " + chips + "/" + small);
            h.succeed();
        });
    }

    private static final float[] stand = { 0 };

    private static float depth(ServerLevel lvl, BlockPos p) {
        return lvl.getBlockEntity(p) instanceof FellingCutBlockEntity be ? be.depth() : -1;
    }

    /** Рубає новий дуб, стаючи по черзі з кожного боку: {ударів, напрям x·100, z·100, знос сокири, стомленість·100} */
    private static int[] around(GameTestHelper h, BlockPos base, ItemStack axe, float power, int... from) {
        clear(h);
        growOak(h, base, 7);
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("around".getBytes()), "around"));
        p.setItemInHand(InteractionHand.MAIN_HAND, axe);
        p.getFoodData().setExhaustion(0);
        Vec3 c = Vec3.atCenterOf(h.absolutePos(base));
        int hits = 0;
        float tired = 0;
        Chopping.Result r = Chopping.Result.STUCK;
        for (; hits < 120 && r == Chopping.Result.STUCK; hits++) {
            double a = Math.toRadians(from[hits % from.length]);
            p.moveTo(c.x + Math.sin(a) * 2, c.y - 0.5, c.z + Math.cos(a) * 2, (float) (180 - Math.toDegrees(a)), 30);
            r = Chopping.chop(h.getLevel(), p, h.absolutePos(base), 0, Direction.Axis.Y, Felling.DEFAULT_AT, power);
            tired = p.getFoodData().getExhaustionLevel();
        }
        var trees = trees(h, h.absolutePos(base), 4);
        int dx = trees.isEmpty() ? 0 : (int) (trees.get(0).body.fallDir.x * 100), dz = trees.isEmpty() ? 0 : (int) (trees.get(0).body.fallDir.z * 100);
        bodies(h, h.absolutePos(base), 8).forEach(WoodBodyEntity::discard);
        return new int[]{ hits, dx, dz, axe.getDamageValue(), (int) (tired * 100) };
    }

    /** Що з тілами: скільки, скільки сплять, найбільші швидкості */
    static String trace(GameTestHelper h, BlockPos abs) {
        var l = bodies(h, abs, 40);
        double v = 0, w = 0;
        int asleep = 0, parts = 0;
        StringBuilder sb = new StringBuilder();
        for (WoodBodyEntity e : l) {
            v = Math.max(v, e.body.v.length()); w = Math.max(w, e.body.w.length()); if (e.body.asleep) asleep++; parts += e.body.alive();
            double up = e.body.q.transform(new org.joml.Vector3d(0, 1, 0)).y;
            if (!e.body.asleep || e.body.mass > 5) sb.append(String.format(" {%d ч., m %.1f, v %.2f, w %.2f, угору %.2f%s%s спокій %d вода %s у фізиці %s тік %d}", e.body.alive(), e.body.mass, e.body.v.length(),
                    e.body.w.length(), up, e.body.hinged ? ", шарнір" : "", e.body.asleep ? ", спить" : "", e.body.still, e.body.inWater,
                    com.gigongibus.hungrycows.phys.PhysicsWorld.tracks(e), e.tickCount));
        }
        return String.format(" [%d тіл, сплять %d, частин %d, v %.2f, w %.2f%s]", l.size(), asleep, parts, v, w, sb);
    }

    /** Лише дерева (без трісок з-під сокири) */
    static java.util.List<WoodBodyEntity> trees(GameTestHelper h, BlockPos abs, double r) {
        return bodies(h, abs, r).stream().filter(e -> e.kind == WoodBodyEntity.TREE).toList();
    }

    static java.util.List<WoodBodyEntity> bodies(GameTestHelper h, BlockPos abs, double r) {
        return h.getLevel().getEntitiesOfClass(WoodBodyEntity.class, new AABB(abs).inflate(r));
    }

    /** Прибрати за собою колоди, листя й купи (споруди лишаються у світі для наступних тестів) */
    static void clear(GameTestHelper h) {
        clear(h, 6);
    }

    /** Лише свій майданчик (0…14) і ще margin довкола — сусідні тести тієї ж партії не зачепити */
    static void clear(GameTestHelper h, int margin) {
        for (int x = -margin; x < 15 + margin; x++) for (int y = 2; y < 30; y++) for (int z = -margin; z < 15 + margin; z++) {
            BlockPos p = h.absolutePos(new BlockPos(x, y, z));
            var s = h.getLevel().getBlockState(p);
            if (s.is(net.minecraft.tags.BlockTags.LOGS) || s.is(net.minecraft.tags.BlockTags.LEAVES) || s.is(Chopping.WOOD_PILE.get())
                    || s.is(Felling.FELLING_CUT.get()) || s.is(Blocks.VINE))
                h.getLevel().setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        h.getLevel().getEntitiesOfClass(WoodBodyEntity.class, new AABB(h.absolutePos(new BlockPos(-margin, 1, -margin)),
                h.absolutePos(new BlockPos(15 + margin, 30, 15 + margin)))).forEach(net.minecraft.world.entity.Entity::discard);
    }

    // 3. Великий (розлогий) дуб з гілками: падає цілком — колоди й гілки лягають, листя сиплеться
    @GameTest(template = "arena", batch = "fell_big", timeoutTicks = 700)
    public static void fancyOakFalls(GameTestHelper h) {
        TestWorld.calm(h);
        // листя, що лишилось від дерев попередніх тестів довкола, — не наше
        for (BlockPos q : BlockPos.betweenClosed(h.absolutePos(new BlockPos(-14, 2, -14)), h.absolutePos(new BlockPos(28, 24, 28))))
            if (h.getLevel().getBlockState(q).is(net.minecraft.tags.BlockTags.LEAVES)) h.getLevel().removeBlock(q.immutable(), false);
        // тварини, що лишились від попередніх тестів на цьому місці, раз на ~2 с штовхали колоду — вона не засинала (перевірка 20.12)
        h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, new AABB(h.absolutePos(BlockPos.ZERO)).inflate(40),
                e -> !(e instanceof net.minecraft.world.entity.player.Player)).forEach(net.minecraft.world.entity.Entity::discard);
        // дуб падає за межі майданчика — туди, де стояли попередні тести (місця ті самі): прибрати все, що вони лишили над землею
        for (int x = -16; x < 15 + 16; x++) for (int y = 2; y < 30; y++) for (int z = -16; z < 15 + 16; z++) {
            if (x >= 0 && x < 15 && z >= 0 && z < 15) continue;   // свій майданчик — свіжий
            BlockPos p = h.absolutePos(new BlockPos(x, y, z));
            if (!h.getLevel().getBlockState(p).isAir()) h.getLevel().setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        Wind.set(h.getLevel(), 0, true);
        BlockPos base = new BlockPos(3, 2, 7);
        BlockPos abs = h.absolutePos(base);
        h.getLevel().setBlock(abs.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
        var feat = h.getLevel().registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getHolderOrThrow(TreeFeatures.FANCY_OAK).value();
        boolean grown = false;
        for (long seed = 1; seed < 20 && !grown; seed++) grown = feat.place(h.getLevel(), h.getLevel().getChunkSource().getGenerator(), RandomSource.create(seed), abs);
        int logsBefore = 0;
        for (int x = -8; x <= 8; x++) for (int y = 0; y < 20; y++) for (int z = -8; z <= 8; z++)
            if (h.getLevel().getBlockState(abs.offset(x, y, z)).is(Blocks.OAK_LOG)) logsBefore++;
        var tree = Felling.fellAt(h.getLevel(), abs, Direction.EAST);
        int parts = tree == null ? 0 : tree.body.parts.size();
        int logsF = logsBefore;
        boolean grownF = grown;
        int[] maxBodies = { 0 }, restTicks = { -1 };
        long start = h.getTick();
        StringBuilder tr1 = new StringBuilder();
        h.onEachTick(() -> {
            if ((h.getTick() - start) % 40 == 0) tr1.append(" ").append(h.getTick() - start).append(trace(h, h.absolutePos(new BlockPos(7, 2, 7))));
            var list = bodies(h, abs, 30);
            maxBodies[0] = Math.max(maxBodies[0], list.size());
            if (restTicks[0] < 0 && h.getTick() - start > 20 && !list.isEmpty() && list.stream().allMatch(e -> e.body.asleep)) {
                restTicks[0] = (int) (h.getTick() - start);
                list.forEach(WoodBodyEntity::toBlocks);
            }
        });
        h.runAfterDelay(560, () -> {
            boolean gone = bodies(h, abs, 30).isEmpty();
            int lying = 0, standing = 0, leaves = 0;
            for (int x = -16; x <= 20; x++) for (int y = -2; y < 20; y++) for (int z = -16; z <= 16; z++) {
                var s = h.getLevel().getBlockState(abs.offset(x, y, z));
                if (s.is(Blocks.OAK_LOG)) { if (s.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y) standing++; else lying++; }
                if (s.is(Blocks.OAK_LEAVES)) leaves++;
            }
            LOG.info("[тест] fancyOakFalls: виріс {}, колод {} → частин {}, найбільше тіл {} (розламалось), лягло за {}, колод лягло {} / стоїть {}, листя {}, тіл лишилось {}",
                    grownF, logsF, parts, maxBodies[0], restTicks[0], lying, standing, leaves, !gone);
            LOG.info("[тест] fancyOakFalls, тіла:{}", tr1);
            // Fij (25.12): листя не висить у повітрі — ні коли дерево стало блоками, ні коли повалену колоду знову розбудили
            BlockPos mid = h.absolutePos(new BlockPos(7, 2, 7)), log = null;
            int hangs = floating(h.getLevel(), mid, 20).size();
            for (BlockPos p : BlockPos.betweenClosed(mid.offset(-20, 0, -20), mid.offset(20, 20, 20)))
                if (log == null && com.gigongibus.hungrycows.phys.FallenLogs.get(h.getLevel()).isFallen(h.getLevel(), p)) log = p.immutable();
            boolean woke = log != null && com.gigongibus.hungrycows.phys.Physics.wake(h.getLevel(), log, Vec3.ZERO, Vec3.atCenterOf(log)) != null;
            int hangsWoke = floating(h.getLevel(), mid, 20).size();
            LOG.info("[тест] fancyOakFalls: листя в повітрі після падіння {}, колоду розбуджено {} — після того {}", hangs, woke, hangsWoke);
            clear(h);
            h.assertTrue(woke && hangs + hangsWoke == 0, "листя висить у повітрі (лягло / розбудили): " + hangs + " → " + hangsWoke);
            h.assertTrue(grownF && tree != null && gone, "великий дуб не впав / не ліг");
            // гілки розлогого дуба, що лежали вздовж напрямку падіння, після падіння стоять сторч — тож «стоїть» буває багато
            h.assertTrue(lying + standing >= logsF * 0.7 && lying >= logsF / 3, "колоди не лягли: " + lying + " / " + standing);
            h.succeed();
        });
    }

    // 4. Ялина (Fij: «додай ще сосну»): падає так само; велика ялина 2×2 тримається, поки не підрубано всі 4 стовбури
    @GameTest(template = "arena", batch = "fell_spruce", timeoutTicks = 600)
    public static void spruceFalls(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        BlockPos abs = h.absolutePos(new BlockPos(3, 2, 7));
        h.getLevel().setBlock(abs.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
        var feat = h.getLevel().registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getHolderOrThrow(TreeFeatures.SPRUCE).value();
        boolean grown = false;
        for (long seed = 1; seed < 20 && !grown; seed++) grown = feat.place(h.getLevel(), h.getLevel().getChunkSource().getGenerator(), RandomSource.create(seed), abs);
        boolean trunk = Felling.isTrunk(h.getLevel(), abs);
        // велика ялина далі, на півночі
        BlockPos megaAbs = h.absolutePos(new BlockPos(11, 2, 3));
        for (int dx = -1; dx <= 2; dx++) for (int dz = -1; dz <= 2; dz++) h.getLevel().setBlock(megaAbs.offset(dx, -1, dz), Blocks.PODZOL.defaultBlockState(), 3);
        var mega = h.getLevel().registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getHolderOrThrow(TreeFeatures.MEGA_SPRUCE).value();
        boolean megaGrown = false;
        for (long seed = 1; seed < 20 && !megaGrown; seed++) megaGrown = mega.place(h.getLevel(), h.getLevel().getChunkSource().getGenerator(), RandomSource.create(seed), megaAbs);
        // з якого кута 2×2 почався стовбур — шукаємо нижню колоду
        BlockPos megaBase = null;
        for (int dx = -1; dx <= 1 && megaBase == null; dx++) for (int dz = -1; dz <= 1 && megaBase == null; dz++)
            if (Felling.isTrunk(h.getLevel(), megaAbs.offset(dx, 0, dz))) megaBase = megaAbs.offset(dx, 0, dz);
        var p = net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(h.getLevel());
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        Chopping.Result megaR = Chopping.Result.NONE;
        if (megaBase != null) {
            Vec3 c = Vec3.atCenterOf(megaBase);
            p.moveTo(c.x + 2.5, c.y, c.z, 90, 10);
            for (int k = 0; k < 60; k++) megaR = Chopping.chop(h.getLevel(), p, megaBase, 0, Direction.Axis.Y, Felling.DEFAULT_AT, 1F);
        }
        boolean megaHolds = megaBase != null && trees(h, megaBase, 6).isEmpty();
        var tree = trunk ? Felling.fellAt(h.getLevel(), abs, Direction.EAST) : null;
        var megaTree = megaBase != null ? Felling.fellAt(h.getLevel(), megaBase, Direction.SOUTH) : null;
        boolean trunkF = trunk, grownF = grown, megaGrownF = megaGrown;
        final Chopping.Result megaRF = megaR;
        final boolean megaTrunk = megaBase != null;
        int[] restTicks = { -1 };
        long start = h.getTick();
        StringBuilder tr2 = new StringBuilder();
        h.onEachTick(() -> {
            if ((h.getTick() - start) % 40 == 0) tr2.append(" ").append(h.getTick() - start).append(trace(h, h.absolutePos(new BlockPos(7, 2, 7))));
            var list = bodies(h, h.absolutePos(new BlockPos(7, 2, 7)), 40);
            if (restTicks[0] < 0 && h.getTick() - start > 20 && !list.isEmpty() && list.stream().allMatch(e -> e.body.asleep)) {
                restTicks[0] = (int) (h.getTick() - start);
                list.forEach(WoodBodyEntity::toBlocks);
            }
        });
        h.runAfterDelay(560, () -> {
            int lying = 0, standing = 0;
            for (int x = -16; x < 30; x++) for (int y = 1; y < 30; y++) for (int z = -16; z < 30; z++) {
                var s = h.getBlockState(new BlockPos(x, y, z));
                if (s.is(Blocks.SPRUCE_LOG)) { if (s.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y) standing++; else lying++; }
            }
            LOG.info("[тест] spruceFalls: ялина виросла {}, стовбур {}, тіло {}; велика виросла {}, стовбур {}, один підрубаний → {} тримається {}, звалена {}, лягло за {}, колод лежить {} / стоїть {}",
                    grownF, trunkF, tree != null, megaGrownF, megaTrunk, megaRF, megaHolds, megaTree != null, restTicks[0], lying, standing);
            LOG.info("[тест] spruceFalls, тіла:{}", tr2);
            clear(h);
            h.assertTrue(grownF && trunkF && tree != null, "ялина не впала");
            h.assertTrue(!megaGrownF || megaHolds && megaRF == Chopping.Result.STUCK && megaTree != null, "велика ялина: не тримається або не впала");
            h.assertTrue(lying >= 4 && standing * 4 <= lying, "колоди ялини не лягли: " + lying + " / " + standing);
            h.succeed();
        });
    }

    // 2. Стовп з колод без листя (будинок) — не дерево: не валиться; колона ламається, як завжди
    @GameTest(template = "arena", batch = "fell", timeoutTicks = 20)
    public static void pillarIsNotATree(GameTestHelper h) {
        BlockPos base = new BlockPos(11, 2, 3);
        for (int y = 0; y < 4; y++) h.setBlock(base.above(y), Blocks.OAK_LOG);
        boolean trunk = Felling.isTrunk(h.getLevel(), h.absolutePos(base));
        for (int y = 0; y < 4; y++) h.setBlock(base.above(y), Blocks.AIR);
        h.assertFalse(trunk, "стовп без листя визнано деревом");
        h.succeed();
    }

    // Fij (21.11): «зарубав нижню, потім трохи вищу — і зламав нижню: дерево не впало / колода з зарубкою висить над пнем».
    // Над зарубкою другої не почати; зламав колоду під дубом (гравець) — дерево падає фізичним тілом
    @GameTest(template = "arena", batch = "fell_break", timeoutTicks = 200)
    public static void breakUnderTreeFalls(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        BlockPos base = new BlockPos(7, 2, 7);
        boolean grown = growOak(h, base, 7);
        var lvl = h.getLevel();
        BlockPos abs = h.absolutePos(base);
        Felling.cut(lvl, axePlayer(h), abs, 5, 0.3F);                         // почата зарубка внизу
        boolean secondAllowed = Felling.isTrunk(lvl, abs.above());
        var p = axePlayer(h);
        p.moveTo(abs.getX() - 2, abs.getY(), abs.getZ() + 0.5);
        p.gameMode.destroyBlock(abs);
        boolean broke = lvl.getBlockState(abs).isAir();                     // ламає наш код (`Carrying.onBreak`), тож сам виклик каже «ні»
        h.runAfterDelay(5, () -> {
            var bodies = lvl.getEntitiesOfClass(com.gigongibus.hungrycows.phys.WoodBodyEntity.class, new net.minecraft.world.phys.AABB(abs).inflate(8));
            boolean logsLeft = lvl.getBlockState(abs.above()).is(Blocks.OAK_LOG);
            LOG.info("[тест] breakUnderTreeFalls: дуб {}, друга зарубка над першою {}, зламав {}, тіл {}, колода над місцем лишилась {}",
                    grown, secondAllowed, broke, bodies.size(), logsLeft);
            bodies.forEach(e -> e.discard());
            clear(h, 0);
            h.assertTrue(grown && secondAllowed, "другу зарубку над першою не можна почати (Fij, 26.12: де завгодно)");
            bodies.removeIf(b -> b.body.parts.size() == 1);            // сама зламана колода (24.12) — теж тілом, поруч
            h.assertTrue(broke && bodies.size() == 1 && !logsLeft, "дерево не впало, коли зламали колоду під ним");
            h.succeed();
        });
    }

    // Fij (25.12, фото): рубав дерево, поки воно падало, — застрягло на пні; підрубане дерево впало, а колода з зарубкою лишилась цілою
    @GameTest(template = "arena", batch = "fell_mid", timeoutTicks = 200)
    public static void chopWhileFalling(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        BlockPos base = new BlockPos(5, 2, 7), abs = h.absolutePos(base);
        clear(h);
        growOak(h, base, 7);
        var lvl = h.getLevel();
        var p = axePlayer(h);
        p.moveTo(abs.getX() + 0.5, abs.getY(), abs.getZ() + 2.5, 180, 0);
        Felling.fellAt(lvl, abs, Direction.EAST);
        boolean[] seen = new boolean[3];
        double[] up = { 1 };
        for (int t : new int[]{ 6, 12, 18 }) h.runAfterDelay(t, () -> {
            var l = trees(h, abs, 6);
            if (l.isEmpty()) return;
            var e = l.get(0);
            boolean was = e.body.hinged;
            int low = 0;
            for (int i = 0; i < e.body.parts.size(); i++) if (e.body.parts.get(i).piece != null) low = i;
            var r = com.gigongibus.hungrycows.phys.BodyChop.chop(lvl, p, e, low, Direction.Axis.X, 8, t == 18 ? 1F : 0.2F);
            var n = trees(h, abs, 6);
            seen[t / 6 - 1] = was && r == Chopping.Result.NONE && !e.isRemoved() && !n.isEmpty() && n.get(0).body.hinged;      // уздовж стовбур не колеться (Fij, 26.12) — удар не заважає падати
        });
        h.runAfterDelay(110, () -> {
            var l = trees(h, abs, 12);
            var main = l.stream().max(java.util.Comparator.comparingDouble(e -> e.body.mass)).orElse(null);
            if (main != null) up[0] = main.body.q.transform(new org.joml.Vector3d(0, 1, 0)).y;
            LOG.info("[тест] chopWhileFalling: удари лишили шарнір {}, дерев {}, угору {}", java.util.Arrays.toString(seen), l.size(), up[0]);
            clear(h);
            h.assertTrue(seen[0] && seen[1], "після удару забуло, що хилиться");
            h.assertTrue(main != null && Math.abs(up[0]) < 0.35, "дерево не впало: " + up[0]);
            h.succeed();
        });
    }

    // Fij (25.12): «коли дерево стає фізичним, зруб пропадає»; «крізь фізичне дерево і в нього можна ставити блоки»
    @GameTest(template = "arena", batch = "fell_carve", timeoutTicks = 300)
    public static void cutStaysAndNoBlocksInTree(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        BlockPos base = new BlockPos(3, 2, 7), abs = h.absolutePos(base);
        var lvl = h.getLevel();
        clear(h);
        growOak(h, base, 7);
        var p = axePlayer(h);
        Felling.fellAt(lvl, abs, Direction.EAST);
        boolean[] ok = new boolean[6];
        String[] why = { "" };
        h.runAfterDelay(110, () -> {
            var l = trees(h, abs, 12);
            if (l.isEmpty()) return;
            var body = l.get(0).body;
            for (var q : body.parts) if (q.piece != null && q.piece.carve != null) ok[0] = true;
            // поставити камінь у лежачий стовбур, крізь нього і поруч, де вільно
            org.joml.Vector3d c = null;
            for (var q : body.parts) if (!q.leaf && !q.gone && q.piece == null) { c = body.toWorld(q.c.x, q.c.y, q.c.z, new org.joml.Vector3d()); break; }
            if (c == null) return;
            ItemStack stone = new ItemStack(Items.STONE, 8);
            BlockPos in = BlockPos.containing(c.x, c.y, c.z), floor = new BlockPos(in.getX(), abs.getY() - 1, in.getZ());
            p.moveTo(c.x, abs.getY(), c.z + 3);
            ok[1] = !place(lvl, p, stone, floor, new Vec3(c.x, abs.getY(), c.z + 0.2));
            Vec3 past = new Vec3(c.x, abs.getY(), c.z - 1.4);                  // за стовбуром: погляд іде крізь нього
            ok[2] = !place(lvl, p, stone, BlockPos.containing(past.add(0, -0.5, 0)), past);
            p.moveTo(c.x, abs.getY(), abs.getZ() + 6.2);
            BlockPos free = new BlockPos(abs.getX() - 2, abs.getY() - 1, abs.getZ() + 5);
            ok[3] = place(lvl, p, stone, free, Vec3.atCenterOf(free).add(0, 0.5, 0));
            why[0] = c.toString();
            l.get(0).toBlocks();
        });
        h.runAfterDelay(120, () -> {
            for (BlockPos q : BlockPos.betweenClosed(abs.offset(-3, -1, -4), abs.offset(6, 3, 4)))
                if (lvl.getBlockEntity(q) instanceof com.gigongibus.hungrycows.chop.WoodPileBlockEntity be) for (var w : be.pieces()) if (w.carve != null) {
                    // розрубали — зруб лишився на тій частині, де був; збереження й предмет його пам'ятають
                    var again = com.gigongibus.hungrycows.chop.WoodPiece.load(w.save());
                    var item = com.gigongibus.hungrycows.chop.WoodPieceItem.piece(com.gigongibus.hungrycows.chop.WoodPieceItem.of(w));
                    var half = w.split(w.grain, w.size(w.grain) / 2, 0);
                    int kept = 0;
                    for (var x : half) if (x.carve != null) kept++;
                    ok[4] = again.carve != null && java.util.Arrays.equals(again.carve.box, w.carve.box) && item.carve != null && kept >= 1
                            && item.canonical().save().equals(item.save());
                }
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
            p.gameMode.destroyBlock(abs);                                      // пень — теж зі зрубом
            for (var e : bodies(h, abs, 4)) for (var q : e.body.parts) if (q.piece != null && q.piece.carve != null) ok[5] = true;
            for (var e : lvl.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(abs).inflate(3)))
                if (e.getItem().getItem() instanceof com.gigongibus.hungrycows.chop.WoodPieceItem && com.gigongibus.hungrycows.chop.WoodPieceItem.piece(e.getItem()).carve != null) ok[5] = true;
            LOG.info("[тест] cutStays: зруб лежить у тілі {}, камінь у стовбур не став {}, крізь стовбур не став {}, поруч став {}, у купі зруб {}, у пня {}; {}",
                    ok[0], ok[1], ok[2], ok[3], ok[4], ok[5], why[0]);
            clear(h);
            for (int i = 0; i < 6; i++) h.assertTrue(ok[i], "не так: " + java.util.Arrays.toString(ok));
            h.succeed();
        });
    }

    private static boolean place(ServerLevel lvl, net.minecraft.world.entity.player.Player p, ItemStack s, BlockPos on, Vec3 at) {
        BlockPos up = on.above();
        boolean free = lvl.getBlockState(up).canBeReplaced();
        p.setItemInHand(InteractionHand.MAIN_HAND, s);
        s.useOn(new net.minecraft.world.item.context.UseOnContext(p, InteractionHand.MAIN_HAND, new net.minecraft.world.phys.BlockHitResult(at, Direction.UP, on, false)));
        boolean put = free && lvl.getBlockState(up).is(Blocks.STONE);
        if (put) lvl.setBlock(up, Blocks.AIR.defaultBlockState(), 3);
        return put;
    }

    // Fij (25.12, фото): дерево впало навскіс — обрубок зі зрубом лягав збоку від стовбура чи зі щілиною. Тепер — один рівний ряд
    @GameTest(template = "arena", batch = "fell_row1", timeoutTicks = 300)
    public static void crookedFallLiesInRow15(GameTestHelper h) { row(h, 15); }

    @GameTest(template = "arena", batch = "fell_row2", timeoutTicks = 300)
    public static void crookedFallLiesInRow30(GameTestHelper h) { row(h, 30); }

    @GameTest(template = "arena", batch = "fell_row3", timeoutTicks = 300)
    public static void crookedFallLiesInRow35(GameTestHelper h) { row(h, 35); }

    private static void row(GameTestHelper h, int angle) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        BlockPos abs = h.absolutePos(new BlockPos(4, 2, 5));
        var lvl = h.getLevel();
        clear(h);
        growOak(h, new BlockPos(4, 2, 5), 7);
        cutTo(lvl, abs, 12);
        double a = Math.toRadians(angle / Felling.STRAIGHT);                  // штовхнули навмисно навскіс (найбільше, на що здатна гра, — 36°)
        var tree = Felling.collapse(lvl, abs, new Vec3(Math.cos(a), 0, Math.sin(a)));
        int all = 1 + (int) tree.body.parts.stream().filter(p -> !p.leaf && p.piece == null).count();
        h.runAfterDelay(140, () -> trees(h, abs, 14).forEach(e -> {
            var up = e.body.q.transform(new org.joml.Vector3d(0, 1, 0));
            LOG.info("[тест] row {}°: лежить під {}° ({})", angle, Math.round(Math.toDegrees(Math.atan2(up.z, up.x))), up);
            e.toBlocks();
        }));
        h.runAfterDelay(145, () -> {
            java.util.Set<BlockPos> row = new java.util.HashSet<>();
            BlockPos butt = null;
            com.gigongibus.hungrycows.chop.WoodPiece w = null;
            Direction.Axis axis = null;
            boolean same = true;
            for (BlockPos q : BlockPos.betweenClosed(abs.offset(-7, -1, -7), abs.offset(10, 5, 10))) {
                var s = lvl.getBlockState(q);
                if (s.is(Blocks.OAK_LOG)) { row.add(q.immutable()); same &= axis == null || axis == s.getValue(RotatedPillarBlock.AXIS); axis = s.getValue(RotatedPillarBlock.AXIS); }
                if (lvl.getBlockEntity(q) instanceof com.gigongibus.hungrycows.chop.WoodPileBlockEntity be) { butt = q.immutable(); w = be.pieces().get(0); }
            }
            boolean line = false, flush = false;
            if (axis != null && butt != null) for (int dir : new int[]{ -1, 1 }) {
                int n = 0;
                BlockPos q = butt;
                while (row.contains(q = q.relative(axis, dir))) n++;
                if (n != row.size()) continue;
                line = true;                                                     // усі колоди — одним рядом від обрубка
                flush = w.grain == axis && w.sx * w.sy * w.sz == 16 * 16 * w.size(axis) && (dir > 0 ? w.origin(axis) >= 0 && pos(w, axis) + w.size(axis) == 16 : pos(w, axis) == 0);
            }
            LOG.info("[тест] row {}°: колод {} з {}, вісь {}, однаково {}, одним рядом {}, обрубок впритул {} ({}, {})", angle, row.size(), all - 1, axis, same, line, flush, butt == null ? null : butt.subtract(abs), row.stream().map(q -> q.subtract(abs).toShortString()).toList());
            clear(h);
            h.assertTrue(row.size() == all - 1 && same && line && flush, "стовбур ліг не рядом (" + angle + "°)");
            h.succeed();
        });
    }

    // Fij (25.12, фото): обрубок зі зрубом лежить зі щілиною від стовбура. Справжнє падіння в усі боки, різна висота зарубки; далі — удар рукою:
    // стовбур знову фізичний, і обрубок має їхати з ним
    @GameTest(template = "arena", batch = "fell_butt1", timeoutTicks = 1000)
    public static void buttStaysAtTrunkEast(GameTestHelper h) { butt(h, Direction.EAST, 9, 0); }

    @GameTest(template = "arena", batch = "fell_butt2", timeoutTicks = 1000)
    public static void buttStaysAtTrunkWest(GameTestHelper h) { butt(h, Direction.WEST, 4, 1); }

    @GameTest(template = "arena", batch = "fell_butt3", timeoutTicks = 1000)
    public static void buttStaysAtTrunkNorth(GameTestHelper h) { butt(h, Direction.NORTH, 12, 2); }

    @GameTest(template = "arena", batch = "fell_butt4", timeoutTicks = 1000)
    public static void buttStaysAtTrunkSouth(GameTestHelper h) { butt(h, Direction.SOUTH, 6, 3); }

    private static void butt(GameTestHelper h, Direction side, int at, int seed) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        var lvl = h.getLevel();
        BlockPos rel = new BlockPos(7, 2, 7).relative(side, -3), abs = h.absolutePos(rel);
        clear(h);
        growOak(h, rel, 7 + seed);
        lvl.setBlock(abs, Felling.FELLING_CUT.get().defaultBlockState(), 3);
        if (lvl.getBlockEntity(abs) instanceof FellingCutBlockEntity be) { be.start(side, at, "oak", 1, Direction.Axis.Y, false); be.deepen(Felling.FELL_DEPTH); Felling.fell(lvl, abs, be); }
        String[] log = { "", "", "" };
        boolean[] ok = new boolean[3];
        for (int k = 0; k < 3; k++) {
            final int n = k;
            h.runAfterDelay(140 + 200 * k, () -> trees(h, abs, 14).forEach(WoodBodyEntity::toBlocks));
            h.runAfterDelay(145 + 200 * k, () -> {
                log[n] = gap(h, abs);
                ok[n] = log[n].startsWith("впритул");
                // удар рукою по колоді: убік, потім уздовж
                BlockPos q = firstLog(h, abs);
                if (q != null && n < 2) com.gigongibus.hungrycows.phys.Physics.wake(lvl, q, n == 0 ? new Vec3(side.getStepZ() * 6, 0, side.getStepX() * 6) : new Vec3(side.getStepX() * 9, 0, side.getStepZ() * 9), Vec3.atCenterOf(q));
            });
        }
        h.runAfterDelay(560, () -> {
            LOG.info("[тест] butt {} зарубка {}: упало — {}; удар збоку — {}; удар уздовж — {}", side, at, log[0], log[1], log[2]);
            clear(h);
            h.assertTrue(ok[0] && ok[1] && ok[2], "обрубок не біля стовбура: " + String.join(" | ", log));
            h.succeed();
        });
    }

    private static BlockPos firstLog(GameTestHelper h, BlockPos abs) {
        for (BlockPos q : BlockPos.betweenClosed(abs.offset(-12, -1, -12), abs.offset(12, 5, 12))) if (h.getLevel().getBlockState(q).is(Blocks.OAK_LOG)) return q.immutable();
        return null;
    }

    /** «впритул» — торець обрубка торкається лежачої колоди тієї ж осі; інакше — що не так */
    private static String gap(GameTestHelper h, BlockPos abs) {
        var lvl = h.getLevel();
        String res = "обрубка немає, тіл " + bodies(h, abs, 14).size();
        for (BlockPos q : BlockPos.betweenClosed(abs.offset(-12, -1, -12), abs.offset(12, 5, 12))) {
            if (!(lvl.getBlockEntity(q) instanceof com.gigongibus.hungrycows.chop.WoodPileBlockEntity be)) continue;
            var w = be.pieces().get(0);
            for (int dir : new int[]{ -1, 1 }) {
                var s = lvl.getBlockState(q.relative(w.grain, dir));
                if (s.is(Blocks.OAK_LOG) && s.getValue(RotatedPillarBlock.AXIS) == w.grain && (dir < 0 ? pos(w, w.grain) == 0 : pos(w, w.grain) + w.size(w.grain) == 16)) return "впритул";
            }
            res = "ЩІЛИНА: " + q.subtract(abs).toShortString() + " вісь " + w.grain + " " + pos(w, w.grain) + "+" + w.size(w.grain) + ", колода " + (firstLog(h, abs) == null ? null : firstLog(h, abs).subtract(abs).toShortString());
        }
        return res;
    }

    private static int pos(com.gigongibus.hungrycows.chop.WoodPiece w, Direction.Axis a) {
        return a.choose(w.x, w.y, w.z);
    }

    // Fij (25.12): підрубане дерево штовхають кулаком з іншого боку — падає швидше; з боку зарубки — майже без толку; ціле не хитається
    @GameTest(template = "arena", batch = "fell_push", timeoutTicks = 200)
    public static void punchPushesNotchedTree(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        BlockPos base = new BlockPos(7, 2, 7), abs = h.absolutePos(base);
        var lvl = h.getLevel();
        // {глибина зарубки, з якого боку штовхає (1 — навпроти зарубки, −1 — з боку зарубки, 0 — збоку)}
        int[] half = punches(h, base, 8.3F, 1), deep = punches(h, base, 11.3F, 1), wrong = punches(h, base, 11.3F, -1), side = punches(h, base, 11.3F, 0), firm = punches(h, base, 5, 1);
        LOG.info("[тест] push: наполовину {} поштовхів, майже дорубане {}, з боку зарубки {}, збоку {}, неглибоке {}; падає x {} z {} / збоку {} {}",
                half[0], deep[0], wrong[0], side[0], firm[0], deep[1], deep[2], side[1], side[2]);
        // справжнє клацання порожньою рукою: у творчому теж не ламає
        clear(h);
        growOak(h, base, 7);
        cutTo(lvl, abs, 9);
        var p = puncher(h, abs, 1);
        p.getAbilities().instabuild = true;
        var ev = new net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock(p, abs.above(), Direction.WEST, net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock.Action.START);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(ev);
        p.getAbilities().instabuild = false;
        boolean pushed = lvl.getBlockEntity(abs) instanceof FellingCutBlockEntity be && be.pushed() > 0;
        clear(h);
        h.assertTrue(ev.isCanceled() && pushed, "кулак не штовхнув");
        h.assertTrue(deep[0] >= 2 && deep[0] <= 7 && half[0] >= 9 && half[0] <= 18, "поштовхів: " + deep[0] + " / " + half[0]);
        h.assertTrue(wrong[0] > deep[0] * 1.5 && firm[0] == 60, "не з того боку / міцне: " + wrong[0] + " " + firm[0]);
        h.assertTrue(deep[1] > 90 && side[2] != 0, "впало не до зарубки");
        h.succeed();
    }

    static void cutTo(ServerLevel lvl, BlockPos abs, float depth) {
        lvl.setBlock(abs, Felling.FELLING_CUT.get().defaultBlockState(), 3);
        if (lvl.getBlockEntity(abs) instanceof FellingCutBlockEntity be) { be.start(Direction.EAST, Felling.DEFAULT_AT, "oak", 1, Direction.Axis.Y, false); be.deepen(depth); }
    }

    private static net.minecraftforge.common.util.FakePlayer puncher(GameTestHelper h, BlockPos abs, int from) {
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("push".getBytes()), "push"));
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        p.setShiftKeyDown(false);
        p.moveTo(abs.getX() + 0.5 - from * 1.5, abs.getY(), abs.getZ() + 0.5 - (from == 0 ? 1.5 : 0), 0, 0);
        return p;
    }

    /** Штовхає дуб із зарубкою зі сходу, поки не впаде (до 60): {поштовхів, напрям x·100, z·100} */
    private static int[] punches(GameTestHelper h, BlockPos base, float depth, int from) {
        clear(h);
        growOak(h, base, 7);
        var lvl = h.getLevel();
        BlockPos abs = h.absolutePos(base);
        cutTo(lvl, abs, depth);
        var p = puncher(h, abs, from);
        int n = 0;
        while (n < 60 && lvl.getBlockEntity(abs) instanceof FellingCutBlockEntity be && !be.felled()) { be.lastPush = -100; Felling.push(lvl, p, abs); n++; }
        var t = trees(h, abs, 4);
        int[] out = { n, t.isEmpty() ? 0 : (int) (t.get(0).body.fallDir.x * 100), t.isEmpty() ? 0 : (int) (t.get(0).body.fallDir.z * 100) };
        bodies(h, abs, 8).forEach(WoodBodyEntity::discard);
        return out;
    }

    @GameTest(template = "arena", batch = "fell_torn", timeoutTicks = 100)
    public static void notchedTreeTornAtNotch(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        BlockPos base = new BlockPos(7, 2, 7), abs = h.absolutePos(base);
        var lvl = h.getLevel();
        var p = axePlayer(h);
        boolean[] ok = new boolean[2];
        clear(h);
        growOak(h, base, 7);
        p.moveTo(abs.getX() + 2.5, abs.getY(), abs.getZ() + 0.5, 90, 0);
        for (int i = 0; i < 6; i++) Felling.cut(lvl, p, abs, 5, 1);
        boolean under = new Felling.Near(abs, 5).equals(Felling.nearCut(lvl, abs, new Vec3(abs.getX() + 1, abs.getY() + 8 / 16.0, abs.getZ() + 0.5)));
        var e = Felling.collapse(lvl, abs, new Vec3(0, 0, 1));                 // штовхнуло інше дерево — ламається по зарубці, куди штовхнули
        ok[0] = e != null && e.body.hinged && e.body.fallDir.z > 0.8 && lvl.getBlockEntity(abs) instanceof FellingCutBlockEntity be && be.felled();
        clear(h);
        growOak(h, base, 7);
        for (int i = 0; i < 6; i++) Felling.cut(lvl, p, abs, 5, 1);
        p.gameMode.destroyBlock(abs.above());                                  // зламав колоду над зарубкою
        h.runAfterDelay(5, () -> {
            ok[1] = lvl.getBlockEntity(abs) instanceof FellingCutBlockEntity be && be.felled() && !trees(h, abs, 6).isEmpty();
            LOG.info("[тест] notchedTreeTorn: приціл над зарубкою {}, штовхнули {}, зламали колоду над зарубкою {}", under, ok[0], ok[1]);
            clear(h);
            h.assertTrue(under && ok[0] && ok[1], "колода з зарубкою лишилась стояти: " + ok[0] + " " + ok[1]);
            h.succeed();
        });
    }

    // Fij (21.11): «дерево, що падає на інше, з шансом 50% теж його валить» (у тесті шанс 100%): дуб валимо на схід, за 3 бл. — інший
    @GameTest(template = "arena", batch = "fell_knock", timeoutTicks = 300)
    public static void treeKnocksTree(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        BlockPos a = new BlockPos(3, 2, 7), b = new BlockPos(7, 2, 7);
        boolean g1 = growOak(h, a, 7), g2 = growOak(h, b, 11);
        var lvl = h.getLevel();
        double was = com.gigongibus.hungrycows.phys.PhysicsWorld.KNOCK_CHANCE;
        com.gigongibus.hungrycows.phys.PhysicsWorld.KNOCK_CHANCE = 1;
        Felling.fellAt(lvl, h.absolutePos(a), Direction.EAST);
        h.runAfterDelay(160, () -> {
            com.gigongibus.hungrycows.phys.PhysicsWorld.KNOCK_CHANCE = was;
            boolean secondStanding = lvl.getBlockState(h.absolutePos(b).above()).is(Blocks.OAK_LOG);
            var bodies = lvl.getEntitiesOfClass(com.gigongibus.hungrycows.phys.WoodBodyEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(b)).inflate(12));
            LOG.info("[тест] treeKnocksTree: дуби {} {}, другий стоїть {}, тіл {}", g1, g2, secondStanding, bodies.size());
            bodies.forEach(e -> e.discard());
            clear(h, 0);
            h.assertTrue(g1 && g2 && !secondStanding, "другий дуб не впав від удару першого");
            h.succeed();
        });
    }

    // Fij (24.12): «дерево падає й бере листя сусіднього — друге має лишитися зі своїм листям, навіть якщо впритик»
    @GameTest(template = "arena", batch = "fell_pair3", timeoutTicks = 500)
    public static void neighbourKeepsLeaves3(GameTestHelper h) { neighbour(h, 3, false, Direction.WEST); }

    @GameTest(template = "arena", batch = "fell_pair1", timeoutTicks = 500)
    public static void neighbourKeepsLeavesTouching(GameTestHelper h) { neighbour(h, 1, false, Direction.WEST); }

    @GameTest(template = "arena", batch = "fell_pair_through", timeoutTicks = 700)
    public static void neighbourKeepsLeavesFallingThrough(GameTestHelper h) { neighbour(h, 3, false, Direction.EAST); }

    @GameTest(template = "arena", batch = "fell_pair_fancy", timeoutTicks = 500)
    public static void neighbourKeepsLeavesFancy(GameTestHelper h) { neighbour(h, 2, true, Direction.WEST); }

    /** Перше дерево валимо в бік side; друге за gap бл. на схід. Спершу друге росте саме — пам'ятаємо, які колоди й листя його */
    private static void neighbour(GameTestHelper h, int gap, boolean fancy, Direction side) { neighbour(h, gap, fancy, side, false); }

    @GameTest(template = "arena", batch = "fell_pair_spruce", timeoutTicks = 500)
    public static void neighbourKeepsLeavesSpruce(GameTestHelper h) { neighbour(h, 2, false, Direction.WEST, true); }

    private static void neighbour(GameTestHelper h, int gap, boolean fancy, Direction side, boolean spruce) {
        var logB = spruce ? Blocks.SPRUCE_LOG : Blocks.OAK_LOG;
        var leafB = spruce ? Blocks.SPRUCE_LEAVES : Blocks.OAK_LEAVES;
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        clear(h);
        var lvl = h.getLevel();
        double was = com.gigongibus.hungrycows.phys.PhysicsWorld.KNOCK_CHANCE;
        com.gigongibus.hungrycows.phys.PhysicsWorld.KNOCK_CHANCE = 0;
        BlockPos a = new BlockPos(6, 2, 7), b = a.east(gap), absA = h.absolutePos(a), absB = h.absolutePos(b);
        java.util.function.BiPredicate<BlockPos, Long> grow = (rel, seed) -> {
            BlockPos abs = h.absolutePos(rel);
            lvl.setBlock(abs.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
            var feat = lvl.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getHolderOrThrow(spruce ? TreeFeatures.SPRUCE : fancy ? TreeFeatures.FANCY_OAK : TreeFeatures.OAK).value();
            for (long s = seed; s < seed + 30; s++) if (feat.place(lvl, lvl.getChunkSource().getGenerator(), RandomSource.create(s), abs)) return true;
            return false;
        };
        boolean gb = grow.test(b, 11L);
        java.util.Set<BlockPos> logsB = new java.util.HashSet<>(), leavesB = new java.util.HashSet<>();
        for (BlockPos p : BlockPos.betweenClosed(absB.offset(-9, 0, -9), absB.offset(9, 22, 9))) {
            if (lvl.getBlockState(p).is(logB)) logsB.add(p.immutable());
            if (lvl.getBlockState(p).is(leafB)) leavesB.add(p.immutable());
        }
        boolean ga = grow.test(a, 40L);
        int both = 0;
        for (BlockPos p : BlockPos.betweenClosed(absA.offset(-12, 0, -12), absA.offset(12, 22, 12))) if (lvl.getBlockState(p).is(leafB)) both++;
        int total = both;
        var body = Felling.fellAt(lvl, absA, side);
        long lA = body == null ? 0 : body.body.parts.stream().filter(p -> p.leaf).count(), gA = body == null ? 0 : body.body.parts.stream().filter(p -> !p.leaf).count();
        int now = left(lvl, leavesB, leafB), rest = 0;
        for (BlockPos p : BlockPos.betweenClosed(absA.offset(-12, 0, -12), absA.offset(12, 22, 12))) if (lvl.getBlockState(p).is(leafB)) rest++;
        int extra = rest - now;
        h.runAfterDelay(side == Direction.EAST ? 560 : 260, () -> {
            com.gigongibus.hungrycows.phys.PhysicsWorld.KNOCK_CHANCE = was;
            int logs = left(lvl, logsB, logB), later = left(lvl, leavesB, leafB);
            var up = body == null ? null : body.body.q.transform(new org.joml.Vector3d(0, 1, 0));
            LOG.info("[тест] neighbour {} бл., розлогі {}, бік {}: виросли {} {}, упало колод {} і листя {} (разом було {}); у другого колод {} з {}, листя одразу {}, через 13 с {} з {}, зайвого {}; вісь дерева вгору {}{}",
                    gap, fancy, side, ga, gb, gA, lA, total, logs, logsB.size(), now, later, leavesB.size(), extra, up == null ? "-" : String.format("%.2f", up.y), body == null ? "" : " зникло " + body.isRemoved() + " спить " + body.body.asleep + " v " + body.body.v.length());
            clear(h);
            h.assertTrue(ga && gb && body != null && lA >= (fancy ? 250 : 45), "дерево не впало чи без листя: " + lA);
            h.assertTrue(logs == logsB.size(), "друге дерево втратило колоди: " + logs + " з " + logsB.size());
            // одразу крона друга ціла (чужого листя не забирає); падаючи, ламає лише те, що зачепило (Fij, 1.01): убік — мало, крізь неї — видно
            h.assertTrue(now >= leavesB.size() * (fancy ? 0.98 : 1) && extra <= (fancy ? 40 : 8), "перше забрало чуже листя: лишилось " + now + " з " + leavesB.size());
            if (side == Direction.EAST) h.assertTrue(later <= leavesB.size() - 5, "пройшло крізь крону й нічого не зламало: " + later + " з " + leavesB.size());
            else h.assertTrue(later >= leavesB.size() * 0.75, "падало в інший бік, а обламало забагато: " + later + " з " + leavesB.size());
            h.succeed();
        });
    }

    // Fij (25.12): «у великих дубів часто залишається пара блоків листя в повітрі»: після падіння природне листя має або впасти, або
    // триматися іншого дерева, що стоїть (не далі 6 листків від його колод). Багато великих дубів: самі й поруч з іншим
    static final int LEFT_SEEDS = 40, LEFT_RANGE = 14;

    @GameTest(template = "arena", batch = "fell_left", timeoutTicks = 400)
    public static void noLeavesLeftInAir(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        clear(h, LEFT_RANGE);
        var lvl = h.getLevel();
        BlockPos a = h.absolutePos(new BlockPos(7, 2, 7));
        // що росте поруч: нічого, звичайний дуб за 4, великий дуб за 5 блоків
        int[] bad = new int[3], left = new int[3], fell = new int[3];
        StringBuilder log = new StringBuilder();
        int[] n = { 0 };
        h.onEachTick(() -> {
            if (n[0] >= LEFT_SEEDS * 3) return;
            int kind = n[0] % 3;
            long seed = 100 + n[0] / 3;
            n[0]++;
            place(lvl, a, TreeFeatures.FANCY_OAK, seed);
            if (kind == 1) place(lvl, a.east(4), TreeFeatures.OAK, seed);
            if (kind == 2) place(lvl, a.south(5), TreeFeatures.FANCY_OAK, seed + 1000);
            if (Felling.fellAt(lvl, a, Direction.WEST) != null) {
                fell[kind]++;
                int f = floating(lvl, a, LEFT_RANGE).size();
                if (f > 0) { bad[kind]++; left[kind] += f; log.append(" ").append(kind).append("/").append(seed).append(":").append(f); }
            }
            clear(h, LEFT_RANGE);
        });
        h.runAfterDelay(LEFT_SEEDS * 3 + 20, () -> {
            LOG.info("[тест] noLeavesLeftInAir: упало {}, з листям у повітрі {}, листків {} (сам / біля дуба / біля великого){}",
                    java.util.Arrays.toString(fell), java.util.Arrays.toString(bad), java.util.Arrays.toString(left), log);
            h.assertTrue(fell[0] > LEFT_SEEDS / 2 && fell[2] > LEFT_SEEDS / 2, "дуби не виросли чи не впали");
            h.assertTrue(left[0] + left[1] + left[2] == 0, "листя лишилось у повітрі: " + java.util.Arrays.toString(left));
            h.succeed();
        });
    }

    private static void place(net.minecraft.server.level.ServerLevel lvl, BlockPos abs,
                              net.minecraft.resources.ResourceKey<net.minecraft.world.level.levelgen.feature.ConfiguredFeature<?, ?>> tree, long seed) {
        lvl.setBlock(abs.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
        var feat = lvl.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getHolderOrThrow(tree).value();
        for (long s = seed; s < seed + 3; s++) if (feat.place(lvl, lvl.getChunkSource().getGenerator(), RandomSource.create(s), abs)) return;
    }

    /** Природне листя, якого не тримає жодна колода (далі 6 листків) — воно висить у повітрі */
    static java.util.Set<BlockPos> floating(net.minecraft.server.level.ServerLevel lvl, BlockPos c, int r) {
        java.util.Set<BlockPos> leaves = new java.util.HashSet<>();
        java.util.List<BlockPos> now = new java.util.ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-r - 6, -6, -r - 6), c.offset(r + 6, 26, r + 6))) {   // колоди — із запасом: могли лягти й нижче майданчика
            var s = lvl.getBlockState(p);
            if (s.is(net.minecraft.tags.BlockTags.LOGS)) now.add(p.immutable());
            else if (s.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock && !s.getValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT)) leaves.add(p.immutable());
        }
        for (int step = 1; step < net.minecraft.world.level.block.LeavesBlock.DECAY_DISTANCE; step++) {
            java.util.List<BlockPos> next = new java.util.ArrayList<>();
            for (BlockPos p : now) for (Direction d : Direction.values()) if (leaves.remove(p.relative(d))) next.add(p.relative(d));
            now = next;
        }
        return leaves;
    }

    private static int left(net.minecraft.server.level.ServerLevel lvl, java.util.Set<BlockPos> set, net.minecraft.world.level.block.Block block) {
        int n = 0;
        for (BlockPos p : set) if (lvl.getBlockState(p).is(block)) n++;
        return n;
    }

    static net.minecraftforge.common.util.FakePlayer axePlayer(GameTestHelper h) {
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("breaker".getBytes()), "break_tester"));
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_AXE));
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        return p;
    }

    // Fij (21.11): «дерево повинно ставати фізичним, якщо його підірвати»; «ламати речі, на які падає»: вибух біля дуба — дуб
    // летить тілом (колоди не зникають), падає на ряд речей (ліхтар, скриня з предметом, ґрати) — ламає; камінь лишається
    @GameTest(template = "arena", batch = "fell_blast", timeoutTicks = 260)
    public static void blastMakesTreePhysical(GameTestHelper h) {
        TestWorld.calm(h);
        Wind.set(h.getLevel(), 0, true);
        var lvl = h.getLevel();
        BlockPos a = new BlockPos(4, 2, 7);
        boolean grown = growOak(h, a, 13);
        // речі на схід від дуба, де він ляже
        BlockPos[] things = { new BlockPos(6, 2, 6), new BlockPos(7, 2, 7), new BlockPos(8, 2, 8), new BlockPos(9, 2, 7) };
        h.setBlock(things[0], Blocks.LANTERN);
        h.setBlock(things[1], Blocks.CHEST);
        if (h.getBlockEntity(things[1]) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest)
            chest.setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND));
        h.setBlock(things[2], Blocks.IRON_BARS);
        h.setBlock(things[3], Blocks.STONE);
        BlockPos at = h.absolutePos(a.west());
        int[] logsBefore = { 0 };
        for (BlockPos p : BlockPos.betweenClosed(h.absolutePos(a), h.absolutePos(a).above(10))) if (lvl.getBlockState(p).is(Blocks.OAK_LOG)) logsBefore[0]++;
        lvl.explode(null, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, 2.5F, net.minecraft.world.level.Level.ExplosionInteraction.TNT);
        int[] bodies = { 0 };
        h.runAfterDelay(3, () -> bodies[0] = lvl.getEntitiesOfClass(com.gigongibus.hungrycows.phys.WoodBodyEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(a)).inflate(12)).size());
        h.runAfterDelay(240, () -> {
            int broken = 0;
            for (int i = 0; i < 3; i++) if (!h.getBlockState(things[i]).is(i == 0 ? Blocks.LANTERN : i == 1 ? Blocks.CHEST : Blocks.IRON_BARS)) broken++;
            boolean stone = h.getBlockState(things[3]).is(Blocks.STONE);
            int diamonds = lvl.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(a)).inflate(14),
                    it -> it.getItem().is(net.minecraft.world.item.Items.DIAMOND)).size();
            var all = lvl.getEntitiesOfClass(com.gigongibus.hungrycows.phys.WoodBodyEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(a)).inflate(14));
            int logsLeft = 0;
            for (var e : all) for (var p : e.body.parts) if (!p.gone && !p.leaf) logsLeft++;
            for (BlockPos p : BlockPos.betweenClosed(h.absolutePos(new BlockPos(0, 1, 0)), h.absolutePos(new BlockPos(14, 4, 14)))) if (lvl.getBlockState(p).is(Blocks.OAK_LOG)) logsLeft++;
            LOG.info("[тест] blastMakesTreePhysical: дуб {} ({} колод), тіл після вибуху {}, речей зламано {} з 3, камінь цілий {}, діамант випав {}, колод лишилось {}",
                    grown, logsBefore[0], bodies[0], broken, stone, diamonds, logsLeft);
            all.forEach(e -> e.discard());
            lvl.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(a)).inflate(16)).forEach(e -> e.discard());
            for (BlockPos t : things) h.setBlock(t, Blocks.AIR);
            clear(h, 0);
            h.assertTrue(grown && bodies[0] >= 1, "дуб від вибуху не став фізичним");
            h.assertTrue(logsLeft >= logsBefore[0] - 1, "колоди зникли від вибуху: " + logsLeft + " з " + logsBefore[0]);
            h.assertTrue(stone, "камінь зламано");
            h.succeed();
        });
    }
}
