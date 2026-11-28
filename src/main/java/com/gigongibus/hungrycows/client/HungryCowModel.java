package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.client.model.CowModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.animal.Cow;

/** Ванільна модель корови + IK ніг (`CowIK`): кожна нога видовжується до землі й лишається прямовисною, коли тулуб нахилений */
public class HungryCowModel extends CowModel<Cow> {
    public HungryCowModel(ModelPart root) {
        super(root);
    }

    // де копита відносно середини (блоки, без гена розміру й без «теляти»): з самої моделі
    public double front() { return -leftFrontLeg.z / 16.0; }
    public double hind() { return leftHindLeg.z / 16.0; }
    public double side() { return Math.abs(leftFrontLeg.x) / 16.0; }
    public static final double LEG = 12 / 16.0;   // нога ванільної корови — 12 пікс.

    @Override
    public void setupAnim(Cow cow, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        super.setupAnim(cow, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);
        ModelPart[] legs = { rightFrontLeg, leftFrontLeg, rightHindLeg, leftHindLeg };
        if (!(cow instanceof HungryCow c)) { for (ModelPart l : legs) l.yScale = 1; return; }
        CowIK.State s = c.ik;
        float counter = (float) Math.toRadians(s.pitch);   // тулуб нахилений — ноги назад до прямовисного
        for (int i = 0; i < 4; i++) {
            legs[i].yScale = 1 + s.stretch[i] - CowIK.LIFT_UP * s.lift[i];   // підняла копито — нога коротша …
            legs[i].xRot += counter - CowIK.LIFT_SWING * s.lift[i];          // … і трохи винесена вперед
        }
    }
}
