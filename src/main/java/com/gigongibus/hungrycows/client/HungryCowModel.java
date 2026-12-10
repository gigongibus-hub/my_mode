package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.client.model.CowModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.animal.Cow;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Ванільна модель корови + IK ніг (`CowIK`). Fij (28.11: «щоб ноги не так сильно зменшувались, а згинались, як справжні»):
 * кожна нога — дві половинки з «коліном» посередині (текстура та сама: верхня половинка бере верх ноги, нижня — низ).
 * Треба коротша нога — згинається в коліні (передні — коліном уперед, задні — скакальним суглобом назад), копито лишається
 * під плечем; довша — трохи видовжується. Перебирання копит теж згинає коліно (копито піднімається, як у справжньої).
 */
public class HungryCowModel extends CowModel<Cow> {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double LEG = 12 / 16.0;            // нога ванільної корови — 12 пікс.
    static final float HALF = 6F;                          // коліно посередині (6 + 6 пікс.)
    static final float MAX_BEND = (float) Math.toRadians(60); // згинається не більше 60° (нога вдвічі коротша)
    static final String[] LEGS = { "right_front_leg", "left_front_leg", "right_hind_leg", "left_hind_leg" };
    static final String KNEE = "knee";

    public HungryCowModel(ModelPart root) {
        super(withKnees(root));
    }

    /** Ті самі голова й тулуб, а ноги — з коліном (заміняємо цілі бруски ніг на дві половинки, текстура та сама) */
    static ModelPart withKnees(ModelPart root) {
        Map<String, ModelPart> ch = new HashMap<>();
        ch.put("head", root.getChild("head"));
        ch.put("body", root.getChild("body"));
        Set<Direction> all = EnumSet.allOf(Direction.class);
        for (String n : LEGS) {
            ModelPart orig = root.getChild(n);
            ModelPart.Cube upper = new ModelPart.Cube(0, 16, -2, 0, -2, 4, HALF, 4, 0, 0, 0, false, 64, 32, all);
            ModelPart.Cube lower = new ModelPart.Cube(0, 16 + (int) HALF, -2, 0, -2, 4, HALF, 4, 0, 0, 0, false, 64, 32, all);
            ModelPart knee = new ModelPart(List.of(lower), Map.of());
            knee.setPos(0, HALF, 0);
            knee.setInitialPose(knee.storePose());
            ModelPart leg = new ModelPart(List.of(upper), Map.of(KNEE, knee));
            leg.loadPose(orig.storePose());
            leg.setInitialPose(orig.storePose());
            ch.put(n, leg);
        }
        return new ModelPart(List.of(), ch);
    }

    // де копита відносно середини (блоки, без гена розміру й без «теляти»): з самої моделі
    public double front() { return -leftFrontLeg.z / 16.0; }
    public double hind() { return leftHindLeg.z / 16.0; }
    public double side() { return Math.abs(leftFrontLeg.x) / 16.0; }

    /**
     * Кути коліна для потрібної довжини ноги (частка: 1 — звичайна). Вертає {кут стегна, кут коліна, видовження}.
     * front — передня (коліно вперед), інакше задня (суглоб назад). Знак — як у ванільної моделі (мінус — низ уперед).
     */
    /** Нога довжини length: зігнута в коліні на частку w (0 — пряма, коротша/довша; 1 — повний згин), між ними — плавно */
    public static float[] bendBlend(float length, boolean front, float w) {
        if (w <= 0.001F) return new float[] { 0, 0, length - 1 };
        float[] b = bend(length, front), st = { 0, 0, length - 1 };
        return new float[] { st[0] + (b[0] - st[0]) * w, st[1] + (b[1] - st[1]) * w, st[2] + (b[2] - st[2]) * w };
    }

    public static float[] bend(float length, boolean front) {
        if (length >= 1) return new float[] { 0, 0, length - 1 };
        float a = (float) Math.acos(Mth.clamp(length, Math.cos(MAX_BEND), 1));
        float s = front ? -1 : 1;
        return new float[] { s * a, -2 * s * a, 0 };
    }

    @Override
    public void setupAnim(Cow cow, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        super.setupAnim(cow, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);
        ModelPart[] legs = { rightFrontLeg, leftFrontLeg, rightHindLeg, leftHindLeg };
        if (!(cow instanceof HungryCow c)) {
            for (ModelPart l : legs) { l.yScale = 1; l.getChild(KNEE).xRot = 0; }
            return;
        }
        CowIK.State s = c.ik;
        float counter = (float) Math.toRadians(s.pitch);   // тулуб нахилений — ноги назад до прямовисного
        for (int i = 0; i < 4; i++) {
            float len = 1 + s.stretch[i] - CowIK.LIFT_UP * s.lift[i];   // підняла копито — нога коротша …
            // Fij (28.11): коліно згинається ЛИШЕ коли нога ступає вниз; інакше — як раніше (нога коротшає/довшає)
            float[] b = bendBlend(len, i < 2, s.bendW[i]);
            legs[i].yScale = 1 + b[2];
            legs[i].xRot += counter + b[0] - CowIK.LIFT_SWING * s.lift[i];   // … і трохи винесена вперед
            legs[i].getChild(KNEE).xRot = b[1];
        }
    }
}
