package com.gigongibus.hungrycows;

import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * СВОЯ РАМКА, КРОК 2 (Fij, 28.11: «як справжня корова», «і бику»): зіткнення ДОВГОГО ТІЛА з блоками. Квадрат гри лишається
 * (ним корова ходить і ним гра шукає шлях), а голова й зад, що виступають за нього, тепер теж тверді:
 * 1) поворот, після якого морда чи зад залізли б у блок, — не відбувається (корова лишається, як стояла);
 * 2) морда чи зад уже в блоці (дійшла до стіни, штовхнули) — корову відсуває на стільки, щоб вийшли, там, де під ногами є опора;
 * 3) не може ні розвернутися, ні вийти 10 с поспіль — тіло на 3 с «м'яке» (розвертається крізь стіну), щоб не застрягла назавжди.
 * Тож у проході в 1 блок корова йде вздовж і розвертається лише там, де є місце (здавати назад — крок 3).
 */
public final class CowBody {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    // точки тіла (бл. від середини, до гена розміру; теля — половина): морда попереду, ширина голови, зад, ширина тулуба
    // корова — модель Fij ×0,85 (28.11): морда 1,5 бл. попереду (точка 1,25 — щоб рот діставав їжу), зад 0,9; стара ванільна —
    // 0,8 / 0,25 / 0,6 / 0,33
    public static final double COW_NOSE = 1.25, COW_HEAD_W = 0.22, COW_REAR = 0.85, COW_BODY_W = 0.38;
    public static final double BULL_NOSE = 1.5, BULL_HEAD_W = 0.35, BULL_REAR = 1.0, BULL_BODY_W = 0.5;   // морда трохи коротша: рот дістає сіно
    public static final double[] HEIGHTS = { 0.35, 0.75 };   // на яких висотах (частка висоти рамки) перевіряти
    public static final double STEP = 0.05;                   // відсунути з кроком 0,05 бл. …
    public static final double MAX_SHIFT = 0.9;               // … не далі 0,9 бл. за тік (морда нової корови довша — 28.11; було 0,6)
    public static final double TURN_SHIFT = 0.3;              // повертаючись біля стіни, може відступити до 0,3 бл. …
    public static final double[] TURN_PARTS = { 1, 0.75, 0.5, 0.25 };   // … а не вміщається — повернути на ¾, ½, ¼
    public static final int GHOST_AFTER = 20 * 10;            // 10 с не може ні розвернутися, ні вийти …
    public static final int GHOST_FOR = 20 * 3;               // … тоді 3 с тіло «м'яке»
    public static final float TURN_CHECK_DEG = 20F;           // «чи можна тут розвернутися» — перевіряти кожні 20° повороту
    public static final float IDLE_TURN_FROM = 50F;           // стоїть, голова вбік понад 50° — тулуб довертається за нею …
    public static final float IDLE_TURN_STEP = 4F;            // … по 4° за тік (плавно)
    public static final double IDLE_STILL = 0.02;             // «стоїть» — швидкість менше 0,02 бл./тік
    public static final float HEAD_STEP = 5F;                 // голова в стіні — назад до тулуба кроками по 5°
    // ЗГИН НА ПОВОРОТАХ (Fij, 28.11: «у лабіринті з 1 блока корова застрягає на поворотах» — справжня корова згинає шию й тулуб):
    // ідучи шляхом, перед (голова) повертає в новий бік першим, а зад іде слідом, коли є місце
    public static boolean BEND = true;
    public static final float BEND_MAX = 100F;                 // перед від заду — не більше 100°
    public static final float BEND_FOLLOW = 12F;               // зад доганяє перед до 12° за тік (коли влазить)
    public static final double BEND_SHIFT = 0.3;               // зігнута не влазить — відступити до 0,3 бл.
    // КРОК 4 (пошук шляху): у клітинці «можна розвернутися» = тіло влазить при кожному повороті через 45° (з відступом до TURN_SHIFT)
    public static final int ROOM_YAWS = 8;
    // Fij: «лише в деяких випадках і з малим шансом корова може застрягти — це буде написано над коровою»
    public static final float STUCK_CHANCE = 0.3F;            // не може вибратись 10 с — у 30% справді застрягла …
    public static final int STUCK_FOR = 20 * 60;              // … на 1 хв (напис «Застрягла»), потім тіло «м'яке», як завжди

    private CowBody() {}

    /** Скільки точок тіла в блоках, якщо корова стоїть у (x, z) і повернута на yaw */
    public static int overlap(HungryCow cow, float yawDeg, double x, double y, double z) {
        return overlap(cow.level(), cow, yawDeg, x, y, z);
    }

    /** Те саме для пошуку шляху (блоки беруться з його кешу, без завантаження чанків) */
    public static int overlap(net.minecraft.world.level.BlockGetter level, HungryCow cow, float yawDeg, double x, double y, double z) {
        return overlap(level, cow, yawDeg, yawDeg, x, y, z);
    }

    /** Зігнуте тіло: морда — за frontDeg, зад — за rearDeg (обидва від середини корови) */
    public static int overlap(net.minecraft.world.level.BlockGetter level, HungryCow cow, float frontDeg, float rearDeg, double x, double y, double z) {
        double k = cow.sizeScale() * cow.ageScale();
        boolean bull = cow.bullModel();
        double nose = (bull ? BULL_NOSE : COW_NOSE) * k, headW = (bull ? BULL_HEAD_W : COW_HEAD_W) * k;
        double rear = (bull ? BULL_REAR : COW_REAR) * k, bodyW = (bull ? BULL_BODY_W : COW_BODY_W) * k;
        double h = cow.getBbHeight();
        double[][] pts = { { nose, 0 }, { nose, headW }, { nose, -headW }, { -rear, 0 }, { -rear, bodyW }, { -rear, -bodyW } };
        int n = 0;
        for (int i = 0; i < pts.length; i++) {
            double[] p = pts[i];
            double yaw = Math.toRadians(i < 3 ? frontDeg : rearDeg), fx = -Math.sin(yaw), fz = Math.cos(yaw), rx = -fz, rz = fx;
            double px = x + fx * p[0] + rx * p[1], pz = z + fz * p[0] + rz * p[1];
            for (double hf : HEIGHTS)
                if (CowEdge.inBlock(level, px, y + h * hf, pz) && !isStep(level, px, y + h * hf, pz, y, h)) n++;
        }
        return n;
    }

    // Fij (29.11: «корови й бики не можуть вибратись із простих ям»): морда впиралась у стінку ями (уступ на 1 блок) як у стіну —
    // корову відштовхувало, і вона не підходила, щоб застрибнути. Уступ, на який можна вилізти, — не перешкода для тіла.
    public static final double STEP_UP = 1.05;    // верх блока не вище ніг + 1,05 (на стільки корова застрибує) …
    public static final double STEP_ROOM = 0.6;   // … і над ним вільно хоча б 0,6 висоти корови — це сходинка, не стіна

    /** Точка тіла в блоці, але це уступ, на який корова вилізе (низький, над ним вільно) */
    static boolean isStep(net.minecraft.world.level.BlockGetter level, double px, double py, double pz, double feet, double h) {
        net.minecraft.core.BlockPos bp = net.minecraft.core.BlockPos.containing(px, py, pz);
        net.minecraft.world.phys.shapes.VoxelShape shape = level.getBlockState(bp).getCollisionShape(level, bp);
        if (shape.isEmpty()) return false;
        double top = bp.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
        if (top > feet + STEP_UP) return false;
        for (double up = 0.05; up <= h * STEP_ROOM; up += 0.4)
            if (CowEdge.inBlock(level, px, top + up, pz)) return false;
        return !CowEdge.inBlock(level, px, top + h * STEP_ROOM, pz);
    }

    /** Щотіку на сервері, після руху (з `HungryCow.aiStep`) */
    public static boolean ENABLED = true;   // вимикач (для порівняння в тестах)

    public static void tick(HungryCow cow) {
        if (!ENABLED) return;
        float yaw = cow.yBodyRot;
        if (cow.tickCount <= 2 || cow.isPassenger() || cow.isNoAi() || cow.isUnconsciousVisual() || cow.isInWater() || cow.tickCount < cow.ghostUntil) {
            cow.bodyYaw = yaw; cow.bodyBlocked = 0;
            if (!Float.isNaN(cow.rearYaw)) { cow.rearYaw = Float.NaN; cow.setBend(0); }
            return;
        }
        double x = cow.getX(), y = cow.getY(), z = cow.getZ();
        // уже зігнута на повороті — зад доганяє перед
        if (!Float.isNaN(cow.rearYaw)) {
            float front = cow.getYRot();
            if (BEND && bendStep(cow, front, x, y, z)) { cow.bodyYaw = front; cow.bodyBlocked = Math.max(0, cow.bodyBlocked - 2); clampHead(cow); return; }
            yaw = cow.rearYaw;   // зігнутою далі не вийде — як пряма, повернута задом
            cow.rearYaw = Float.NaN; cow.setBend(0);
            cow.bodyYaw = yaw;
            cow.setYRot(yaw); cow.yBodyRot = yaw; cow.yBodyRotO = yaw;
        }
        int now = overlap(cow, yaw, x, y, z);
        boolean stuck = false;
        if (now > 0) {
            Vec3 at = null;
            // іде шляхом і повертає (поворот у проході) — спершу зігнутися: перед у новий бік, зад лишається
            if (BEND && cow.bodyYaw != yaw && !cow.getNavigation().isDone()) {
                cow.rearYaw = cow.bodyYaw;
                if (bendStep(cow, yaw, x, y, z)) { cow.bodyYaw = yaw; clampHead(cow); return; }
                cow.rearYaw = Float.NaN; cow.setBend(0);
            }
            // уже стояла частково в стіні (з'явилась поперек проходу, після «м'якого» тіла) — поворот, після якого в стіні менше, дозволений
            if (cow.bodyYaw != yaw && now < overlap(cow, cow.bodyYaw, x, y, z)) {
                at = fit(cow, yaw, x, y, z, MAX_SHIFT);
                if (at == null) at = new Vec3(x, y, z);
                cow.bodyYaw = yaw;
            }
            if (cow.bodyYaw != yaw) {
                // 1) поворот загнав морду чи зад у блок: спершу повернути, трохи відступивши (як справжня корова біля кінця стінки);
                //    не вміщається — повернути частково; і так ні — лишитися, як стояла
                float prev = cow.bodyYaw, delta = Mth.wrapDegrees(yaw - prev);
                for (double f : TURN_PARTS) {
                    float ya = prev + (float) (delta * f);
                    at = fit(cow, ya, x, y, z, TURN_SHIFT);
                    if (at != null) { yaw = ya; break; }
                }
                if (at == null) { yaw = prev; stuck = true; }
                if (yaw != cow.yBodyRot) { cow.setYRot(yaw); cow.yBodyRot = yaw; cow.yBodyRotO = yaw; }
            }
            // 2) уже в блоці — найменший зсув (уздовж тіла, потім убік), після якого вільно й під ногами є опора
            if (at == null) at = fit(cow, yaw, x, y, z, MAX_SHIFT);
            if (at != null) {
                if (at.x != x || at.z != z) {
                    cow.setPos(at.x, at.y, at.z);
                    if (cow.isInWall()) cow.setPos(x, y, z);   // запобіжник: голова опинилась у блоці — зсув скасувати
                    else cow.frontBlockedTick = cow.tickCount;
                }
            } else stuck = true;
        }
        cow.bodyBlocked = stuck ? cow.bodyBlocked + 1 : Math.max(0, cow.bodyBlocked - 2);
        if (cow.tickCount < cow.stuckUntil) {   // справді застрягла (рідко) — стоїть, напис над головою
            cow.status("Застрягла");
            if (cow.tickCount + 1 >= cow.stuckUntil) { cow.ghostUntil = cow.tickCount + GHOST_FOR; cow.bodyBlocked = 0; }
        } else if (cow.bodyBlocked >= GHOST_AFTER) {   // 3) не може ні розвернутися, ні вийти — на мить «м'яка»
            if (cow.getRandom().nextFloat() < STUCK_CHANCE) cow.stuckUntil = cow.tickCount + STUCK_FOR;
            else cow.ghostUntil = cow.tickCount + GHOST_FOR;
            cow.bodyBlocked = 0;
        }
        cow.bodyYaw = yaw;
        idleTurn(cow);
        clampHead(cow);
    }

    /** Стоїть, а голова сильно вбік — тулуб плавно довертається за нею (замість ванільного, що робила й гра гравця без стін);
     *  лише якщо тіло влазить */
    static void idleTurn(HungryCow cow) {
        if (!Float.isNaN(cow.rearYaw) || !cow.getNavigation().isDone()) return;
        if (cow.tickCount < cow.nurseUntil) return;   // теля шукає вим'я / п'є — мати стоїть рівно, озирається лише головою
        if (cow.getDeltaMovement().horizontalDistanceSqr() > IDLE_STILL * IDLE_STILL) return;
        float yaw = cow.getYRot(), d = Mth.wrapDegrees(cow.getYHeadRot() - yaw);
        if (Math.abs(d) < IDLE_TURN_FROM) return;
        float ny = yaw + Mth.clamp(d, -IDLE_TURN_STEP, IDLE_TURN_STEP);
        if (overlap(cow, ny, cow.getX(), cow.getY(), cow.getZ()) > 0) return;
        cow.setYRot(ny); cow.yBodyRot = ny; cow.bodyYaw = ny;
    }

    /** Чи влізе тіло, якщо цього тіку повернути тулуб з from на to: прямо (з відступом до TURN_SHIFT) або зігнувшись
     *  (перед на to, зад лишається), коли корова йде шляхом */
    public static boolean turnFits(HungryCow cow, float from, float to) {
        if (cow.isInWater() || cow.isPassenger() || cow.isNoAi() || cow.tickCount < cow.ghostUntil) return true;
        double x = cow.getX(), y = cow.getY(), z = cow.getZ();
        if (overlap(cow, from, x, y, z) > 0 && overlap(cow, to, x, y, z) <= overlap(cow, from, x, y, z)) return true;   // уже в стіні — не гірше
        if (fit(cow, to, x, y, z, TURN_SHIFT) != null) return true;
        if (!BEND || cow.getNavigation().isDone()) return false;
        float rear = Float.isNaN(cow.rearYaw) ? from : cow.rearYaw;
        return Math.abs(Mth.wrapDegrees(to - rear)) <= BEND_MAX && fit(cow, to, rear, x, y, z, BEND_SHIFT) != null;
    }

    /** Чи може корова тут розвернутися з from до to (кожні TURN_CHECK_DEG по дорозі тіло влазить, з відступом до TURN_SHIFT) —
     *  у будь-який бік */
    public static boolean canTurn(HungryCow cow, float from, float to) {
        float delta = Mth.wrapDegrees(to - from);
        for (int side = 0; side < 2; side++) {
            float d = side == 0 ? delta : (delta > 0 ? delta - 360 : delta + 360);   // коротшим шляхом і довшим
            boolean ok = true;
            int n = Math.max(1, (int) Math.ceil(Math.abs(d) / TURN_CHECK_DEG));
            for (int i = 1; i <= n && ok; i++)
                if (fit(cow, from + d * i / n, cow.getX(), cow.getY(), cow.getZ(), TURN_SHIFT) == null) ok = false;
            if (ok) return true;
        }
        return false;
    }

    /** Крок згину: перед повернутий на front, зад — cow.rearYaw. Зад доганяє перед, скільки влазить; не влазить зовсім —
     *  відступ до BEND_SHIFT. Випрямилась — знову пряма. Не вийшло — false (cow.rearYaw не чіпає). */
    static boolean bendStep(HungryCow cow, float front, double x, double y, double z) {
        float rear = cow.rearYaw;
        float b = Mth.wrapDegrees(front - rear);
        if (Math.abs(b) > BEND_MAX) { front = rear + Math.signum(b) * BEND_MAX; b = Mth.wrapDegrees(front - rear); }
        Level level = cow.level();
        for (float st : new float[] { BEND_FOLLOW, BEND_FOLLOW / 2, BEND_FOLLOW / 4 }) {
            float r2 = rear + Mth.clamp(b, -st, st);
            if (overlap(level, cow, front, r2, x, y, z) == 0) { rear = r2; break; }
        }
        Vec3 at = fit(cow, front, rear, x, y, z, BEND_SHIFT);
        if (at == null) return false;
        if (at.x != x || at.z != z) {
            cow.setPos(at.x, at.y, at.z);
            if (cow.isInWall()) { cow.setPos(x, y, z); return false; }
            cow.frontBlockedTick = cow.tickCount;
        }
        b = Mth.wrapDegrees(front - rear);
        if (cow.getYRot() != front) cow.setYRot(front);
        if (Math.abs(b) < 2 && overlap(cow, front, at.x, at.y, at.z) == 0) { cow.rearYaw = Float.NaN; cow.setBend(0); cow.yBodyRot = front; }
        else { cow.rearYaw = rear; cow.setBend(b); cow.yBodyRot = front - b * 0.5F; }
        return true;
    }

    /** Чи може корова розвернутися на місці (x, y, z) — для пошуку шляху: при кожному з ROOM_YAWS поворотів тіло влазить,
     *  на місці чи відступивши (уздовж тіла, убік) до TURN_SHIFT */
    public static boolean roomToTurn(net.minecraft.world.level.BlockGetter level, HungryCow cow, double x, double y, double z) {
        if (openAround(level, cow, x, y, z)) return true;   // довкола порожньо — розвернеться напевно (швидка перевірка, Fij 10.12: гальмування)
        for (int i = 0; i < ROOM_YAWS; i++) {
            float yaw = i * 360F / ROOM_YAWS;
            if (overlap(level, cow, yaw, x, y, z) == 0) continue;
            double a = Math.toRadians(yaw), fx = -Math.sin(a), fz = Math.cos(a), rx = -fz, rz = fx;
            double[][] dirs = { { fx, fz }, { -fx, -fz }, { rx, rz }, { -rx, -rz } };
            boolean ok = false;
            for (double d = STEP * 2; d <= TURN_SHIFT + 1e-6 && !ok; d += STEP * 2)
                for (double[] dir : dirs) if (overlap(level, cow, yaw, x + dir[0] * d, y, z + dir[1] * d) == 0) { ok = true; break; }
            if (!ok) return false;
        }
        return true;
    }

    /** Довкола місця (на відстань найдовшої частини тіла + відступ) на висотах точок тіла жодного блока з формою —
     *  тоді за будь-якого повороту тіло влазить; так пошук шляху не рахує 8 поворотів × 6 точок у чистому полі */
    static boolean openAround(net.minecraft.world.level.BlockGetter level, HungryCow cow, double x, double y, double z) {
        double k = cow.sizeScale() * cow.ageScale();
        boolean bull = cow.bullModel();
        double reach = Math.max((bull ? BULL_NOSE : COW_NOSE), (bull ? BULL_REAR : COW_REAR) + (bull ? BULL_BODY_W : COW_BODY_W)) * k + TURN_SHIFT;
        int x0 = net.minecraft.util.Mth.floor(x - reach), x1 = net.minecraft.util.Mth.floor(x + reach);
        int z0 = net.minecraft.util.Mth.floor(z - reach), z1 = net.minecraft.util.Mth.floor(z + reach);
        double h = cow.getBbHeight();
        net.minecraft.core.BlockPos.MutableBlockPos p = new net.minecraft.core.BlockPos.MutableBlockPos();
        int lastY = Integer.MIN_VALUE;
        for (double hf : HEIGHTS) {
            int by = net.minecraft.util.Mth.floor(y + h * hf);
            if (by == lastY) continue;
            lastY = by;
            for (int bx = x0; bx <= x1; bx++) for (int bz = z0; bz <= z1; bz++) {
                p.set(bx, by, bz);
                if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty()) return false;
            }
        }
        return true;
    }

    /** Fij (28.11: «між стінами дивно повертає багато разів голову»): голова не повертається в стіну — морда, повернута за
     *  головою, у блоці → голову назад до тулуба, поки не вільно */
    static void clampHead(HungryCow cow) {
        float body = cow.yBodyRot, head = cow.getYHeadRot();
        float d = Mth.wrapDegrees(head - body);
        if (Math.abs(d) < 1 || !noseInBlock(cow, head)) return;
        for (float a = Math.abs(d) - HEAD_STEP; a > 0; a -= HEAD_STEP) {
            float h = body + Math.signum(d) * a;
            if (!noseInBlock(cow, h)) { cow.setYHeadRot(h); return; }
        }
        cow.setYHeadRot(body);
    }

    static boolean noseInBlock(HungryCow cow, float yawDeg) {
        double k = cow.sizeScale() * cow.ageScale();
        boolean bull = cow.bullModel();
        double nose = (bull ? BULL_NOSE : COW_NOSE) * k, headW = (bull ? BULL_HEAD_W : COW_HEAD_W) * k;
        double yaw = Math.toRadians(yawDeg), fx = -Math.sin(yaw), fz = Math.cos(yaw), rx = -fz, rz = fx;
        double y = cow.getY() + cow.getBbHeight() * HEIGHTS[1];
        for (double w : new double[] { 0, headW, -headW })
            if (CowEdge.inBlock(cow.level(), cow.getX() + fx * nose + rx * w, y, cow.getZ() + fz * nose + rz * w)) return true;
        return false;
    }

    /** Де корові з поворотом yaw стати, щоб жодна точка тіла не була в блоці: на місці або зсунувшись (уздовж тіла, потім
     *  убік) не далі maxShift, рамка вільна й під ногами є опора; не вийшло — null */
    public static Vec3 fit(HungryCow cow, float yaw, double x, double y, double z, double maxShift) {
        return fit(cow, yaw, yaw, x, y, z, maxShift);
    }

    static Vec3 fit(HungryCow cow, float yaw, float rearYaw, double x, double y, double z, double maxShift) {
        if (overlap(cow.level(), cow, yaw, rearYaw, x, y, z) == 0) return new Vec3(x, y, z);
        double a = Math.toRadians(yaw), fx = -Math.sin(a), fz = Math.cos(a), rx = -fz, rz = fx;
        double[][] dirs = { { fx, fz }, { -fx, -fz }, { rx, rz }, { -rx, -rz } };
        for (double d = STEP; d <= maxShift + 1e-6; d += STEP) for (double[] dir : dirs) {
            double nx = x + dir[0] * d, nz = z + dir[1] * d;
            if (overlap(cow.level(), cow, yaw, rearYaw, nx, y, nz) > 0) continue;
            AABB box = cow.getBoundingBox().move(nx - x, 0, nz - z);
            if (!cow.level().noCollision(cow, box)) continue;
            if (cow.onGround() && cow.level().noCollision(cow, box.move(0, -0.6, 0))) continue;   // не зіштовхувати з краю
            return new Vec3(nx, y, nz);
        }
        return null;
    }

    /** Чи щойно морду/зад відсунуло від блока (для ходіння за шляхом: точка біля стіни вважається пройденою) */
    public static boolean justBlocked(HungryCow cow) {
        return cow.tickCount - cow.frontBlockedTick <= 2;
    }

    static float wrap(float a) { return Mth.wrapDegrees(a); }
}
