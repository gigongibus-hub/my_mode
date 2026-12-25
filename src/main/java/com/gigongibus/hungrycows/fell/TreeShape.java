package com.gigongibus.hungrycows.fell;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Дерево, що стоїть над зарубкою (Fij, 19.11: «поки дуб»; 20.11: «додай ще сосну» — у грі сосни немає, тож ялина, і велика 2×2): колоди (стовбур і гілки великого дуба), з'єднані між собою й зі
 * стовбуром, і ПРИРОДНЕ листя довкола них (поставлене гравцем не рахується). Без листя — не дерево (стовп будинку не падає).
 */
public final class TreeShape {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int MAX_LOGS = 256;          // більше — не дерево (будівля з колод)
    public static final int MAX_LEAVES = 2500;
    public static final int RADIUS = 10;             // убік від стовбура не далі
    public static final int HEIGHT = 40;             // угору не вище
    public static final int LEAF_STEPS = 5;          // листя — не далі 5 кроків від своїх колод
    // Fij (24.12): «дерево падає й бере листя сусіднього — навіть якщо вони впритик, друге має лишитися зі своїм листям»
    public static final int BARE_TRUNK = 3;          // дуб: над колодою ще 3 колоди — гола частина стовбура: чуже листя довкола неї «далі» на 3 кроки
    public static final int KEEP_BIAS = 1;           // спірний листок лишається дереву, що стоїть, навіть коли до нього на 1 крок далі …
    public static final int KEEP_BIAS_BIG = 3;       // … а коли падає дерево з великою кроною — на 3 (заміри 24.12: стояче зберігає 94–100%)
    public static final int BIG_CROWN = 120;         // велика крона — від стількох листків
    public static final int MAX_NEAR_LOGS = 1024;    // колод разом із сусідніми деревами оглядаємо не більше
    public static final int NEAR_RADIUS = 24;        // і не далі від стовбура
    // Fij (25.12): «у великих дубів залишається пара блоків листя в повітрі»: у кулі розлогого дуба є листки на 6-му кроці, а то й лише навскіс
    public static final int HANG_STEPS = 8;          // листок без опори шукаємо не далі стількох листків (і навскіс) від колод, що падають
    public static final int MIN_LEAVES = 6;          // менше — не дерево

    public final List<BlockPos> logs = new ArrayList<>();
    /** Вид дерева: «oak» чи «spruce» */
    public String wood = "oak";
    /** Колоди на рівні зарубки, що ще тримають дерево (сусідні стовбури ялини 2×2, не підрубані) */
    public final List<BlockPos> holders = new ArrayList<>();
    /** Зарубки під деревом (на рівні base): у великої ялини — до 4 */
    public final List<BlockPos> cuts = new ArrayList<>();
    public final List<BlockPos> leaves = new ArrayList<>();      // і ліани на ньому
    /** Спільне листя: падає разом із деревом, але на місці одразу є й листок сусіднього (Fij, 24.12: «у кожного дерева свій патерн») */
    public final Set<BlockPos> shared = new HashSet<>();
    /** Місця, де сусідньому бракує його листка (там були колоди чи крона дерева, що падає) */
    public final List<BlockPos> fill = new ArrayList<>();

    public static boolean isOakLog(BlockState s) {
        return s.is(Blocks.OAK_LOG) || s.is(Blocks.OAK_WOOD);
    }

    /** Вид дерева колоди-стовбура: «oak», «spruce»; null — такі не валимо */
    public static String woodOf(BlockState s) {
        if (s.is(Blocks.OAK_LOG) || s.is(Blocks.OAK_WOOD)) return "oak";
        if (s.is(Blocks.SPRUCE_LOG) || s.is(Blocks.SPRUCE_WOOD)) return "spruce";
        return null;
    }

    public static boolean isLog(BlockState s, String wood) {
        return wood.equals(woodOf(s));
    }

    public static boolean isLeaf(BlockState s, String wood) {
        Block leaves = "spruce".equals(wood) ? Blocks.SPRUCE_LEAVES : Blocks.OAK_LEAVES;
        return s.is(leaves) && !s.getValue(LeavesBlock.PERSISTENT);
    }

    /**
     * Дерево над колодою base (сама base — зарубка, у дерево не входить); null — це не дерево.
     * Сусідні дерева (Fij, 24.12) лишаються цілими: колоди ділимо між стовбурами, що стоять на землі, а кожен листок — тому дереву,
     * до чиєї колоди ближче через листя; порівну — тому, що стоїть.
     */
    public static TreeShape scan(BlockGetter level, BlockPos base) {
        TreeShape t = new TreeShape();
        BlockPos first = base.above();
        String wood = woodOf(level.getBlockState(first));
        if (wood == null) return null;
        t.wood = wood;
        Set<BlockPos> trunk = ownTrunk(level, base, wood);
        Set<BlockPos> all = flood(level, first, wood, n -> n.getY() > base.getY() && n.getY() <= base.getY() + HEIGHT
                && Math.abs(n.getX() - base.getX()) <= RADIUS && Math.abs(n.getZ() - base.getZ()) <= RADIUS);
        if (all == null) return null;
        Set<BlockPos> foreign = new HashSet<>();
        splitLogs(level, base, trunk, all, foreign, t.logs);
        if (t.logs.size() > MAX_LOGS) return null;

        // листя, до якого дістають свої колоди (і далі — чи немає там колод сусіднього дерева)
        Set<BlockPos> own = new HashSet<>(t.logs), seen = new HashSet<>(own), checked = new HashSet<>(all);
        List<BlockPos> reach = new ArrayList<>();
        ArrayDeque<BlockPos> q = new ArrayDeque<>(t.logs);
        for (int step = 1; step <= LEAF_STEPS * 2 + BARE_TRUNK && !q.isEmpty() && seen.size() < MAX_LEAVES * 2; step++)
            for (int k = q.size(); k > 0; k--) {
                BlockPos p = q.poll();
                for (Direction d : Direction.values()) {
                    BlockPos n = p.relative(d);
                    if (seen.contains(n)) continue;
                    BlockState s = level.getBlockState(n);
                    if (isLeaf(s, wood)) {
                        seen.add(n);
                        q.add(n);
                        if (step <= LEAF_STEPS && n.getY() > base.getY()) reach.add(n);
                    } else if (isLog(s, wood) && !checked.contains(n) && !trunk.contains(n)) {
                        Set<BlockPos> near = flood(level, n, wood, m -> !own.contains(m) && !trunk.contains(m)
                                && Math.abs(m.getX() - base.getX()) <= NEAR_RADIUS && Math.abs(m.getZ() - base.getZ()) <= NEAR_RADIUS);
                        if (near == null) { checked.add(n); continue; }
                        checked.addAll(near);
                        if (!roots(level, near, Set.of()).isEmpty()) foreign.addAll(near);   // стоїть на землі — сусіднє дерево
                    }
                }
            }
        if (reach.size() > MAX_LEAVES) return null;
        if (reach.size() < MIN_LEAVES) return null;
        if (foreign.isEmpty()) t.leaves.addAll(reach);
        else {
            CrownPattern myCrown = CrownPattern.of(level, t.logs, wood), crown = CrownPattern.of(level, foreign, wood);
            List<BlockPos> odd = new ArrayList<>();                      // сусідні колоди без упізнаного малюнка (обстрижена крона, велика ялина)
            for (BlockPos l : foreign) if (!crown.covers(l)) odd.add(l);
            Map<BlockPos, Integer> mine = leafCost(level, t.logs, wood), other = leafCost(level, foreign, wood),
                    oddCost = odd.isEmpty() ? Map.of() : leafCost(level, odd, wood);
            int bias = reach.size() >= BIG_CROWN ? KEEP_BIAS_BIG : KEEP_BIAS;
            for (BlockPos l : reach) {
                int m = mine.getOrDefault(l, 99);
                boolean inMine = myCrown.has(l), nearer = m + bias < other.getOrDefault(l, 99);
                boolean falls = inMine || nearer && !crown.has(l);
                boolean stays = crown.has(l) || m + bias >= oddCost.getOrDefault(l, 99) || !falls;
                if (falls) t.leaves.add(l);
                if (falls && stays) t.shared.add(l);
            }
            for (BlockPos l : crown.sure)
                if (own.contains(l) || myCrown.has(l) && level.getBlockState(l).isAir()) t.fill.add(l);
        }
        // ліани й какао — на своїх колодах і листі
        List<BlockPos> hosts = new ArrayList<>(t.logs);
        hosts.addAll(t.leaves);
        Set<BlockPos> vines = new HashSet<>();
        for (BlockPos p : hosts)
            for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d);
                BlockState s = level.getBlockState(n);
                if ((s.is(Blocks.VINE) || s.is(Blocks.COCOA)) && n.getY() > base.getY() && vines.add(n)) t.leaves.add(n);
            }
        // що під деревом на рівні зарубки: інші зарубки (велика ялина) або ще цілі стовбури
        for (BlockPos under : trunk) {
            if (under.equals(base) || !own.contains(under.above())) continue;
            if (level.getBlockEntity(under) instanceof FellingCutBlockEntity be && !be.felled()) t.cuts.add(under);
            else if (isLog(level.getBlockState(under), wood)) t.holders.add(under);
        }
        t.cuts.add(0, base);
        return t;
    }

    /** Перед самим падінням: листя, якого без цього дерева ніщо не тримає, падає разом із ним */
    void takeHanging(BlockGetter level) {
        Set<BlockPos> going = new HashSet<>(leaves);
        going.removeAll(shared);
        Set<BlockPos> have = new HashSet<>(leaves);
        for (BlockPos p : hanging(level, logs, going)) {
            shared.remove(p);                                            // сусіднє його не втримає — копії в повітрі не лишаємо
            if (isLeaf(level.getBlockState(p), wood) && have.add(p)) leaves.add(p);
        }
    }

    /**
     * Природне листя довкола колод logs, яке повисне в повітрі, коли зникнуть ці колоди й листя going: до жодної іншої колоди через листя,
     * що лишається, не ближче 6 кроків (правило гри — таке листя однаково опало б, але поволі).
     */
    public static List<BlockPos> hanging(BlockGetter level, java.util.Collection<BlockPos> logs, Set<BlockPos> going) {
        Set<BlockPos> own = new HashSet<>(logs), seen = new HashSet<>(own), stays = new HashSet<>(), holders = new HashSet<>();
        List<BlockPos> near = new ArrayList<>(), now = new ArrayList<>(logs);
        for (BlockPos p : logs)                                          // дали листя, а не колоди (щойно лягло) — перевіряємо й саме його
            if (level.getBlockState(p).getBlock() instanceof LeavesBlock) { stays.add(p); near.add(p); }
        for (int step = 1; step <= HANG_STEPS + LeavesBlock.DECAY_DISTANCE && !now.isEmpty(); step++) {
            List<BlockPos> next = new ArrayList<>();
            for (BlockPos p : now)
                for (BlockPos m : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) {
                    if (seen.contains(m)) continue;
                    BlockState s = level.getBlockState(m);
                    boolean leaf = s.getBlock() instanceof LeavesBlock;
                    if (!leaf && !s.is(net.minecraft.tags.BlockTags.LOGS)) continue;
                    BlockPos n = m.immutable();
                    seen.add(n);
                    if (!leaf) { holders.add(n); continue; }
                    next.add(n);
                    if (going.contains(n)) continue;
                    stays.add(n);
                    if (step <= HANG_STEPS && !s.getValue(LeavesBlock.PERSISTENT)) near.add(n);
                }
            now = next;
        }
        now = new ArrayList<>(holders);
        for (int step = 1; step < LeavesBlock.DECAY_DISTANCE; step++) {
            List<BlockPos> next = new ArrayList<>();
            for (BlockPos p : now)
                for (Direction d : Direction.values()) {
                    BlockPos n = p.relative(d);
                    if (stays.remove(n)) next.add(n);
                }
            now = next;
        }
        near.removeIf(p -> !stays.contains(p));
        return near;
    }

    /** Місця свого стовбура на рівні base: одне, а у великої ялини — квадрат 2×2 (хоч один стовбур з 4 уже могли прибрати) */
    private static Set<BlockPos> ownTrunk(BlockGetter level, BlockPos base, String wood) {
        Set<BlockPos> best = Set.of(base);
        if (!"spruce".equals(wood)) return best;
        for (int ox = -1; ox <= 0; ox++)
            for (int oz = -1; oz <= 0; oz++) {
                Set<BlockPos> sq = new HashSet<>();
                for (int i = 0; i < 4; i++) {
                    BlockPos c = base.offset(ox + (i & 1), 0, oz + (i >> 1));
                    if (upright(level, c.above(), wood)) sq.add(c);
                }
                if (sq.size() >= 3 && sq.size() > best.size() && sq.contains(base)) best = sq;
            }
        return best;
    }

    private static boolean upright(BlockGetter level, BlockPos p, String wood) {
        BlockState s = level.getBlockState(p);
        return isLog(s, wood) && s.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y;
    }

    /** Колоди, з'єднані з from (і навскіс); null — забагато */
    private static Set<BlockPos> flood(BlockGetter level, BlockPos from, String wood, Predicate<BlockPos> where) {
        Set<BlockPos> out = new java.util.LinkedHashSet<>();
        ArrayDeque<BlockPos> q = new ArrayDeque<>();
        out.add(from);
        q.add(from);
        while (!q.isEmpty()) {
            BlockPos p = q.poll();
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = -1; dy <= 1; dy++)
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos n = p.offset(dx, dy, dz);
                        if (out.contains(n) || !where.test(n) || !isLog(level.getBlockState(n), wood)) continue;
                        if (out.size() >= MAX_NEAR_LOGS) return null;
                        out.add(n);
                        q.add(n);
                    }
        }
        return out;
    }

    /** Стовбури серед колод: стоячий стовпчик від 2 колод, що стоїть на твердому (або на недорубаній зарубці); skip — свої місця (x, z) */
    private static Set<BlockPos> roots(BlockGetter level, Set<BlockPos> logs, Set<BlockPos> skip) {
        Set<BlockPos> out = new HashSet<>();
        for (BlockPos p : logs) {
            String wood = woodOf(level.getBlockState(p));
            if (wood == null || !upright(level, p, wood)) continue;
            BlockPos b = p;
            while (upright(level, b.below(), wood)) b = b.below();
            if (out.contains(b)) continue;
            boolean mine = false;
            for (BlockPos o : skip) mine |= o.getX() == b.getX() && o.getZ() == b.getZ();
            if (mine) continue;
            BlockPos u = b.below();
            BlockState under = level.getBlockState(u);
            boolean cut = level.getBlockEntity(u) instanceof FellingCutBlockEntity be && !be.felled();
            boolean ground = under.isFaceSturdy(level, u, Direction.UP) && woodOf(under) == null && !(under.getBlock() instanceof LeavesBlock);
            if (cut || ground && !(level.getBlockEntity(u) instanceof FellingCutBlockEntity) && upright(level, b.above(), wood)) out.add(b);
        }
        return out;
    }

    /** Дерева торкаються колодами: стовбур — кому належить, гілки — найближчому стовбуру; порівну — тому, що стоїть */
    private static void splitLogs(BlockGetter level, BlockPos base, Set<BlockPos> trunk, Set<BlockPos> all, Set<BlockPos> foreign, List<BlockPos> own) {
        Set<BlockPos> others = roots(level, all, trunk);
        if (others.isEmpty()) { own.addAll(all); return; }
        Map<BlockPos, Boolean> owner = new HashMap<>();
        ArrayDeque<BlockPos> q = new ArrayDeque<>();
        String wood = woodOf(level.getBlockState(base.above()));
        for (BlockPos r : others)
            for (BlockPos p = r; upright(level, p, wood); p = p.above())
                if (all.contains(p) && owner.putIfAbsent(p, false) == null) q.add(p);
        for (BlockPos r : trunk)
            for (BlockPos p = r.above(); all.contains(p) && (p.equals(base.above()) || upright(level, p, wood)); p = p.above())
                if (owner.putIfAbsent(p, true) == null) q.add(p);
        while (!q.isEmpty()) {
            BlockPos p = q.poll();
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = -1; dy <= 1; dy++)
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos n = p.offset(dx, dy, dz);
                        if (all.contains(n) && owner.putIfAbsent(n, owner.get(p)) == null) q.add(n);
                    }
        }
        for (BlockPos p : all) if (owner.getOrDefault(p, true)) own.add(p); else foreign.add(p);
    }

    /** Скільки кроків через листя від колод; від голої частини дубового стовбура — на BARE_TRUNK далі (крона в дуба лише вгорі) */
    private static Map<BlockPos, Integer> leafCost(BlockGetter level, java.util.Collection<BlockPos> logs, String wood) {
        Map<BlockPos, Integer> cost = new HashMap<>();
        List<BlockPos> bare = new ArrayList<>(), now = new ArrayList<>();
        for (BlockPos l : logs) {
            int up = 0;
            while (up < BARE_TRUNK && isLog(level.getBlockState(l.above(up + 1)), wood)) up++;
            (up >= BARE_TRUNK && "oak".equals(wood) ? bare : now).add(l);
        }
        for (int c = 1; c <= LEAF_STEPS + BARE_TRUNK; c++) {
            if (c == BARE_TRUNK + 1) now.addAll(bare);
            List<BlockPos> next = new ArrayList<>();
            for (BlockPos p : now)
                for (Direction d : Direction.values()) {
                    BlockPos n = p.relative(d);
                    if (cost.containsKey(n) || !isLeaf(level.getBlockState(n), wood)) continue;
                    cost.put(n, c);
                    next.add(n);
                }
            now = next;
        }
        return cost;
    }

    /** Листок живого дерева, що стоїть: найближча через листя колода — не з поваленого (fallen) */
    public static boolean standingLeaf(BlockGetter level, BlockPos leaf, Predicate<BlockPos> fallen) {
        BlockState s0 = level.getBlockState(leaf);
        if (!(s0.getBlock() instanceof LeavesBlock) || s0.getValue(LeavesBlock.PERSISTENT)) return false;
        Set<BlockPos> seen = new HashSet<>();
        List<BlockPos> now = List.of(leaf);
        seen.add(leaf);
        for (int step = 1; step < LeavesBlock.DECAY_DISTANCE && !now.isEmpty(); step++) {
            List<BlockPos> next = new ArrayList<>();
            boolean log = false;
            for (BlockPos p : now)
                for (Direction d : Direction.values()) {
                    BlockPos n = p.relative(d);
                    if (!seen.add(n)) continue;
                    BlockState s = level.getBlockState(n);
                    if (s.is(net.minecraft.tags.BlockTags.LOGS)) {
                        log = true;
                        if (!fallen.test(n)) return true;
                    } else if (s.getBlock() instanceof LeavesBlock) next.add(n);
                }
            if (log) return false;
            now = next;
        }
        return false;
    }
}
