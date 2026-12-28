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
        TextureAtlasSprite[] t = new TextureAtlasSprite[CarvedLog.CUTS];
        for (int i = 0; i < t.length; i++) t[i] = atlas.apply(i == 0 ? fresh(wood) : fresh(wood + "_" + i));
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
                atlas.apply(new ResourceLocation("minecraft", log + "_log_top")) };
        TextureAtlasSprite[] cut = freshAll(w);
        VertexConsumer vc = buf.getBuffer(RenderType.solid());
        PoseStack.Pose p = pose.last();
        // те саме світло, що й у сусідніх колод: стовбур — одне ціле, межі блоків не видно (Fij, 26.12)
        BlockLight lit = new BlockLight(be.getLevel(), be.getBlockPos());
        boolean lies = be.axis() != Direction.Axis.Y;                                // гілка: та сама зарубка, повернута вздовж неї
        CarvedLog.Out out = (d0, q, kind, dim) -> {
            Vec3 to = lies ? be.dirFromLog(Vec3.atLowerCornerOf(d0.getNormal())) : null;
            Direction d = lies ? Direction.getNearest(to.x, to.y, to.z) : d0;
            if (CarvedLog.isCut(kind) || dim < 1) lit.carved(null, d, null); else lit.face(null, d, null);      // у зарубці затінення вже пораховане за нахилом
            TextureAtlasSprite t = CarvedLog.isCut(kind) ? cut[CarvedLog.texture(kind)] : tex[kind];
            for (float[] v : q) {
                Vec3 at = lies ? be.fromLog(new Vec3(v[0], v[1], v[2])) : null;
                lit.at(lies ? (float) at.x / 16F : v[0] / 16F, lies ? (float) at.y / 16F : v[1] / 16F, lies ? (float) at.z / 16F : v[2] / 16F);
                float c = dim * lit.bright;
                vc.vertex(p.pose(), lies ? (float) at.x / 16F : v[0] / 16F, lies ? (float) at.y / 16F : v[1] / 16F, lies ? (float) at.z / 16F : v[2] / 16F).color(c, c, c, 1F)
                        .uv(t.getU(CarvedLog.u(d0, v)), t.getV(CarvedLog.v(d0, v))).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(lit.light)
                        .normal(p.normal(), d.getStepX(), d.getStepY(), d.getStepZ()).endVertex();
            }
        };
        if (be.mesh == null) be.mesh = CarvedLog.build(sections(be), CarvedLog.ALL);
        CarvedLog.draw(be.mesh, out);
        if (!be.snow()) return;
        if (be.snowMesh == null) be.snowMesh = SnowShape.rough(surface(be), new int[3], new int[]{ 16, 16, 16 }, Direction.UP, java.util.List.of(), be.axis() == Direction.Axis.Y);
        SnowMesh.draw(be.snowMesh, p, vc, lit, be.getLevel(), null);
    }

    /** Грані дерева так, як вони стоять у світі (гілка — лежить) */
    public static java.util.List<float[][]> surface(FellingCutBlockEntity be) {
        java.util.List<float[][]> l = new java.util.ArrayList<>();
        for (CarvedLog.Quad q : CarvedLog.build(sections(be), CarvedLog.ALL)) {
            float[][] o = new float[4][];
            for (int i = 0; i < 4; i++) {
                Vec3 v = be.fromLog(new Vec3(q.v()[i][0], q.v()[i][1], q.v()[i][2]));
                o[i] = new float[]{ (float) v.x, (float) v.y, (float) v.z };
            }
            l.add(o);
        }
        return l;
    }

    /** Усі зарубки колоди разом із краями сусідніх (дерево — одне ціле); у пня перша — та, по якій упало */
    private static java.util.List<CarvedLog.Sec> sections(FellingCutBlockEntity be) {
        java.util.List<CarvedLog.Sec> l = new java.util.ArrayList<>();
        for (var c : be.cuts()) {
            boolean end = be.felled() && c == be.cuts().get(0);
            l.add(new CarvedLog.Sec(end && be.hiStays() ? null : c.profile()[0], end && !be.hiStays() ? null : c.profile()[1], c.at()));
        }
        for (var c : be.spills()) l.add(new CarvedLog.Sec(c.profile()[0], c.profile()[1], c.at()));
        return l;
    }
}
