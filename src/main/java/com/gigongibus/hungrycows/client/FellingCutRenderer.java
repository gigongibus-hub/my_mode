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
import net.minecraft.world.phys.Vec3;

/**
 * Стовбур із зарубкою (Fij, 25.12: рубати вкруг дерева): клин там, де вирубано, з будь-яких боків; усередині — свіже дерево
 * (`CarvedLog`, форма — `Notch.profile`). Після падіння — пень: вирубаний низ і посередині волокна, що порвались.
 */
public class FellingCutRenderer implements BlockEntityRenderer<FellingCutBlockEntity> {
    /** Свіже дерево в зарубці — світліше за обтесану колоду (`tools/make_fresh_cut_textures.py`) */
    static ResourceLocation fresh(String wood) {
        return new ResourceLocation(com.gigongibus.hungrycows.HungryCowsMod.MODID, "block/fresh_cut/" + wood);
    }

    /** Різні текстури того самого свіжого дерева (Fij, 26.12: «вони всі якісь однакові») */
    static TextureAtlasSprite[] freshAll(String wood) {
        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
        TextureAtlasSprite[] t = new TextureAtlasSprite[CarvedLog.CUTS + 1];
        for (int i = 0; i < t.length; i++) t[i] = i == CarvedLog.CUTS ? atlas.apply(fresh("fibre_" + wood)) : atlas.apply(i == 0 ? fresh(wood) : fresh(wood + "_" + i));
        return t;
    }

    public FellingCutRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    @Override
    public void render(FellingCutBlockEntity be, float partial, PoseStack pose, MultiBufferSource buf, int light, int overlay) {
        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
        String w = be.wood(), log = (be.stripped() ? "block/stripped_" : "block/") + w;
        TextureAtlasSprite[] tex = { atlas.apply(new ResourceLocation("minecraft", log + "_log")),
                atlas.apply(fresh(w)),
                be.quadrant() >= 0 ? WoodPileRenderer.big(w, !be.stripped()) : atlas.apply(new ResourceLocation("minecraft", log + "_log_top")) };
        int quad = Math.max(0, be.quadrant());
        TextureAtlasSprite[] cut = freshAll(w);
        VertexConsumer vc = buf.getBuffer(RenderType.solid());
        PoseStack.Pose p = pose.last();
        // те саме світло, що й у сусідніх колод: стовбур — одне ціле, межі блоків не видно (Fij, 26.12)
        BlockLight lit = new BlockLight(be.getLevel(), be.getBlockPos());
        boolean lies = be.axis() != Direction.Axis.Y;                                // гілка: та сама зарубка, повернута вздовж неї
        // торець на стику з такою ж колодою видно лише крізь вирізане зубилом — там свіже дерево, а не кільця
        boolean[] goes = new boolean[2];
        for (int k = 0; k < 2; k++) {
            var n = be.getLevel().getBlockState(be.getBlockPos().relative(be.axis(), k * 2 - 1));
            goes[k] = (k == 1 ? be.to() == 16 : be.from() == 0) && (n.is(net.minecraft.tags.BlockTags.LOGS) || n.is(com.gigongibus.hungrycows.fell.Felling.FELLING_CUT.get()));
        }
        CarvedLog.Out out = (d0, q, kind, dim) -> {
            Vec3 to = lies ? be.dirFromLog(Vec3.atLowerCornerOf(d0.getNormal())) : null;
            Direction d = lies ? Direction.getNearest(to.x, to.y, to.z) : d0;
            if (CarvedLog.isCut(kind) || dim < 1) lit.carved(null, d, null); else lit.face(null, d, null);      // у зарубці затінення вже пораховане за нахилом
            if (kind == CarvedLog.END && goes[d0 == Direction.UP ? 1 : 0]) kind = CarvedLog.CUT;
            TextureAtlasSprite t = CarvedLog.isCut(kind) ? cut[CarvedLog.texture(kind)] : tex[kind];
            for (float[] v : q) {
                Vec3 at = lies ? be.fromLog(new Vec3(v[0], v[1], v[2])) : null;
                lit.at(lies ? (float) at.x / 16F : v[0] / 16F, lies ? (float) at.y / 16F : v[1] / 16F, lies ? (float) at.z / 16F : v[2] / 16F);
                float c = dim * lit.bright;
                float[] uv = WoodPileRenderer.isBig(t) ? WoodPileRenderer.bigUV(v[0] + (quad & 1) * 16, v[2] + (quad >> 1) * 16) : new float[]{ CarvedLog.u(d0, v), CarvedLog.v(d0, v) };
                vc.vertex(p.pose(), lies ? (float) at.x / 16F : v[0] / 16F, lies ? (float) at.y / 16F : v[1] / 16F, lies ? (float) at.z / 16F : v[2] / 16F).color(c, c, c, 1F)
                        .uv(t.getU(uv[0]), t.getV(uv[1])).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(lit.light)
                        .normal(p.normal(), d.getStepX(), d.getStepY(), d.getStepZ()).endVertex();
            }
        };
        if (be.mesh == null) be.mesh = CarvedLog.build(be.sections(), CarvedLog.ALL, be.hollow(), be.slants());
        CarvedLog.draw(be.mesh, out);
        Flames.draw(be, pose, buf);
        if (!be.snow()) return;
        SnowMesh.draw(be.snowMesh(), p, buf.getBuffer(RenderType.solid()), lit, be.getLevel(), null);
    }
}
