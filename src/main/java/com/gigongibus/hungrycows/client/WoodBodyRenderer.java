package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Фізичне тіло (Fij, 20.11): кожен брусок — свій блок чи шматок, повернутий разом з тілом (плавно між тіками) */
public class WoodBodyRenderer extends EntityRenderer<WoodBodyEntity> {
    public WoodBodyRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
    }

    @Override
    public void render(WoodBodyEntity e, float yaw, float partial, PoseStack pose, MultiBufferSource buf, int light) {
        var dispatcher = Minecraft.getInstance().getBlockRenderer();
        Quaternionf q = new Quaternionf(e.prevQ).slerp(e.curQ, partial);
        var origin = e.getPosition(partial);
        CompoundTag plan = e.glidePlanClient();
        long[] cells = plan.getLongArray("C");
        byte[] axes = plan.getByteArray("A");
        float gl = cells.length == 0 ? 0 : smooth((System.nanoTime() - e.glideNanos) / 5.0E7F / WoodBodyEntity.GLIDE_TICKS);
        for (int i = 0; i < e.body.parts.size(); i++) {
            Part p = e.body.parts.get(i);
            if (p.gone) continue;
            Vector3f wc = q.transform(new Vector3f((float) p.c.x, (float) p.c.y, (float) p.c.z));
            int l = light(e, origin.x + wc.x, origin.y + wc.y, origin.z + wc.z);
            pose.pushPose();
            pose.mulPose(q);
            if (p.kind == Part.PIECE) {
                // шматок малюється в пікселях свого місця в колоді (щоб текстура складалась)
                pose.translate(p.c.x - (p.piece.x + p.piece.sx / 2.0) / 16, p.c.y - (p.piece.y + p.piece.sy / 2.0) / 16,
                        p.c.z - (p.piece.z + p.piece.sz / 2.0) / 16);
                WoodPileRenderer.drawPiece(p.piece, buf.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS)), pose.last(), l, false);
                WoodPileRenderer.drawCuts(p.piece, pose, buf, l);
            } else if (p.state != null && gl > 0 && i < cells.length) {   // дерево стає блоками: кожна частина плавно їде на своє місце
                pose.popPose();
                pose.pushPose();
                if (axes[i] == 3) {                                       // місця немає — тане
                    pose.translate(wc.x, wc.y, wc.z);
                    pose.mulPose(q);
                    pose.scale(1 - gl, 1 - gl, 1 - gl);
                } else {
                    BlockPos to = BlockPos.of(cells[i]);
                    pose.translate(wc.x + (to.getX() + 0.5 - origin.x - wc.x) * gl, wc.y + (to.getY() + 0.5 - origin.y - wc.y) * gl,
                            wc.z + (to.getZ() + 0.5 - origin.z - wc.z) * gl);
                    pose.mulPose(new Quaternionf(q).slerp(new Quaternionf(turnTo(q, p.state, axes[i])), gl));
                }
                pose.translate(-0.5, -0.5, -0.5);
                block(dispatcher, e, p.state, pose, buf, l);
            } else if (p.state != null) {
                pose.translate(p.c.x - 0.5, p.c.y - 0.5, p.c.z - 0.5);
                block(dispatcher, e, p.state, pose, buf, l);
            }
            pose.popPose();
        }
        rope(e, partial, pose, buf, q, origin);
        ties(e, partial, pose, buf, q, origin);
        super.render(e, yaw, partial, pose, buf, light);
    }

    static float smooth(float k) {
        k = net.minecraft.util.Mth.clamp(k, 0, 1);
        return k * k * (3 - 2 * k);
    }

    /** Найближчий поворот «по сітці», після якого вісь колоди дивиться вздовж axis (листя — просто найближчий) */
    private static Quaternionf turnTo(Quaternionf q, net.minecraft.world.level.block.state.BlockState st, int axis) {
        var prop = net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS;
        var turns = com.gigongibus.hungrycows.chop.WoodPiece.turnsNear(new org.joml.Quaterniond(q));
        if (st.hasProperty(prop)) {
            int own = st.getValue(prop).ordinal();
            for (var t : turns) {
                var v = t.transform(new org.joml.Vector3d(own == 0 ? 1 : 0, own == 1 ? 1 : 0, own == 2 ? 1 : 0));
                if (Math.abs(axis == 0 ? v.x : axis == 1 ? v.y : v.z) > 0.9) return new Quaternionf(t);
            }
        }
        return new Quaternionf(turns.get(0));
    }

    // мотузка до коня (Fij, 21.11): як ванільний повідець — два перехрещені смужки з провисанням
    private static final float ROPE_W = 0.03F;
    private static final int ROPE_SEGS = 24;

    private static void rope(WoodBodyEntity e, float partial, PoseStack pose, MultiBufferSource buf, Quaternionf q, net.minecraft.world.phys.Vec3 origin) {
        org.joml.Vector3d kl = new org.joml.Vector3d();
        int id = e.ropeHorseClient(kl);
        if (id < 0) return;
        net.minecraft.world.entity.Entity h = e.level().getEntity(id);
        if (h == null) return;
        Vector3f k = q.transform(new Vector3f((float) kl.x, (float) kl.y, (float) kl.z));
        double yaw = Math.toRadians(net.minecraft.util.Mth.rotLerp(partial, h.yRotO, h.getYRot()));
        net.minecraft.world.phys.Vec3 hp = h.getPosition(partial);
        float tx = (float) (hp.x + Math.sin(yaw) * h.getBbWidth() * 0.6 - origin.x), ty = (float) (hp.y + h.getBbHeight() * 0.7 - origin.y),
                tz = (float) (hp.z - Math.cos(yaw) * h.getBbWidth() * 0.6 - origin.z);
        line(e, pose, buf, origin, k, tx, ty, tz, (float) com.gigongibus.hungrycows.phys.Rope.LENGTH, ROPE_W, 0.5F, 0.4F, 0.3F);
    }

    // нитки до інших колод і парканів (Fij, 21.11) — тонші й світлі
    private static final float STRING_W = 0.022F;

    private static void ties(WoodBodyEntity e, float partial, PoseStack pose, MultiBufferSource buf, Quaternionf q, net.minecraft.world.phys.Vec3 origin) {
        for (net.minecraft.nbt.Tag tag : e.clientTies().getList("T", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            net.minecraft.nbt.CompoundTag c = (net.minecraft.nbt.CompoundTag) tag;
            Vector3f k = q.transform(new Vector3f((float) c.getDouble("AX"), (float) c.getDouble("AY"), (float) c.getDouble("AZ")));
            int o = c.getInt("O");
            Vector3f b = new Vector3f((float) c.getDouble("BX"), (float) c.getDouble("BY"), (float) c.getDouble("BZ"));
            float tx, ty, tz;
            if (o < 0) { tx = (float) (b.x - origin.x); ty = (float) (b.y - origin.y); tz = (float) (b.z - origin.z); }
            else {
                if (!(e.level().getEntity(o) instanceof WoodBodyEntity other)) continue;
                Quaternionf oq = new Quaternionf(other.prevQ).slerp(other.curQ, partial);
                Vector3f ob = oq.transform(b);
                var op = other.getPosition(partial);
                tx = (float) (op.x + ob.x - origin.x); ty = (float) (op.y + ob.y - origin.y); tz = (float) (op.z + ob.z - origin.z);
            }
            line(e, pose, buf, origin, k, tx, ty, tz, (float) com.gigongibus.hungrycows.phys.Tether.LENGTH, STRING_W, 0.9F, 0.88F, 0.82F);
        }
    }

    /** Мотузка/нитка від k до t (обидва — від початку тіла): дві перехрещені смужки з провисанням */
    private static void line(WoodBodyEntity e, PoseStack pose, MultiBufferSource buf, net.minecraft.world.phys.Vec3 origin, Vector3f k,
                             float tx, float ty, float tz, float length, float w, float cr, float cg, float cb) {
        float dx = tx - k.x, dy = ty - k.y, dz = tz - k.z;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float sag = len < length ? (float) Math.sqrt(length * length - len * len) / 2 : 0.02F;
        float hl = (float) Math.sqrt(dx * dx + dz * dz);
        float sx = hl < 1e-4 ? w : dz / hl * w, sz = hl < 1e-4 ? 0 : -dx / hl * w;
        int l = LevelRenderer.getLightColor(e.level(), BlockPos.containing(origin.x + k.x + dx / 2, origin.y + k.y + dy / 2, origin.z + k.z + dz / 2));
        var vc = buf.getBuffer(RenderType.leash());
        var m = pose.last().pose();
        for (int strip = 0; strip < 2; strip++) {
            float ox = strip == 0 ? sx : 0, oy = strip == 0 ? 0 : w, oz = strip == 0 ? sz : 0;
            for (int i = 0; i <= ROPE_SEGS; i++) {
                float t = i / (float) ROPE_SEGS;
                float x = k.x + dx * t, y = k.y + dy * t - sag * (float) Math.sin(Math.PI * t), z = k.z + dz * t;
                float c = i % 2 == (strip == 0 ? 0 : 1) ? 0.7F : 1F;
                vc.vertex(m, x - ox, y - oy, z - oz).color(cr * c, cg * c, cb * c, 1F).uv2(l).endVertex();
                vc.vertex(m, x + ox, y + oy, z + oz).color(cr * c, cg * c, cb * c, 1F).uv2(l).endVertex();
            }
        }
    }

    /**
     * Світло для бруска — найсвітліше з його середини, над ним і з боків (Fij, 20.11: «обрубок, що падає з деревом, дуже темний» —
     * середина обрубка була всередині пня/землі, де світла немає).
     */
    private static int light(WoodBodyEntity e, double x, double y, double z) {
        BlockPos c = BlockPos.containing(x, y, z);
        int best = LevelRenderer.getLightColor(e.level(), c);
        for (BlockPos p : new BlockPos[]{ c.above(), c.north(), c.south(), c.east(), c.west(), BlockPos.containing(x, y + 0.6, z) }) {
            if (e.level().getBlockState(p).isSolidRender(e.level(), p)) continue;
            int l = LevelRenderer.getLightColor(e.level(), p);
            best = Math.max(best & 0xFFFF, l & 0xFFFF) | Math.max(best >>> 16, l >>> 16) << 16;
        }
        return best;
    }

    @Override
    public ResourceLocation getTextureLocation(WoodBodyEntity e) {
        return InventoryMenu.BLOCK_ATLAS;
    }

    /** Блок тіла: листя — відтінку тієї місцевості, як справжнє (`renderSingleBlock` малює його стандартним яскравим зеленим) */
    private static void block(net.minecraft.client.renderer.block.BlockRenderDispatcher d, WoodBodyEntity e, net.minecraft.world.level.block.state.BlockState st,
                              PoseStack pose, MultiBufferSource buf, int light) {
        int c = net.minecraft.client.Minecraft.getInstance().getBlockColors().getColor(st, e.level(), e.blockPosition(), 0);
        if (c == -1) { d.renderSingleBlock(st, pose, buf, light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null); return; }
        var model = d.getBlockModel(st);
        for (var rt : model.getRenderTypes(st, net.minecraft.util.RandomSource.create(42), ModelData.EMPTY))
            d.getModelRenderer().renderModel(pose.last(), buf.getBuffer(net.minecraftforge.client.RenderTypeHelper.getEntityRenderType(rt, false)), st, model,
                    (c >> 16 & 255) / 255F, (c >> 8 & 255) / 255F, (c & 255) / 255F, light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, rt);
    }
}
