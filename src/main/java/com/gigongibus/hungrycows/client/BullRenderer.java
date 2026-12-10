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
    // Корова Fij (28.11: «повинна бути менша хоча б трохи, ніж бик, як у реальних тварин»): її модель уже ~94% бика, ×0,85 →
    // ≈ 1,7 бл. заввишки й 2,4 завдовжки (бик ≈ 2 і 2,85) — корова ~84% бика. Теля — половина.
    public static final float COW_MODEL_SCALE = 0.85F;
    public static final float CALF_SCALE = 0.5F;
    // Теля Fij (02.12): холка моделі 24 пікс., у корови 31 × 0,85 ≈ 26,4 → ×1,1 — наприкінці дитинства теля заввишки як доросла;
    // менше — за віком (`ageScale`: новонароджене 0,4), як рамка
    public static final float CALF_MODEL_SCALE = com.gigongibus.hungrycows.CowCalfhood.MODEL_SCALE;
    // Fij (02.12): теля «з часом темніє все більше» — наприкінці дитинства на 30% темніше (ПРОПОЗИЦІЯ), потім доросла шкура
    public static final float CALF_DARKEN = 0.3F;

    private final BullModel geo;

    public BullRenderer(EntityRendererProvider.Context context) {
        this(context, new BullModel());
    }

    public BullRenderer(EntityRendererProvider.Context context, BullModel model) {
        super(context, model);
        this.geo = model;
        this.shadowRadius = model.cowModel ? 0.75F : 0.9F;
        addRenderLayer(new WoundLayer(this));   // рани від вибуху: червоний зріз і кров саме звідти (Fij, 29.11)
    }

    /** Матриця на початку малювання корови (камера + зсув до корови) — `WoundLayer` рахує з неї, де рана у світі */
    public org.joml.Matrix4f base;

    /** Масштаб моделі: бик / корова / теля × ген розміру */
    public float scaleOf(HungryCow cow) {
        return (geo.calfModel ? CALF_MODEL_SCALE : geo.cowModel ? COW_MODEL_SCALE : MODEL_SCALE) * cow.sizeScale() * cow.ageScale();
    }

    @Override
    public void render(HungryCow cow, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        float s = scaleOf(cow);
        this.scaleWidth = s;
        this.scaleHeight = s;
        this.base = new org.joml.Matrix4f(pose.last().pose());
        super.render(cow, yaw, partialTick, pose, buffers, light);
    }

    /** Мокре новонароджене — темніше (Fij, 01.12), висихає — світлішає */
    @Override
    public software.bernie.geckolib.core.object.Color getRenderColor(HungryCow cow, float partialTick, int packedLight) {
        software.bernie.geckolib.core.object.Color c = super.getRenderColor(cow, partialTick, packedLight);
        int wet = cow.wetNow();
        float k = 1 - 0.35F * wet / 100F;
        if (geo.calfModel) k *= 1 - CALF_DARKEN * cow.growth();   // теля темніє з віком (Fij, 02.12)
        if (k >= 0.999F) return c;
        return software.bernie.geckolib.core.object.Color.ofRGBA(c.getRedFloat() * k, c.getGreenFloat() * k, c.getBlueFloat() * k, c.getAlphaFloat());
    }

    @Override
    protected void applyRotations(HungryCow cow, PoseStack pose, float ageInTicks, float rotationYaw, float partialTick) {
        if (cow.ragdollVisual()) {   // падає тілом (Fij, 29.11) — тулуб за фізикою, звичайний поворот і смерть-«на бік» не потрібні
            RagdollView.applyBody(cow, pose, partialTick, rotationYaw);
            return;
        }
        super.applyRotations(cow, pose, ageInTicks, rotationYaw, partialTick);
        if (geo.fallModel) return;   // падіння новонародженого (анімація Fij) — тулуб не нахиляти за землею (IK)
        // IK (Fij, 28.11): як у корів — тулуб за землею під копитами (модель Fij: копита 1 бл. уперед і 15/16 назад, 0,5 убік, нога 1 бл.)
        double k = scaleOf(cow);
        if (cow.lyingVisual() || System.getenv("HC_SLEEP_DEBUG") != null) {   // корова лягла спати — лежить рівно (ноги складає анімація сну)
            if (cow.isUnconsciousVisual()) pose.mulPose(Axis.ZP.rotationDegrees(90F));
            return;
        }
        CowIK.State s = CowIK.update(cow, partialTick, geo.front * k, geo.hind * k, geo.side * k, geo.leg * k);
        float mid = (float) ((geo.hind - geo.front) * k / 2);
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
