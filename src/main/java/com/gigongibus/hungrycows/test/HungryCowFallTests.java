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
}
