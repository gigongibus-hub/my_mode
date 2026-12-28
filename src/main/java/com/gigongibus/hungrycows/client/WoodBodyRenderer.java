package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Фізичне тіло (Fij, 20.11): кожен брусок — свій блок чи шматок, повернутий разом з тілом (плавно між тіками) */
public class WoodBodyRenderer extends EntityRenderer<WoodBodyEntity> {
    public WoodBodyRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
    }

    @Override
    public void render(WoodBodyEntity e, float yaw, float partial, PoseStack pose, MultiBufferSource buf, int light) {
        Quaternionf q = new Quaternionf(e.prevQ).slerp(e.curQ, partial);
        var origin = e.getPosition(partial);
        CompoundTag plan = e.glidePlanClient();
        long[] cells = plan.getLongArray("C");
        byte[] axes = plan.getByteArray("A");
        Quaternionf whole = plan.contains("Q0") ? new Quaternionf(plan.getFloat("Q0"), plan.getFloat("Q1"), plan.getFloat("Q2"), plan.getFloat("Q3")) : null;   // усе дерево разом
        float gl = cells.length == 0 ? 0 : smooth((System.nanoTime() - e.glideNanos) / 5.0E7F / WoodBodyEntity.GLIDE_TICKS);
        BodyLight shade = BodyLight.of(e);
        List<Runnable> cuts = new ArrayList<>();
        Quaternionf rock = e.rock();                                  // від удару ледь перекотився довкола своєї середини й вертається
        pose.pushPose();
        if (rock != null) {
            Vector3f mid = new Vector3f();
            int n = 0;
            for (Part p : e.body.parts) if (!p.gone && !p.leaf) { mid.add((float) p.c.x, (float) p.c.y, (float) p.c.z); n++; }
            q.transform(mid.div(Math.max(1, n)));
            pose.rotateAround(rock, mid.x, mid.y, mid.z);
        }
        // лежить нерухомо — готовий малюнок із пам'яті відеокарти (`WoodMesh`), інакше — кожну грань щокадру
        if (cells.length == 0 && shade.restTicks >= WoodMesh.AFTER_TICKS && WoodMesh.allowed()) {
            WoodMesh.draw(e, shade.stamp, q, pose, (own, b) -> parts(e, q, origin, cells, axes, whole, gl, own, b, shade, new ArrayList<>()));
            seams(e, q, origin, pose, buf, cuts);
        } else parts(e, q, origin, cells, axes, whole, gl, pose, buf, shade, cuts);
        pose.popPose();
        for (Runnable r : cuts) r.run();
        rope(e, partial, pose, buf, q, origin);
        ties(e, partial, pose, buf, q, origin);
        super.render(e, yaw, partial, pose, buf, light);
    }

    /** Лінії стиків і засічок на шматках тіла: товщина залежить від відстані, тож щокадру */
    private static void seams(WoodBodyEntity e, Quaternionf q, net.minecraft.world.phys.Vec3 origin, PoseStack pose, MultiBufferSource buf, List<Runnable> cuts) {
        for (Part p : e.body.parts) {
            if (p.gone || p.kind != Part.PIECE || p.piece.cut == 0 && p.piece.notchAxis < 0) continue;
            Vector3f wc = q.transform(new Vector3f((float) p.c.x, (float) p.c.y, (float) p.c.z));
            pose.pushPose();
            pose.mulPose(q);
            toPiece(p, pose);
            cut(e, p, copy(pose.last()), wc, origin, buf, cuts);
            pose.popPose();
        }
    }

    private static void cut(WoodBodyEntity e, Part p, PoseStack.Pose at, Vector3f wc, net.minecraft.world.phys.Vec3 origin, MultiBufferSource buf, List<Runnable> cuts) {
        int l = light(e, origin.x + wc.x, origin.y + wc.y, origin.z + wc.z);
        cuts.add(() -> {
            PoseStack own = new PoseStack();
            own.last().pose().set(at.pose());
            own.last().normal().set(at.normal());
            WoodPileRenderer.drawCuts(p.piece, own, buf, l);
        });
    }

    /** Шматок малюється в пікселях свого місця в колоді (щоб текстура складалась) */
    private static void toPiece(Part p, PoseStack pose) {
        pose.translate(p.c.x - (p.piece.x + p.piece.sx / 2.0) / 16, p.c.y - (p.piece.y + p.piece.sy / 2.0) / 16, p.c.z - (p.piece.z + p.piece.sz / 2.0) / 16);
    }

    /** Усі частини тіла (без ліній, мотузок і ниток) */
    private static void parts(WoodBodyEntity e, Quaternionf q, net.minecraft.world.phys.Vec3 origin, long[] cells, byte[] axes, Quaternionf whole, float gl,
                              PoseStack pose, MultiBufferSource buf, BodyLight shade, List<Runnable> cuts) {
        BodyLight.Lit lit = shade.new Lit();
        // за видом малювання (колоди, листя…): гра закінчує один вид, щойно почато інший
        java.util.Map<RenderType, List<Runnable>> blocks = new java.util.LinkedHashMap<>();
        for (int i = 0; i < e.body.parts.size(); i++) {
            Part p = e.body.parts.get(i);
            if (p.gone) continue;
            Vector3f wc = q.transform(new Vector3f((float) p.c.x, (float) p.c.y, (float) p.c.z));
            Quaternionf turn = q;
            pose.pushPose();
            pose.mulPose(q);
            if (p.kind == Part.PIECE) {
                if (whole != null && gl > 0 && i < cells.length && axes[i] != 3) {         // обрубок стає блоком разом зі стовбуром
                    Quaternionf end = whole;
                    Vector3f in = end.transform(new Vector3f((p.piece.x + p.piece.sx / 2F) / 16 - 0.5F, (p.piece.y + p.piece.sy / 2F) / 16 - 0.5F,
                            (p.piece.z + p.piece.sz / 2F) / 16 - 0.5F));
                    BlockPos to = BlockPos.of(cells[i]);
                    turn = new Quaternionf(q).slerp(end, gl);
                    pose.popPose();
                    pose.pushPose();
                    pose.translate(wc.x + (to.getX() + 0.5 + in.x - origin.x - wc.x) * gl, wc.y + (to.getY() + 0.5 + in.y - origin.y - wc.y) * gl,
                            wc.z + (to.getZ() + 0.5 + in.z - origin.z - wc.z) * gl);
                    pose.mulPose(turn);
                    pose.translate(-p.c.x, -p.c.y, -p.c.z);
                }
                Quaternionf pieceTurn = turn;
                toPiece(p, pose);
                PoseStack.Pose at = copy(pose.last());
                blocks.computeIfAbsent(RenderType.solid(), t -> new ArrayList<>())
                        .add(() -> {
                            WoodPileRenderer.drawPiece(p.piece, buf.getBuffer(RenderType.solid()), at, lit.set(p), e.level(), pieceTurn);
                        });
                if (p.piece.cut != 0 || p.piece.notchAxis >= 0) cut(e, p, at, wc, origin, buf, cuts);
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
                    turn = new Quaternionf(q).slerp(whole != null ? whole : new Quaternionf(turnTo(q, p.state, axes[i])), gl);
                    pose.mulPose(turn);
                }
                pose.translate(-0.5, -0.5, -0.5);
                block(e, p, pose, buf, lit, turn, origin.x + wc.x, origin.y + wc.y, origin.z + wc.z, blocks);
            } else if (p.state != null) {
                pose.translate(p.c.x - 0.5, p.c.y - 0.5, p.c.z - 0.5);
                block(e, p, pose, buf, lit, turn, origin.x + wc.x, origin.y + wc.y, origin.z + wc.z, blocks);
            }
            if (p.snow != 0) {
                PoseStack.Pose at = copy(pose.last());
                Quaternionf snowTurn = turn;
                blocks.computeIfAbsent(RenderType.solid(), t -> new ArrayList<>()).add(() -> snow(e, p, at, buf.getBuffer(RenderType.solid()), lit, snowTurn));
            }
            pose.popPose();
        }
        for (var kind : blocks.values()) for (Runnable r : kind) r.run();
    }

    public static final float SNOW_THICK = 2 / 16F;      // шар снігу — як звичайний у грі

    /** Сніг на верхньому боці колоди: лежить разом із нею, під тим самим кутом; на зрубаному кінці — сходинками, як саме дерево */
    private static void snow(WoodBodyEntity e, Part p, PoseStack.Pose at, VertexConsumer vc, BodyLight.Lit lit, Quaternionf turn) {
        Direction up = Direction.from3DDataValue(p.snow - 1);
        var tex = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(new ResourceLocation("minecraft", "block/snow"));
        int a = up.getAxis().ordinal(), sign = up.getAxisDirection().getStep(), own = e.body.parts.indexOf(p);
        double[] corner = new double[3];                              // куток клітинки цієї частини в системі тіла
        int[] from = p.piece == null ? null : new int[]{ p.piece.x, p.piece.y, p.piece.z };
        for (int i = 0; i < 3; i++) corner[i] = p.c(i) - p.h(i) - (from == null ? 0 : from[i] / 16.0);
        lit.set(p);
        List<Part> boxes = new ArrayList<>();
        for (Part s : e.body.hard()) if (s.of == own) boxes.add(s);
        for (Part s : boxes) {
            double k = s.h(a) + 0.02;
            boolean under = false;
            for (Part o : boxes) if (o != s && o.contains(s.c.x + up.getStepX() * k, s.c.y + up.getStepY() * k, s.c.z + up.getStepZ() * k, 0)) under = true;
            if (under) continue;
            float[] lo = new float[3], hi = new float[3];
            for (int i = 0; i < 3; i++) { lo[i] = (float) (s.c(i) - s.h(i) - corner[i]); hi[i] = (float) (s.c(i) + s.h(i) - corner[i]); }
            if (sign > 0) { lo[a] = hi[a]; hi[a] += SNOW_THICK; } else { hi[a] = lo[a]; lo[a] -= SNOW_THICK; }
            for (Direction d : Direction.values()) {
                if (d == up.getOpposite()) continue;
                int n = d.getAxis().ordinal(), u = n == 0 ? 2 : 0, v = n == 1 ? 2 : 1;
                boolean plus = d.getAxisDirection() == Direction.AxisDirection.POSITIVE;
                float side = 1;
                if (d == up) lit.face(e.level(), d, turn);
                else {                                                // боки шару — над колодою, а не всередині: світло сусідніх клітинок
                    lit.carved(e.level(), d, turn);
                    Vector3f w = turn.transform(new Vector3f(d.getStepX(), d.getStepY(), d.getStepZ()));
                    side = w.x * w.x * e.level().getShade(Direction.EAST, true) + w.z * w.z * e.level().getShade(Direction.NORTH, true) + w.y * w.y;
                }
                boolean flip = plus == (n == 2);                      // обхід вершин — щоб грань дивилась назовні
                for (int c = 0; c < 4; c++) {
                    int w = flip ? c : 3 - c;
                    float[] q = new float[3];
                    q[n] = plus ? hi[n] : lo[n];
                    q[u] = w == 1 || w == 2 ? hi[u] : lo[u];
                    q[v] = w >= 2 ? hi[v] : lo[v];
                    lit.at(q[0], q[1], q[2]);
                    float tu = net.minecraft.util.Mth.clamp(q[u], 0, 1), tv = net.minecraft.util.Mth.clamp(q[v], 0, 1);
                    if (d != up) { if (u == a) tu = q[u] == lo[u] ? 0 : SNOW_THICK; if (v == a) tv = q[v] == lo[v] ? 0 : SNOW_THICK; }
                    vc.vertex(at.pose(), q[0], q[1], q[2]).color(lit.bright * side, lit.bright * side, lit.bright * side, 1F).uv(tex.getU(tu * 16), tex.getV(tv * 16)).uv2(lit.light)
                            .normal(at.normal(), d.getStepX(), d.getStepY(), d.getStepZ()).endVertex();
                }
            }
        }
    }

    private static PoseStack.Pose copy(PoseStack.Pose p) {
        PoseStack own = new PoseStack();
        own.last().pose().set(p.pose());
        own.last().normal().set(p.normal());
        return own.last();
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

    /**
     * Блок тіла — тим самим способом, що й блоки світу (Fij, 25.12: «той самий колір»): той самий вид малювання, відтінок листя місцевості,
     * затінення боків, тіні в кутках і в кроні (`BodyLight`). Раніше малювався як предмет — без тіней, помітно світліший.
     */
    private static void block(WoodBodyEntity e, Part p, PoseStack pose, MultiBufferSource buf, BodyLight.Lit lit, Quaternionf turn,
                              double x, double y, double z, java.util.Map<RenderType, List<Runnable>> out) {
        var st = p.state;
        var mc = Minecraft.getInstance();
        var model = mc.getBlockRenderer().getBlockModel(st);
        PoseStack.Pose at = copy(pose.last());
        boolean full = BodyLight.isFull(p);
        for (RenderType rt : model.getRenderTypes(st, RandomSource.create(42), ModelData.EMPTY))
            out.computeIfAbsent(rt, t -> new ArrayList<>()).add(() -> {
                VertexConsumer vc = buf.getBuffer(rt);
                lit.set(p);
                BlockPos here = BlockPos.containing(x, y, z);
                for (int f = 0; f <= 6; f++) {
                    Direction side = f == 6 ? null : Direction.from3DDataValue(f);
                    if (side != null && lit.hidden(side)) continue;
                    Direction ready = null;
                    for (BakedQuad quad : model.getQuads(st, side, RandomSource.create(42), ModelData.EMPTY, rt)) {
                        Direction d = quad.getDirection();
                        if (!full) lit.flat(e.level(), d, turn, quad.isShade());
                        else if (d != ready) lit.face(e.level(), ready = d, turn);
                        int c = quad.isTinted() ? mc.getBlockColors().getColor(st, e.level(), here, quad.getTintIndex()) : -1;
                        float r = (c >> 16 & 255) / 255F, g = (c >> 8 & 255) / 255F, b = (c & 255) / 255F;
                        int[] v = quad.getVertices();
                        for (int k = 0; k < 4; k++) {
                            int o = k * v.length / 4;
                            float vx = Float.intBitsToFloat(v[o]), vy = Float.intBitsToFloat(v[o + 1]), vz = Float.intBitsToFloat(v[o + 2]);
                            lit.at(vx, vy, vz);
                            vc.vertex(at.pose(), vx, vy, vz).color(r * lit.bright, g * lit.bright, b * lit.bright, 1F)
                                    .uv(Float.intBitsToFloat(v[o + 4]), Float.intBitsToFloat(v[o + 5])).uv2(lit.light)
                                    .normal(at.normal(), d.getStepX(), d.getStepY(), d.getStepZ()).endVertex();
                        }
                    }
                }
            });
    }
}
