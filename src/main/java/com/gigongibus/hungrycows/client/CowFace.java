package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.util.Mth;
import software.bernie.geckolib.core.animatable.model.CoreGeoBone;
import software.bernie.geckolib.core.animation.AnimationState;

/**
 * ОБЛИЧЧЯ КОРОВИ (Fij, 28.11: «очі туди, куди дивиться», «закривання повік», «вухо в бік звуку», «ніс принюхується»).
 * Лише вигляд, у грі гравця; стан рахує сервер (`HungryCow.updateFace`, `heardSound`, `sniff`).
 * - ОЧІ: зіниця зсувається в білку туди, куди корова дивиться (те, на що зважає — гравець, теля, вовк, звук), і ВИПЕРЕДЖАЄ голову
 *   (голова повертається плавно, очі — швидко); нічим не зайнята — очі зрідка бігають самі. Налякана — очі широкі (видно білки).
 * - ПОВІКИ: кліпає раз на 3–8 с; спить / без тями — закриті; сонна, втомлена, хвора — напівзакриті й кліпає повільно;
 *   налякана — не кліпає.
 * - ВУХА: почула звук — вухо з того боку піднімається до нього (спереду — обидва вперед, ззаду — назад), гучний — обидва
 *   насторожені; налякана чи зла — притиснуті назад; спить — опущені; спокійна — зрідка смикає вухом.
 * - НІС: нюхає — ніс дрібно сіпається (короткі вдихи).
 */
public final class CowFace {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int BLINK_MIN = 60, BLINK_MAX = 160;   // кліпає раз на 3–8 с …
    public static final int BLINK_TICKS = 3;                   // … за 0,15 с
    public static final int TIRED_BLINK_TICKS = 7;             // сонна — повільно
    public static final float LID_HALF = 0.55F;                // сонна / хвора — повіки наполовину
    public static final float LID_SPEED = 0.45F;               // повіка доходить до потрібного за ~3 кадри
    public static final float PUPIL_RANGE = 0.5F;              // зіниця ходить у білку на ±0,5 пікс. убік …
    public static final float PUPIL_RANGE_Y = 0.25F;           // … і ±0,25 угору-вниз
    public static final float PUPIL_FULL_DEG = 35F;            // ціль на 35° від морди — зіниця в самому куточку
    public static final float PUPIL_SPEED = 0.5F;             // очі швидкі (голова — 15% за кадр)
    public static final int SACCADE_MIN = 20, SACCADE_MAX = 70; // нічим не зайнята — очі перебігають раз на 1–3,5 с
    public static final float SCARED_WHITE = 1.8F;             // налякана — білок у 1,8 раза вищий (видно білки)
    public static final float EAR_UP = 35F;                    // почула збоку — вухо піднімається на 35°
    public static final float EAR_SWING = 35F;                 // звук спереду/ззаду — вуха вперед/назад на 35°
    public static final float EAR_BACK = 45F;                  // налякана / зла — притиснуті назад
    public static final float EAR_SLEEP = 20F;                 // спить — опущені
    public static final int EAR_HOLD = 40, EAR_HOLD_LOUD = 70; // тримає вухо до звуку 2 с (гучний — 3,5 с)
    public static final float EAR_SPEED = 0.3F;
    public static final int FLICK_MIN = 60, FLICK_MAX = 180, FLICK_TICKS = 4; // спокійна — смикає вухом раз на 3–9 с
    public static final float FLICK_DEG = 20F;
    public static final float SNIFF_FREQ = 1.6F, SNIFF_AMP = 0.35F;   // ніс сіпається (пікс.)
    // знаки осей моделі GeckoLib (перевірено в грі — див. CLAUDE.md)
    public static float PUPIL_X_SIGN = -1, EAR_OUT_SIGN = -1, EAR_SWING_SIGN = 1;

    private CowFace() {}

    private static CoreGeoBone bone(BullModel m, String name) {
        return m.getAnimationProcessor().getBone(name);
    }

    /** Налагодження (змінна середовища HC_FACE_DEBUG): стани по черзі кожні 2 с — 0 звичайна, 1 повіки закриті, 2 дивиться й чує
     *  праворуч, 3 ліворуч, 4 налякана, 5 нюхає */
    static final boolean DEBUG = System.getenv("HC_FACE_DEBUG") != null;

    public static void apply(BullModel m, HungryCow cow, AnimationState<HungryCow> state) {
        float t = cow.tickCount + state.getPartialTick();
        int now = cow.tickCount;
        boolean sleeping = cow.sleepingVisual() || cow.isUnconsciousVisual() || cow.isDeadOrDying();
        boolean scared = cow.face(HungryCow.FACE_SCARED), angry = cow.face(HungryCow.FACE_ANGRY);
        boolean drowsy = cow.face(HungryCow.FACE_TIRED) || cow.face(HungryCow.FACE_SICK) || cow.face(HungryCow.FACE_ENJOY);
        int dbg = DEBUG ? (now / 40) % 6 : -1;
        if (DEBUG) {
            sleeping = dbg == 1; scared = dbg == 4; drowsy = false;
            cow.blinkNext = now + 1000;
            if (dbg == 2 || dbg == 3) { cow.earUntil = now + 5; cow.earLoud = false; cow.earSide = dbg == 2 ? 90 : -90; }
        }
        // ---- повіки ----
        if (cow.blinkNext == 0 || cow.blinkNext > now + BLINK_MAX * 2) cow.blinkNext = now + BLINK_MIN + cow.getRandom().nextInt(BLINK_MAX - BLINK_MIN);
        if (now >= cow.blinkNext && !scared && !sleeping) {
            cow.blinkUntil = now + (drowsy ? TIRED_BLINK_TICKS : BLINK_TICKS);
            cow.blinkNext = now + BLINK_MIN + cow.getRandom().nextInt(BLINK_MAX - BLINK_MIN);
        }
        float lid = sleeping ? 1 : now < cow.blinkUntil ? 1 : scared ? 0 : drowsy ? LID_HALF : 0;
        cow.lidNow += (lid - cow.lidNow) * (drowsy && lid < cow.lidNow ? LID_SPEED * 0.4F : LID_SPEED);
        for (String s : new String[] { "povika_l", "povika_r" }) {
            CoreGeoBone b = bone(m, s);
            if (b == null) continue;
            b.setHidden(cow.lidNow < 0.03F);
            b.setScaleY(Math.max(0.03F, cow.lidNow));
        }
        // ---- білки (налякана — широкі очі) ----
        cow.whiteNow += ((scared && !sleeping ? SCARED_WHITE : 1) - cow.whiteNow) * 0.3F;
        // ---- зіниці: туди, куди дивиться ----
        float yaw = 0, pitch = 0;
        org.joml.Vector3f look = cow.lookData();
        if (DEBUG && (dbg == 2 || dbg == 3)) {
            yaw = dbg == 2 ? 40 : -40;
        } else if (!Float.isNaN(look.x) && !cow.face(HungryCow.FACE_BLIND)) {   // сліпа очима не стежить
            double dx = look.x - cow.getX(), dz = look.z - cow.getZ(), dy = look.y - cow.getEyeY();
            float want = (float) (Mth.atan2(dz, dx) * (180F / Math.PI)) - 90F;
            yaw = Mth.wrapDegrees(want - cow.getViewYRot(state.getPartialTick()));
            pitch = (float) -(Mth.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * (180F / Math.PI)) - cow.getViewXRot(state.getPartialTick());
        } else {
            if (now >= cow.saccadeNext) {   // нічим не зайнята — очі перебігають самі
                cow.saccadeNext = now + SACCADE_MIN + cow.getRandom().nextInt(SACCADE_MAX - SACCADE_MIN);
                cow.idleLookX = (cow.getRandom().nextFloat() * 2 - 1) * PUPIL_FULL_DEG * 0.8F;
                cow.idleLookY = (cow.getRandom().nextFloat() * 2 - 1) * PUPIL_FULL_DEG * 0.4F;
            }
            yaw = cow.idleLookX; pitch = cow.idleLookY;
        }
        float px = Mth.clamp(yaw / PUPIL_FULL_DEG, -1, 1) * PUPIL_RANGE * PUPIL_X_SIGN;
        float py = Mth.clamp(-pitch / PUPIL_FULL_DEG, -1, 1) * PUPIL_RANGE_Y;
        cow.pupilX += (px - cow.pupilX) * PUPIL_SPEED;
        cow.pupilY += (py - cow.pupilY) * PUPIL_SPEED;
        boolean blind = cow.face(HungryCow.FACE_BLIND);   // вроджена сліпота — очі каламутні (більмо замість зіниці)
        for (String side : new String[] { "l", "r" }) {
            CoreGeoBone eye = bone(m, "oko_" + side), pupil = bone(m, "zinycja_" + side), cloud = bone(m, "bilmo_" + side);
            if (cloud != null) { cloud.setHidden(!blind); cloud.setScaleY(1 / cow.whiteNow); }
            if (pupil != null) pupil.setHidden(blind);
            if (eye != null) eye.setScaleY(cow.whiteNow);
            if (pupil != null) {
                pupil.setPosX(cow.pupilX);
                pupil.setPosY(cow.pupilY);
                pupil.setScaleY(1 / cow.whiteNow);   // зіниця не розтягується разом із білком
            }
        }
        // ---- вуха ----
        int ear = cow.earData();
        int count = ear >>> 10;
        if (cow.earSeen < 0) cow.earSeen = count;
        if (count != cow.earSeen && !DEBUG) {   // новий звук
            cow.earSeen = count;
            cow.earLoud = (ear & (1 << 9)) != 0;
            cow.earSide = (ear & 0x1FF) - 180;
            cow.earUntil = now + (cow.earLoud ? EAR_HOLD_LOUD : EAR_HOLD);
        }
        float outL = 0, outR = 0, swing = 0;
        if (sleeping) { outL = outR = -EAR_SLEEP; }
        else if (scared || angry) { swing = -EAR_BACK; }
        else if (now < cow.earUntil) {
            float rel = cow.earSide;
            if (cow.earLoud) { outL = outR = EAR_UP * 0.6F; }
            if (Math.abs(rel) < 45) swing = EAR_SWING;
            else if (Math.abs(rel) > 135) swing = -EAR_SWING;
            else if (rel > 0) outR = EAR_UP;   // звук праворуч (кут > 0 — праворуч від морди)
            else outL = EAR_UP;
        } else if (now < cow.blinkUntil + FLICK_TICKS && (cow.getId() + now / FLICK_MIN) % 3 == 0) {
            outL = FLICK_DEG;   // спокійна — смикнула вухом
        }
        cow.earL += (outL - cow.earL) * EAR_SPEED;
        cow.earR += (outR - cow.earR) * EAR_SPEED;
        cow.earSwing += (swing - cow.earSwing) * EAR_SPEED;   // (кут вперед/назад обох вух)
        setEar(bone(m, "vuho1"), cow.earL, cow.earSwing, 1);    // ліве (+x у моделі Fij)
        setEar(bone(m, "vuho2"), cow.earR, cow.earSwing, -1);   // праве
        // ---- ніс ----
        CoreGeoBone nose = bone(m, "nis");
        if (nose != null) {
            boolean sniffing = (cow.face(HungryCow.FACE_SNIFF) || dbg == 5) && !sleeping;
            nose.setPosY(sniffing ? Mth.sin(t * SNIFF_FREQ) * SNIFF_AMP : 0);
            nose.setScaleX(sniffing ? 1 + 0.06F * Mth.sin(t * SNIFF_FREQ) : 1);
        }
    }

    private static void setEar(CoreGeoBone ear, float out, float swing, int side) {
        if (ear == null) return;
        ear.setRotZ(ear.getInitialSnapshot().getRotZ() + side * EAR_OUT_SIGN * out * Mth.DEG_TO_RAD);
        ear.setRotX(ear.getInitialSnapshot().getRotX() + EAR_SWING_SIGN * swing * Mth.DEG_TO_RAD);
    }
}
