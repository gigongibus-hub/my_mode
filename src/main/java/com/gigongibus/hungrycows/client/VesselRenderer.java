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

    // ---------- криве, фізичне дерево (Fij, 2.01; `chop/Ponds`): поверхня рівна у світі, хоч як лежить дерево ----------

    private static final float DIP = 0.04F;               // поверхня трохи нижче краю (пікселя) — інакше блимала б з деревом

    /** Готова поверхня однієї ямки: чотирикутники {x, y, z, u, v} у системі тіла */
    private record Surface(float[] at, String kind, org.joml.Vector3d mid, org.joml.Vector3d up) {}

    public static void draw(com.gigongibus.hungrycows.phys.WoodBodyEntity e, org.joml.Quaternionf q, net.minecraft.world.phys.Vec3 origin, PoseStack pose, MultiBufferSource buf) {
        var all = com.gigongibus.hungrycows.chop.Ponds.view(e);
        mask(e, q, pose, buf);
        if (all.isEmpty()) return;
        if (e.clientPonds == null) e.clientPonds = all.stream().map(VesselRenderer::surface).toList();
        pose.pushPose();
        pose.mulPose(q);
        for (Object o : (List<?>) e.clientPonds) {
            Surface s = (Surface) o;
            org.joml.Vector3f w = q.transform(new org.joml.Vector3f((float) s.mid.x, (float) s.mid.y, (float) s.mid.z));
            BlockPos at = BlockPos.containing(origin.x + w.x, origin.y + w.y, origin.z + w.z);
            int light = net.minecraft.client.renderer.LevelRenderer.getLightColor(e.level(), at), above = net.minecraft.client.renderer.LevelRenderer.getLightColor(e.level(), at.above());
            light = Math.max(light & 0xFFFF, above & 0xFFFF) | Math.max(light >>> 16, above >>> 16) << 16;
            put(s, pose.last(), buf, light, Vessel.water(s.kind) ? BiomeColors.getAverageWaterColor(e.level(), at) : 0xFFFFFF);
        }
        pose.popPose();
    }

    /** Плаває: вода світу всередині посудини не малюється, як у човні гри */
    private static void mask(com.gigongibus.hungrycows.phys.WoodBodyEntity e, org.joml.Quaternionf q, PoseStack pose, MultiBufferSource buf) {
        pose.pushPose();
        pose.mulPose(q);
        for (var h : com.gigongibus.hungrycows.chop.Ponds.afloat(e)) {
            if (h.surface == null) h.surface = surface(h.rim);
            VertexConsumer vc = buf.getBuffer(net.minecraft.client.renderer.RenderType.waterMask());
            float[] at = ((Surface) h.surface).at;
            for (int i = 0; i < at.length; i += 5) vc.vertex(pose.last().pose(), at[i], at[i + 1], at[i + 2]).endVertex();
        }
        pose.popPose();
    }

    private static final java.util.Map<net.minecraft.nbt.Tag, List<Surface>> HELD = new com.google.common.collect.MapMaker().weakKeys().makeMap();

    /** Довга посудина в руках */
    static void drawHeld(net.minecraft.world.item.ItemStack s, com.gigongibus.hungrycows.carry.Armful.Ware w, PoseStack pose, MultiBufferSource buf, int light) {
        var l = Vessel.liquid(s);
        if (l == null) return;
        for (Surface x : HELD.computeIfAbsent(s.getTag().getCompound("Liquid"), k -> {
            var b = w.body();
            b.q.set(w.turn());
            b.updateWorld();
            b.ponds = new java.util.ArrayList<>(List.of(new com.gigongibus.hungrycows.chop.Ponds.Pond(null, l.kind(), l.litres())));
            com.gigongibus.hungrycows.chop.Ponds.settle(b);
            return b.ponds.stream().map(VesselRenderer::surface).toList();
        })) put(x, pose.last(), buf, light, Vessel.water(x.kind) ? WATER_COLOR : 0xFFFFFF);
    }

    private static void put(Surface s, PoseStack.Pose p, MultiBufferSource buf, int light, int c) {
        VertexConsumer vc = buf.getBuffer(Sheets.translucentCullBlockSheet());
        TextureAtlasSprite t = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(Vessel.water(s.kind) ? WATER : MILK);
        for (int i = 0; i < s.at.length; i += 5)
            vc.vertex(p.pose(), s.at[i], s.at[i + 1], s.at[i + 2]).color(c >> 16 & 255, c >> 8 & 255, c & 255, 255).uv(t.getU(s.at[i + 3]), t.getV(s.at[i + 4]))
                    .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(p.normal(), (float) s.up.x, (float) s.up.y, (float) s.up.z).endVertex();
    }

    /** Кожна клітинка, крізь яку проходить рівень води, дає шматочок площини, обрізаний самою клітинкою */
    private static Surface surface(com.gigongibus.hungrycows.chop.Ponds.Pond p) {
        var tank = p.tank;
        Basin.Slope s = tank.slope();
        org.joml.Vector3d up = new org.joml.Vector3d(s.ux, s.uy, s.uz), a = new org.joml.Vector3d(Math.abs(up.x) < 0.9 ? 1 : 0, 0, Math.abs(up.x) < 0.9 ? 0 : 1);
        a.fma(-a.dot(up), up).normalize();
        org.joml.Vector3d b = new org.joml.Vector3d(a).cross(up);                  // a × b = −up: вдивляємось згори — проти годинникової
        double low = Math.min(0, s.ux) + Math.min(0, s.uy) + Math.min(0, s.uz);
        it.unimi.dsi.fastutil.floats.FloatArrayList out = new it.unimi.dsi.fastutil.floats.FloatArrayList();
        double level = p.level - DIP;
        for (int c : p.region) {
            double t = level - s.h(c);                       // над найнижчим рогом
            if (t <= 0 || t >= s.e) continue;
            org.joml.Vector3d[] v = new org.joml.Vector3d[6];
            int n = 0;
            for (int k = 0; k < 12 && n < 6; k++) {                                  // ребра куба
                int ax = k >> 2, u1 = (ax + 1) % 3, u2 = (ax + 2) % 3;
                org.joml.Vector3d e = new org.joml.Vector3d().setComponent(u1, k & 1).setComponent(u2, k >> 1 & 1);
                double h0 = e.dot(up) - low, d = up.get(ax);
                if (Math.abs(d) < 1e-9) continue;
                double f = (t - h0) / d;
                if (f < 0 || f >= 1) continue;
                v[n++] = e.setComponent(ax, f);
            }
            if (n < 3) continue;
            org.joml.Vector3d mid = new org.joml.Vector3d();
            for (int i = 0; i < n; i++) mid.add(v[i]);
            mid.div(n);
            org.joml.Vector3d m = mid;
            java.util.Arrays.sort(v, 0, n, java.util.Comparator.comparingDouble(q -> -Math.atan2((q.x - m.x) * b.x + (q.y - m.y) * b.y + (q.z - m.z) * b.z, (q.x - m.x) * a.x + (q.y - m.y) * a.y + (q.z - m.z) * a.z)));
            org.joml.Vector3d o = new org.joml.Vector3d(tank.x(c), tank.y(c), tank.z(c));
            double u0 = Double.MAX_VALUE, v0 = Double.MAX_VALUE;
            for (int i = 0; i < n; i++) { v[i].add(o); u0 = Math.min(u0, v[i].dot(a)); v0 = Math.min(v0, v[i].dot(b)); }
            double du = Math.floorMod((int) Math.floor(u0), 15) - Math.floor(u0), dv = Math.floorMod((int) Math.floor(v0), 15) - Math.floor(v0);
            for (int i = 1; i + 1 < n; i += 2) for (int k : new int[]{ 0, i, i + 1, Math.min(i + 2, n - 1) }) {
                out.add((float) (tank.corner.x + v[k].x / 16));
                out.add((float) (tank.corner.y + v[k].y / 16));
                out.add((float) (tank.corner.z + v[k].z / 16));
                out.add((float) Math.min(16, v[k].dot(a) + du));
                out.add((float) Math.min(16, v[k].dot(b) + dv));
            }
        }
        return new Surface(out.toFloatArray(), p.kind, p.mid, up);
    }

    private static void vertex(VertexConsumer vc, PoseStack.Pose p, float x, float y, float z, int c, float u, float v, int light) {
        vc.vertex(p.pose(), x, y, z).color(c >> 16 & 255, c >> 8 & 255, c & 255, 255).uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(p.normal(), 0, 1, 0).endVertex();
    }
}
