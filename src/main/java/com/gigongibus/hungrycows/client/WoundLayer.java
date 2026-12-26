package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.wounds.Wounds;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

import java.util.HashMap;
import java.util.Map;

/**
 * Рана на корові (Fij, 29.11: «з корови, у якої немає частини тіла, саме з рани повинна йти кров»): там, де відірвало (коліно,
 * шия, корінь хвоста, вухо), — червоний зріз (посередині кістка), і поки корова кровить — краплі саме звідти, у будь-якій позі
 * (і коли падає тілом). Кров потім — рідко, «підтікає». Лише в грі гравця. ТЕКСТУРУ Fij намалює сам (`textures/entity/wound.png`).
 */
public class WoundLayer extends GeoRenderLayer<HungryCow> {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int DRIP_BLEEDING = 3;     // кровить — крапля раз на 3 тіки з кожної рани
    public static final int DRIP_AFTER = 80;       // потім — раз на 4 с (підтікає)
    public static final float STUMP_THICK = 0.6F / 16F;   // товщина зрізу (пікс.)
    static final ResourceLocation TEX = new ResourceLocation(HungryCowsMod.MODID, "textures/entity/wound.png");

    private static final Map<Long, Long> LAST_DRIP = new HashMap<>();

    public WoundLayer(GeoRenderer<HungryCow> r) {
        super(r);
    }

    /** До якої кістки (батька відірваної) прилягає рана частини */
    private static String parentOf(int part) {
        if (part == Wounds.HEAD) return "golowa";
        if (part == Wounds.TAIL) return "tilo";
        if (part == Wounds.EAR_L || part == Wounds.EAR_R) return "golowabez";
        return SeveredPartRenderer.LEGS[Integer.numberOfTrailingZeros(part) & 3];
    }

    @Override
    public void renderForBone(PoseStack ps, HungryCow cow, GeoBone bone, RenderType type, MultiBufferSource buf, VertexConsumer vc,
                              float partial, int light, int overlay) {
        int miss = cow.missing();
        if (miss == 0) return;
        String name = bone.getName();
        for (int bit = 0; bit < 8; bit++) {
            int part = 1 << bit;
            if ((miss & part) == 0 || !name.equals(parentOf(part))) continue;
            if ((part == Wounds.EAR_L || part == Wounds.EAR_R) && (miss & Wounds.HEAD) != 0) continue;   // вуха пішли з головою
            var sh = SeveredPartRenderer.shapeFor(cow.bullModel(), part);
            if (sh == null) continue;
            Vector3f cut = SeveredPartRenderer.cutOf(sh);
            // малювати зріз ТУТ не можна: інший буфер посеред моделі — решта корови малювалась би текстурою рани (уся червона)
            PoseStack copy = new PoseStack();
            copy.last().pose().set(ps.last().pose());
            copy.last().normal().set(ps.last().normal());
            pending.add(new Pending(copy, cut, SeveredPartRenderer.sizeOf(sh), part, light));
            drip(ps, cow, part, cut, partial);
        }
    }

    private record Pending(PoseStack ps, Vector3f cut, Vector3f size, int part, int light) {}
    private final java.util.List<Pending> pending = new java.util.ArrayList<>();

    /** Після всієї моделі — зрізи */
    @Override
    public void render(PoseStack ps, HungryCow cow, software.bernie.geckolib.cache.object.BakedGeoModel model, RenderType type,
                       MultiBufferSource buf, VertexConsumer vc, float partial, int light, int overlay) {
        for (Pending p : pending) stump(p.ps, buf, p.cut, p.size, p.part, p.light);
        pending.clear();
    }

    /** Червоний зріз у точці cut (простір моделі, блоки): нога/хвіст — плаский упоперек Y, голова — упоперек Z, вухо — кубик */
    static void stump(PoseStack ps, MultiBufferSource buf, Vector3f cut, Vector3f size, int part, int light) {
        float hx, hy, hz;
        if (part == Wounds.HEAD) { hx = Math.min(size.x, 12 / 16F) * 0.5F; hy = Math.min(size.y, 11 / 16F) * 0.45F; hz = STUMP_THICK / 2; }
        else if (part == Wounds.EAR_L || part == Wounds.EAR_R) { hx = hy = hz = 0.9F / 16F; }
        else { hx = size.x * 0.5F + 0.1F / 16; hz = Math.min(size.z, size.x * 1.5F) * 0.5F + 0.1F / 16; hy = STUMP_THICK / 2; }
        VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(TEX));
        Matrix4f m = ps.last().pose();
        Matrix3f n = ps.last().normal();
        float x0 = cut.x - hx, x1 = cut.x + hx, y0 = cut.y - hy, y1 = cut.y + hy, z0 = cut.z - hz, z1 = cut.z + hz;
        quad(vc, m, n, light, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, 0, 1, 0);    // верх
        quad(vc, m, n, light, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, 0, -1, 0);   // низ
        quad(vc, m, n, light, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, 0, 0, -1);   // перед
        quad(vc, m, n, light, x1, y0, z1, x1, y1, z1, x0, y1, z1, x0, y0, z1, 0, 0, 1);    // зад
        quad(vc, m, n, light, x0, y0, z1, x0, y1, z1, x0, y1, z0, x0, y0, z0, -1, 0, 0);
        quad(vc, m, n, light, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, 1, 0, 0);
    }

    private static void quad(VertexConsumer vc, Matrix4f m, Matrix3f nm, int light, float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz, float nx, float ny, float nz) {
        Vector3f n = nm.transform(new Vector3f(nx, ny, nz));
        float[][] p = { { ax, ay, az, 0, 1 }, { bx, by, bz, 0, 0 }, { cx, cy, cz, 1, 0 }, { dx, dy, dz, 1, 1 } };
        for (float[] v : p) {
            Vector4f w = m.transform(new Vector4f(v[0], v[1], v[2], 1));
            vc.vertex(w.x, w.y, w.z, 1, 1, 1, 1, v[3], v[4], OverlayTexture.NO_OVERLAY, light, n.x, n.y, n.z);
        }
    }

    /** Крапля з рани — у світі там, де рана зараз на моделі */
    private void drip(PoseStack ps, HungryCow cow, int part, Vector3f cut, float partial) {
        if (Minecraft.getInstance().isPaused() || !(getRenderer() instanceof BullRenderer br) || br.base == null) return;
        long now = cow.level().getGameTime();
        long key = (long) cow.getId() << 8 | part;
        Long last = LAST_DRIP.get(key);
        int every = cow.bleeding() ? DRIP_BLEEDING : DRIP_AFTER;
        if (last != null && now - last < every) return;
        LAST_DRIP.put(key, now);
        if (!cow.bleeding() && cow.getRandom().nextFloat() < 0.5F) return;
        if (LAST_DRIP.size() > 4096) LAST_DRIP.clear();
        // поточна матриця = (камера × зсув до корови) × модель; знімаємо першу частину — лишається «модель → світ біля корови»
        Matrix4f rel = new Matrix4f(br.base).invert().mul(ps.last().pose());
        Vector4f p = rel.transform(new Vector4f(cut.x, cut.y, cut.z, 1));
        double x = net.minecraft.util.Mth.lerp(partial, cow.xo, cow.getX()) + p.x;
        double y = net.minecraft.util.Mth.lerp(partial, cow.yo, cow.getY()) + p.y;
        double z = net.minecraft.util.Mth.lerp(partial, cow.zo, cow.getZ()) + p.z;
        var r = cow.getRandom();
        cow.level().addParticle(com.gigongibus.hungrycows.wounds.Wounds.BLOOD_DRIP.get(), x + (r.nextFloat() - 0.5F) * 0.08, y - 0.02, z + (r.nextFloat() - 0.5F) * 0.08,
                (r.nextFloat() - 0.5F) * 0.02, 0, (r.nextFloat() - 0.5F) * 0.02);
    }
}
