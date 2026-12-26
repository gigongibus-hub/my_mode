package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.pumice.PumiceEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/** Пемза в русі — той самий блок, з тим самим світлом і тінями, що й у світі (як пісок, що падає) */
public class PumiceRenderer extends EntityRenderer<PumiceEntity> {
    private final BlockRenderDispatcher blocks;

    public PumiceRenderer(EntityRendererProvider.Context c) {
        super(c);
        shadowRadius = 0.5F;
        blocks = c.getBlockRenderDispatcher();
    }

    @Override
    public void render(PumiceEntity e, float yaw, float pt, PoseStack pose, MultiBufferSource buf, int light) {
        BlockState st = e.state();
        pose.pushPose();
        BlockPos at = BlockPos.containing(e.getX(), e.getBoundingBox().maxY, e.getZ());
        pose.translate(-0.5, 0, -0.5);
        var model = blocks.getBlockModel(st);
        blocks.getModelRenderer().tesselateBlock(e.level(), model, st, at, pose, buf.getBuffer(RenderType.solid()), false,
                RandomSource.create(), 0L, OverlayTexture.NO_OVERLAY, net.minecraftforge.client.model.data.ModelData.EMPTY, RenderType.solid());
        pose.popPose();
        super.render(e, yaw, pt, pose, buf, light);
    }

    @Override
    @SuppressWarnings("deprecation")
    public ResourceLocation getTextureLocation(PumiceEntity e) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
