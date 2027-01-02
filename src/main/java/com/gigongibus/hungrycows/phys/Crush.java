package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.fell.TreeShape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ВЕЛЕТЕНЬ ПАДАЄ НА ХАТУ (Fij, 31.12: «таке дерево не рушить цілі дома»; потім «надто сильно ламає — розрахуй, як би воно ламало різні види домів
 * з різних матеріалів»). Дерево має запас енергії (вага × швидкість): велика ялина 80–90 т ~14000, темний дуб 50 т ~4000. Кожен блок забирає своє —
 * за матеріалом, товщиною стіни й тим, чи є під ним опора. Скінчився запас — дерево лягло на стіну. Числа перевірено на сотнях хат
 * (`test/HungryCowTownTests`). Земля, скеля, метал — не ламаються; звичайні дерева — як було (`PhysicsWorld.cost`).
 */
final class Crush {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    static final double MASS = 25;                    // від скількох тонн тіло — велетень (темний дуб ~50, велика ялина ~80, розлогий дуб ~20)
    static final double SPEED = 1.5;                  // удар повільніший (бл./с) нічого не ламає
    static final double PER_MPA = 140;                // один блок стіни забирає 140 × √(міцність матеріалу, МПа — таблиця `Strength`): дошки ~150, кругляк 240, цегла 400, камінь 500 (кДж: т × (бл./с)²)
    static final double THICK = 1, THICK_MOST = 4;     // кожен блок товщини стіни понад перший — ще раз так само міцно (до 4 блоків)
    static final double JAM = 0.1;       // товста стіна: уламкам нікуди подітись, вони тримають стовбур — кожен уже пробитий ряд над блоком додає 10% (× товщина понад перший блок)
    static final double FOOT = 4;       // низ товстої стіни тримають земля й сусіди: стіна в 2 блоки — нижній ряд, у 3 — два нижні — у стільки разів міцніші
    static final int JAM_FOR = 600;                      // … пам'ятає стільки тіків після останнього зламаного блока
    static final double ROOF = 0.4;                      // під блоком порожньо (дах, підлога) — вистачає 40%
    static final double SMALL = 0.2;                     // двері, півблок, паркан — за об'ємом, але не менше 20%
    static final double GRAZE = 0.12;                    // зачепив блок збоку менше ніж на стільки — не ламає
    static final int WALL_MOST = 3;                      // природний камінь (гладкий, пісковик…) — це стіна, якщо не товстіший; інакше скеля
    static final float SPLASH = 0.35F;                   // сусідній блок обвалюється разом — з таким шансом (товща стіна — рідше) …
    static final double SPLASH_SPEED = 12;               // … від удару зі швидкістю 12 бл./с (повільніше — менший шанс)
    static final int SPLASH_STEPS = 2;                   // … не далі 2 блоків від місця удару
    static final int LOOSE_AFTER = 6;                 // через стільки тіків після останнього зламаного блока падає те, що лишилось без опори
    static final int LOOSE_MAX = 600;                 // більша споруда вважається міцною

    static final int LIVING_FOR = 100;                // стільки тіків пам'ятає, котрі колоди — хата, а котрі — живе дерево

    static final double HOLD = 10;                    // лежить на блоці — той тримає (енергія / 10) тонн: дошка 7, цегляна стіна 20, дах у 2,5 раза менше …
    static final int PRESS_TICKS = 10;                // … а перевантажений ламається за пів секунди (просто на землі — не продавлюється)

    private final ServerLevel level;
    private final Map<BlockPos, Double> load = new HashMap<>();      // поштовхи в блок за цей тік
    private final Map<BlockPos, Integer> strained = new HashMap<>();  // скільки тіків поспіль він тримає забагато
    private final Set<BlockPos> holes = new HashSet<>();
    private final Map<Long, Integer> tops = new HashMap<>();          // стовпчик (x, z) → висота найвищого пробитого блока
    private long last;
    private final Map<BlockPos, Boolean> living = new HashMap<>();   // чи ця колода — з дерева, що росте (огляд недешевий)

    Crush(ServerLevel level) { this.level = level; }

    /** Чи ламається взагалі: збудоване — так; земля, скеля, метал, живі дерева — ні */
    boolean breaks(PhysicsWorld world, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (s.isAir()) return false;
        float hard = s.getDestroySpeed(level, pos);
        if (hard < 0 || s.is(Felling.FELLING_CUT.get()) || s.getBlock() instanceof LeavesBlock) return false;
        if (s.is(BlockTags.LOGS)) {
            if (FallenLogs.get(level).isFallen(level, pos)) return false;
            return !lives(pos.immutable(), s);
        }
        if (s.getCollisionShape(level, pos).isEmpty() || Strength.of(s, level, pos) < 0) return false;
        // земля, пісок, природний камінь: стіна чи дах — ламається, пагорб і скеля — ні (на них лягає)
        return !PhysicsWorld.ground(s) || !(s.getBlock() instanceof net.minecraft.world.level.block.SnowLayerBlock) && (width(pos, WALL_MOST + 1) <= WALL_MOST || slab(pos));
    }

    /** Дах із природного каменю: тонкий, під ним порожньо, над ним небо чи горище, і не ширший за хату */
    private boolean slab(BlockPos pos) {
        return hollow(pos) && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty() && run(pos, Direction.EAST, ROOF_WIDE) < ROOF_WIDE && run(pos, Direction.SOUTH, ROOF_WIDE) < ROOF_WIDE;
    }

    private static final int ROOF_WIDE = 14;

    private boolean hollow(BlockPos pos) { return level.getBlockState(pos.below()).getCollisionShape(level, pos.below()).isEmpty(); }

    /** Скільки повних блоків поспіль уздовж осі (не далі most) */
    private int run(BlockPos pos, Direction d, int most) {
        int n = 1;
        for (Direction k : new Direction[]{ d, d.getOpposite() }) for (int i = 1; n < most && level.getBlockState(pos.relative(k, i)).isCollisionShapeFullBlock(level, pos.relative(k, i)); i++) n++;
        return n;
    }

    /** Скільки енергії забирає блок; −1 — не ламається */
    double cost(PhysicsWorld world, BlockPos pos) {
        if (!breaks(world, pos)) return -1;
        BlockState s = level.getBlockState(pos);
        double e = PER_MPA * Math.sqrt(Strength.of(s, level, pos));
        if (!s.isCollisionShapeFullBlock(level, pos)) return e * Math.max(SMALL, Strength.volume(s, level, pos)) * (hollow(pos) ? ROOF : 1);
        return hollow(pos) ? e * ROOF * (1 + THICK * (run(pos, Direction.UP, (int) THICK_MOST) - 1)) : e * thick(pos) * (1 + JAM * (width(pos, (int) THICK_MOST) - 1) * jammed(pos)) * (foot(pos) ? FOOT : 1);
    }

    /** Нижні ряди товстої стіни: від землі не вище, ніж (товщина − 1) */
    private boolean foot(BlockPos pos) {
        int rows = Math.min(width(pos, (int) THICK_MOST), WALL_MOST) - 1;
        for (int i = 1; i <= rows; i++) {
            BlockState s = level.getBlockState(pos.below(i));
            if (PhysicsWorld.ground(s) && width(pos.below(i), WALL_MOST + 1) > WALL_MOST) return true;
            if (!s.isCollisionShapeFullBlock(level, pos.below(i))) return false;
        }
        return false;
    }

    /** Скільки рядів стіни просто над блоком уже пробито */
    private int jammed(BlockPos pos) {
        Integer top = tops.get(column(pos));
        return top == null ? 0 : Math.max(0, top - pos.getY());
    }

    private static long column(BlockPos p) { return BlockPos.asLong(p.getX(), 0, p.getZ()); }

    /** У скільки разів товста стіна міцніша за стіну в один блок */
    private double thick(BlockPos pos) {
        return 1 + THICK * (width(pos, (int) THICK_MOST) - 1);
    }

    /** Товщина стіни; верхній блок (край даху над стіною) — за тим, що під ним */
    private int width(BlockPos pos, int most) {
        int t = Math.min(run(pos, Direction.EAST, most), run(pos, Direction.SOUTH, most));
        if (t > 1 && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty() && !hollow(pos))
            t = Math.min(t, Math.min(run(pos.below(), Direction.EAST, most), run(pos.below(), Direction.SOUTH, most)));
        return t;
    }

    /** Чи ця колода — з дерева, що росте; стовп хати — тоді й усі колоди, що з ним з'єднані, теж (хата з колод — сотні оглядів, гра завмирала на секунду) */
    private boolean lives(BlockPos pos, BlockState s) {
        Boolean known = living.get(pos);
        if (known != null) return known;
        boolean yes = TreeShape.woodOf(s) == null ? grows(pos) : Felling.isTrunk(level, pos);
        living.put(pos, yes);
        if (yes) return true;
        ArrayDeque<BlockPos> q = new ArrayDeque<>(List.of(pos));
        for (int n = 0; !q.isEmpty() && n < LOOSE_MAX; n++) {
            BlockPos p = q.poll();
            for (Direction d : Direction.values()) {
                BlockPos k = p.relative(d);
                if (!living.containsKey(k) && level.getBlockState(k).is(BlockTags.LOGS)) { living.put(k, false); q.add(k); }
            }
        }
        return false;
    }

    /** Береза, акація та інші, яких ще не валимо: поруч є природне листя — росте */
    private boolean grows(BlockPos p) {
        for (int y = 0; y < 12; y++) for (Direction d : Direction.values()) {
            BlockState s = level.getBlockState(p.above(y).relative(d));
            if (s.getBlock() instanceof LeavesBlock && !s.getValue(LeavesBlock.PERSISTENT)) return true;
        }
        return false;
    }

    /** Стовбур лише черкнув блок краєчком (збоку від себе) — той лишається: пролом завширшки зі стовбур, а не на блок ширший */
    static boolean grazes(RigidBody a, BlockPos b, org.joml.Vector3d p) {
        double lx = a.rot.get(1, 0), lz = a.rot.get(1, 2), len = Math.hypot(lx, lz);     // куди лежить стовбур
        if (len < 0.3) return false;
        double fx = p.x - b.getX(), fz = p.z - b.getZ();
        if (Math.abs(lx) >= Math.abs(lz)) return Math.min(fz, 1 - fz) < GRAZE;
        return Math.min(fx, 1 - fx) < GRAZE;
    }

    /** Зламано pos ударом зі швидкістю speed: що ще обвалилось разом */
    List<BlockPos> splash(PhysicsWorld world, BlockPos pos, double speed) {
        List<BlockPos> out = new ArrayList<>();
        float chance = SPLASH * (float) Math.min(1, speed / SPLASH_SPEED);
        List<BlockPos> now = List.of(pos);
        Set<BlockPos> tried = new HashSet<>();
        for (int step = 0; step < SPLASH_STEPS && !now.isEmpty(); step++, chance *= SPLASH) {
            List<BlockPos> next = new ArrayList<>();
            for (BlockPos p : now) for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d);
                if (!tried.add(n) || !breaks(world, n) || foot(n) || level.random.nextFloat() >= chance / thick(n)) continue;
                level.destroyBlock(n, true);
                next.add(n);
            }
            out.addAll(next);
            now = next;
        }
        holes.add(pos.immutable());
        holes.addAll(out);
        tops.merge(column(pos), pos.getY(), Math::max);
        for (BlockPos p : out) tops.merge(column(p), p.getY(), Math::max);
        last = level.getGameTime();
        return out;
    }

    /** Велетень тисне на блок (поштовх j за підкрок) */
    void press(BlockPos pos, double j) { load.merge(pos.immutable(), j, Double::sum); }

    private void squeeze(PhysicsWorld world) {
        strained.keySet().retainAll(load.keySet());
        for (Map.Entry<BlockPos, Double> e : load.entrySet()) {
            BlockPos p = e.getKey();
            double tons = e.getValue() / 0.05 / PhysicsWorld.GRAVITY;
            if (!breaks(world, p) || tons <= cost(world, p) / HOLD || PhysicsWorld.ground(level.getBlockState(p.below())) && !breaks(world, p.below())) { strained.remove(p); continue; }
            if (strained.merge(p, 1, Integer::sum) < PRESS_TICKS) continue;
            strained.remove(p);
            level.destroyBlock(p, true);
            world.wakeNear(p);
            for (BlockPos n : splash(world, p, SPEED)) world.wakeNear(n);
        }
        load.clear();
    }

    /** Щотіку: удар минув — збудоване, що ні на чому не стоїть, падає */
    void tick(PhysicsWorld world) {
        if (level.getGameTime() % LIVING_FOR == 0) living.clear();
        squeeze(world);
        if (!tops.isEmpty() && level.getGameTime() - last > JAM_FOR) tops.clear();
        if (holes.isEmpty() || level.getGameTime() - last < LOOSE_AFTER) return;
        Set<BlockPos> seen = new HashSet<>();
        for (BlockPos h : holes) for (Direction d : Direction.values()) {
            BlockPos from = h.relative(d);
            if (seen.contains(from) || !built(world, from)) continue;
            List<BlockPos> all = new ArrayList<>();
            ArrayDeque<BlockPos> q = new ArrayDeque<>(List.of(from));
            seen.add(from);
            boolean stands = false;
            while (!q.isEmpty()) {
                BlockPos p = q.poll();
                all.add(p);
                if (all.size() > LOOSE_MAX) { stands = true; break; }
                for (Direction k : Direction.values()) {
                    BlockPos n = p.relative(k);
                    if (built(world, n)) { if (seen.add(n)) q.add(n); }
                    else if (level.getBlockState(n).isFaceSturdy(level, n, k.getOpposite())) stands = true;      // тримається за землю, скелю, живе дерево
                }
            }
            if (stands) { seen.addAll(q); continue; }
            all.sort(java.util.Comparator.comparingInt(BlockPos::getY));
            for (BlockPos p : all) {
                BlockState s = level.getBlockState(p);
                if (s.isAir()) continue;
                if (s.hasBlockEntity() || !s.isCollisionShapeFullBlock(level, p)) level.destroyBlock(p, true);
                else FallingBlockEntity.fall(level, p, s);
            }
        }
        holes.clear();
    }

    private boolean built(PhysicsWorld world, BlockPos p) {
        return !level.getBlockState(p).getCollisionShape(level, p).isEmpty() && breaks(world, p);
    }
}
