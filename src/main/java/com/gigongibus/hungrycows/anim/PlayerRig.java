package com.gigongibus.hungrycows.anim;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Скелет гравця без гри гравця — для тестів анімацій: де опиниться кожна частина за кліпом (так само, як рахує
 * `client/PlayerAnims`: голова й руки — діти тулуба, ноги — ні). Простір моделі гравця: пікселі, y — донизу (0 — шия,
 * 24 — підошви), −z — уперед, −x — праворуч гравця.
 */
public final class PlayerRig {
    private PlayerRig() {}

    // де частини стоять у моделі гравця (як у грі)
    public static final float[] HEAD = { 0, 0, 0 }, BODY = { 0, 0, 0 };
    public static final float[] RIGHT_ARM = { -5, 2, 0 }, LEFT_ARM = { 5, 2, 0 };
    public static final float[] RIGHT_LEG = { -1.9F, 12, 0 }, LEFT_LEG = { 1.9F, 12, 0 };
    public static final float HAND_DOWN = 10;     // кулак — 10 пікс. уздовж руки від плеча
    public static final float WAIST = 12;         // пояс — 12 пікс. під шиєю (верх ніг)
    public static final float HEAD_TOP = -8;      // маківка

    private static float[] rot(AnimClip c, String bone, double t) {
        float[] r = c.sample(bone, 0, t);
        return r == null ? new float[3] : r;
    }

    private static Vector3f off(AnimClip c, String bone, double t) {
        float[] o = c.sample(bone, 1, t);
        return o == null ? new Vector3f() : new Vector3f(o[0], -o[1], o[2]);
    }

    static Quaternionf q(float[] deg) {
        return new Quaternionf().rotationZYX(deg[2] * (float) Math.PI / 180, deg[1] * (float) Math.PI / 180, deg[0] * (float) Math.PI / 180);
    }

    /** Поворот тулуба */
    public static Quaternionf bodyRot(AnimClip c, double t) { return q(rot(c, "body", t)); }

    /** Місце шарніра тулуба (шия) */
    public static Vector3f bodyPivot(AnimClip c, double t) {
        return off(c, "body", t).add(BODY[0], BODY[1], BODY[2]);
    }

    /** Точка тулуба local (від шиї, у системі тулуба) — у просторі моделі */
    public static Vector3f onBody(AnimClip c, double t, Vector3f local) {
        return bodyRot(c, t).transform(new Vector3f(local)).add(bodyPivot(c, t));
    }

    /** Кулак руки (права / ліва) */
    public static Vector3f hand(AnimClip c, double t, boolean right) {
        String bone = right ? "rightArm" : "leftArm";
        float[] d = right ? RIGHT_ARM : LEFT_ARM;
        Vector3f pivot = new Vector3f(d[0] - BODY[0], d[1] - BODY[1], d[2] - BODY[2]).add(off(c, bone, t));
        Vector3f h = q(rot(c, bone, t)).transform(new Vector3f(right ? -1 : 1, HAND_DOWN, 0));
        return onBody(c, t, pivot.add(h));
    }

    /** Нахил тулуба вперед, градуси (+ — уперед) */
    public static float bodyPitch(AnimClip c, double t) {
        return rot(c, "body", t)[0];
    }

    /** Поворот тулуба вбік, градуси */
    public static float bodyYaw(AnimClip c, double t) {
        return rot(c, "body", t)[1];
    }

    /** Де пояс (низ тулуба) — щоб тулуб гнувся в поясі, а не «відривався» від ніг */
    public static Vector3f waist(AnimClip c, double t) {
        return onBody(c, t, new Vector3f(0, WAIST, 0));
    }
}
