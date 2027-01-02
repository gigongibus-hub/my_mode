package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.chop.Garden;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Земля й рослини у видовбаному дереві (Fij, 1.01; `chop/Garden`): текстури й моделі самої гри */
public final class GardenRenderer {
    private GardenRenderer() {}

    public static final float CACTUS = 14;                // кактус завширшки стільки пікселів: у вужчій землі — тонший

    /** Ряд граней землі: бік, початок, скільки підряд */
    private record Row(Direction d, int x, int y, int z, int n) {}

    /** level == null — предмет у руці */
    public static void draw(WoodPiece w, PoseStack pose, MultiBufferSource buf, int light, Level level, BlockPos pos) {
        if (w.garden == null) return;
        for (Garden.Bed b : w.garden.beds) {
            soil(w, b, pose.last(), buf.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS)), light, level, pos);
            for (Garden.Plant p : b.plants) plant(w, b, p, pose, buf, light, level, pos);
        }
    }

    private static void plant(WoodPiece w, Garden.Bed b, Garden.Plant p, PoseStack pose, MultiBufferSource buf, int light, Level level, BlockPos pos) {
        pose.pushPose();
        pose.translate((w.x + p.x() + 0.5F) / 16, (w.y + p.y() + 1F) / 16, (w.z + p.z() + 0.5F) / 16);
        if (p.block() == Blocks.CACTUS) {
            float k = Math.min(1, Math.min(b.extent(p.x(), p.y(), p.z(), Direction.Axis.X), b.extent(p.x(), p.y(), p.z(), Direction.Axis.Z)) / CACTUS);
            pose.scale(k, k, k);
        }
        pose.translate(-0.5F, 0, -0.5F);
        BlockState s = p.block().defaultBlockState();
        block(s, pose, buf, light, level, pos);
        if (p.block() instanceof DoublePlantBlock) {
            pose.translate(0, 1, 0);
            block(s.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER), pose, buf, light, level, pos);
        }
        pose.popPose();
    }

    private static void block(BlockState s, PoseStack pose, MultiBufferSource buf, int light, Level level, BlockPos pos) {
        var r = Minecraft.getInstance().getBlockRenderer();
        if (level == null) { r.renderSingleBlock(s, pose, buf, light, OverlayTexture.NO_OVERLAY); return; }
        pose.pushPose();
        Vec3 o = s.getOffset(level, pos);                 // гра зсуває траву й квіти випадково — тут стоїть рівно, де посадили
        pose.translate(-o.x, -o.y, -o.z);
        r.renderBatched(s, pos, level, pose, buf.getBuffer(RenderType.cutout()), false, RandomSource.create(s.getSeed(pos)));
        pose.popPose();
    }

    @SuppressWarnings("unchecked")
    private static List<Row> rows(WoodPiece w, Garden.Bed b) {
        if (b.mesh != null && b.meshFor == w.dug) return (List<Row>) b.mesh;
        List<Row> l = new ArrayList<>();
        for (Direction d : Direction.values()) {
            boolean alongZ = d.getAxis() == Direction.Axis.X;
            for (int y = 0; y < w.sy; y++) for (int i = 0; i < (alongZ ? w.sx : w.sz); i++) for (int j = 0, n; j < (alongZ ? w.sz : w.sx); j += Math.max(1, n)) {
                n = 0;
                while (j + n < (alongZ ? w.sz : w.sx) && seen(w, b, alongZ ? i : j + n, y, alongZ ? j + n : i, d)) n++;
                if (n > 0) l.add(new Row(d, alongZ ? i : j, y, alongZ ? j : i, n));
            }
        }
        b.mesh = l;
        b.meshFor = w.dug;
        return l;
    }

    private static boolean seen(WoodPiece w, Garden.Bed b, int x, int y, int z, Direction d) {
        int a = x + d.getStepX(), c = y + d.getStepY(), e = z + d.getStepZ();
        return b.at(x, y, z) && !b.at(a, c, e) && (!w.wood(a, c, e) || w.slant(a, c, e) != 0);
    }

    private static void soil(WoodPiece w, Garden.Bed b, PoseStack.Pose p, VertexConsumer vc, int light, Level level, BlockPos pos) {
        BlockState s = b.state();
        TextureAtlasSprite[] tex = new TextureAtlasSprite[6];
        int[] color = new int[6];
        for (Row r : rows(w, b)) {
            Direction d = r.d;
            int i = d.ordinal();
            if (tex[i] == null) {
                var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(s);
                List<BakedQuad> q = model.getQuads(s, d, RandomSource.create(42), net.minecraftforge.client.model.data.ModelData.EMPTY, null);
                if (q.isEmpty()) {                       // зорана земля нижча за блок: її верх — серед граней без сусіда
                    q = new ArrayList<>(model.getQuads(s, null, RandomSource.create(42), net.minecraftforge.client.model.data.ModelData.EMPTY, null));
                    q.removeIf(o -> o.getDirection() != d);
                }
                tex[i] = q.isEmpty() ? model.getParticleIcon(net.minecraftforge.client.model.data.ModelData.EMPTY) : q.get(0).getSprite();
                color[i] = !q.isEmpty() && q.get(0).isTinted() ? Minecraft.getInstance().getBlockColors().getColor(s, level, pos, q.get(0).getTintIndex()) : 0xFFFFFF;
            }
            float shade = d == Direction.UP ? 1 : d == Direction.DOWN ? 0.5F : d.getAxis() == Direction.Axis.Z ? 0.8F : 0.6F;
            float[] lo = { w.x + r.x, w.y + r.y, w.z + r.z }, hi = { lo[0] + 1, lo[1] + 1, lo[2] + 1 };
            hi[d.getAxis() == Direction.Axis.X ? 2 : 0] += r.n - 1;
            for (float[] v : DugMesh.corners(d, lo, hi)) {
                float u = d.getAxis() == Direction.Axis.X ? v[2] : v[0], t = d.getAxis() == Direction.Axis.Y ? v[2] : 16 - v[1];
                vc.vertex(p.pose(), v[0] / 16, v[1] / 16, v[2] / 16).color((color[i] >> 16 & 255) / 255F * shade, (color[i] >> 8 & 255) / 255F * shade, (color[i] & 255) / 255F * shade, 1F)
                        .uv(tex[i].getU(Math.max(0.01F, Math.min(15.99F, u))), tex[i].getV(Math.max(0.01F, Math.min(15.99F, t)))).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(p.normal(), 0, 1, 0).endVertex();
            }
        }
    }

    /** Наскільки рослини вищі за шматок (пікселі) — щоб значок вліз у клітинку */
    public static float rise(WoodPiece w) {
        float up = 0;
        if (w.garden != null) for (Garden.Bed b : w.garden.beds) for (Garden.Plant p : b.plants) up = Math.max(up, p.y() + 1 + (p.block() instanceof DoublePlantBlock ? 30 : 13) - w.sy);
        return up;
    }
}
