package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.wounds.SeveredPartEntity;
import com.gigongibus.hungrycows.wounds.Wounds;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;
import software.bernie.geckolib.cache.GeckoLibCache;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.cache.object.GeoCube;
import software.bernie.geckolib.cache.object.GeoQuad;
import software.bernie.geckolib.cache.object.GeoVertex;
import software.bernie.geckolib.util.RenderUtils;

import java.util.HashMap;
import java.util.Map;

/**
 * Відірвана частина (`wounds/SeveredPartEntity`) — той самий шматок моделі Fij, що був на корові: кістки частини з її кубами
 * (нога: коліно + копито; голова: з очима, рогами, вухами, які ще були; хвіст; вухо), шкура тієї корови. Кістки беремо з
 * моделі GeckoLib, але НЕ чіпаємо їх (вони спільні з усіма коровами на екрані) — малюємо самі, з початковими кутами.
 * Червоний зріз — там, де відірвало.
 */
public class SeveredPartRenderer extends EntityRenderer<SeveredPartEntity> {
    private static final ResourceLocation COW_GEO = new ResourceLocation(HungryCowsMod.MODID, "geo/cow.geo.json");
    private static final ResourceLocation BULL_GEO = new ResourceLocation(HungryCowsMod.MODID, "geo/bull.geo.json");
    private static final ResourceLocation COW_TEX = new ResourceLocation(HungryCowsMod.MODID, "textures/entity/cow_model.png");
    private static final ResourceLocation BULL_TEX = new ResourceLocation(HungryCowsMod.MODID, "textures/entity/bull.png");
    static final String[] LEGS = { "prawa_perednr_kopyto", "liwa_peredne_kopyto", "prawa_zadne_kopyto", "liwe_zadne_kopyto" };

    public SeveredPartRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        this.shadowRadius = 0.2F;
    }

    /** Кістка частини в моделі */
    static String boneOf(int part) {
        if (part == Wounds.HEAD) return "golowabez";
        if (part == Wounds.TAIL) return "hwist";
        if (part == Wounds.EAR_L) return "vuho1";
        if (part == Wounds.EAR_R) return "vuho2";
        return LEGS[Integer.numberOfTrailingZeros(part) & 3] + "_kolino";
    }

    static BakedGeoModel model(boolean bull) {
        return GeckoLibCache.getBakedModels().get(bull ? BULL_GEO : COW_GEO);
    }

    @Override
    public ResourceLocation getTextureLocation(SeveredPartEntity e) {
        return e.bull() ? BULL_TEX : CowCoatMix.texture(e.coat(), COW_TEX);
    }

    /** Середина й кінець-зріз частини (у пікселях/16 моделі), кешується */
    record Shape(Vector3f center, Vector3f cut, Vector3f size) {}
    private static final Map<Long, Shape> SHAPES = new HashMap<>();

    @Override
    public void render(SeveredPartEntity e, float yaw, float partial, PoseStack ps, MultiBufferSource buf, int light) {
        BakedGeoModel m = model(e.bull());
        if (m == null) return;
        GeoBone bone = m.getBone(boneOf(e.part())).orElse(null);
        if (bone == null) return;
        int skip = e.gone();
        long key = (long) e.part() << 32 | (e.bull() ? 1L << 40 : 0) | (skip & 0xFF);
        boolean cowHead = !e.bull() && (e.part() == Wounds.HEAD || e.part() == Wounds.EAR_L || e.part() == Wounds.EAR_R);
        float headScale = cowHead ? BullModel.COW_HEAD_SCALE : 1;
        Shape sh = SHAPES.computeIfAbsent(key, k -> shapeOf(bone, skip, headScale, e.part()));
        float s = e.scale();
        Quaternionf q = new Quaternionf(e.qPrev).slerp(e.q, partial);
        ps.pushPose();
        ps.translate(0, e.getBbHeight() / 2, 0);
        ps.mulPose(q);
        ps.scale(s, s, s);
        ps.translate(-sh.center.x, -sh.center.y, -sh.center.z);
        // для крапель: кінець відносно середини, у блоках світу (до повороту)
        e.clientCut = new Vec3((sh.cut.x - sh.center.x) * s, (sh.cut.y - sh.center.y) * s, (sh.cut.z - sh.center.z) * s);
        VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(getTextureLocation(e)));
        walk(bone, ps, skip, headScale, true, (pose, normal, quad, cube) -> emit(vc, pose, normal, quad, cube, light));
        // червоний зріз
        WoundLayer.stump(ps, buf, sh.cut, sh.size, e.part(), light);
        ps.popPose();
        super.render(e, yaw, partial, ps, buf, light);
    }

    interface QuadSink { void accept(Matrix4f pose, Matrix3f normal, GeoQuad quad, GeoCube cube); }

    /** Обійти кістку з дітьми з ПОЧАТКОВИМИ кутами (кістки спільні — їхні теперішні кути належать коровам на екрані) */
    static void walk(GeoBone b, PoseStack ps, int skip, float rootScale, boolean root, QuadSink sink) {
        String n = b.getName();
        if (n.startsWith("bilmo")) return;                                // більмо — лише в сліпих
        if (!root && (n.equals("vuho1") && (skip & Wounds.EAR_L) != 0 || n.equals("vuho2") && (skip & Wounds.EAR_R) != 0)) return;
        ps.pushPose();
        var snap = b.getInitialSnapshot();   // знімка ще немає, поки жодну корову не малювали — тоді кути ще ті, що з файлу
        float rx = snap != null ? snap.getRotX() : b.getRotX(), ry = snap != null ? snap.getRotY() : b.getRotY(), rz = snap != null ? snap.getRotZ() : b.getRotZ();
        ps.translate(b.getPivotX() / 16F, b.getPivotY() / 16F, b.getPivotZ() / 16F);
        if (rz != 0) ps.mulPose(Axis.ZP.rotation(rz));
        if (ry != 0) ps.mulPose(Axis.YP.rotation(ry));
        if (rx != 0) ps.mulPose(Axis.XP.rotation(rx));
        if (root && rootScale != 1) ps.scale(rootScale, rootScale, rootScale);
        ps.translate(-b.getPivotX() / 16F, -b.getPivotY() / 16F, -b.getPivotZ() / 16F);
        for (GeoCube c : b.getCubes()) {
            ps.pushPose();
            RenderUtils.translateToPivotPoint(ps, c);
            RenderUtils.rotateMatrixAroundCube(ps, c);
            RenderUtils.translateAwayFromPivotPoint(ps, c);
            Matrix4f pose = ps.last().pose();
            Matrix3f normal = ps.last().normal();
            for (GeoQuad quad : c.quads()) if (quad != null) sink.accept(pose, normal, quad, c);
            ps.popPose();
        }
        for (GeoBone ch : b.getChildBones()) walk(ch, ps, skip, rootScale, false, sink);
        ps.popPose();
    }

    private static void emit(VertexConsumer vc, Matrix4f pose, Matrix3f nm, GeoQuad quad, GeoCube cube, int light) {
        Vector3f n = nm.transform(new Vector3f(quad.normal()));
        RenderUtils.fixInvertedFlatCube(cube, n);
        for (GeoVertex v : quad.vertices()) {
            Vector4f p = pose.transform(new Vector4f(v.position().x(), v.position().y(), v.position().z(), 1));
            vc.vertex(p.x, p.y, p.z, 1, 1, 1, 1, v.texU(), v.texV(), OverlayTexture.NO_OVERLAY, light, n.x, n.y, n.z);
        }
    }

    /** Межі частини й де зріз: нога — верх коліна, хвіст — верх, голова — задня грань (до шиї), вухо — внутрішній край */
    private static Shape shapeOf(GeoBone bone, int skip, float headScale, int part) {
        float[] lo = { 1e9F, 1e9F, 1e9F }, hi = { -1e9F, -1e9F, -1e9F };
        walk(bone, new PoseStack(), skip, headScale, true, (pose, nm, quad, cube) -> {
            for (GeoVertex v : quad.vertices()) {
                Vector4f p = pose.transform(new Vector4f(v.position().x(), v.position().y(), v.position().z(), 1));
                lo[0] = Math.min(lo[0], p.x); lo[1] = Math.min(lo[1], p.y); lo[2] = Math.min(lo[2], p.z);
                hi[0] = Math.max(hi[0], p.x); hi[1] = Math.max(hi[1], p.y); hi[2] = Math.max(hi[2], p.z);
            }
        });
        Vector3f c = new Vector3f((lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, (lo[2] + hi[2]) / 2);
        Vector3f size = new Vector3f(hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]);
        Vector3f cut;
        if (part == Wounds.HEAD) cut = new Vector3f(c.x, c.y, hi[2]);                           // голова дивиться в −z, шия позаду (+z)
        else if (part == Wounds.EAR_L || part == Wounds.EAR_R) cut = new Vector3f(bone.getPivotX() / 16F, bone.getPivotY() / 16F, bone.getPivotZ() / 16F);
        else cut = new Vector3f(c.x, hi[1], c.z);                                                // нога, хвіст — угорі
        return new Shape(c, cut, size);
    }

    /** Розміри зрізу для частини (для `WoundLayer` на корові — без кешу сутності) */
    static Shape shapeFor(boolean bull, int part) {
        BakedGeoModel m = model(bull);
        if (m == null) return null;
        GeoBone bone = m.getBone(boneOf(part)).orElse(null);
        if (bone == null) return null;
        boolean cowHead = !bull && (part == Wounds.HEAD || part == Wounds.EAR_L || part == Wounds.EAR_R);
        long key = (long) part << 32 | (bull ? 1L << 40 : 0) | 0x100;
        return SHAPES.computeIfAbsent(key, k -> shapeOf(bone, 0, cowHead ? BullModel.COW_HEAD_SCALE : 1, part));
    }

    static Vector3f cutOf(Shape s) { return s.cut; }
    static Vector3f sizeOf(Shape s) { return s.size; }

    /** Після перезавантаження ресурсів (F3+T) моделі нові */
    public static void clearCache() {
        SHAPES.clear();
    }
}
