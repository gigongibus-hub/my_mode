package com.gigongibus.hungrycows.nav;

import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Ходіння корови: ванільне (GroundPathNavigation), але:
 *  - пошук шляху свій (CowNodeEvaluator: тримається далі від стін);
 *  - ходіння за шляхом без зрізання кутів (followThePath): точка пройдена, лише коли корова в ній; раніше — лише на прямій;
 *  - не врізається в інших корів (Fij): пошук шляху гри інших тварин не бачить, тому корова сама дивиться вперед.
 *    Інша корова попереду на шляху йде в той самий бік — іде слідом повільніше; стоїть або йде назустріч — чекає 1 с,
 *    потім до 1 с крок убік, лише туди, де вільно (праворуч, ліворуч; обидва зайняті — чекає повільно). Шлях не
 *    перебудовує (перша версія з перебудовою смикала корову). Черга біля входу — у CowGate.
 * Усі числа зібрані на початку файлу.
 */
public class CowNavigation extends GroundPathNavigation {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    // обходити інших корів (перша версія з перебудовою шляху смикала корову: зіткнень 0–33 проти 0–1; тепер без перебудови)

    public static final boolean AVOID_COWS = true;
    public static final double AHEAD = 1.7;           // дивиться вперед на 1,7 блока (від центру до центру)
    public static final double SIDE_MARGIN = 0.15;    // «на шляху» = збоку ближче половин ширин + 0,15
    public static final int CHECK_EVERY = 4;          // дивиться раз на 4 тіки
    public static final double MOVING = 0.03;         // «іде» = швидкість понад 0,03 блока за тік у той самий бік
    public static final double FOLLOW_SPEED = 0.6;    // іде слідом / чекає — 60% швидкості (30% виглядало як «баг»)
    public static final int WAIT_TICKS = 20;          // та стоїть чи йде назустріч — чекає 1 с ...
    public static final int SIDESTEP_TICKS = 20;      // ... потім до 1 с відступає вбік (праворуч), обходячи її
    public static final double SIDESTEP_PUSH = 0.03;  // сила кроку вбік (раз на 4 тіки)
    public static final double NEAR_GOAL = 2.5;       // ціль ближче 2,5 бл. (підходить їсти поруч з іншою) — не обходить
    // Ходіння за шляхом (followThePath): не зрізати кути
    public static final double BODY_REACH = 1.0;      // морду/зад відсунуло від стіни, а точка ближче 1 бл. — вважати пройденою
    public static final double WAYPOINT_REACH = 0.35; // точку пройдено, коли центр корови ближче 0,35 бл. до центру точки (по X і по Z)
    // Fij «бики намотують кола»: бик за тік пробігає більше, ніж «віконце» ±0,35, — перескакував точку, вона опинялась позаду,
    // і він розвертався до неї петлею (повільний поворот), аж поки за 3 с не спрацьовував запасний вихід. Тепер точка пройдена й тоді:
    public static final double PASS_REACH = 0.5;      // ... коли дорогою за цей тік пробіг ближче 0,5 бл. від неї ...
    public static final double BEHIND_DIST = 1.6;     // ... або вона ближче 1,6 бл. (× ширина, якщо ширша за блок) ...
    public static final float BEHIND_DEG = 100F;      // ... і вже позаду (понад 100° від того, куди повернутий тулуб), а далі є ще точки
    // Fij «вибігає хвилями вліво-вправо»: дорога гри навскіс — сходинки (крок убік, крок уперед), а без зрізання кутів бик із повільним
    // поворотом біг по кожній сходинці хвилею. Коли біжить (або це бик), бере найдальшу з кількох наступних точок, до якої можна
    // прямо, не зачепивши нічого всім тілом (із запасом) і по землі; неспішна хода — як була (щоб не битись об стіни у дверях).
    public static final double DIRECT_FROM_SPEED = 1.2; // «біжить» — множник швидкості від 1,2
    public static final int DIRECT_LOOKAHEAD = 5;      // дивиться до 5 точок уперед
    public static final double DIRECT_MARGIN = 0.15;   // запас від стін з кожного боку
    public static final double DIRECT_STEP = 0.4;      // перевіряє пряму кожні 0,4 бл.
    public static final double WAYPOINT_DY = 1.05;    // ... і різниця висоти до 1 блока включно (точкою буває сам блок під ногами:
                                                      // стежка, килим — рівно 1,0, і з «менше 1» корова стояла на ній назавжди)
    public static final double STRAIGHT_REACH = 0.6;  // на прямій (не поворот) точку можна пропустити раніше: ближче 0,6 бл.
    public static final int WAYPOINT_STUCK_TICKS = 60; // 3 с не наближається до точки (крок навскіс, пагорбок) — переходить до наступної
                                                      // (міняє напрямок), щоб не застрягти; ванільного зрізання кутів немає
    public static final double WAYPOINT_PROGRESS = 0.05; // «наближається» = за тік ближче хоча б на 0,05 бл. (сумарно)
    // Крок убік лише туди, де вільно
    public static final double SIDESTEP_CHECK = 0.6;  // рамку корови зсуває на 0,6 бл. у бік кроку й дивиться, чи там вільно

    // Fij (28.11): у тісний глухий кут (1 блок, далі не пройти), де нічого немає (ні їжі, ні води, ні солі), корова не йде —
    // лише інколи (шанс, рішення про кожне місце — на 1 хв); там і може застрягти (`CowBody.STUCK_CHANCE`, напис «Застрягла»)
    public static final float DEAD_END_CHANCE = 0.1F;
    public static final int DEAD_END_MEMORY = 20 * 60;
    private final java.util.Map<Long, long[]> deadEnds = new java.util.HashMap<>();   // місце → {до якого тіку, 1 — можна, 0 — ні}

    private int nextCheck = 0;
    private int waitStart = -1;
    private int stuckNode = -1;        // до якої точки шляху корова зараз іде (для запасного виходу)
    private double stuckBest;          // найменша відстань до неї
    private int stuckTicks = 0;        // скільки тіків без наближення
    private boolean slowed = false;
    private double goalSpeed = 1.0;

    public CowNavigation(Mob mob, Level level) {
        super(mob, level);
    }

    @Override
    protected PathFinder createPathFinder(int maxVisitedNodes) {
        this.nodeEvaluator = new CowNodeEvaluator();
        this.nodeEvaluator.setCanPassDoors(true);
        return new PathFinder(this.nodeEvaluator, maxVisitedNodes);
    }

    @Override
    public Path createPath(BlockPos pos, int accuracy) {
        Path p = super.createPath(pos, accuracy);
        if (p == null || !(this.mob instanceof com.gigongibus.hungrycows.HungryCow cow) || !com.gigongibus.hungrycows.CowBody.ENABLED) return p;
        net.minecraft.world.level.pathfinder.Node end = p.getEndNode();
        if (end == null) return p;
        BlockPos at = end.asBlockPos();
        if (!deadEnd(cow, at) || worthIt(cow.level(), at)) return p;
        long key = at.asLong();
        long[] d = deadEnds.get(key);
        if (d == null || d[0] < now()) {
            d = new long[] { now() + DEAD_END_MEMORY, cow.getRandom().nextFloat() < DEAD_END_CHANCE ? 1 : 0 };
            deadEnds.put(key, d);
            if (deadEnds.size() > 64) deadEnds.values().removeIf(v -> v[0] < now());
        }
        return d[1] == 1 ? p : null;
    }

    /** Для тестів: забути рішення про глухі кути */
    public void forgetDeadEnds() { deadEnds.clear(); }

    /** Тісний глухий кут: тут не розвернутися, а пройти далі можна лише в один бік */
    public static boolean deadEnd(com.gigongibus.hungrycows.HungryCow cow, BlockPos at) {
        Level level = cow.level();
        if (com.gigongibus.hungrycows.CowBody.roomToTurn(level, cow, at.getX() + 0.5, at.getY(), at.getZ() + 0.5)) return false;
        int ways = 0;
        for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos n = at.relative(dir);
            for (int dy = -1; dy <= 1; dy++)
                if (net.minecraft.world.level.pathfinder.WalkNodeEvaluator.getBlockPathTypeStatic(level, n.above(dy).mutable()) == net.minecraft.world.level.pathfinder.BlockPathTypes.WALKABLE) { ways++; break; }
        }
        return ways <= 1;
    }

    /** Чи є біля місця щось, по що варто туди лізти: їжа, вода, сіль */
    static boolean worthIt(Level level, BlockPos at) {
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-1, -1, -1), at.offset(1, 1, 1))) {
            net.minecraft.world.level.block.state.BlockState st = level.getBlockState(q);
            if (!st.getFluidState().isEmpty() || st.is(net.minecraft.world.level.block.Blocks.WATER_CAULDRON)
                    || st.is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK) || st.is(net.minecraft.world.level.block.Blocks.GRASS)
                    || st.is(net.minecraft.world.level.block.Blocks.TALL_GRASS) || st.is(net.minecraft.world.level.block.Blocks.FERN)
                    || st.is(net.minecraft.world.level.block.Blocks.MOSS_BLOCK) || st.is(net.minecraft.world.level.block.Blocks.HAY_BLOCK)
                    || st.getBlock() instanceof com.gigongibus.hungrycows.CowHayBlock
                    || st.getBlock() instanceof net.minecraft.world.level.block.StemGrownBlock
                    || st.is(com.gigongibus.hungrycows.salt.Salt.SALT_LICKS)) return true;
        }
        return false;
    }

    int now() {
        return this.mob.tickCount;
    }


    @Override
    public boolean moveTo(Path path, double speed) {
        goalSpeed = speed;
        if (path != this.path) stuckNode = -1;   // новий шлях — запасний вихід рахує заново
        return super.moveTo(path, slowed ? speed * FOLLOW_SPEED : speed);
    }

    @Override
    public void tick() {
        if (AVOID_COWS && !this.level.isClientSide) avoidCows();
        super.tick();
    }

    // ---------- ходіння за шляхом ----------

    // Як ванільний followThePath, але без зрізання кутів: ванільний переходить до наступної точки, щойно корова ближче
    // половини своєї ширини (~0,45–0,52) або «дивиться» на наступну (canCutCorner + shouldTargetNextNodeInDirection) —
    // широка корова зрізала поворот і зачіпала кут стіни. Тут: точка пройдена, лише коли корова справді в ній (WAYPOINT_REACH);
    // раніше — лише на прямій ділянці (поточна, наступна й ще наступна точки на одній прямій), тобто не на повороті.
    // «Центр точки» — та сама точка, куди корову веде гра (Path.getEntityPosAtNode), а не центр блока: для корови ширшої
    // за блок вона в куті клітинки, і до центру блока корова ніколи б не дійшла.
    @Override
    protected void followThePath() {
        Vec3 tempPos = this.getTempMobPos();
        int i = this.path.getNextNodeIndex();
        Vec3 at = this.path.getEntityPosAtNode(this.mob, i);
        double dx = Math.abs(this.mob.getX() - at.x);
        double dz = Math.abs(this.mob.getZ() - at.z);
        double dy = Math.abs(this.mob.getY() - this.path.getNodePos(i).getY());
        boolean reached = dx < WAYPOINT_REACH && dz < WAYPOINT_REACH && dy < WAYPOINT_DY;
        if (!reached && dy < WAYPOINT_DY) reached = passedThrough(at) || (i + 1 < this.path.getNodeCount() && behind(at));
        // довге тіло (`CowBody`): морда вперлась у стіну біля точки — далі не підійде, точку вважати пройденою
        if (!reached && dy < WAYPOINT_DY && this.mob instanceof com.gigongibus.hungrycows.HungryCow c
                && com.gigongibus.hungrycows.CowBody.justBlocked(c) && dx < BODY_REACH && dz < BODY_REACH) reached = true;
        prevX = this.mob.getX();
        prevZ = this.mob.getZ();
        // запасний вихід: точка та сама, а корова 1 с не наближається — раз ванільне правило
        double dist = dx + dz;
        if (i != stuckNode) {
            stuckNode = i;
            stuckBest = dist;
            stuckTicks = 0;
        } else if (dist < stuckBest - WAYPOINT_PROGRESS) {
            stuckBest = dist;
            stuckTicks = 0;
        } else if (!reached && ++stuckTicks >= WAYPOINT_STUCK_TICKS) {
            stuckTicks = 0;
            stuckNode = -1;
            this.path.advance();   // до наступної точки (інший напрямок); остання — шлях скінчено, ціль перебудує
            this.doStuckDetection(tempPos);
            return;
        }
        boolean straightSkip = !reached && dy < WAYPOINT_DY && dx < STRAIGHT_REACH && dz < STRAIGHT_REACH && straightAt(i);
        if (reached || straightSkip) this.path.advance();
        if (!this.path.isDone() && (this.mob.tickCount & 1) == 0 && runsDirect()) skipAhead();
        this.doStuckDetection(tempPos);   // як у ванільному
    }

    private double prevX = Double.NaN, prevZ = Double.NaN;

    private boolean runsDirect() {
        return this.speedModifier >= DIRECT_FROM_SPEED || (this.mob instanceof HungryCow c && c.bullModel());
    }

    // найдальша з наступних точок (та сама висота), до якої можна прямо
    private void skipAhead() {
        int i = this.path.getNextNodeIndex(), n = this.path.getNodeCount();
        int y = this.path.getNodePos(i).getY();
        int last = i;
        for (int j = i + 1; j < n && j <= i + DIRECT_LOOKAHEAD; j++) {
            if (this.path.getNodePos(j).getY() != y) break;
            last = j;
        }
        for (int k = last; k > i; k--) {
            if (canGoStraight(this.path.getEntityPosAtNode(this.mob, k))) {
                this.path.setNextNodeIndex(k);
                return;
            }
        }
    }

    private boolean canGoStraight(Vec3 to) {
        double dx = to.x - this.mob.getX(), dz = to.z - this.mob.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-3) return true;
        AABB box = this.mob.getBoundingBox().inflate(DIRECT_MARGIN, 0, DIRECT_MARGIN);
        int steps = (int) Math.ceil(len / DIRECT_STEP);
        BlockPos.MutableBlockPos feet = new BlockPos.MutableBlockPos();
        for (int s = 1; s <= steps; s++) {
            double f = s / (double) steps;
            double x = this.mob.getX() + dx * f, z = this.mob.getZ() + dz * f;
            if (!this.level.noCollision(this.mob, box.move(dx * f, 0, dz * f))) return false;
            feet.set(x, this.mob.getY() + 0.1, z);
            if (net.minecraft.world.level.pathfinder.WalkNodeEvaluator.getBlockPathTypeStatic(this.level, feet.mutable())
                    != net.minecraft.world.level.pathfinder.BlockPathTypes.WALKABLE) return false;
        }
        return true;
    }

    // дорогою за останній тік (від попередньої позиції до теперішньої) пробігла біля точки
    private boolean passedThrough(Vec3 at) {
        if (Double.isNaN(prevX)) return false;
        double ax = prevX, az = prevZ, bx = this.mob.getX(), bz = this.mob.getZ();
        double vx = bx - ax, vz = bz - az, len2 = vx * vx + vz * vz;
        if (len2 < 1.0E-6 || len2 > 4) return false;   // стоїть або «перескочила» (телепорт) — не рахувати
        double t = Math.max(0, Math.min(1, ((at.x - ax) * vx + (at.z - az) * vz) / len2));
        double cx = ax + vx * t - at.x, cz = az + vz * t - at.z;
        return cx * cx + cz * cz < PASS_REACH * PASS_REACH;
    }

    // точка вже позаду й зовсім близько — пробігла повз неї
    private boolean behind(Vec3 at) {
        double dx = at.x - this.mob.getX(), dz = at.z - this.mob.getZ();
        double near = BEHIND_DIST * Math.max(1.0, this.mob.getBbWidth());
        if (dx * dx + dz * dz > near * near) return false;
        float yaw = (float) (net.minecraft.util.Mth.atan2(dz, dx) * (180F / Math.PI)) - 90F;
        return Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw - this.mob.getYRot())) > BEHIND_DEG;
    }

    // Точки i, i+1, i+2 на одній прямій і на одній висоті (тобто в точці i немає повороту)
    private boolean straightAt(int i) {
        if (i + 2 >= this.path.getNodeCount() || i < 0) return false;
        Vec3i a = this.path.getNodePos(i), b = this.path.getNodePos(i + 1), c = this.path.getNodePos(i + 2);
        if (a.getY() != b.getY() || b.getY() != c.getY()) return false;
        int d1x = b.getX() - a.getX(), d1z = b.getZ() - a.getZ();
        int d2x = c.getX() - b.getX(), d2z = c.getZ() - b.getZ();
        return d1x == d2x && d1z == d2z;
    }

    // ---------- обхід інших корів ----------

    // Чи вільно, якщо зсунути корову на SIDESTEP_CHECK у бік side: блоки (ноги й голова — уся рамка) і інші корови
    private boolean freeTowards(Vec3 side) {
        AABB box = this.mob.getBoundingBox().move(side.scale(SIDESTEP_CHECK));
        if (!this.level.noCollision(this.mob, box)) return false;
        return this.level.getEntitiesOfClass(HungryCow.class, box, o -> o != this.mob && o.isAlive()).isEmpty();
    }

    private void setSlowed(boolean s) {
        if (s == slowed) return;
        slowed = s;
        this.setSpeedModifier(s ? goalSpeed * FOLLOW_SPEED : goalSpeed);
    }

    private void avoidCows() {
        if (this.isDone() || this.path == null) {
            setSlowed(false);
            return;
        }
        int t = now();
        if (t < nextCheck) return;
        nextCheck = t + CHECK_EVERY;

        Vec3 pos = this.mob.position();
        BlockPos goal = this.path.getTarget();
        if (goal != null && goal.distToCenterSqr(pos) < NEAR_GOAL * NEAR_GOAL) {   // майже прийшла — не сповільнюватись
            waitStart = -1;
            setSlowed(false);
            return;
        }
        Vec3 next = this.path.getNextEntityPos(this.mob);
        Vec3 dir = new Vec3(next.x - pos.x, 0, next.z - pos.z);
        if (dir.lengthSqr() < 1.0E-4) return;
        dir = dir.normalize();

        HungryCow blocker = null;
        double best = AHEAD;
        for (HungryCow o : this.level.getEntitiesOfClass(HungryCow.class, this.mob.getBoundingBox().inflate(AHEAD + 1.0),
                o -> o != this.mob && o.isAlive())) {
            Vec3 to = new Vec3(o.getX() - pos.x, 0, o.getZ() - pos.z);
            double fwd = to.dot(dir);
            if (fwd <= 0 || fwd > best) continue;
            double lat = to.subtract(dir.scale(fwd)).length();
            if (lat > (this.mob.getBbWidth() + o.getBbWidth()) / 2.0 + SIDE_MARGIN) continue;
            best = fwd;
            blocker = o;
        }
        if (blocker == null) {
            waitStart = -1;
            setSlowed(false);
            return;
        }
        Vec3 ov = blocker.getDeltaMovement();
        if (ov.x * dir.x + ov.z * dir.z > MOVING) {   // іде попереду в той самий бік — слідом, повільніше
            waitStart = -1;
            setSlowed(true);
            return;
        }
        // стоїть або йде назустріч: зачекати (дуже повільно) до WAIT_TICKS, потім іти далі як є (без перебудови шляху —
        // перебудова смикала корову й зіткнень ставало більше)
        if (waitStart < 0) waitStart = t;
        boolean waiting = t - waitStart < WAIT_TICKS;
        setSlowed(waiting);
        // почекала, а та досі на шляху — крок убік (щонайбільше SIDESTEP_TICKS), але лише туди, де вільно:
        // праворуч вільно → праворуч; ні, а ліворуч вільно → ліворуч; обидва боки зайняті → не штовхати, чекати повільно
        if (!waiting && t - waitStart < WAIT_TICKS + SIDESTEP_TICKS) {
            Vec3 right = new Vec3(-dir.z, 0, dir.x);
            Vec3 side = freeTowards(right) ? right : freeTowards(right.scale(-1)) ? right.scale(-1) : null;
            if (side != null) {
                this.mob.setDeltaMovement(this.mob.getDeltaMovement().add(side.scale(SIDESTEP_PUSH)));
            } else {
                setSlowed(true);
            }
        }
    }
}
