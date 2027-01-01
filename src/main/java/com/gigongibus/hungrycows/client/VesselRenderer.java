package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.chop.Basin;
import com.gigongibus.hungrycows.chop.Vessel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;

import java.util.List;

/** Поверхня води чи молока у видовбаному дереві (Fij, 1.01; `chop/Vessel`): текстури самої гри, рівень — за літрами */
public final class VesselRenderer {
    private VesselRenderer() {}

    private static final ResourceLocation WATER = new ResourceLocation("minecraft", "block/water_still"), MILK = new ResourceLocation("forge", "block/milk_still");
    public static final int WATER_COLOR = 0x3F76E4;       // у руці; у світі — за біомом
    public static final float LOW = 0.05F, HIGH = 0.96F;  // поверхня не точно на межі пікселя — інакше блимала б з деревом

    /** pools — від кутка блока (пікселі) */
    public static void draw(List<Basin.Pool> pools, PoseStack pose, MultiBufferSource buf, int light, Level level, BlockPos pos) {
        if (pools.isEmpty()) return;
        VertexConsumer vc = buf.getBuffer(Sheets.translucentCullBlockSheet());
        PoseStack.Pose p = pose.last();
        for (Basin.Pool q : pools) {
            boolean water = Vessel.water(q.kind);
            TextureAtlasSprite t = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(water ? WATER : MILK);
            int c = !water ? 0xFFFFFF : level == null ? WATER_COLOR : BiomeColors.getAverageWaterColor(level, pos);
            float y = (q.top + Math.max(LOW, Math.min(HIGH, q.part))) / 16;
            int[] rows = Vessel.rows(q.surface);
            for (int i = 0; i < rows.length; i += 2) {
                int x = Basin.x(rows[i]), z = Basin.z(rows[i]), n = rows[i + 1];
                float u0 = t.getU(x & 15), u1 = t.getU((x & 15) + n), v0 = t.getV(z & 15), v1 = t.getV((z & 15) + 1);
                vertex(vc, p, x / 16F, y, z / 16F, c, u0, v0, light);
                vertex(vc, p, x / 16F, y, (z + 1) / 16F, c, u0, v1, light);
                vertex(vc, p, (x + n) / 16F, y, (z + 1) / 16F, c, u1, v1, light);
                vertex(vc, p, (x + n) / 16F, y, z / 16F, c, u1, v0, light);
            }
        }
    }

    private static void vertex(VertexConsumer vc, PoseStack.Pose p, float x, float y, float z, int c, float u, float v, int light) {
        vc.vertex(p.pose(), x, y, z).color(c >> 16 & 255, c >> 8 & 255, c & 255, 255).uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(p.normal(), 0, 1, 0).endVertex();
    }
}
