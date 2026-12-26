package com.gigongibus.hungrycows.ragdoll;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * КОРОВА ПАДАЄ, ЯК СПРАВЖНЄ ТІЛО (Fij, 29.11: «частини окремо», «встає сама»; падає від дерева, вибуху, удару бика, без тями,
 * смерті, падіння з висоти, льоду). Тіло — точки (верле, як «People Playground»), з'єднані «кістками» (відстані):
 *  - тулуб — 8 кутів коробки + 4 кульшові суглоби + основа шиї, усі між собою жорстко (тулуб не гнеться);
 *  - кожна нога — коліно й копито (стегно 7 пікс., гомілка 10 пікс.), коліно гнеться лише в один бік (передні — копитом назад,
 *    задні — уперед), не більше 150°; нога не задирається вище тулуба;
 *  - голова з шиєю — одна точка (ніс) на «кулястому суглобі» біля основи шиї, кивнути/повернути в межах.
 * Точки б'ються об блоки (форма зіткнення), на землі — тертя. Лише сервер; гравцю йде готова поза (`pose()`), малює `client/RagdollView`.
 * Числа в пікселях моделі (1/16 бл.) × масштаб моделі. Система координат тулуба: x — праворуч, y — угору, z — уперед.
 */
public final class CowRagdoll {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double GRAVITY = 0.08;          // бл./тік² — як у ванільних істот
    public static final int SUBSTEPS = 4;               // під-кроки за тік
    public static final int ITERATIONS = 8;             // скільки разів за під-крок «підтягувати» кістки
    public static final double AIR_DRAG = 0.985;        // гасіння руху в повітрі (за тік)
    public static final double GROUND_FRICTION = 0.85;  // на землі за тік лишається 15% руху вбік (тертя; з 45% корова їхала 4 бл., як по льоду)
    public static final double WATER_DRAG = 0.8;        // у воді
    // Fij (29.11: «тіло надто дивно згинається — хай буде цілісним і зв'язаним»): межі вужчі, ніж були (150° / 110° / 50° / 80°)
    public static final double KNEE_MAX_DEG = 100;      // коліно згинається не більше 100°
    public static final double HIP_PITCH_MAX_DEG = 60;  // нога вперед/назад від прямовисного — до 60°
    public static final double HIP_ROLL_MAX_DEG = 25;   // нога назовні — до 25° (усередину — 5°)
    public static final double HIP_ROLL_IN_DEG = 5;
    public static final double HEAD_UP_DEG = 25, HEAD_DOWN_DEG = 45, HEAD_SIDE_DEG = 35;   // межі голови (від звичайного)
    // ТОНУС: ноги й голова за кожен прохід тягнуться до звичайної пози на цю частку (жива — пружніша, мертва / без тями — м'якше)
    public static final double TONE_ALIVE = 0.035, TONE_LIMP = 0.01;
    // Fij (29.11: «падають заплановано й різко»): перші тіки ноги ще тримають (корова хитається, спотикається), потім підкошуються
    public static final double STAGGER_TONE = 0.12;
    public static final double SETTLE_SPEED = 0.02;     // усі точки повільніші за це (бл./тік) …
    public static final double REST_SPEED = 0.06;       // майже лежить (повільніше за це) — рух гаситься сильніше …
    public static final double REST_DRAG = 0.6;         // … лишається 60% за тік (без цього тіло дрібно тремтіло)
    public static final double GROUND_SPIN_KEEP = 0.5;   // лежить на землі — за тік лишається 50% обертання тулуба (тертя об землю)
    public static final double JOINT_FRICTION = 0.8;    // за під-крок лишається 80% швидкості ноги відносно тулуба (~40% за тік)
    public static final int CALM_SETTLE_TICKS = 30;     // повільніше REST_SPEED 1,5 с — вляглося
    public static final double BACK_NARROW = 0.8;       // спина вужча за живіт (80%): на спині не лежить — скочується на бік
    public static final int SETTLE_TICKS = 15;          // … 0,75 с — тіло вляглося
    public static final int MAX_TICKS = 200;            // не довше 10 с (далі вважається, що вляглося)
    public static final double KNEE_WRONG_DEG = 8;      // коліно «не в той бік» до 8° ще можна (без цього нога смикалась)

    // точки
    final List<Vec3> pos = new ArrayList<>(), prev = new ArrayList<>();
    final List<Double> invMass = new ArrayList<>(), radius = new ArrayList<>();
    // кістки: a, b, довжина (жорсткі)
    private final List<int[]> bones = new ArrayList<>();
    private final List<Double> boneLen = new ArrayList<>();
    // «не ближче ніж» (коліно не згинається понад межу)
    private final List<int[]> minLinks = new ArrayList<>();
    private final List<Double> minLen = new ArrayList<>();

    // номери точок
    static final int CORNERS = 0;                  // 0..7 — кути тулуба
    static final int HIP = 8;                      // 8..11 — кульшові/плечові суглоби (0 правий перед, 1 лівий перед, 2 правий зад, 3 лівий зад)
    static final int NECK = 12;                    // основа шиї
    static final int KNEE = 13;                    // 13..16
    static final int HOOF = 17;                    // 17..20
    static final int NOSE = 21;                    // голова (ніс)
    static final int COUNT = 22;

    // поза стоячи (у системі тулуба, бл.)
    final Vec3[] rest = new Vec3[COUNT];
    final Vec3 restCenter;
    final double upper, lower;                       // довжина стегна й гомілки, бл.
    final Vec3 headRestDir;                          // звичайний напрям голови (від основи шиї до носа)
    final boolean bull;

    public int ticks = 0, still = 0, calm = 0;
    private List<Vec3> lastMoved;
    public boolean settled = false;
    public boolean inWater = false;
    private final boolean[] touching = new boolean[COUNT];   // точка торкалась землі/блока в минулому під-кроці
    public double tone = TONE_ALIVE;
    public int stagger = 0;                        // скільки тіків на початку ноги ще тримають (хитається)               // тонус м'язів (`HungryCow` ставить TONE_LIMP для мертвої / непритомної)
    private final org.joml.Quaterniond torsoQ = new org.joml.Quaterniond();   // поворот тулуба (для жорсткості, з минулого кроку)

    /** Розміри моделі в пікселях (Fij, `geo/cow.geo.json` і `geo/bull.geo.json`) */
    private static final class Dims {
        double halfW, bottom, top, back, front, hipX, hipFrontZ, hipBackZ, hipY, kneeY, neckY, neckZ, noseDy, noseDz;
    }

    private static Dims dims(boolean bull, boolean calf) {
        Dims d = new Dims();
        if (calf) {   // теля Fij (02.12, `geo/calf.geo.json`): тулуб 8 × 20, ноги 17 (коліно на 9), голова на стику з шиєю (z 11, y 23)
            d.halfW = 4; d.bottom = 16.5; d.top = 24; d.back = -10; d.front = 10;
            d.hipX = 2.5; d.hipFrontZ = 8.5; d.hipBackZ = -8.5; d.hipY = 17; d.kneeY = 9;
            d.neckY = 23; d.neckZ = 11; d.noseDy = -1; d.noseDz = 5.5;
        } else if (bull) {
            d.halfW = 9.5; d.bottom = 17.5; d.top = 32.5; d.back = -17.5; d.front = 17.5;
            d.hipX = 8; d.hipFrontZ = 15.5; d.hipBackZ = -15; d.hipY = 16.5; d.kneeY = 9.5;
            d.neckY = 28; d.neckZ = 21; d.noseDy = -2; d.noseDz = 7.5;
        } else {
            d.halfW = 8.5; d.bottom = 17; d.top = 31; d.back = -16.5; d.front = 17.5;
            d.hipX = 6.5; d.hipFrontZ = 15.5; d.hipBackZ = -14; d.hipY = 16.5; d.kneeY = 10;
            d.neckY = 26.5; d.neckZ = 21; d.noseDy = -4.5; d.noseDz = 6.5;
        }
        return d;
    }

    /**
     * Нове тіло з пози стоячи. feet — точка між копитами на землі, yaw — поворот корови (як `getYRot`), scale — масштаб моделі
     * (корова 0,85 × ген розміру, бик 0,95 × …, теля × ½), vel — швидкість (бл./тік) усього тіла, topVel — додатково верху тулуба
     * (щоб перекинулось), hoofVel — додатково копитам (ковзнули на льоду).
     */
    public CowRagdoll(boolean bull, double scale, Vec3 feet, float yaw, Vec3 vel, Vec3 topVel, Vec3 hoofVel, Random rnd) {
        this(bull, false, scale, feet, yaw, vel, topVel, hoofVel, rnd);
    }

    /** calf — модель теляти Fij (свої розміри; scale — масштаб моделі теляти) */
    public CowRagdoll(boolean bull, boolean calf, double scale, Vec3 feet, float yaw, Vec3 vel, Vec3 topVel, Vec3 hoofVel, Random rnd) {
        this.bull = bull;
        Dims d = dims(bull, calf);
        double k = scale / 16.0;
        // кути тулуба
        int n = 0;
        for (int iy = 0; iy < 2; iy++) for (int iz = 0; iz < 2; iz++) for (int ix = 0; ix < 2; ix++)
            rest[n++] = new Vec3((ix == 0 ? d.halfW : -d.halfW) * (iy == 0 ? 1 : BACK_NARROW) * k, (iy == 0 ? d.bottom : d.top) * k, (iz == 0 ? d.front : d.back) * k);
        for (int i = 0; i < 4; i++) {
            double x = (i % 2 == 0 ? d.hipX : -d.hipX) * k, z = (i < 2 ? d.hipFrontZ : d.hipBackZ) * k;
            rest[HIP + i] = new Vec3(x, d.hipY * k, z);
            rest[KNEE + i] = new Vec3(x, d.kneeY * k, z);
            rest[HOOF + i] = new Vec3(x, 0, z);
        }
        rest[NECK] = new Vec3(0, d.neckY * k, d.neckZ * k);
        rest[NOSE] = new Vec3(0, (d.neckY + d.noseDy) * k, (d.neckZ + d.noseDz) * k);
        upper = (d.hipY - d.kneeY) * k;
        lower = d.kneeY * k;
        headRestDir = rest[NOSE].subtract(rest[NECK]).normalize();
        Vec3 c = Vec3.ZERO;
        for (int i = 0; i < 8; i++) c = c.add(rest[i]);
        restCenter = c.scale(1 / 8.0);

        // у світ
        double yr = Math.toRadians(yaw);
        Vec3 F = new Vec3(-Math.sin(yr), 0, Math.cos(yr)), U = new Vec3(0, 1, 0), R = new Vec3(-F.z, 0, F.x);
        torsoQ.setFromNormalized(new org.joml.Matrix3d(R.x, R.y, R.z, U.x, U.y, U.z, F.x, F.y, F.z));
        for (int i = 0; i < COUNT; i++) {
            Vec3 r = rest[i];
            Vec3 w = feet.add(R.scale(r.x)).add(U.scale(r.y)).add(F.scale(r.z));
            Vec3 v = vel;
            if (i < 8 && r.y > (d.bottom + d.top) / 2 * k) v = v.add(topVel);
            if (i == NECK || i == NOSE) v = v.add(topVel);
            if (i >= HOOF && i < HOOF + 4) v = v.add(hoofVel);
            if (i >= KNEE && i < KNEE + 4) v = v.add(hoofVel.scale(0.5));
            // коліна трохи зігнуті в «свій» бік — щоб ноги ламалися, а не стояли стовпчиками
            if (i >= KNEE && i < KNEE + 4) w = w.add(F.scale((i - KNEE < 2 ? 1 : -1) * 0.04 * scale));
            pos.add(w);
            prev.add(w.subtract(v.scale(1.0 / SUBSTEPS)));
            boolean torso = i < NECK + 1;
            invMass.add(torso ? 0.25 : i == NOSE ? 1.0 : 1.5);
            radius.add(i < 8 ? 0.12 * scale : i == NOSE ? 0.22 * scale : i >= KNEE ? 0.08 * scale : 0);
        }
        // кістки тулуба: усі жорсткі (кути, суглоби, основа шиї — між собою)
        for (int a = 0; a <= NECK; a++) for (int b = a + 1; b <= NECK; b++) {
            if (a >= 8 && b >= 8) continue;   // суглоби між собою не треба (вони вже прив'язані до кутів)
            bone(a, b);
        }
        for (int i = 0; i < 4; i++) {
            bone(HIP + i, KNEE + i);
            bone(KNEE + i, HOOF + i);
            double minD = Math.sqrt(upper * upper + lower * lower - 2 * upper * lower * Math.cos(Math.toRadians(180 - KNEE_MAX_DEG)));
            minLinks.add(new int[] { HIP + i, HOOF + i });
            minLen.add(minD);
        }
        bone(NECK, NOSE);
    }

    private void bone(int a, int b) {
        bones.add(new int[] { a, b });
        boneLen.add(pos.get(a).distanceTo(pos.get(b)));
    }

    /**
     * НАЛАГОДЖЕННЯ: відома поза, щоб у грі перевірити, чи кожна кістка гнеться туди, куди треба: тулуб стоїть рівно, права передня
     * нога — уперед 45°, ліва передня — коліно зігнуте на 60° (копито назад), права задня — назовні 25°, ліва задня — пряма,
     * голова — праворуч 30° і вниз 30°.
     */
    public void debugPose() {
        Frame f = frame();
        for (int i = 0; i < 4; i++) {
            Vec3 hip = pos.get(HIP + i);
            double pitch = 0, roll = 0, knee = 0;
            if (i == 0) pitch = Math.toRadians(45);
            if (i == 1) knee = Math.toRadians(-60);
            if (i == 2) roll = Math.toRadians(25);
            Vec3 u = new Vec3(Math.sin(roll), -Math.cos(roll) * Math.cos(pitch), Math.cos(roll) * Math.sin(pitch)).scale(upper);
            Vec3 l = new Vec3(Math.sin(roll), -Math.cos(roll) * Math.cos(pitch + knee), Math.cos(roll) * Math.sin(pitch + knee)).scale(lower);
            pos.set(KNEE + i, hip.add(f.world(u)));
            pos.set(HOOF + i, pos.get(KNEE + i).add(f.world(l)));
        }
        double yaw = Math.toRadians(30), down = Math.toRadians(-30) + Math.atan2(headRestDir.y, headRestDir.z);
        double len = pos.get(NOSE).distanceTo(pos.get(NECK));
        pos.set(NOSE, pos.get(NECK).add(f.world(new Vec3(Math.sin(yaw) * Math.cos(down), Math.sin(down), Math.cos(yaw) * Math.cos(down)).scale(len))));
        for (int i = 0; i < COUNT; i++) prev.set(i, pos.get(i));
        settled = true;
    }

    /**
     * Підкошуються ноги: front — передні (корова падає на коліна: перед униз, коліна вперед), інакше задні (сідає задом:
     * зад униз, скакальні суглоби назад). amount — швидкість, бл./тік.
     */
    public void buckle(boolean front, double amount) {
        Frame f = frame();
        Vec3 down = new Vec3(0, -amount, 0), fwd = f.F().scale(amount * (front ? 1 : -1));
        for (int i = 0; i < COUNT; i++) {
            boolean isFront;
            if (i < 8) isFront = rest[i].z > restCenter.z;
            else if (i == NECK || i == NOSE) isFront = true;
            else {
                int leg = i >= HOOF ? i - HOOF : i >= KNEE ? i - KNEE : i - HIP;   // 0, 1 — передні; 2, 3 — задні
                isFront = leg < 2;
            }
            if (isFront != front) continue;
            Vec3 v = (i >= KNEE && i < KNEE + 4) ? fwd.add(down) : down;
            prev.set(i, prev.get(i).subtract(v.scale(1.0 / SUBSTEPS)));
        }
    }

    /** Ще один поштовх тілу, що вже лежить: vel — усім точкам, top — верху тулуба й голові */
    public void kick(Vec3 vel, Vec3 top) {
        double mid = restCenter.y;
        for (int i = 0; i < COUNT; i++) {
            Vec3 v = vel;
            if (i < 8 && rest[i].y > mid || i == NECK || i == NOSE) v = v.add(top);
            prev.set(i, prev.get(i).subtract(v.scale(1.0 / SUBSTEPS)));
        }
    }

    // ------------------------------------------------------------------ крок

    /** Один тік фізики. Повертає true, коли тіло вляглося */
    public boolean tick(Level level) {
        ticks++;
        List<Vec3> before = new ArrayList<>(pos);
        for (int s = 0; s < SUBSTEPS; s++) substep(level);
        double maxSpeed = 0;   // справжній зсув за тік (не pos − prev: там і поправки обмежень)
        for (int i = 0; i < COUNT; i++) maxSpeed = Math.max(maxSpeed, pos.get(i).distanceTo(before.get(i)));
        lastMoved = before;
        groundSpinDamp();
        if (maxSpeed < REST_SPEED && ticks > 10) {   // майже лежить — гасимо дрібне тремтіння
            for (int i = 0; i < COUNT; i++) prev.set(i, pos.get(i).add(prev.get(i).subtract(pos.get(i)).scale(REST_DRAG)));
        }
        still = maxSpeed < SETTLE_SPEED ? still + 1 : 0;
        calm = maxSpeed < REST_SPEED ? calm + 1 : 0;
        if (calm >= CALM_SETTLE_TICKS) settled = true;   // ледь ворушиться 1,5 с — теж вляглося
        if (still >= SETTLE_TICKS || ticks >= MAX_TICKS) settled = true;
        return settled;
    }

    private void substep(Level level) {
        double g = GRAVITY / (SUBSTEPS * SUBSTEPS);
        double drag = Math.pow(inWater ? WATER_DRAG : AIR_DRAG, 1.0 / SUBSTEPS);
        // тертя в суглобах: швидкість ноги / голови відносно того, до чого вона прикріплена, гаситься (зв'язки, м'язи)
        for (int i = 0; i < 4; i++) { jointFriction(HIP + i, KNEE + i); jointFriction(KNEE + i, HOOF + i); }
        jointFriction(NECK, NOSE);
        for (int i = 0; i < COUNT; i++) {
            Vec3 p = pos.get(i), v = p.subtract(prev.get(i)).scale(drag);
            prev.set(i, p);
            pos.set(i, p.add(v).add(0, inWater ? -g * 0.2 : -g, 0));
        }
        for (int it = 0; it < ITERATIONS; it++) {
            for (int b = 0; b < bones.size(); b++) solve(bones.get(b)[0], bones.get(b)[1], boneLen.get(b), false);
            for (int b = 0; b < minLinks.size(); b++) solve(minLinks.get(b)[0], minLinks.get(b)[1], minLen.get(b), true);
            rigidTorso();
            joints();
        }
        boolean wet = false;
        for (int i = 0; i < COUNT; i++) {
            touching[i] = radius.get(i) > 0 && collide(level, i);
            if (i < 8 && level.getFluidState(BlockPos.containing(pos.get(i))).isSource()) wet = true;
        }
        inWater = wet;
    }

    /**
     * Тулуб — ЖОРСТКИЙ (Fij «цілісним»): 13 точок тулуба ставляться точно у свою форму стоячи, повернуту й зсунуту так, як найкраще
     * підходить до того, де вони зараз (shape matching, поворот — ітераціями Мюллера). Без цього тулуб трохи перекошувався.
     */
    private void rigidTorso() {
        int n = NECK + 1;
        double cx = 0, cy = 0, cz = 0, rx = 0, ry = 0, rz = 0;
        for (int i = 0; i < n; i++) { Vec3 p = pos.get(i); cx += p.x; cy += p.y; cz += p.z; rx += rest[i].x; ry += rest[i].y; rz += rest[i].z; }
        cx /= n; cy /= n; cz /= n; rx /= n; ry /= n; rz /= n;
        // A = Σ (p − c)(r − c0)ᵀ
        org.joml.Matrix3d A = new org.joml.Matrix3d().zero();
        for (int i = 0; i < n; i++) {
            Vec3 p = pos.get(i);
            double px = p.x - cx, py = p.y - cy, pz = p.z - cz, qx = rest[i].x - rx, qy = rest[i].y - ry, qz = rest[i].z - rz;
            A.m00 += px * qx; A.m10 += px * qy; A.m20 += px * qz;
            A.m01 += py * qx; A.m11 += py * qy; A.m21 += py * qz;
            A.m02 += pz * qx; A.m12 += pz * qy; A.m22 += pz * qz;
        }
        org.joml.Vector3d[] a = { new org.joml.Vector3d(), new org.joml.Vector3d(), new org.joml.Vector3d() };
        A.getColumn(0, a[0]); A.getColumn(1, a[1]); A.getColumn(2, a[2]);
        org.joml.Matrix3d R = new org.joml.Matrix3d();
        org.joml.Vector3d r0 = new org.joml.Vector3d();
        for (int k = 0; k < 10; k++) {
            R.set(torsoQ);
            org.joml.Vector3d om = new org.joml.Vector3d();
            double den = 0;
            for (int c = 0; c < 3; c++) {
                R.getColumn(c, r0);
                om.add(new org.joml.Vector3d(r0).cross(a[c]));
                den += r0.dot(a[c]);
            }
            om.mul(1.0 / (Math.abs(den) + 1e-9));
            double w = om.length();
            if (w < 1e-9) break;
            torsoQ.premul(new org.joml.Quaterniond().fromAxisAngleRad(om.x / w, om.y / w, om.z / w, w)).normalize();
        }
        R.set(torsoQ);
        org.joml.Vector3d v = new org.joml.Vector3d();
        for (int i = 0; i < n; i++) {
            v.set(rest[i].x - rx, rest[i].y - ry, rest[i].z - rz);
            R.transform(v);
            Vec3 target = new Vec3(cx + v.x, cy + v.y, cz + v.z);
            pos.set(i, target);   // як і кістки, рух не гасимо — тулуб лише тримає форму
        }
    }

    private void solve(int a, int b, double len, boolean minOnly) {
        Vec3 pa = pos.get(a), pb = pos.get(b);
        Vec3 d = pb.subtract(pa);
        double dist = d.length();
        if (dist < 1e-6) return;
        if (minOnly && dist >= len) return;
        double wa = invMass.get(a), wb = invMass.get(b), w = wa + wb;
        if (w <= 0) return;
        Vec3 corr = d.scale((dist - len) / dist / w);
        pos.set(a, pa.add(corr.scale(wa)));
        pos.set(b, pb.subtract(corr.scale(wb)));
    }

    /** Межі суглобів: коліно в «свій» бік, нога не вище тулуба й не дуже вбік, голова в межах */
    private void joints() {
        Frame f = frame();
        for (int i = 0; i < 4; i++) {
            Vec3 hip = pos.get(HIP + i), knee = pos.get(KNEE + i), hoof = pos.get(HOOF + i);
            // стегно: напрям у системі тулуба
            Vec3 u = f.local(knee.subtract(hip));
            double pitch = Math.atan2(u.z, -u.y), roll = Math.atan2(u.x, Math.hypot(u.y, u.z));
            double pm = Math.toRadians(HIP_PITCH_MAX_DEG), rm = Math.toRadians(HIP_ROLL_MAX_DEG);
            double rollOut = i % 2 == 0 ? roll : -roll;   // «назовні» — від тулуба
            double cp = Mth.clamp(pitch, -pm, pm), cr = Mth.clamp(rollOut, -Math.toRadians(HIP_ROLL_IN_DEG), rm);
            boolean grounded = touching[KNEE + i] || touching[HOOF + i];   // нога спирається на землю — межі не тягнуть (тримає земля; інакше тіло крутилось)
            if (!grounded && (cp != pitch || cr != rollOut)) {
                double r2 = i % 2 == 0 ? cr : -cr;
                Vec3 nu = new Vec3(Math.sin(r2), -Math.cos(r2) * Math.cos(cp), Math.cos(r2) * Math.sin(cp)).scale(upper);
                Vec3 target = hip.add(f.world(nu));
                pull(HIP + i, KNEE + i, target.subtract(knee).scale(0.5));
                knee = pos.get(KNEE + i);
                hip = pos.get(HIP + i);
            }
            // коліно — лише в свій бік (передні: копито назад; задні: уперед)
            Vec3 lu = f.local(knee.subtract(hip)), ll = f.local(hoof.subtract(knee));
            double up = Math.atan2(lu.z, -lu.y), lp = Math.atan2(ll.z, -ll.y);
            double rel = Mth.wrapDegrees(Math.toDegrees(lp - up));
            boolean wrong = i < 2 ? rel > KNEE_WRONG_DEG : rel < -KNEE_WRONG_DEG;
            if (wrong && !grounded) {   // не в той бік — коліно на пряму «суглоб — копито» (нога пряма), без перескоку на другий бік
                Vec3 axis = hoof.subtract(hip);
                double al = axis.length();
                if (al > 1e-6) {
                    Vec3 straight = hip.add(axis.scale(upper / al));
                    pull(HIP + i, KNEE + i, straight.subtract(knee).scale(0.5));
                }
            }
        }
        // тонус: нога тягнеться прямо вниз від тулуба (як стоячи), голова — уперед
        for (int i = 0; i < 4; i++) {
            if (touching[HOOF + i] || touching[KNEE + i]) continue;   // нога на землі — розслаблена (інакше «пішла» б лежачи)
            Vec3 hip = pos.get(HIP + i), knee = pos.get(KNEE + i);
            Vec3 kt = hip.add(f.world(new Vec3(0, -upper, 0)));
            pull(HIP + i, KNEE + i, kt.subtract(knee).scale(toneNow()));
            knee = pos.get(KNEE + i);
            Vec3 ht = knee.add(f.world(new Vec3(0, -lower, 0)));
            pull(KNEE + i, HOOF + i, ht.subtract(pos.get(HOOF + i)).scale(toneNow()));
        }
        if (!touching[NOSE]) {
            Vec3 nk = pos.get(NECK), ns = pos.get(NOSE);
            Vec3 nt = nk.add(f.world(headRestDir.scale(ns.distanceTo(nk))));
            pull(NECK, NOSE, nt.subtract(ns).scale(toneNow()));
        }
        // голова
        Vec3 neck = pos.get(NECK), nose = pos.get(NOSE);
        Vec3 h = f.local(nose.subtract(neck));
        double len = h.length();
        if (len > 1e-6) {
            double restPitch = Math.atan2(headRestDir.y, headRestDir.z);
            double pitch = Math.atan2(h.y, Math.hypot(h.x, h.z)) - restPitch, yaw = Math.atan2(h.x, h.z);
            double cp = Mth.clamp(pitch, -Math.toRadians(HEAD_DOWN_DEG), Math.toRadians(HEAD_UP_DEG));
            double cy = Mth.clamp(yaw, -Math.toRadians(HEAD_SIDE_DEG), Math.toRadians(HEAD_SIDE_DEG));
            if (!touching[NOSE] && (cp != pitch || cy != yaw) || !touching[NOSE] && h.z < 0 && Math.abs(yaw) > Math.toRadians(HEAD_SIDE_DEG)) {
                double ap = cp + restPitch;
                Vec3 nh = new Vec3(Math.sin(cy) * Math.cos(ap), Math.sin(ap), Math.cos(cy) * Math.cos(ap)).scale(len);
                Vec3 target = neck.add(f.world(nh));
                pull(NECK, NOSE, target.subtract(nose).scale(0.5));
            }
        }
    }

    /**
     * Тертя обертання: тулуб, що лежить на землі (торкається хоч 2 кутами), не може крутитись на місці — обертання довкола
     * середини гаситься (Fij, відео: корова лежачи крутилась секунди). Рух середини (ковзання) лишається — його гасить тертя.
     */
    private void groundSpinDamp() {
        int touch = 0;
        for (int i = 0; i < 8; i++) if (touching[i]) touch++;
        if (touch < 2) return;
        Vec3 c = Vec3.ZERO, cp = Vec3.ZERO;
        for (int i = 0; i < 8; i++) { c = c.add(pos.get(i)); cp = cp.add(prev.get(i)); }
        Vec3 vc = c.subtract(cp).scale(1 / 8.0);   // рух середини за під-крок
        for (int i = 0; i < COUNT; i++) {
            Vec3 v = pos.get(i).subtract(prev.get(i));
            Vec3 nv = vc.add(v.subtract(vc).scale(GROUND_SPIN_KEEP));
            prev.set(i, pos.get(i).subtract(nv));
        }
    }

    private void jointFriction(int parent, int child) {
        Vec3 vp = pos.get(parent).subtract(prev.get(parent)), vc = pos.get(child).subtract(prev.get(child));
        Vec3 v = vp.add(vc.subtract(vp).scale(JOINT_FRICTION));
        prev.set(child, pos.get(child).subtract(v));
    }

    /** Тонус зараз: тіло вже лежить і ледь ворушиться — слабшає (ноги не тиснуть у землю й не тремтять) */
    private double toneNow() {
        if (ticks < stagger) return STAGGER_TONE;
        return calm > 5 ? tone * 0.2 : tone;
    }

    /** Зсунути b на d, а a — у протилежний бік за вагою (рух тіла в цілому не з'являється з нічого — без цього тіло повзло саме) */
    private void pull(int a, int b, Vec3 d) {
        double wa = a <= NECK ? 0 : invMass.get(a), wb = invMass.get(b), w = wa + wb;   // тулуб жорсткий — його не зсуваємо
        Vec3 db = d.scale(wb / w), da = d.scale(-wa / w);
        pos.set(b, pos.get(b).add(db));
        pos.set(a, pos.get(a).add(da));
        // межа суглоба — без відскоку: швидкість уздовж поправки не з'являється (інакше нога, що впирається, тремтить вічно)
        prev.set(b, prev.get(b).add(db));
        prev.set(a, prev.get(a).add(da));
    }

    /** Точка в блоці — виштовхнути найкоротшим шляхом; на землі — тертя */
    private boolean collide(Level level, int i) {
        Vec3 p = pos.get(i);
        double r = radius.get(i);
        AABB box = new AABB(p.x - r, p.y - r, p.z - r, p.x + r, p.y + r, p.z + r);
        int x0 = Mth.floor(box.minX), x1 = Mth.floor(box.maxX), y0 = Mth.floor(box.minY), y1 = Mth.floor(box.maxY);
        int z0 = Mth.floor(box.minZ), z1 = Mth.floor(box.maxZ);
        boolean ground = false, touchedAny = false, hitX = false, hitY = false, hitZ = false;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int bx = x0; bx <= x1; bx++) for (int by = y0; by <= y1; by++) for (int bz = z0; bz <= z1; bz++) {
            m.set(bx, by, bz);
            VoxelShape shape = level.getBlockState(m).getCollisionShape(level, m);
            if (shape.isEmpty()) continue;
            for (AABB a : shape.toAabbs()) {
                a = a.move(bx, by, bz);
                if (!a.intersects(box)) continue;
                double[] pen = {
                        box.maxX - a.minX, a.maxX - box.minX,
                        box.maxY - a.minY, a.maxY - box.minY,
                        box.maxZ - a.minZ, a.maxZ - box.minZ };
                double upPen = pen[3];
                // грань, за якою інший цілий блок, — «внутрішня»: крізь неї не виштовхувати (інакше точку штовхало б у сусідній блок)
                for (int k = 0; k < 6; k++) {
                    int nx = bx + (k == 0 ? -1 : k == 1 ? 1 : 0), ny = by + (k == 2 ? -1 : k == 3 ? 1 : 0), nz = bz + (k == 4 ? -1 : k == 5 ? 1 : 0);
                    BlockPos nb = new BlockPos(nx, ny, nz);
                    if (level.getBlockState(nb).isCollisionShapeFullBlock(level, nb)) pen[k] = Double.MAX_VALUE;
                }
                int best = 0;
                for (int k = 1; k < 6; k++) if (pen[k] < pen[best]) best = k;
                if (pen[best] == Double.MAX_VALUE) best = 3;   // з усіх боків блоки — угору
                double push = pen[best] == Double.MAX_VALUE ? upPen : pen[best];
                Vec3 dv = switch (best) {
                    case 0 -> new Vec3(-push, 0, 0); case 1 -> new Vec3(push, 0, 0);
                    case 2 -> new Vec3(0, -push, 0); case 3 -> new Vec3(0, push, 0);
                    case 4 -> new Vec3(0, 0, -push); default -> new Vec3(0, 0, push);
                };
                if (best == 3) ground = true;
                if (best < 2) hitX = true; else if (best < 4) hitY = true; else hitZ = true;
                p = p.add(dv);
                touchedAny = true;
                box = box.move(dv);
            }
        }
        pos.set(i, p);
        if (touchedAny) {   // дотик без відскоку: уздовж того, куди виштовхнуло, швидкість зникає (інакше тіло повзло)
            Vec3 pr = prev.get(i);
            prev.set(i, new Vec3(hitX ? p.x : pr.x, hitY ? p.y : pr.y, hitZ ? p.z : pr.z));
        }
        if (ground) {   // тертя: менше руху вбік
            Vec3 pr = prev.get(i);
            double keep = Math.pow(1 - GROUND_FRICTION, 1.0 / SUBSTEPS);
            prev.set(i, new Vec3(p.x - (p.x - pr.x) * keep, pr.y, p.z - (p.z - pr.z) * keep));
        }
        return touchedAny;
    }

    // ------------------------------------------------------------------ поза

    /** Система тулуба зараз: R праворуч, U угору, F уперед (у світі) і середина */
    public Frame frame() {
        Vec3 frontC = Vec3.ZERO, backC = Vec3.ZERO, topC = Vec3.ZERO, botC = Vec3.ZERO, rightC = Vec3.ZERO, leftC = Vec3.ZERO;
        for (int i = 0; i < 8; i++) {
            Vec3 p = pos.get(i), r = rest[i];
            if (r.z > 0) frontC = frontC.add(p); else backC = backC.add(p);
            if (r.y > restCenter.y) topC = topC.add(p); else botC = botC.add(p);
            if (r.x > 0) rightC = rightC.add(p); else leftC = leftC.add(p);
        }
        Vec3 F = frontC.subtract(backC).normalize();
        Vec3 U0 = topC.subtract(botC);
        Vec3 U = U0.subtract(F.scale(U0.dot(F))).normalize();
        Vec3 R = F.cross(U);   // праворуч (як у `CowIK`: дивиться на південь — праворуч захід)
        if (R.dot(rightC.subtract(leftC)) < 0) R = R.scale(-1);
        Vec3 c = frontC.add(backC).scale(1 / 8.0);
        // середина в системі тулуба стоячи = restCenter → «початок» системи (точка між копитами стоячи)
        Vec3 origin = c.subtract(R.scale(restCenter.x)).subtract(U.scale(restCenter.y)).subtract(F.scale(restCenter.z));
        return new Frame(R, U, F, c, origin);
    }

    public record Frame(Vec3 R, Vec3 U, Vec3 F, Vec3 center, Vec3 origin) {
        public Vec3 local(Vec3 w) { return new Vec3(w.dot(R), w.dot(U), w.dot(F)); }
        public Vec3 world(Vec3 l) { return R.scale(l.x).add(U.scale(l.y)).add(F.scale(l.z)); }
    }

    /** Найнижча точка тіла (де «земля» для хітбокса) */
    public double lowestY() {
        double y = Double.MAX_VALUE;
        for (int i = 0; i < COUNT; i++) if (radius.get(i) > 0) y = Math.min(y, pos.get(i).y - radius.get(i));
        return y;
    }

    public Vec3 center() {
        Vec3 c = Vec3.ZERO;
        for (int i = 0; i < 8; i++) c = c.add(pos.get(i));
        return c.scale(1 / 8.0);
    }

    /** Швидкість середини тулуба, бл./тік */
    public Vec3 velocity() {
        Vec3 v = Vec3.ZERO;
        for (int i = 0; i < 8; i++) v = v.add(pos.get(i).subtract(prev.get(i)));
        return v.scale(SUBSTEPS / 8.0);
    }

    /**
     * Поза для гравця: [0..2] початок системи (точка між копитами стоячи) відносно entityPos, [3..5] R, [6..8] U, [9..11] F,
     * [12..23] ноги (для кожної: стегно вперед, стегно назовні, коліно — радіани; «вперед» +), [24..25] голова (угору, праворуч).
     */
    public float[] pose(Vec3 entityPos) {
        Frame f = frame();
        float[] o = new float[26];
        Vec3 off = f.origin.subtract(entityPos);
        put(o, 0, off); put(o, 3, f.R); put(o, 6, f.U); put(o, 9, f.F);
        for (int i = 0; i < 4; i++) {
            Vec3 u = f.local(pos.get(KNEE + i).subtract(pos.get(HIP + i)));
            Vec3 l = f.local(pos.get(HOOF + i).subtract(pos.get(KNEE + i)));
            double pitch = Math.atan2(u.z, -u.y);
            double roll = Math.atan2(u.x, Math.hypot(u.y, u.z));
            double lp = Math.atan2(l.z, -l.y);
            o[12 + i * 3] = (float) pitch;
            o[13 + i * 3] = (float) (i % 2 == 0 ? roll : -roll);
            o[14 + i * 3] = (float) Math.toRadians(Mth.wrapDegrees(Math.toDegrees(lp - pitch)));
        }
        Vec3 h = f.local(pos.get(NOSE).subtract(pos.get(NECK)));
        double restPitch = Math.atan2(headRestDir.y, headRestDir.z);
        o[24] = (float) (Math.atan2(h.y, Math.hypot(h.x, h.z)) - restPitch);
        o[25] = (float) Math.atan2(h.x, h.z);
        return o;
    }

    private static void put(float[] o, int i, Vec3 v) {
        o[i] = (float) v.x; o[i + 1] = (float) v.y; o[i + 2] = (float) v.z;
    }

    /** Для тестів: усі точки (копія) */
    public List<Vec3> points() {
        return new ArrayList<>(pos);
    }

    public String debugTouch() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < COUNT; i++) if (touching[i]) sb.append(i).append(',');
        return sb + " тонус " + toneNow() + " calm " + calm;
    }

    public String debugSpeeds() {
        StringBuilder sb = new StringBuilder("still " + still + ": ");
        for (int i = 0; i < COUNT; i++) sb.append(i).append('=').append(String.format("%.3f", lastMoved == null ? 0 : pos.get(i).distanceTo(lastMoved.get(i)))).append(' ');
        return sb.toString();
    }

    public String debugInside(Level level) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < COUNT; i++) {
            if (radius.get(i) <= 0) continue;
            BlockPos b = BlockPos.containing(pos.get(i));
            VoxelShape s = level.getBlockState(b).getCollisionShape(level, b);
            for (AABB a : s.toAabbs()) if (a.move(b).deflate(0.05).contains(pos.get(i))) sb.append(i).append(" ").append(level.getBlockState(b).getBlock()).append(" ").append(pos.get(i)).append("; ");
        }
        return sb.toString();
    }

    /** Чи якась точка всередині твердого блока (для тестів) */
    public boolean anyInsideBlocks(Level level) {
        for (int i = 0; i < COUNT; i++) {
            if (radius.get(i) <= 0) continue;
            BlockPos b = BlockPos.containing(pos.get(i));
            VoxelShape s = level.getBlockState(b).getCollisionShape(level, b);
            for (AABB a : s.toAabbs()) if (a.move(b).deflate(0.05).contains(pos.get(i))) return true;
        }
        return false;
    }
}
