package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.fell.FellingCutBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;

/**
 * Стовбур із зарубкою (Fij, 25.12: рубати вкруг дерева): клин там, де вирубано, з будь-яких боків; усередині — свіже дерево
 * (`CarvedLog`, форма — `Notch.profile`). Після падіння — пень: вирубаний низ і посередині волокна, що порвались.
 */
public class FellingCutRenderer implements BlockEntityRenderer<FellingCutBlockEntity> {
    /** Свіже дерево в зарубці — світліше за обтесану колоду (`tools/make_fresh_cut_textures.py`) */
    static ResourceLocation fresh(String wood) {
        return new ResourceLocation(com.gigongibus.hungrycows.HungryCowsMod.MODID, "block/fresh_cut/" + wood);
    }

    public FellingCutRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    @Override
    public void render(FellingCutBlockEntity be, float partial, PoseStack pose, MultiBufferSource buf, int light, int overlay) {
        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
        String w = be.wood();
        TextureAtlasSprite[] tex = { atlas.apply(new ResourceLocation("minecraft", "block/" + w + "_log")),
                atlas.apply(fresh(w)),
                atlas.apply(new ResourceLocation("minecraft", "block/" + w + "_log_top")) };
        VertexConsumer vc = buf.getBuffer(RenderType.entityCutout(InventoryMenu.BLOCK_ATLAS));
        PoseStack.Pose p = pose.last();
        float[] lo = be.profile()[0], hi = be.profile()[1];
        CarvedLog.Out out = (d, q, kind, dim) -> {
            float c = dim * switch (d) { case UP -> 1F; case DOWN -> 0.5F; case NORTH, SOUTH -> 0.8F; default -> 0.6F; };
            if (kind == CarvedLog.CUT || dim < 1) c = dim;                       // у зарубці затінення вже пораховане за нахилом
            TextureAtlasSprite t = tex[kind];
            for (float[] v : q)
                vc.vertex(p.pose(), v[0] / 16F, v[1] / 16F, v[2] / 16F).color(c, c, c, 1F)
                        .uv(t.getU(CarvedLog.u(d, v)), t.getV(CarvedLog.v(d, v))).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                        .normal(p.normal(), 0, 1, 0).endVertex();
        };
        CarvedLog.draw(lo, be.felled() ? null : hi, be.at(), CarvedLog.ALL, out);
    }
}
