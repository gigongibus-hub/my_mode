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

    /** Котра частина колоди-зарубки падає: true — та, що далі вздовж осі (у стовбура — верх) */
    public boolean hiFalls = true;
    /** Гілка (або стовбур, що не стоїть на землі сам): падає вільно, без шарніра */
    public boolean branch;
    // Fij (26.12): «немає обмежень, можна рубати де завгодно на дереві»
    public static final int BIG_SPAN = 6;            // велика ялина: зарубки на 4 стовбурах можуть бути на різній висоті, до 6 бл.

    /** Котрі дерева бувають велетнями — стовбур 2×2 */
    public static boolean canBeGiant(String wood) { return "spruce".equals(wood) || "dark_oak".equals(wood); }

    public static Block leafOf(String wood) {
        return "spruce".equals(wood) ? Blocks.SPRUCE_LEAVES : "dark_oak".equals(wood) ? Blocks.DARK_OAK_LEAVES : Blocks.OAK_LEAVES;
    }

    private static final int QUAD_LOOK = 2;          // стовбур темного дуба вгорі зсувається вбік: шукаємо квадрат 2×2 поруч

    /**
     * Велетень (Fij, 30.12): 4 колоди стовбура 2×2 на рівні pos, за порядком x + 2z; де колоди вже немає — null. Не велетень (чи це гілка поруч
     * зі стовбуром) — null.
     */
    public static BlockPos[] quad(BlockGetter level, BlockPos pos) {
        String wood = woodAt(level, pos);
        if (!canBeGiant(wood) || axisAt(level, pos) != Direction.Axis.Y) return null;
        if (level.getBlockEntity(pos) instanceof FellingCutBlockEntity be && be.quadrant() >= 0) {      // уже рубали — відомо, котра це колода
            int q = be.quadrant();
            return members(level, pos.offset(-(q & 1), 0, -(q >> 1)), pos, wood);
        }
        BlockPos best = null;
        int least = Integer.MAX_VALUE;
        for (int ox = -1; ox <= 0; ox++) for (int oz = -1; oz <= 0; oz++) {
            BlockPos o = pos.offset(ox, 0, oz);
            int s = toGround(level, o, wood);
            if (s < least) { least = s; best = o; }
        }
        if (best == null) return null;
        // колода поруч зі справжнім стовбуром (гілка темного дуба) теж складе квадрат — але «кривіший» до землі
        for (int ox = -QUAD_LOOK; ox <= 1 && least > 0; ox++) for (int oz = -QUAD_LOOK; oz <= 1; oz++)
            if (toGround(level, pos.offset(ox, 0, oz), wood) < least) return null;
        return members(level, best, pos, wood);
    }

    private static BlockPos[] members(BlockGetter level, BlockPos o, BlockPos pos, String wood) {
        BlockPos[] q = new BlockPos[4];
        FellingCutBlockEntity me = level.getBlockEntity(pos) instanceof FellingCutBlockEntity b && b.felled() ? b : null;
        for (int i = 0; i < 4; i++) {
            BlockPos c = o.offset(i & 1, 0, i >> 1);
            if (!logAt(level, c, wood) || axisAt(level, c) != Direction.Axis.Y) continue;
            FellingCutBlockEntity f = level.getBlockEntity(c) instanceof FellingCutBlockEntity b && b.felled() ? b : null;
            if (me == null ? f == null : f != null && f.to() == me.to()) q[i] = c;                  // пень — лише з пнями тієї самої висоти
        }
        return q;
    }

    private static int here(BlockGetter level, BlockPos o, String wood) {
        int n = 0;
        for (int i = 0; i < 4; i++) {
            BlockPos c = o.offset(i & 1, 0, i >> 1);
            if (logAt(level, c, wood) && axisAt(level, c) == Direction.Axis.Y) n++;
        }
        return n;
    }

    private static final int SHIFT = 1000;            // зсув стовбура вбік «кривіший» за будь-скільки вибраних колод

    /** Вище цей квадрат 2×2 повний: тут просто вибрали кілька колод */
    private static boolean fullAbove(BlockGetter level, BlockPos o, String wood) {
        for (int i = 1; i < HEIGHT; i++) {
            int n = here(level, o.above(i), wood);
            if (n == 4) return true;
            if (n == 0) return false;
        }
        return false;
    }

    /**
     * Наскільки «кривий» квадрат 2×2 донизу до землі (зсуви стовбура й колоди, яких бракує); не дійшов — не стовбур велетня. Унизу може лишитись хоч
     * одна колода з 4 (Fij, 31.12: «прибрав блоки знизу» — гра забувала, що це один стовбур: дірка крізь дерево, розпадалось на кілька).
     */
    private static int toGround(BlockGetter level, BlockPos o, String wood) {
        int first = here(level, o, wood);
        if (first == 0 || first < 3 && !fullAbove(level, o, wood)) return Integer.MAX_VALUE;
        int shifts = 4 - first;
        for (int d = 0; d < HEIGHT; d++) {
            BlockPos b = o.below();
            int n = here(level, b, wood);
            if (n >= 3) { o = b; shifts += 4 - n; continue; }
            BlockPos side = null;
            for (Direction k : Direction.Plane.HORIZONTAL) if (here(level, b.relative(k), wood) == 4) { side = b.relative(k); break; }
            if (side != null) { o = side; shifts += SHIFT; continue; }
            if (n > 0) { o = b; shifts += 4 - n; continue; }
            int ground = 0;
            for (int i = 0; i < 4; i++) {
                BlockPos u = b.offset(i & 1, 0, i >> 1);
                BlockState s = level.getBlockState(u);
                if (woodAt(level, u) == null && s.isFaceSturdy(level, u, Direction.UP) && !(s.getBlock() instanceof LeavesBlock)) ground++;
            }
            return ground >= 2 ? shifts : Integer.MAX_VALUE;
        }
        return Integer.MAX_VALUE;
    }

    /** Вид дерева колоди-стовбура: «oak», «spruce», «dark_oak»; null — такі не валимо */
    public static String woodOf(BlockState s) {
        // обтесана, поки дерево стоїть, — теж його частина (Fij, 26.12: «цей блок залишиться, а дерево впаде з нього»)
        if (s.is(Blocks.OAK_LOG) || s.is(Blocks.OAK_WOOD) || s.is(Blocks.STRIPPED_OAK_LOG) || s.is(Blocks.STRIPPED_OAK_WOOD)) return "oak";
        if (s.is(Blocks.SPRUCE_LOG) || s.is(Blocks.SPRUCE_WOOD) || s.is(Blocks.STRIPPED_SPRUCE_LOG) || s.is(Blocks.STRIPPED_SPRUCE_WOOD)) return "spruce";
        if (com.gigongibus.hungrycows.chop.Chopping.isDarkOak(s)) return "dark_oak";      // Fij (30.12): «темний дуб» — теж велетень
        return null;
    }

    /** Те саме за місцем: колода або зарубка (пень теж — він лишається й угорі на стовбурі) */
    public static String woodAt(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        String w = woodOf(s);
        if (w != null) return lying(level, pos, s) ? null : w;
        return s.is(Felling.FELLING_CUT.get()) && level.getBlockEntity(pos) instanceof FellingCutBlockEntity be ? be.wood() : null;
    }

    public static boolean logAt(BlockGetter level, BlockPos pos, String wood) {
        return wood.equals(woodAt(level, pos));
    }

    /** Колода поваленого дерева, що лежить (сервер пам'ятає), — не частина того, що стоїть поруч */
    private static boolean lying(BlockGetter level, BlockPos pos, BlockState s) {
        return s.getValue(RotatedPillarBlock.AXIS) != Direction.Axis.Y && level instanceof net.minecraft.server.level.ServerLevel l
                && com.gigongibus.hungrycows.phys.FallenLogs.get(l).isFallen(l, pos);
    }

    /** Зарубка, з якої верх уже впав (пень) */
    private static boolean stump(BlockGetter level, BlockPos pos) {
        return level.getBlockState(pos).is(Felling.FELLING_CUT.get()) && level.getBlockEntity(pos) instanceof FellingCutBlockEntity be && be.felled();
    }

    /** Уздовж чого йде колода чи зарубка; не колода — угору */
    public static Direction.Axis axisAt(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (woodOf(s) != null) return s.getValue(RotatedPillarBlock.AXIS);
        return s.is(Felling.FELLING_CUT.get()) && level.getBlockEntity(pos) instanceof FellingCutBlockEntity be ? be.axis() : Direction.Axis.Y;
    }

    public static boolean isLog(BlockState s, String wood) {
        return wood.equals(woodOf(s));
    }

    public static boolean isLeaf(BlockState s, String wood) {
        return s.is(leafOf(wood)) && !s.getValue(LeavesBlock.PERSISTENT);
    }

    /**
     * Дерево над колодою base (сама base — зарубка, у дерево не входить); null — це не дерево.
     * Сусідні дерева (Fij, 24.12) лишаються цілими: колоди ділимо між стовбурами, що стоять на землі, а кожен листок — тому дереву,
     * до чиєї колоди ближче через листя; порівну — тому, що стоїть.
     */
    public static TreeShape scan(BlockGetter level, BlockPos at) {
        boolean solid = woodAt(level, at) != null;
        BlockPos[] quad = solid ? quad(level, at) : null;
        BlockPos over = null;
        if (quad != null && woodAt(level, at.above()) == null)           // над цією колодою велетня вже нічого, а над сусідньою стовбур іде далі
            for (BlockPos c : quad) if (c != null && over == null && woodAt(level, c.above()) != null) over = c;
        BlockPos base = over == null ? at : over;
        // гілка — або колода, що стоїть, але не на землі: рахуємо, що тримається за неї
        if (solid && quad == null && (axisAt(level, base) != Direction.Axis.Y || !grounded(level, base))) {
            TreeShape t = scanBranch(level, base);
            if (t != null || axisAt(level, base) != Direction.Axis.Y) return t;
        }
        TreeShape t = new TreeShape();
        BlockPos first = base.above();
        String wood = woodAt(level, first);
        boolean top = wood == null;                                  // найвища колода стовбура: падає її верх з листям
        if (top && solid && logAt(level, base.below(), woodAt(level, base))) wood = woodAt(level, base);
        if (wood == null) return null;
        t.wood = wood;
        Set<BlockPos> trunk = ownTrunk(level, base, wood);
        Set<BlockPos> all = top ? Set.of() : flood(level, first, wood, n -> n.getY() > base.getY() && n.getY() <= base.getY() + HEIGHT
                && Math.abs(n.getX() - base.getX()) <= RADIUS && Math.abs(n.getZ() - base.getZ()) <= RADIUS);
        if (all == null) return null;
        Set<BlockPos> foreign = new HashSet<>(), rest = new HashSet<>();     // сусідні дерева; те, що лишиться стояти від самого цього
        List<BlockPos> up = new ArrayList<>();
        for (BlockPos r : trunk) up.add(r.above());
        splitLogs(level, roots(level, all, trunk), up, true, all, foreign, t.logs, wood);
        if (t.logs.size() > MAX_LOGS) return null;

        // листя, до якого дістають свої колоди (і далі — чи немає там колод сусіднього дерева)
        Set<BlockPos> own = new HashSet<>(t.logs), seeds = top ? Set.of(base) : own, seen = new HashSet<>(seeds), checked = new HashSet<>(all);
        List<BlockPos> reach = new ArrayList<>();
        ArrayDeque<BlockPos> q = new ArrayDeque<>(seeds);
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
                        if (step <= LEAF_STEPS && (n.getY() > base.getY() || top && n.getY() == base.getY())) reach.add(n);
                    } else if (!checked.contains(n) && !trunk.contains(n) && logAt(level, n, wood)) {
                        Set<BlockPos> near = flood(level, n, wood, m -> !own.contains(m) && !trunk.contains(m)
                                && Math.abs(m.getX() - base.getX()) <= NEAR_RADIUS && Math.abs(m.getZ() - base.getZ()) <= NEAR_RADIUS);
                        if (near == null) { checked.add(n); continue; }
                        checked.addAll(near);
                        boolean mine = false;
                        List<BlockPos> down = new ArrayList<>();
                        for (BlockPos r : trunk) { down.add(r.below()); mine |= near.contains(r.below()); }
                        Set<BlockPos> others = roots(level, near, trunk);
                        if (mine) splitLogs(level, others, down, false, near, foreign, rest, wood);
                        else if (!others.isEmpty()) foreign.addAll(near);                    // стоїть на землі — сусіднє дерево
                    }
                }
            }
        if (reach.size() > MAX_LEAVES) return null;
        // зарубка вже є — це дерево, хоч листя й обсипалось (інакше дорубав би, а верх висів у повітрі)
        boolean begun = level.getBlockEntity(base) instanceof FellingCutBlockEntity be && !be.felled() && be.real();
        if (reach.size() < MIN_LEAVES && !begun && !bare(level, t.logs) && !leafy(level, base, wood)) return null;
        // листя нижче зрубу лишається тому стовбуру, що стоїть далі
        if (!rest.isEmpty()) {
            Map<BlockPos, Integer> mine = leafCost(level, seeds, wood), low = leafCost(level, rest, wood);
            reach.removeIf(l -> low.getOrDefault(l, 99) < mine.getOrDefault(l, 99));
        }
        if (foreign.isEmpty()) t.leaves.addAll(reach);
        else {
            CrownPattern myCrown = CrownPattern.of(level, t.logs, wood), crown = CrownPattern.of(level, foreign, wood);
            List<BlockPos> odd = new ArrayList<>();                      // сусідні колоди без упізнаного малюнка (обстрижена крона, велика ялина)
            for (BlockPos l : foreign) if (!crown.covers(l)) odd.add(l);
            Map<BlockPos, Integer> mine = leafCost(level, seeds, wood), other = leafCost(level, foreign, wood),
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
        t.vines(level, base.getY());
        // що під деревом на рівні зарубки: інші зарубки (велика ялина) або ще цілі стовбури
        for (BlockPos under : trunk) {
            if (under.equals(base) || quad == null && !own.contains(under.above())) continue;
            if (level.getBlockEntity(under) instanceof FellingCutBlockEntity be && !be.felled() && be.real()) t.cuts.add(under);
            else if (logAt(level, under, wood) && !stump(level, under)) {
                BlockPos c = otherCut(level, under, wood);
                if (c == null) { t.holders.add(under); continue; }
                t.cuts.add(c);                                       // цей стовбур підрубано вище чи нижче — він порветься там
                for (BlockPos p = under.above(); p.getY() <= c.getY(); p = p.above()) t.logs.remove(p);
                for (BlockPos p = c.above(); p.getY() <= under.getY(); p = p.above()) t.logs.add(p);
            }
        }
        t.cuts.add(0, base);
        return t;
    }

    /** Найближча за висотою зарубка на тому самому стовбурі; null — немає */
    private static BlockPos otherCut(BlockGetter level, BlockPos from, String wood) {
        for (int d = 1; d <= BIG_SPAN; d++)
            for (int sg = -1; sg <= 1; sg += 2) {
                BlockPos c = from.above(d * sg);
                if (!(level.getBlockEntity(c) instanceof FellingCutBlockEntity be) || be.felled() || !be.real()) continue;
                boolean one = true;
                for (int i = 1; i < d; i++) one &= upright(level, from.above(i * sg), wood);
                if (one) return c;
            }
        return null;
    }

    /** Вище мало листя (верхівка ялини), та на всьому дереві його досить: росте — отже, рубається й тут (Fij, 26.12) */
    private static boolean leafy(BlockGetter level, BlockPos base, String wood) {
        if (!logAt(level, base, wood)) return false;
        Set<BlockPos> all = flood(level, base, wood, n -> Math.abs(n.getX() - base.getX()) <= RADIUS && Math.abs(n.getZ() - base.getZ()) <= RADIUS
                && Math.abs(n.getY() - base.getY()) <= HEIGHT), leaves = new HashSet<>();
        if (all == null) return false;
        for (BlockPos p : all) for (Direction d : Direction.values()) {
            BlockPos n = p.relative(d);
            if (isLeaf(level.getBlockState(n), wood) && leaves.add(n) && leaves.size() >= MIN_LEAVES) return true;
        }
        return false;
    }

    /** Голий стовбур, з якого верх уже зрубали: листя немає, але це дерево, а не стовп — угорі пень */
    private static boolean bare(BlockGetter level, java.util.Collection<BlockPos> logs) {
        for (BlockPos p : logs) if (stump(level, p)) return true;
        return false;
    }

    /** Чи колода стоїть на стовбурі, що йде до землі */
    private static boolean grounded(BlockGetter level, BlockPos pos) {
        String wood = woodAt(level, pos);
        while (upright(level, pos.below(), wood)) pos = pos.below();
        BlockPos u = pos.below();
        return level.getBlockState(u).isFaceSturdy(level, u, Direction.UP) && woodAt(level, u) == null && !(level.getBlockState(u).getBlock() instanceof LeavesBlock);
    }

    /** Гілка: падає все, що без колоди base ні за що не тримається (не дійти колодами до жодного стовбура на землі) */
    private static TreeShape scanBranch(BlockGetter level, BlockPos base) {
        TreeShape t = new TreeShape();
        t.branch = true;
        String wood = t.wood = woodAt(level, base);
        Set<BlockPos> all = flood(level, base, wood, n -> Math.abs(n.getX() - base.getX()) <= NEAR_RADIUS && Math.abs(n.getZ() - base.getZ()) <= NEAR_RADIUS
                && Math.abs(n.getY() - base.getY()) <= HEIGHT);
        if (all == null) return null;
        Set<BlockPos> held = new HashSet<>(roots(level, all, Set.of()));
        held.remove(base);
        if (held.isEmpty()) return null;
        ArrayDeque<BlockPos> q = new ArrayDeque<>(held);
        while (!q.isEmpty()) {
            BlockPos p = q.poll();
            for (BlockPos m : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1)))
                if (!m.equals(base) && all.contains(m) && !held.contains(m)) { BlockPos n = m.immutable(); held.add(n); q.add(n); }
        }
        for (BlockPos p : all) if (!held.contains(p) && !p.equals(base)) t.logs.add(p);
        if (t.logs.size() > MAX_LOGS) return null;
        // котра половина самої колоди падає: та, що далі від решти дерева
        Direction.Axis axis = axisAt(level, base);
        int near = 0;
        for (BlockPos m : BlockPos.betweenClosed(base.offset(-1, -1, -1), base.offset(1, 1, 1))) {
            if (held.contains(m)) near += m.get(axis) - base.get(axis);
            else if (t.logs.contains(m)) near -= m.get(axis) - base.get(axis);
        }
        t.hiFalls = near <= 0;
        Set<BlockPos> seeds = new HashSet<>(t.logs);
        seeds.add(base);
        Map<BlockPos, Integer> mine = leafCost(level, seeds, wood), other = leafCost(level, held, wood);
        for (Map.Entry<BlockPos, Integer> e : mine.entrySet())
            if (e.getValue() <= LEAF_STEPS && e.getValue() < other.getOrDefault(e.getKey(), 99)) t.leaves.add(e.getKey());
        if (mine.size() + other.size() < MIN_LEAVES) return null;
        t.vines(level, Integer.MIN_VALUE);
        t.cuts.add(base);
        return t;
    }

    /** Ліани й какао — на своїх колодах і листі */
    private void vines(BlockGetter level, int above) {
        List<BlockPos> hosts = new ArrayList<>(logs);
        hosts.addAll(leaves);
        Set<BlockPos> vines = new HashSet<>();
        for (BlockPos p : hosts)
            for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d);
                BlockState s = level.getBlockState(n);
                if ((s.is(Blocks.VINE) || s.is(Blocks.COCOA)) && n.getY() > above && vines.add(n)) leaves.add(n);
            }
    }

    /** Колоди, що падають; самої лише половини колоди-зарубки замало — вона сама */
    private java.util.Collection<BlockPos> seeds() {
        return logs.isEmpty() ? cuts : logs;
    }

    /** Перед самим падінням: листя, якого без цього дерева ніщо не тримає, падає разом із ним */
    void takeHanging(BlockGetter level) {
        Set<BlockPos> going = new HashSet<>(leaves);
        going.removeAll(shared);
        Set<BlockPos> have = new HashSet<>(leaves);
        for (BlockPos p : hanging(level, seeds(), going)) {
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

    /** Місця свого стовбура на рівні base: одне, а у велетня (велика ялина, темний дуб) — квадрат 2×2 (одного стовбура з 4 може вже не бути) */
    private static Set<BlockPos> ownTrunk(BlockGetter level, BlockPos base, String wood) {
        BlockPos[] q = quad(level, base);
        int dy = 0;
        if (q == null && woodAt(level, base) == null) { q = quad(level, base.above()); dy = -1; }      // base — земля під стовбуром чи вже зламана колода
        if (q == null) return Set.of(base);
        Set<BlockPos> out = new HashSet<>();
        for (BlockPos c : q) if (c != null) out.add(c.above(dy));
        return out;
    }

    private static boolean upright(BlockGetter level, BlockPos p, String wood) {
        return logAt(level, p, wood) && axisAt(level, p) == Direction.Axis.Y && !stump(level, p);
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
                        if (out.contains(n) || !where.test(n) || !logAt(level, n, wood)) continue;
                        if (stump(level, n) && axisAt(level, n) == Direction.Axis.Y && !(dx == 0 && dz == 0 && dy == 1)) continue;      // чужий пень поруч — не наше; пень угорі свого стовбура й цурпалок гілки — наше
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
            String wood = woodAt(level, p);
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

    /**
     * Дерева торкаються колодами: стовбур — кому належить, гілки — найближчому стовбуру; порівну — тому, що стоїть. mine — звідки йде
     * свій стовбур (угору від зарубки, коли up, інакше — униз)
     */
    private static void splitLogs(BlockGetter level, Set<BlockPos> others, List<BlockPos> mine, boolean up, Set<BlockPos> all, Set<BlockPos> foreign,
                                  java.util.Collection<BlockPos> own, String wood) {
        if (others.isEmpty()) { own.addAll(all); return; }
        Map<BlockPos, Boolean> owner = new HashMap<>();
        ArrayDeque<BlockPos> q = new ArrayDeque<>();
        for (BlockPos r : others)
            for (BlockPos p = r; upright(level, p, wood); p = p.above())
                if (all.contains(p) && owner.putIfAbsent(p, false) == null) q.add(p);
        for (BlockPos r : mine)
            for (BlockPos p = r; all.contains(p) && (p.equals(r) || upright(level, p, wood)); p = up ? p.above() : p.below())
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
            while (up < BARE_TRUNK && logAt(level, l.above(up + 1), wood)) up++;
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
