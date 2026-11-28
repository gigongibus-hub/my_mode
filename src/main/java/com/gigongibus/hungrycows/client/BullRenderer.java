package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCow;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/** Рендерер дорослого бика: модель Fij, розмір за геном, без тями — лежить на боці */
public class BullRenderer extends GeoEntityRenderer<HungryCow> {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    // Модель Fij: 1,25 × 2,1 × 3 бл. Fij: «трохи більший за гравця» (гравець 1,8) — 0,95 → ≈ 2 бл. заввишки (× ген розміру).
    // Хітбокс (для ходьби, дверей) лишається коров'ячим — інакше бик не пролазив би в проходи 1 бл.
    public static final float MODEL_SCALE = 0.95F;

    public BullRenderer(EntityRendererProvider.Context context) {
        super(context, new BullModel());
        this.shadowRadius = 0.9F;
    }

    @Override
    public void render(HungryCow cow, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        float s = MODEL_SCALE * cow.sizeScale();
        this.scaleWidth = s;
        this.scaleHeight = s;
        super.render(cow, yaw, partialTick, pose, buffers, light);
    }

    @Override
    protected void applyRotations(HungryCow cow, PoseStack pose, float ageInTicks, float rotationYaw, float partialTick) {
        super.applyRotations(cow, pose, ageInTicks, rotationYaw, partialTick);
        // IK (Fij, 28.11): як у корів — тулуб за землею під копитами (модель Fij: копита 1 бл. уперед і 15/16 назад, 0,5 убік, нога 1 бл.)
        double k = MODEL_SCALE * cow.sizeScale();
        CowIK.State s = CowIK.update(cow, partialTick, BullModel.FRONT * k, BullModel.HIND * k, BullModel.SIDE * k, BullModel.LEG * k);
        float mid = (float) ((BullModel.HIND - BullModel.FRONT) * k / 2);
        pose.translate(0, s.drop, mid);
        pose.mulPose(Axis.XP.rotationDegrees(s.pitch));
        if (s.fallPitch != 0 || s.fallRoll != 0) {   // падає з краю — хилиться в бік руху (довкола середини тіла)
            float hc = (float) (0.7 * k);
            pose.translate(0, hc, 0);
            pose.mulPose(Axis.XP.rotationDegrees(s.fallPitch));
            pose.mulPose(Axis.ZP.rotationDegrees(s.fallRoll));
            pose.translate(0, -hc, 0);
        }
        pose.translate(0, 0, -mid);
        if (cow.isUnconsciousVisual()) pose.mulPose(Axis.ZP.rotationDegrees(90F));   // без тями від спеки — на боці
    }
}
