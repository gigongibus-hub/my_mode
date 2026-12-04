package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCow;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/** Дорослий бик — модель бика Fij (GeckoLib); корови й телята — модель корови Fij (GeckoLib, 28.11) або стара ванільна з мастями */
public class HungryCowDispatchRenderer extends EntityRenderer<HungryCow> {
    private final HungryCowRenderer cow;
    private final BullRenderer bull;
    private final BullRenderer cowGeo;
    private final BullRenderer calfGeo;   // теля Fij (02.12)
    private final BullRenderer calfFallGeo;   // новонароджене падає/встає — скелет Fij (03.12)
    // Fij (28.11): корови й телята — нова модель Fij (GeckoLib); false — стара ванільна з мастями (вона лишається, «нічого не ламати»)
    public static boolean NEW_COW_MODEL = true;

    public HungryCowDispatchRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.cow = new HungryCowRenderer(context);
        this.bull = new BullRenderer(context);
        this.cowGeo = new BullRenderer(context, BullModel.cow());
        this.calfGeo = new BullRenderer(context, BullModel.calf());
        this.calfFallGeo = new BullRenderer(context, BullModel.calfFall());
        this.shadowRadius = 0.7F;
    }

    @Override
    public void render(HungryCow e, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        if (e.bullModel()) bull.render(e, yaw, partialTick, pose, buffers, light);
        else if (NEW_COW_MODEL && e.isBaby()) (e.newbornVisual() != HungryCow.NB_NONE ? calfFallGeo : calfGeo).render(e, yaw, partialTick, pose, buffers, light);
        else if (NEW_COW_MODEL) cowGeo.render(e, yaw, partialTick, pose, buffers, light);
        else cow.render(e, yaw, partialTick, pose, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(HungryCow e) {
        return e.bullModel() ? bull.getTextureLocation(e) : NEW_COW_MODEL ? (e.isBaby() ? calfGeo : cowGeo).getTextureLocation(e) : cow.getTextureLocation(e);
    }

    // зірочник: корова (і бик) світиться в темряві
    @Override
    protected int getBlockLightLevel(HungryCow e, BlockPos pos) {
        return Math.max(super.getBlockLightLevel(e, pos), e.starGlowLevel());
    }
}
