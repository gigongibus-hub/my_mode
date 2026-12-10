package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * IK — НОГИ ДО ЗЕМЛІ (Fij, 28.11: «ноги стають на сходинки й схили»; для всіх корів і бика). Лише вигляд, у грі гравця.
 * Під кожним копитом шукаємо землю (форма блоків: сходинки, півблоки, стежки). Різниця «передні — задні» нахиляє тулуб уздовж
 * (корова стоїть на сходинці передніми ногами — задирається перед), середня висота трохи опускає тіло, а що лишилось — кожна нога
 * видовжується до землі або вкорочується. Ноги при нахилі тулуба лишаються прямовисними. Усе плавно, щоб не смикалось.
 * У воді, у стрибку, без тями чи мертва — нічого (тіло рівне).
 */
public final class CowIK {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double SEARCH_UP = 0.6;       // земля під копитом шукається від 0,6 бл. вище ніг …
    public static final double SEARCH_DOWN = 1.1;     // … до 1,1 бл. нижче
    public static final float MAX_PITCH = 25F;        // тулуб нахиляється не більше 25° …
    public static final double PITCH_SHARE = 0.6;     // … і лише на 60% схилу — решту беруть ноги (як справжня корова колінами)
    public static final double MAX_DROP = 0.6;        // опустити тіло не більше ніж на 0,6 бл. …
    public static final double MAX_RISE = 0.5;        // … підняти — лише нахилом довкола НИЖЧОГО кінця (той лишається на своїй висоті; Fij: «не модель угору»)
    public static final double MAX_STRETCH = 0.4;     // нога видовжується до +40% (Fij: «не так сильно») …
    public static final double MAX_SHRINK = 0.45;     // … коротшає до −45% — тепер не стискається, а згинається в коліні (HungryCowModel.bend)
    public static final double STALE_TICKS = 3;       // ноги не рахувались довше 3 тіків (лежала) — встала: одразу рівно, без переставляння
    public static final float SMOOTH = 0.2F;          // за кадр доходить на 20% до потрібного (плавно)
    // ПЕРЕБИРАННЯ КОПИТ (Fij, 28.11: «додай механіку перебирання копит, як це робила б корова»). Стоїть — ноги не тягнуться
    // самі до нової землі, а переставляються по одній: підняла копито, поставила вже як треба.
    public static final double REACH = 0.55;           // копито дістає землю не нижче 0,55 бл. (півблок, сходинка); нижче (цілий блок) —
                                                       // нога не тягнеться в повітря, а стоїть як на краю й «мацає» уступ
    public static final double STEP_FROM = 0.08;       // земля під копитом змінилась більше ніж на 8% довжини ноги — переставити його
    public static final float STEP_TICKS = 7F;         // крок — 0,35 с (підняти й поставити)
    public static final float LIFT_UP = 0.25F;         // наскільки піднімає копито в кроці (частка довжини ноги; згином коліна) …
    public static final float LIFT_SWING = 0.35F;      // … і трохи виносить уперед (радіани)
    public static final int IDLE_MIN = 20 * 4, IDLE_MAX = 20 * 10;   // стоїть спокійно — раз на 4–10 с переступає однією ногою
    public static final int EDGE_MIN = 20, EDGE_MAX = 50;            // нога над уступом — «мацає» його частіше: раз на 1–2,5 с
    public static final float IDLE_LIFT = 0.6F;        // переступ на місці — нижчий (60% кроку)
    // Fij (29.11: «нога може різко вигнутись назад»): згин коліна вмикався/вимикався за один кадр — тепер плавно, ~0,2 с
    public static final float BEND_SPEED = 0.25F;      // частка згину за тік (0 → 1 за 4 тіки)
    public static final double DOWN_FROM = 0.05;       // крок униз — нова земля нижча хоч на 0,05 бл. (лише тоді згин коліна)
    // ПАДІННЯ З КРАЮ (Fij, 28.11, `CowEdge`): у польоті тулуб хилиться в бік руху, на землі — плавно назад
    public static final float FALL_TILT = 160F;        // градусів на 1 бл./тік руху вбік …
    public static final float FALL_MAX = 35F;          // … але не більше 35°
    public static final float FALL_SMOOTH = 0.12F;     // плавно (12% за кадр)
    // НА КОЛІНА (Fij, 28.11): вода/їжа низько — передні ноги згинаються в зап'ястях, перед тулуба опускається на нижню
    // половину ноги; звичайна трава — лише трохи нахиляє перед (передні коліна злегка згинаються)
    public static final float KNEEL_DROP = 0.5F;       // на колінах перед нижче на половину довжини ноги
    public static final float BOW_DROP = 0.07F;        // нахилилась — перед нижче на 7% ноги
    public static final float KNEEL_SPEED = 0.06F;     // опускається на коліна поволі (~0,8 с), так само встає
    static final boolean KNEEL_DEBUG = System.getenv("HC_KNEEL_DEBUG") != null;   // налагодження: усі корови по черзі стоять / нахиляються / на колінах
    public static final float WALKING = 0.12F;         // іде (швидкість ніг більша) — без перебирання, ноги як раніше, плавно

    private CowIK() {}

    /** Стан IK однієї корови (лише в грі гравця) */
    public static final class State {
        public float pitch;             // нахил тулуба, градуси (+ — перед вище)
        public float drop;              // на скільки опустити тіло, бл. (− — нижче)
        public final float[] stretch = new float[4];   // видовження ніг, частка довжини: 0 правий перед, 1 лівий перед, 2 правий зад, 3 лівий зад
        public final float[] lift = new float[4];
        final float[] planted = new float[4];
        final boolean[] down = new boolean[4];          // крок униз
        public final float[] bendW = new float[4];     // наскільки зараз зігнуте коліно (0…1, плавно)
        public float kneel, bow;        // 0…1: на колінах / трохи нахилилась (плавно)
        public float fallPitch, fallRoll;               // нахил у польоті (падає з краю), градуси          // де копито стоїть зараз (висота землі відносно ніг, бл.)      // піднято копито (0 — стоїть, 1 — найвище в кроці)
        final float[] from = new float[4], to = new float[4], amp = new float[4];
        final float[] step = { -1, -1, -1, -1 };        // хід кроку 0…1; −1 — нога стоїть
        double lastT = -1;
        double nextIdle = -1;
        long frame = -1;

        boolean stepping() {
            for (float v : step) if (v >= 0) return true;
            return false;
        }

        /** Нога зараз ступає ВНИЗ (на нижчу землю) — лише тоді згинається коліно (Fij, 28.11) */
        public boolean bending(int i) {
            return step[i] >= 0 && down[i];
        }

        void start(int i, float target, float a) {
            down[i] = target < planted[i] - DOWN_FROM;
            from[i] = planted[i];
            to[i] = target;
            amp[i] = a;
            step[i] = 0;
        }
    }

    /**
     * Порахувати: копита на відстані front (уперед) / hind (назад) і side (убік) від середини, у блоках; leg — довжина ноги в блоках.
     * Fij (28.11: «замість того щоб опускати копито вниз, модель піднімається»): тулуб тепер іде за ПОСТАВЛЕНИМИ копитами, а не
     * одразу за новою землею, і вище звичайного не піднімається — копито спершу переступає вниз/угору, а вже потім тіло підлаштовується.
     */
    public static State update(HungryCow cow, float partial, double front, double hind, double side, double leg) {
        State s = cow.ik;
        long now = cow.level().getGameTime() * 1000 + (long) (partial * 999);
        if (s.frame == now) return s;
        s.frame = now;
        boolean off = cow.isInWater() || cow.isUnconsciousVisual() || cow.deathTime > 0 || cow.isPassenger();
        double[] dy = new double[4];                          // де земля під кожним копитом (відносно ніг), бл.
        boolean[] edge = new boolean[4];
        if (!off) {
            Vec3 p = cow.getPosition(partial);
            double yaw = Math.toRadians(Mth.rotLerp(partial, cow.yBodyRotO, cow.yBodyRot));
            double fx = -Math.sin(yaw), fz = Math.cos(yaw);   // уперед
            double rx = -fz, rz = fx;                          // праворуч
            for (int i = 0; i < 4; i++) {
                double along = i < 2 ? front : -hind;
                double across = (i % 2 == 0 ? 1 : -1) * side;
                double x = p.x + fx * along + rx * across, z = p.z + fz * along + rz * across;
                dy[i] = ground(cow.level(), x, p.y, z) - p.y;
            }
            boolean any = false;                              // жодне копито не над землею (летить, стрибає) — рівно
            for (double d : dy) any |= d > -SEARCH_DOWN + 0.01;
            if (!any) dy = new double[4];
            for (int i = 0; i < 4; i++) {                     // уступ глибший за досяжне — копито «на краю», не тягнеться вниз
                edge[i] = dy[i] < -REACH;
                if (edge[i]) dy[i] = 0;
            }
        }
        double t = cow.level().getGameTime() + partial;
        float dt = s.lastT < 0 ? 0 : (float) Mth.clamp(t - s.lastT, 0, 5);
        // Fij (09.12: «теля встає зі зламаною анімацією»): поки лежало (сон, схованка, падіння), ноги не рахувались, а встало —
        // ноги переставлялись по одній зі старих місць, тіло плавно підіймалось (~0,2 с «збирається»). Тепер одразу стоїть рівно
        boolean snap = s.lastT < 0 || t - s.lastT > STALE_TICKS;
        s.lastT = t;
        if (snap) {
            for (int i = 0; i < 4; i++) { s.planted[i] = (float) dy[i]; s.step[i] = -1; s.lift[i] = 0; s.bendW[i] = 0; }
            s.kneel = 0; s.bow = 0; s.fallPitch = 0; s.fallRoll = 0;
            s.nextIdle = -1;
        }
        boolean walking = off || cow.walkAnimation.speed(partial) > WALKING;
        float kk = !walking && cow.kneelingVisual() ? 1 : 0, bb = !walking && cow.bowingVisual() ? 1 : 0;
        if (KNEEL_DEBUG) { int ph = (int) (t / 60) % 3; kk = ph == 2 ? 1 : 0; bb = ph == 1 ? 1 : 0; }   // по 3 с: стоїть, нахил, коліна
        s.kneel += Mth.clamp(kk - s.kneel, -KNEEL_SPEED * Math.max(dt, 0.3F), KNEEL_SPEED * Math.max(dt, 0.3F));
        s.bow += Mth.clamp(bb - s.bow, -KNEEL_SPEED * Math.max(dt, 0.3F), KNEEL_SPEED * Math.max(dt, 0.3F));
        for (int i = 0; i < 4; i++)
            s.bendW[i] += Mth.clamp((s.bending(i) ? 1 : 0) - s.bendW[i], -BEND_SPEED * dt, BEND_SPEED * dt);
        if (walking) {                                        // іде — копита одразу за землею (крок і так іде анімацією ходи)
            for (int i = 0; i < 4; i++) {
                s.planted[i] += ((float) dy[i] - s.planted[i]) * SMOOTH;
                s.lift[i] += (0 - s.lift[i]) * 0.3F;
                s.step[i] = -1;
            }
            s.nextIdle = t + nextIdle(cow, edge);
        } else {                                              // стоїть — перебирає копита: одна нога за раз
            for (int i = 0; i < 4; i++) {
                if (s.step[i] < 0) continue;
                s.step[i] = Math.min(1, s.step[i] + dt / STEP_TICKS);
                float k = s.step[i] * s.step[i] * (3 - 2 * s.step[i]);
                s.planted[i] = s.from[i] + (s.to[i] - s.from[i]) * k;
                s.lift[i] = (float) Math.sin(Math.PI * s.step[i]) * s.amp[i];
                if (s.step[i] >= 1) { s.step[i] = -1; s.lift[i] = 0; s.planted[i] = s.to[i]; }
            }
            if (!s.stepping()) {
                int worst = -1;                               // копито, що найдалі від землі, — першим
                float most = (float) (STEP_FROM * leg);
                for (int i = 0; i < 4; i++) {
                    float d = Math.abs((float) dy[i] - s.planted[i]);
                    if (d > most) { most = d; worst = i; }
                }
                if (worst >= 0) s.start(worst, (float) dy[worst], 1);
                else if (s.nextIdle < 0) s.nextIdle = t + nextIdle(cow, edge);
                else if (t >= s.nextIdle) {                   // просто переступає на місці (або «мацає» уступ)
                    int n = 0;
                    for (boolean e : edge) if (e) n++;
                    int foot;
                    if (n > 0) {
                        int pick = cow.getRandom().nextInt(n);
                        foot = 0;
                        for (int i = 0; i < 4; i++) if (edge[i] && pick-- == 0) foot = i;
                    } else foot = cow.getRandom().nextInt(4);
                    s.start(foot, (float) dy[foot], IDLE_LIFT);
                    s.nextIdle = t + nextIdle(cow, edge);
                }
            }
        }
        // падає (не на землі, летить донизу) — хилиться в бік руху: уперед/назад — нахил, убік — крен
        float tfp = 0, tfr = 0;
        net.minecraft.world.phys.Vec3 v = cow.getDeltaMovement();
        if (!off && !cow.onGround() && v.y < -0.08) {
            double yaw = Math.toRadians(cow.yBodyRot);
            double fwd = v.x * -Math.sin(yaw) + v.z * Math.cos(yaw), right = v.x * -Math.cos(yaw) + v.z * -Math.sin(yaw);
            tfp = Mth.clamp((float) (-fwd * FALL_TILT), -FALL_MAX, FALL_MAX);    // уперед — передом донизу
            tfr = Mth.clamp((float) (right * FALL_TILT), -FALL_MAX, FALL_MAX);
        }
        s.fallPitch += (tfp - s.fallPitch) * FALL_SMOOTH;
        s.fallRoll += (tfr - s.fallRoll) * FALL_SMOOTH;
        // тулуб — за тим, де копита СТОЯТЬ зараз (не вище звичайного)
        double f = (s.planted[0] + s.planted[1]) / 2, h = (s.planted[2] + s.planted[3]) / 2;
        double len = front + hind;
        double tPitch = Mth.clamp(Math.toDegrees(Math.atan2((f - h) * PITCH_SHARE, len)), -MAX_PITCH, MAX_PITCH);
        // тіло опускається лише настільки, щоб ноги на ВИЩІЙ землі стояли рівно (не згинались), а на нижчій — тяглися до неї
        double half = len / 2 * Math.sin(Math.toRadians(tPitch));
        double tDrop = Mth.clamp(Math.max(f - half, h + half), -MAX_DROP, MAX_RISE);
        // на коліна / нахилилась: перед нижче на D, зад на місці (довкола задніх копит)
        double dKneel = (s.kneel * KNEEL_DROP + s.bow * BOW_DROP) * leg;
        if (dKneel > 1e-4) {
            tPitch -= Math.toDegrees(Math.atan2(dKneel, len));
            tDrop -= dKneel / 2;
        }
        float sm = snap ? 1 : SMOOTH;
        s.pitch += ((float) tPitch - s.pitch) * sm;
        s.drop += ((float) tDrop - s.drop) * sm;
        double sin = Math.sin(Math.toRadians(s.pitch));
        for (int i = 0; i < 4; i++) {
            // де опинилось копито після нахилу й опускання тіла (середина — посередині між ногами) → нога рівно до свого місця
            double foot = s.drop + (i < 2 ? 1 : -1) * (len / 2) * sin;
            s.stretch[i] = (float) Mth.clamp((foot - s.planted[i]) / leg, -MAX_SHRINK, MAX_STRETCH);
        }
        return s;
    }

    /** Через скільки тіків наступний переступ на місці */
    static int nextIdle(HungryCow cow, boolean[] edge) {
        boolean e = edge[0] || edge[1] || edge[2] || edge[3];
        int lo = e ? EDGE_MIN : IDLE_MIN, hi = e ? EDGE_MAX : IDLE_MAX;
        return lo + cow.getRandom().nextInt(hi - lo + 1);
    }

    /** Верх землі під точкою (x, z) біля висоти y (за формою зіткнення блоків); не знайшли — y (як є) */
    static double ground(Level level, double x, double y, double z) {
        int bx = Mth.floor(x), bz = Mth.floor(z);
        int top = Mth.floor(y + SEARCH_UP), bottom = Mth.floor(y - SEARCH_DOWN);
        BlockPos.MutableBlockPos bp = new BlockPos.MutableBlockPos();
        for (int by = top; by >= bottom; by--) {
            bp.set(bx, by, bz);
            VoxelShape shape = level.getBlockState(bp).getCollisionShape(level, bp);
            if (shape.isEmpty()) continue;
            double best = Double.NEGATIVE_INFINITY;
            for (AABB b : shape.toAabbs()) {
                double lx = x - bx, lz = z - bz;
                if (lx >= b.minX && lx <= b.maxX && lz >= b.minZ && lz <= b.maxZ) best = Math.max(best, by + b.maxY);
            }
            if (best == Double.NEGATIVE_INFINITY) continue;
            if (best > y + SEARCH_UP) continue;          // над головою копита (стеля) — шукати нижче
            return best;
        }
        return y - SEARCH_DOWN;
    }
}
