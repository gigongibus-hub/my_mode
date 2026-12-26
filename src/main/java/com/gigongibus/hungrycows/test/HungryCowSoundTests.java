package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.CowHearing;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.NatureSpots;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Свої звуки (Fij, 25.12): кожен має запис у sounds.json і справжні файли, а корови розуміють, що почули */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowSoundTests {
    @GameTest(template = "platform", batch = "sounds")
    public static void soundsExistAndCowsKnowThem(GameTestHelper h) {
        String dir = "/assets/hungrycows/";
        int n = 0;
        try (var in = HungryCowsMod.class.getResourceAsStream(dir + "sounds.json")) {
            JsonObject all = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var id : ForgeRegistries.SOUND_EVENTS.getKeys()) {
                if (!id.getNamespace().equals(HungryCowsMod.MODID)) continue;
                n++;
                if (!all.has(id.getPath())) h.fail("немає в sounds.json: " + id);
                for (var s : all.getAsJsonObject(id.getPath()).getAsJsonArray("sounds")) {
                    String f = s.getAsJsonObject().get("name").getAsString();
                    if (!f.startsWith("hungrycows:")) continue;
                    try (var file = HungryCowsMod.class.getResourceAsStream(dir + "sounds/" + f.substring(11) + ".ogg")) {
                        if (file == null) h.fail("немає файла " + f);
                    }
                }
            }
            if (n != all.size() || n == 0) h.fail("звуків у грі " + n + ", у sounds.json " + all.size());
        } catch (java.io.IOException e) {
            h.fail("не прочитав: " + e);
        }
        expect(h, "entity.cow.moo", CowHearing.Kind.MOO);
        expect(h, "entity.cow.hum", CowHearing.Kind.MOO);
        expect(h, "cow.breath", null);
        expect(h, "entity.cow.sick", CowHearing.Kind.MOO);
        expect(h, "cow.rustle", null);
        expect(h, "nature.howl", CowHearing.Kind.OTHER);
        expect(h, "cow.bite", CowHearing.Kind.OTHER);
        expect(h, "wood.chop", CowHearing.Kind.OTHER);
        expect(h, "wood.knock", CowHearing.Kind.OTHER);
        expect(h, "wood.split", CowHearing.Kind.BREAK);
        expect(h, "wood.crack", CowHearing.Kind.BREAK);
        h.succeed();
    }

    /** Виє лише один за всю зграю; приручений — ніколи; хвора корова мукає хрипко */
    @GameTest(template = "arena", batch = "sounds")
    public static void packHowlsOnceSickCowHoarse(GameTestHelper h) {
        var wolves = new java.util.ArrayList<net.minecraft.world.entity.animal.Wolf>();
        for (int i = 0; i < 4; i++) {
            var w = h.spawnWithNoFreeWill(net.minecraft.world.entity.EntityType.WOLF, 5 + i, 2, 5);
            w.setTame(i == 3);
            wolves.add(w);
        }
        int howls = 0, size = 0;
        for (var w : wolves.subList(0, 3)) {
            int n = com.gigongibus.hungrycows.WolfHowl.howl(h.getLevel(), w);
            if (n > 0) { howls++; size = n; }
        }
        var cow = TestWorld.cow(h, new net.minecraft.core.BlockPos(10, 2, 10));
        var healthy = cow.voice();
        cow.disease.infect();
        var sick = cow.voice();
        wolves.forEach(net.minecraft.world.entity.Entity::discard);
        cow.discard();
        if (howls != 1 || size != 3) h.fail("вили " + howls + " раз(ів), у зграї " + size + " (треба 1 і 3)");
        if (healthy != com.gigongibus.hungrycows.ModSounds.MOO.get() || sick != com.gigongibus.hungrycows.ModSounds.SICK_MOO.get()) h.fail("голос корови не той");
        h.succeed();
    }

    /** Fij, 26.12: птахи — у 10% малих дерев і 30% великих, цвіркуни — у 40% високої трави й 15% низької; те саме місце відповідає однаково */
    @GameTest(template = "arena", batch = "sounds")
    public static void birdsInTreesCricketsInGrass(GameTestHelper h) {
        var rnd = net.minecraft.util.RandomSource.create(5);
        int small = 0, big = 0, tall = 0, low = 0, same = 0, n = 20000;
        var at = net.minecraft.core.BlockPos.ZERO;
        for (int i = 0; i < n; i++) {
            var p = new net.minecraft.core.BlockPos(rnd.nextInt(2000) - 1000, 60 + rnd.nextInt(20), rnd.nextInt(2000) - 1000);
            if (NatureSpots.hasBirds(new NatureSpots.Tree(p, at, false))) small++;
            if (NatureSpots.hasBirds(new NatureSpots.Tree(p, at, true))) big++;
            boolean c = NatureSpots.hasCricket(Blocks.TALL_GRASS.defaultBlockState(), p, 3);
            if (c) tall++;
            if (c == NatureSpots.hasCricket(Blocks.TALL_GRASS.defaultBlockState(), p, 3)) same++;
            if (NatureSpots.hasCricket(Blocks.GRASS.defaultBlockState(), p, 3)) low++;
        }
        String got = "малі " + small * 100F / n + "%, великі " + big * 100F / n + "%, висока трава " + tall * 100F / n + "%, низька " + low * 100F / n + "%";
        if (Math.abs(small - n * 0.1) > n * 0.01 || Math.abs(big - n * 0.3) > n * 0.015 || Math.abs(tall - n * 0.4) > n * 0.015
                || Math.abs(low - n * 0.15) > n * 0.012 || same != n) h.fail(got);

        // справжні дерева гри: звичайний дуб — малий, розлогий — великий, ялина — мала, 2×2 — велика; стовп — не дерево
        var level = h.getLevel();
        StringBuilder bad = new StringBuilder();
        Object[][] trees = {{TreeFeatures.OAK, false}, {TreeFeatures.SPRUCE, false}, {TreeFeatures.MEGA_SPRUCE, true}, {TreeFeatures.DARK_OAK, true}, {TreeFeatures.FANCY_OAK, true}};
        var base = h.absolutePos(new net.minecraft.core.BlockPos(7, 2, 7));
        for (int i = 0; i < trees.length; i++) {
            for (var p : net.minecraft.core.BlockPos.betweenClosed(base.offset(0, -1, 0), base.offset(1, -1, 1))) level.setBlock(p, Blocks.DIRT.defaultBlockState(), 2);
            @SuppressWarnings("unchecked") var key = (net.minecraft.resources.ResourceKey<net.minecraft.world.level.levelgen.feature.ConfiguredFeature<?, ?>>) trees[i][0];
            var f = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.CONFIGURED_FEATURE).getOrThrow(key);
            int right = 0, grown = 0;
            for (int k = 0; k < 8; k++) {
                if (!f.place(level, level.getChunkSource().getGenerator(), net.minecraft.util.RandomSource.create(k * 77L + i), base)) continue;
                grown++;
                var top = base.atY(level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, base.getX(), base.getZ()) - 1);
                var t = NatureSpots.treeUnder(level, top);
                if (t != null && t.root().equals(base) && t.big() == (boolean) trees[i][1]) right++;
                for (var p : net.minecraft.core.BlockPos.betweenClosed(base.offset(-12, 0, -12), base.offset(12, 40, 12)))
                    if (level.getBlockState(p).is(net.minecraft.tags.BlockTags.LEAVES) || level.getBlockState(p).is(net.minecraft.tags.BlockTags.LOGS) || level.getBlockState(p).is(Blocks.VINE))
                        level.setBlock(p.immutable(), Blocks.AIR.defaultBlockState(), 2 | 16);
            }
            com.mojang.logging.LogUtils.getLogger().info("[тест] дерево {}: вірно {} з {}", key.location(), right, grown);
            // невеликий «розлогий» дуб буває з 5–7 колод — він і справді малий
            if (grown == 0 || right < (key == TreeFeatures.FANCY_OAK ? grown * 0.6 : grown)) bad.append(key.location().getPath()).append(' ').append(right).append('/').append(grown).append("; ");
        }
        for (var p : net.minecraft.core.BlockPos.betweenClosed(base.offset(0, -1, 0), base.offset(1, -1, 1))) level.setBlock(p, Blocks.STONE.defaultBlockState(), 2);
        if (!bad.isEmpty()) h.fail(bad.toString());
        com.mojang.logging.LogUtils.getLogger().info("[тест] {}", got);
        h.succeed();
    }

    private static void expect(GameTestHelper h, String id, CowHearing.Kind kind) {
        var k = CowHearing.classify(HungryCowsMod.MODID + ":" + id, null);
        if (k != kind) h.fail(id + ": корова почула «" + k + "», а треба «" + kind + "»");
    }
}
