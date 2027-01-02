package com.gigongibus.hungrycows.anim;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * ПОЗА ШЛІФУВАННЯ (Fij, 26.12: «коли блока немає, повинен сісти чи присісти та облокотити палку так, щоб вона була воткнута в землю, а
 * другу частину гравець бере»). Де держак, ліва рука, пемза й нахил тулуба — рахується тут один раз, і збоку, і від першої особи
 * видно те саме. Простір моделі гравця (як у `PlayerRig`): пікселі, y — донизу (0 — шия), −z — уперед, −x — праворуч гравця.
 */
public final class SandPose {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float PX = 0.9375F / 16F;        // піксель моделі гравця у блоках
    public static final float LENGTH = 13 / 16F / PX;    // держак (13 пікс. світу) у пікселях моделі
    public static final double LOW = 0.3;                // держак лежить нижче цього над ступнями (бл.) — сідає, вище — шліфує стоячи
    public static final float SIT_DROP = 10;             // на колінах: пояс нижче на стільки (ноги лежать позаду)
    public static final float LEG = 12, HALF_LEG = 2;    // нога: довжина й пів товщини
    public static final double SIT_SECONDS = 0.6;        // сідає
    public static final float GROUND = 24 - SIT_DROP;    // земля, коли сидить
    public static final float IN_GROUND = 1;             // кінець держака в землі на стільки
    static final float TILT_LOW = 72, TILT_HIGH = 20;    // нахил держака: воткнутий у землю … лежить на блоці на рівні грудей
    static final float Y_HIGH = 7;                       // «на рівні грудей» — опора вища за це
    static final float HOLD_Z_LOW = -10.5F, HOLD_Z_HIGH = -10.5F, HOLD_X = 2F, FAR_X = 0.5F;   // де ліва рука; і дальній кінець
    static final float HOLD_END = 1.5F;                  // ліва рука — за стільки від кінця держака
    static final float RUB_NEAR = 3, RUB_FAR = 6.5F;        // пемза ходить на такій відстані від лівої руки
    static final float LEAN = 12, LEAN_RUB_LOW = 9, LEAN_RUB_HIGH = 12;         // тулуб уперед (градуси) і ще стільки, коли веде пемзу донизу (низько / над блоком)
    static final float FIST_OFF = 2.2F, FIST_SIDE = 1.2F;   // кулак над пемзою й трохи праворуч

    /** far — дальній кінець (унизу), top — ближній, hold — ліва рука, rub — де пемза на держаку, fist — права рука */
    public final Vector3f far, top, hold, rub, fist;
    /** уздовж держака (вгору, до гравця) і бік держака, який треться (до очей) */
    public final Vector3f dir, face;
    public final float lean;

    /** ys — висота опори (простір моделі), soil — воткнути, at — де пемза: 1 — біля лівої руки, 0 — далі */
    public SandPose(float ys, boolean soil, float at) {
        ys = Math.min(18, Math.max(3, ys));
        float k = Math.min(1, Math.max(0, (ys - Y_HIGH) / (GROUND - Y_HIGH)));
        float tilt = (float) Math.toRadians(TILT_HIGH + (TILT_LOW - TILT_HIGH) * k), l = LENGTH - HOLD_END;
        float zh = HOLD_Z_HIGH + (HOLD_Z_LOW - HOLD_Z_HIGH) * k, dx = HOLD_X - FAR_X;
        float flat = (float) Math.sqrt(l * l * Math.cos(tilt) * Math.cos(tilt) - dx * dx);
        float low = ys + (soil ? IN_GROUND : -0.5F);
        hold = new Vector3f(HOLD_X, low - l * (float) Math.sin(tilt), zh);
        far = new Vector3f(FAR_X, low, zh - flat);
        dir = new Vector3f(hold).sub(far).normalize();
        top = new Vector3f(dir).mul(HOLD_END).add(hold);
        Vector3f eye = new Vector3f(0, -4, 0).sub(hold);
        face = eye.sub(new Vector3f(dir).mul(eye.dot(dir))).normalize();
        rub = new Vector3f(dir).mul(-(RUB_FAR + (RUB_NEAR - RUB_FAR) * at)).add(hold);
        fist = new Vector3f(face).mul(FIST_OFF).add(rub).add(-FIST_SIDE, 0, 0);
        lean = LEAN + (LEAN_RUB_HIGH + (LEAN_RUB_LOW - LEAN_RUB_HIGH) * k) * (1 - at);
    }

    /** Наскільки нижче пояс, коли ноги відведені назад на такий кут (рад) — щоб ступні не йшли під землю */
    public static float drop(float leg) {
        double a = Math.min(Math.PI / 2, Math.max(0, leg));
        return (float) (LEG - LEG * Math.cos(a) - HALF_LEG * Math.sin(a) * (a / (Math.PI / 2)));
    }

    /** Шия, коли тулуб нахилений у поясі */
    public Vector3f neck() {
        double a = Math.toRadians(lean);
        return new Vector3f(0, 12 - 12 * (float) Math.cos(a), -12 * (float) Math.sin(a));
    }

    public Vector3f shoulder(boolean right) {
        return new Quaternionf().rotationX((float) Math.toRadians(lean)).transform(new Vector3f(right ? -5 : 5, 2, 0)).add(neck());
    }

    /** На скільки видовжити руку, щоб кулак дістав (рука в моделі не згинається): 1 — як є */
    public float stretch(boolean right) {
        float d = shoulder(right).distance(right ? fist : hold);
        return (float) Math.sqrt(Math.max(1, d * d - 1)) / PlayerRig.HAND_DOWN;
    }

    /** Поворот руки: кулак — на своєму місці */
    public Quaternionf arm(boolean right) {
        Vector3f to = new Vector3f(right ? fist : hold).sub(shoulder(right)).normalize();
        return new Quaternionf().rotationTo(new Vector3f(right ? -1 : 1, PlayerRig.HAND_DOWN * stretch(right), 0).normalize(), to);
    }
}
