package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.CowHearing;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
        expect(h, "cow.bite", CowHearing.Kind.OTHER);
        expect(h, "wood.chop", CowHearing.Kind.OTHER);
        expect(h, "wood.knock", CowHearing.Kind.OTHER);
        expect(h, "wood.split", CowHearing.Kind.BREAK);
        expect(h, "wood.crack", CowHearing.Kind.BREAK);
        h.succeed();
    }

    private static void expect(GameTestHelper h, String id, CowHearing.Kind kind) {
        var k = CowHearing.classify(HungryCowsMod.MODID + ":" + id, null);
        if (k != kind) h.fail(id + ": корова почула «" + k + "», а треба «" + kind + "»");
    }
}
