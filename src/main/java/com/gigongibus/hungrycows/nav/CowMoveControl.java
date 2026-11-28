package com.gigongibus.hungrycows.nav;

import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.control.MoveControl;

/**
 * Рух корови (Fij, «жвавість»): тварина не телепортує намір у рух —
 * - розганяється за ~0,4 с (у біг — швидше), а не з місця на повній швидкості;
 * - повертає тулуб обмежено (корова до 40° за тік, бик 15°; ванільно 90°) і, поки ціль збоку чи позаду, іде повільніше
 *   (спершу розвертається — інакше обходить точку колом: Fij «бики крутять кола»);
 * - вагається між двома справами — іде повільніше; коротка зупинка шару простою — стоїть.
 * Бик ще біжить швидше (Fij «бігають повільно»).
 */
public class CowMoveControl extends MoveControl {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float BULL_TURN_DEG = 15F;     // бик повертається не більше ніж на 15° за тік (ванільно 90°) — важкий
    public static final float COW_TURN_DEG = 40F;      // корова й теля — до 40° за тік
    public static final double BULL_RUN_BOOST = 1.3;   // бик біжить на 30% швидше (лише біг: швидкість понад 1,0) ...
    public static final double BULL_RUN_MAX = 2.0;     // ... але не швидше 2,0 (розгін на гравця й так 2,4 — його не чіпаємо)
    // Fij «тікаючи, бики крутять кола»: повільний поворот + повний біг уперед → коло ширше за точку шляху.
    // Поки ціль збоку, тварина іде повільніше (швидкість × косинус кута), спершу розвертається.
    public static final float BULL_SLOW_FROM_DEG = 30F;    // бик: ціль більше ніж на 30° убік — сповільнюється ...
    public static final float BULL_TURN_SPEED_MIN = 0.1F;  // ... збоку (90°) чи позаду — 10% швидкості (розворот майже на місці)
    public static final float COW_SLOW_FROM_DEG = 50F;     // корова: з 50° ...
    public static final float COW_TURN_SPEED_MIN = 0.3F;   // ... не менше 30% (корова повертає швидше за бика)
    // розгін: швидкість росте до потрібної за стільки тіків (гальмує одразу — щоб не налітати на стіни й корів)
    public static final int ACCEL_TICKS = 8;           // іде — 0,4 с
    public static final int ACCEL_RUN_TICKS = 4;       // біжить (страх, напад) — 0,2 с
    public static final double RUN_FROM = 1.2;         // «біг» — множник швидкості від 1,2
    public static final int STOPPED_RESET = 3;         // стояла 3+ тіки — розгін знову з нуля
    public static final double HESITATE_SPEED = 0.75;  // вагається — 75% швидкості (лише неспішна хода, не біг)
    // ЗДАВАТИ НАЗАД (Fij, 28.11: «між двома стінами б'ється об стінку й різко повертається, замість того щоб іти задом»)
    public static final float REVERSE_FROM_DEG = 100F;  // ціль позаду (понад 100° від морди), а розвернутися тут не можна — іде задом
    public static final float REVERSE_STOP_DEG = 70F;   // ціль уже попереду (ближче 70°) — знову йде звичайно
    public static final int REVERSE_RECHECK = 10;       // чи можна вже розвернутися — перевіряти раз на 0,5 с
    public static final float REVERSE_SPEED = 0.5F;     // задом — половина швидкості
    public static final boolean TURN_GATE = false;    // не повертати, куди тіло не влізе (вимкнено: на поворотах лабіринту заважало згинатись)
    public static final float REVERSE_STEER = 0.6F;     // і трохи вбік, щоб іти серединою проходу (частка швидкості задом)

    private final HungryCow cow;
    private float smoothSpeed = 0;
    private int waitTicks = 0;
    private boolean reversing = false;
    private int reverseCheck = 0;
    private boolean strafed = false;

    public CowMoveControl(HungryCow cow) {
        super(cow);
        this.cow = cow;
    }

    @Override
    public void setWantedPosition(double x, double y, double z, double speed) {
        if (cow.bullModel() && speed > 1.0) speed = Math.min(speed * BULL_RUN_BOOST, Math.max(speed, BULL_RUN_MAX));
        super.setWantedPosition(x, y, z, speed);
    }

    @Override
    public void tick() {
        boolean moving = this.operation == Operation.MOVE_TO;
        double wx = this.wantedX, wz = this.wantedZ, mod = this.speedModifier;
        float prevYaw = cow.getYRot();
        super.tick();
        if (strafed) { cow.setXxa(0); strafed = false; }
        if (!moving) {
            if (++waitTicks >= STOPPED_RESET) smoothSpeed = 0;
            reversing = false;
            return;
        }
        if (reverse(wx, wz, prevYaw)) return;
        // Fij (28.11: «між стінами різко повертається в середину й назад»): не повертати тулуб туди, куди тіло не влізе
        // (раніше поворот на 40° щотіку й `CowBody` щотіку повертав назад — тулуб смикався)
        float ny = cow.getYRot();
        if (TURN_GATE && ny != prevYaw && com.gigongibus.hungrycows.CowBody.ENABLED && !com.gigongibus.hungrycows.CowBody.turnFits(cow, prevYaw, ny)) {
            cow.setYRot(prevYaw);
        }
        waitTicks = 0;
        float target = cow.getSpeed();   // скільки поставила ванільна логіка
        double dx = wx - cow.getX(), dz = wz - cow.getZ();
        if (dx * dx + dz * dz >= 2.5E-7) {
            // ціль збоку — повільніше (спершу розвернутись)
            float want = (float) (Mth.atan2(dz, dx) * (180F / Math.PI)) - 90F;
            float off = Math.abs(Mth.wrapDegrees(want - cow.getYRot()));
            boolean bull = cow.bullModel();
            float from = bull ? BULL_SLOW_FROM_DEG : COW_SLOW_FROM_DEG;
            if (off > from) {
                float min = bull ? BULL_TURN_SPEED_MIN : COW_TURN_SPEED_MIN;
                // бик: швидкість × косинус кута (перевірено тестом кіл); корова: косинус від «порогу» — м'якше
                float k = bull ? Mth.cos(off * ((float) Math.PI / 180F))
                        : Mth.cos((off - from) / (90F - from) * ((float) Math.PI / 2F));
                target *= off >= 90F ? min : Math.max(min, k);
            }
        }
        // вагання й коротка зупинка (шар простою) — лише неспішна хода
        if (mod < RUN_FROM) {
            if (cow.life.paused()) target = 0;
            else if (cow.brain.hesitating()) target *= HESITATE_SPEED;
        }
        // розгін (гальмування — одразу)
        float full = (float) (mod * cow.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED));
        float step = full / (mod >= RUN_FROM ? ACCEL_RUN_TICKS : ACCEL_TICKS);
        smoothSpeed = target <= smoothSpeed ? target : Math.min(target, smoothSpeed + step);
        cow.setSpeed(smoothSpeed);
    }

    /** Ціль позаду, а розвернутися тут тіло не дає (`CowBody`) — тулуб не крутить, іде задом (і трохи вбік до цілі).
     *  Розвернутися вже можна чи ціль попереду — знову звичайно. Вертає true, якщо йде задом. */
    private boolean reverse(double wx, double wz, float prevYaw) {
        double dx = wx - cow.getX(), dz = wz - cow.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist < 1e-3 || !com.gigongibus.hungrycows.CowBody.ENABLED || cow.isInWater() || cow.isPassenger()) { reversing = false; return false; }
        float want = (float) (Mth.atan2(dz, dx) * (180F / Math.PI)) - 90F;
        float off = Math.abs(Mth.wrapDegrees(want - prevYaw));
        if (off < REVERSE_STOP_DEG) { reversing = false; reverseCheck = 0; return false; }
        // почати йти задом — одразу (не чекати пів секунди: за цей час тулуб устигав смикнутися в стіну); вже йде задом —
        // чи можна розвернутися, перевіряє раз на 0,5 с
        if (off > REVERSE_FROM_DEG && (!reversing || --reverseCheck <= 0)) {
            reverseCheck = REVERSE_RECHECK;
            reversing = !com.gigongibus.hungrycows.CowBody.canTurn(cow, prevYaw, want);
        }
        if (!reversing) return false;
        cow.setYRot(prevYaw);
        cow.yBodyRot = prevYaw;
        float full = (float) (this.speedModifier * cow.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED));
        float back = full * REVERSE_SPEED;
        smoothSpeed = Math.min(back, smoothSpeed + back / ACCEL_TICKS);
        cow.setSpeed(smoothSpeed);
        // уперед — (−sin, cos); «ліво» (xxa > 0) — (cos, sin)
        double yaw = Math.toRadians(prevYaw);
        double left = (dx * Math.cos(yaw) + dz * Math.sin(yaw)) / dist;
        cow.setZza(-smoothSpeed);
        cow.setXxa((float) (Mth.clamp(left * 2, -1, 1) * smoothSpeed * REVERSE_STEER));
        strafed = true;
        return true;
    }

    /** Чи йде зараз задом (для інших частин: напр., не вважати це «застрягла») */
    public boolean isReversing() { return reversing; }

    @Override
    protected float rotlerp(float from, float to, float maxTurn) {
        return super.rotlerp(from, to, Math.min(maxTurn, cow.bullModel() ? BULL_TURN_DEG : COW_TURN_DEG));
    }
}
