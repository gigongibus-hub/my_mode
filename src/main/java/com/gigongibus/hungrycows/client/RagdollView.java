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
        float g = getup(cow, partial);
        if (g > 0) {
            // встає (Fij: «надто швидко встає»): 1) перекочується на живіт (тулуб рівно, ще внизу); 2) передні ноги — перед угору;
            // 3) задні — зад угору, рівно
            float e1 = smooth(g / ROLL_PART), wf = frontUp(g), wh = hindUp(g);
            double yr = Math.toRadians(rotationYaw);
            Vector3f F0 = new Vector3f((float) -Math.sin(yr), 0, (float) Math.cos(yr)), U0 = new Vector3f(0, 1, 0);
            Vector3f R0 = new Vector3f(F0).cross(U0);
            Quaternionf q0 = new Quaternionf().setFromNormalized(new Matrix3f(R0.x, R0.y, R0.z, 0, 1, 0, -F0.x, -F0.y, -F0.z));
            q.slerp(q0, e1);
            float lowY = Math.min(off.y, -0.0F);
            float up = (wf + wh) / 2;
            off.set(off.x * (1 - e1), lowY * (1 - up), off.z * (1 - e1));
            ps.translate(off.x, off.y, off.z);
            ps.mulPose(q);
            // перед уже піднявся, а зад ще ні — тулуб нахилений передом угору (довкола задніх ніг)
            float pitch = (wf - wh) * GETUP_PITCH_DEG;
            if (pitch != 0) {
                float hind = 0.8F * cow.sizeScale() * cow.ageScale();   // задні копита ~0,8 бл. позаду середини (теля — менше: інакше, встаючи, «злітало»)
                ps.translate(0, 0, hind);
                ps.mulPose(com.mojang.math.Axis.XP.rotationDegrees(pitch));
                ps.translate(0, 0, -hind);
            }
            return;
        }
        ps.translate(off.x, off.y, off.z);
        ps.mulPose(q);
    }

    public static final float ROLL_PART = 0.35F, FRONT_END = 0.7F;   // частки вставання: перекочується / передні / задні
    public static final float GETUP_PITCH_DEG = 18F;                 // перед піднявся раніше — нахил тулуба

    static float frontUp(float g) { return smooth((g - ROLL_PART) / (FRONT_END - ROLL_PART)); }
    static float hindUp(float g) { return smooth((g - FRONT_END) / (1 - FRONT_END)); }

    /** Ноги, коліна, голова з шиєю (з `BullModel.setCustomAnimations`) */
    // Fij (02.12): лежачи жива корова/теля підгинає ноги (як у анімації сну), а не лежить із прямими «палицями».
    // Кути в градусах (ПРОПОЗИЦІЯ): на грудях — стегно 80°, коліно 160° (складена); на боці — 25° / 60°.
    static final float TUCK_CHEST_LEG = 80, TUCK_CHEST_KNEE = 160, TUCK_SIDE_LEG = 25, TUCK_SIDE_KNEE = 60;
    static final float TUCK_CHEST_UP = 0.75F, TUCK_SIDE_UP = 0.3F;   // вісь «угору» тулуба (y): від 0,75 — на грудях, до 0,3 — на боці

    public static void applyBones(GeoModel<HungryCow> model, HungryCow cow, float partial) {
        float[] p = pose(cow, partial);
        if (p == null) return;
        float g = getup(cow, partial);
        float tuck = smooth(Mth.lerp(partial, cow.rdTuckPrev, cow.rdTuck));
        // на грудях (спина вгору) — ноги під себе повністю, на боці — лише трохи зігнуті, лежать одна на одній
        float upright = smooth((p[7] - TUCK_SIDE_UP) / (TUCK_CHEST_UP - TUCK_SIDE_UP));
        for (int i = 0; i < 4; i++) {
            float w = g <= 0 ? 0 : i < 2 ? frontUp(g) : hindUp(g);   // встає: спершу передні, потім задні
            float k = 1 - w;
            CoreGeoBone leg = model.getAnimationProcessor().getBone(LEGS[i]);
            CoreGeoBone knee = model.getAnimationProcessor().getBone(LEGS[i] + "_kolino");
            float sgn = i < 2 ? 1 : -1;   // передні: стегно вперед, коліно назад; задні — навпаки
            float tp = sgn * Mth.lerp(upright, TUCK_SIDE_LEG, TUCK_CHEST_LEG) * Mth.DEG_TO_RAD;
            float tk = -sgn * Mth.lerp(upright, TUCK_SIDE_KNEE, TUCK_CHEST_KNEE) * Mth.DEG_TO_RAD;
            float pitch = Mth.lerp(tuck, p[12 + i * 3], tp), roll = Mth.lerp(tuck, p[13 + i * 3], 0), bend = Mth.lerp(tuck, p[14 + i * 3], tk);
            if (leg != null) {
                leg.setScaleY(1);
                leg.setRotX(leg.getInitialSnapshot().getRotX() + pitch * k);   // + — копито вперед
                float out = roll * k;                                            // + — назовні
                leg.setRotZ(leg.getInitialSnapshot().getRotZ() + (i % 2 == 0 ? out : -out));
            }
            if (knee != null) knee.setRotX(knee.getInitialSnapshot().getRotX() + bend * k);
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
            float k = 1 - smooth(g / ROLL_PART);
            head.setRotX(head.getInitialSnapshot().getRotX() + p[24] * k);    // + — угору
            head.setRotY(head.getInitialSnapshot().getRotY() - p[25] * k);    // праворуч — мінус
        }
    }
}
