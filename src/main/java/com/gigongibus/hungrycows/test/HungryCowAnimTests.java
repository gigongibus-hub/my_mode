package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.anim.AnimClip;
import com.gigongibus.hungrycows.anim.PlayerRig;
import com.mojang.logging.LogUtils;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;
import org.slf4j.Logger;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Тести анімацій гравця (Fij, 23.12: «можеш робити тести для анімацій»): рахують позу за файлом кліпу (`PlayerRig`) і
 * перевіряють, що вона така, як на картинках Fij — рубання колоди: сокира обома руками високо над головою, удар униз у колоду
 * перед собою, тулуб гнеться вперед у поясі, ноги розставлені.
 */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowAnimTests {
    private static final Logger LOG = LogUtils.getLogger();

    static AnimClip load(String name) {
        try (var in = HungryCowAnimTests.class.getResourceAsStream("/assets/hungrycows/player_animations/" + name + ".json")) {
            if (in == null) throw new IllegalStateException("немає файлу " + name);
            return AnimClip.parse(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }

    static String v(Vector3f p) { return String.format("(%.1f; %.1f; %.1f)", p.x, p.y, p.z); }

    @GameTest(template = "platform", batch = "anim", timeoutTicks = 20)
    public static void chopLogLikeFijPictures(GameTestHelper h) {
        AnimClip c = load("chop_log");
        StringBuilder log = new StringBuilder();
        Vector3f prevR = null;
        boolean descends = true;
        float maxGap = 0, maxWaistDrift = 0, maxCross = -99;
        for (double t = 0; t <= c.length + 0.0001; t += 0.03125) {
            Vector3f r = PlayerRig.hand(c, t, true), l = PlayerRig.hand(c, t, false);
            maxGap = Math.max(maxGap, r.distance(l));
            maxCross = Math.max(maxCross, r.x - l.x);                                 // права лівіше лівої — руки навхрест
            Vector3f w = PlayerRig.waist(c, t);
            maxWaistDrift = Math.max(maxWaistDrift, Math.abs(w.z) + Math.abs(w.y - PlayerRig.WAIST));
            if (t > 0.5 && t <= 1.0001 && prevR != null && r.y < prevR.y - 0.3F) descends = false;   // удар — кулаки лише йдуть униз (0,3 — вершина дуги над головою)
            if (t >= 0.5) prevR = r;
            log.append(String.format(" t%.2f: права %s ліва %s тулуб %.0f°;", t, v(r), v(l), PlayerRig.bodyPitch(c, t)));
        }
        Vector3f up = PlayerRig.hand(c, 0.5, true), hit = PlayerRig.hand(c, 1.0, true);
        LOG.info("[тест] chopLogLikeFijPictures:{} | найбільша щілина між кулаками {}, пояс з'їжджає до {}", log, maxGap, maxWaistDrift);
        // обома руками: кулаки весь час поруч на руків'ї
        h.assertTrue(maxCross <= 0.5F, "руки перехрещуються: права лівіше лівої на " + maxCross);
        h.assertTrue(maxGap <= 4.5F, "кулаки розходяться на " + maxGap + " пікс. — сокиру тримає не обома руками");
        // замах: кулаки над маківкою, не далеко попереду голови
        h.assertTrue(up.y <= PlayerRig.HEAD_TOP + 1.5F && up.z > -5, "замах не над головою: " + v(up));
        // удар: перед собою, на висоті колоди, що лежить на землі (верх колоди — 7 пікс. під шиєю, пояс — 12)
        h.assertTrue(hit.z <= -8 && hit.y >= 5 && hit.y <= 13, "удар не в колоду перед собою: " + v(hit));
        h.assertTrue(descends, "під час удару кулаки йдуть угору");
        // тулуб нахиляється вперед на ударі, назад на замаху; гнеться в поясі (пояс над ногами)
        h.assertTrue(PlayerRig.bodyPitch(c, 1.0) >= 12 && PlayerRig.bodyPitch(c, 0.5) <= 0, "тулуб не гнеться: удар " + PlayerRig.bodyPitch(c, 1.0));
        h.assertTrue(maxWaistDrift <= 0.6F, "тулуб гнеться в шиї, а не в поясі: пояс з'їжджає на " + maxWaistDrift);
        // ноги розставлені
        float[] rl = c.sample("rightLeg", 0, 0.5), ll = c.sample("leftLeg", 0, 0.5);
        h.assertTrue(rl != null && ll != null && rl[2] >= 4 && ll[2] <= -4, "ноги не розставлені");
        h.succeed();
    }

    // Рубання стовбура: замах збоку (праворуч, тулуб повернутий), удар упоперек униз, низько — зарубка на стовбурі на 3–13 пікс.
    // від землі, тож руки йдуть до колін, тулуб нахиляється; обома руками весь час, руки не навхрест
    @GameTest(template = "platform", batch = "anim", timeoutTicks = 20)
    public static void chopTreeLowSideSwing(GameTestHelper h) {
        AnimClip c = load("chop_tree");
        StringBuilder log = new StringBuilder();
        float maxGap = 0, maxCross = -99, maxWaistDrift = 0;
        for (double t = 0; t <= c.length + 0.0001; t += 0.03125) {
            Vector3f r = PlayerRig.hand(c, t, true), l = PlayerRig.hand(c, t, false);
            maxGap = Math.max(maxGap, r.distance(l));
            maxCross = Math.max(maxCross, r.x - l.x);
            Vector3f w = PlayerRig.waist(c, t);
            maxWaistDrift = Math.max(maxWaistDrift, Math.abs(w.x) + Math.abs(w.z) + Math.abs(w.y - PlayerRig.WAIST));
            log.append(String.format(" t%.2f: права %s ліва %s;", t, v(r), v(l)));
        }
        Vector3f up = PlayerRig.hand(c, 0.5, true), hit = PlayerRig.hand(c, 1.0, true), hitL = PlayerRig.hand(c, 1.0, false);
        Vector3f mid = new Vector3f(hit).add(hitL).mul(0.5F);
        LOG.info("[тест] chopTreeLowSideSwing:{} | щілина {}, навхрест {}, пояс {}", log, maxGap, maxCross, maxWaistDrift);
        h.assertTrue(maxGap <= 4.5F, "кулаки розходяться на " + maxGap);
        h.assertTrue(maxCross <= 0.5F, "руки навхрест на " + maxCross);
        h.assertTrue(maxWaistDrift <= 0.6F, "тулуб гнеться не в поясі: " + maxWaistDrift);
        // відео Fij: сокира за правим плечем, кулаки біля вуха — вище плечей (плечі на 2 пікс. під шиєю)
        h.assertTrue(up.x <= -6 && up.y <= -2, "замах не за правим плечем на висоті голови: " + v(up));
        // і тулуб на замаху сильно повернутий праворуч, на ударі — назад, трохи ліворуч
        h.assertTrue(PlayerRig.bodyYaw(c, 0.5) >= 40 && PlayerRig.bodyYaw(c, 1.0) <= 0, "тулуб не закручується: замах " + PlayerRig.bodyYaw(c, 0.5));
        h.assertTrue(mid.y >= 11 && mid.z <= -6 && Math.abs(mid.x) <= 3, "удар не низько перед собою: " + v(mid));
        h.assertTrue(PlayerRig.bodyPitch(c, 1.0) >= 20, "на ударі тулуб не нахилився");
        stuckThenPulled(h, c);
        h.succeed();
    }

    // Fij (27.12): на третьому блоці б'є згори вниз над головою — замах за голову, руки прямо вперед, лезо в стовбурі вище голови
    @GameTest(template = "platform", batch = "anim", timeoutTicks = 20)
    public static void chopHighOverhead(GameTestHelper h) {
        AnimClip c = load("chop_high");
        float gap = 0, cross = -99, waist = 0;
        for (double t = 0; t <= c.length + 0.0001; t += 0.03125) {
            Vector3f r = PlayerRig.hand(c, t, true), l = PlayerRig.hand(c, t, false);
            gap = Math.max(gap, r.distance(l));
            cross = Math.max(cross, r.x - l.x);
            Vector3f w = PlayerRig.waist(c, t);
            waist = Math.max(waist, Math.abs(w.z) + Math.abs(w.y - PlayerRig.WAIST));
        }
        Vector3f up = PlayerRig.hand(c, 0.5, true), hit = PlayerRig.hand(c, 1.0, true);
        LOG.info("[тест] chopHighOverhead: замах {}, удар {}, щілина {}, навхрест {}, пояс {}", v(up), v(hit), gap, cross, waist);
        h.assertTrue(gap <= 4.5F && cross <= 0.5F && waist <= 0.6F, "руки нарізно: " + gap + " " + cross + " " + waist);
        h.assertTrue(up.y <= PlayerRig.HEAD_TOP + 1.5F && up.z > -3, "замах не над головою: " + v(up));
        h.assertTrue(hit.z <= -8 && hit.y <= 3 && hit.y > up.y, "удар не високо перед собою: " + v(hit));
        h.succeed();
    }

    // відео Fij: сокира після удару мить стоїть у дереві (кулаки майже не рухаються), потім ривок — висмикує (кулаки вгору й до себе)
    static void stuckThenPulled(GameTestHelper h, AnimClip c) {
        h.assertTrue(c.length >= 1.3, "немає «застрягла й висмикнув» після удару (кліп до " + c.length + ")");
        Vector3f hit = PlayerRig.hand(c, 1.0, true), hold = PlayerRig.hand(c, 1.25, true), pull = PlayerRig.hand(c, c.length, true);
        LOG.info("[тест] застрягла {} → {}, висмикнув {}", v(hit), v(hold), v(pull));
        h.assertTrue(hit.distance(hold) <= 1.5F, "сокира не тримається в дереві: " + v(hit) + " → " + v(hold));
        h.assertTrue(pull.y <= hold.y - 1 && pull.z >= hold.z, "не висмикує: " + v(hold) + " → " + v(pull));
    }

    // Fij (26.12): держак на землі — гравець на колінах, один кінець у землі, другий у лівій руці, права з пемзою ходить уздовж;
    // і стоячи, коли держак на блоці. Кулаки точно на місці, руки не розтягнуті
    @GameTest(template = "platform", batch = "anim", timeoutTicks = 20)
    public static void sandStickInGround(GameTestHelper h) {
        StringBuilder log = new StringBuilder();
        for (float high : new float[]{ 0, 0.5F, 1, 1.25F }) for (float at = 0; at <= 1; at += 0.25F) {
            boolean sit = high < com.gigongibus.hungrycows.anim.SandPose.LOW;
            float ys = (sit ? com.gigongibus.hungrycows.anim.SandPose.GROUND : 24) - high / com.gigongibus.hungrycows.anim.SandPose.PX;
            var s = new com.gigongibus.hungrycows.anim.SandPose(ys, sit, at);
            log.append(String.format(" [%.2f/%.2f] низ %s ліва %s права %s руки ×%.2f ×%.2f;", high, at, v(s.far), v(s.hold), v(s.fist), s.stretch(true), s.stretch(false)));
            h.assertTrue(Math.abs(s.far.distance(s.top) - com.gigongibus.hungrycows.anim.SandPose.LENGTH) < 0.05F, "держак іншої довжини: " + s.far.distance(s.top));
            h.assertTrue(sit ? s.far.y > ys && s.far.y < ys + 2 : Math.abs(s.far.y - ys) <= 0.6F, "кінець держака не на опорі: " + v(s.far) + ", опора " + ys);
            h.assertTrue(s.top.y < s.far.y - 3 && s.top.z > s.far.z, "другий кінець не піднятий до гравця: " + v(s.top));
            for (boolean right : new boolean[]{ true, false }) {
                float k = s.stretch(right);
                Vector3f fist = s.arm(right).transform(new Vector3f(right ? -1 : 1, PlayerRig.HAND_DOWN * k, 0)).add(s.shoulder(right));
                h.assertTrue(fist.distance(right ? s.fist : s.hold) < 0.1F, "кулак не на місці: " + v(fist));
                h.assertTrue(k >= 0.7F && k <= 1.32F, "рука розтягнута ×" + k + " (висота " + high + ", пемза " + at + ", права " + right + ")");
            }
            h.assertTrue(s.fist.distance(s.hold) > 2.5F, "руки одна в одній");
        }
        LOG.info("[тест] sandStickInGround:{}", log);
        h.assertTrue(Math.abs(com.gigongibus.hungrycows.anim.SandPose.drop((float) Math.PI / 2) - com.gigongibus.hungrycows.anim.SandPose.SIT_DROP) < 0.01F, "сидить не на землі");
        h.succeed();
    }
}
