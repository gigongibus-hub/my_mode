package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCow;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import software.bernie.geckolib.core.animatable.model.CoreGeoBone;
import software.bernie.geckolib.model.GeoModel;

/**
 * Як малювати корову, що падає тілом (`ragdoll/CowRagdoll`, Fij 29.11): тулуб — за системою тулуба з сервера, ноги, коліна й
 * голова з шиєю — за кутами суглобів. Встає (фаза 2): тулуб плавно до стоячого, спершу передні ноги, потім задні. Лише в грі гравця.
 */
public final class RagdollView {
    private RagdollView() {}

    private static final String[] LEGS = { "prawa_perednr_kopyto", "liwa_peredne_kopyto", "prawa_zadne_kopyto", "liwe_zadne_kopyto" };
    private static final String NECK = "golowa", HEAD = "golowabez";

    static float[] pose(HungryCow cow, float partial) {
        float[] a = cow.rdPrev, b = cow.rdCur;
        if (b == null) return null;
        if (a == null || a.length != b.length) return b;
        float[] o = new float[b.length];
        for (int i = 0; i < b.length; i++) {
            if (i >= 12) o[i] = (float) (a[i] + Mth.wrapDegrees(Math.toDegrees(b[i] - a[i])) * Mth.DEG_TO_RAD * partial);
            else o[i] = Mth.lerp(partial, a[i], b[i]);
        }
        return o;
    }

    static float getup(HungryCow cow, float partial) {
        if (cow.rdPhase != 2) return 0;
        float g = Mth.lerp(partial, cow.rdProgPrev, cow.rdProg);
        return Mth.clamp(g, 0, 1);
    }

    private static float smooth(float x) {
        x = Mth.clamp(x, 0, 1);
        return x * x * (3 - 2 * x);
    }

    /** Тулуб: замість звичайного повороту моделі (rotationYaw — поворот тіла, градуси) */
    public static void applyBody(HungryCow cow, PoseStack ps, float partial, float rotationYaw) {
        float[] p = pose(cow, partial);
        if (p == null) return;
        Vector3f R = new Vector3f(p[3], p[4], p[5]).normalize(), U = new Vector3f(p[6], p[7], p[8]), F = new Vector3f(p[9], p[10], p[11]).normalize();
        U.sub(new Vector3f(F).mul(U.dot(F))).normalize();
        R.set(F).cross(U).normalize();   // праворуч = F × U
        Quaternionf q = new Quaternionf().setFromNormalized(new Matrix3f(R.x, R.y, R.z, U.x, U.y, U.z, -F.x, -F.y, -F.z));
        Vector3f off = new Vector3f(p[0], p[1], p[2]);
        float e = smooth(getup(cow, partial));
        if (e > 0) {
            double yr = Math.toRadians(rotationYaw);
            Vector3f F0 = new Vector3f((float) -Math.sin(yr), 0, (float) Math.cos(yr)), U0 = new Vector3f(0, 1, 0);
            Vector3f R0 = new Vector3f(F0).cross(U0);
            Quaternionf q0 = new Quaternionf().setFromNormalized(new Matrix3f(R0.x, R0.y, R0.z, 0, 1, 0, -F0.x, -F0.y, -F0.z));
            q.slerp(q0, e);
            off.mul(1 - e);
        }
        ps.translate(off.x, off.y, off.z);
        ps.mulPose(q);
    }

    /** Ноги, коліна, голова з шиєю (з `BullModel.setCustomAnimations`) */
    public static void applyBones(GeoModel<HungryCow> model, HungryCow cow, float partial) {
        float[] p = pose(cow, partial);
        if (p == null) return;
        float g = getup(cow, partial);
        for (int i = 0; i < 4; i++) {
            float w = i < 2 ? smooth(g * 2) : smooth(g * 2 - 1);   // встає: спершу передні, потім задні
            float k = 1 - w;
            CoreGeoBone leg = model.getAnimationProcessor().getBone(LEGS[i]);
            CoreGeoBone knee = model.getAnimationProcessor().getBone(LEGS[i] + "_kolino");
            if (leg != null) {
                leg.setScaleY(1);
                leg.setRotX(leg.getInitialSnapshot().getRotX() + p[12 + i * 3] * k);   // + — копито вперед
                float out = p[13 + i * 3] * k;                                          // + — назовні
                leg.setRotZ(leg.getInitialSnapshot().getRotZ() + (i % 2 == 0 ? out : -out));
            }
            if (knee != null) knee.setRotX(knee.getInitialSnapshot().getRotX() + p[14 + i * 3] * k);
        }
        // Fij (29.11, знімок: шия стирчала від тулуба): шия — частина тіла, завжди рівна; повертається лише голова
        CoreGeoBone neck = model.getAnimationProcessor().getBone(NECK);
        if (neck != null) {
            neck.setRotX(neck.getInitialSnapshot().getRotX());
            neck.setRotY(neck.getInitialSnapshot().getRotY());
            neck.setRotZ(neck.getInitialSnapshot().getRotZ());
        }
        CoreGeoBone head = model.getAnimationProcessor().getBone(HEAD);
        if (head != null) {
            float k = 1 - smooth(g);
            head.setRotX(head.getInitialSnapshot().getRotX() + p[24] * k);    // + — угору
            head.setRotY(head.getInitialSnapshot().getRotY() - p[25] * k);    // праворуч — мінус
        }
    }
}
