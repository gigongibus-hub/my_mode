package com.gigongibus.hungrycows.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.List;

/** Малює шар снігу на дереві (`SnowShape` — його форма) */
final class SnowMesh {
    private SnowMesh() {}

    /** turn — як дерево повернуте у світі (null — стоїть рівно) */
    static void draw(List<SnowShape.Face> faces, PoseStack.Pose p, VertexConsumer vc, FaceLight lit, Level level, Quaternionf turn) {
        TextureAtlasSprite tex = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(new ResourceLocation("minecraft", "block/snow"));
        for (Direction d : Direction.values()) {
            boolean ready = false;
            float side = 1;
            for (SnowShape.Face f : faces) if (f.d() == d) {
                if (!ready) {
                    ready = true;
                    lit.carved(level, d, turn);                        // світло сусідніх клітинок, без тіней у кутках: шар однаково білий на цілій колоді й на зрубі
                    Vector3f w = new Vector3f(d.getStepX(), d.getStepY(), d.getStepZ());
                    if (turn != null) turn.transform(w);
                    side = w.x * w.x * level.getShade(Direction.EAST, true) + w.z * w.z * level.getShade(Direction.NORTH, true) + w.y * w.y;
                }
                int n = d.getAxis().ordinal(), u = n == 0 ? 2 : 0, v = n == 1 ? 2 : 1;
                float at = SnowShape.positive(d) ? f.hi()[n] : f.lo()[n], tu = tile(f.lo()[u], f.hi()[u]), tv = tile(f.lo()[v], f.hi()[v]);
                boolean flip = SnowShape.positive(d) == (n == 2);                // обхід вершин — щоб грань дивилась назовні
                for (int c = 0; c < 4; c++) {
                    int w = flip ? c : 3 - c;
                    float[] q = new float[3];
                    q[n] = at;
                    q[u] = w == 1 || w == 2 ? f.hi()[u] : f.lo()[u];
                    q[v] = w >= 2 ? f.hi()[v] : f.lo()[v];
                    lit.at(q[0] / 16, q[1] / 16, q[2] / 16);
                    float b = lit.bright * side;
                    vc.vertex(p.pose(), q[0] / 16, q[1] / 16, q[2] / 16).color(b, b, b, 1F).uv(tex.getU(Mth.clamp(q[u] - tu, 0, 16)), tex.getV(Mth.clamp(q[v] - tv, 0, 16)))
                            .uv2(lit.light).normal(p.normal(), d.getStepX(), d.getStepY(), d.getStepZ()).endVertex();
                }
            }
        }
    }

    /** На скільки зсунути текстуру, щоб відрізок lo…hi вліз у неї */
    private static float tile(float lo, float hi) { return lo < 0 ? lo : hi > 16 ? hi - 16 : 0; }
}
