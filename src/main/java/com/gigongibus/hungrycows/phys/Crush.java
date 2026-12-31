package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.fell.TreeShape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ВЕЛЕТЕНЬ ПАДАЄ НА ХАТУ (Fij, 31.12: «таке дерево чомусь не рушить цілі дома, а воно гігантське — і кам'яний розіб'є»). Важке тіло ламає не
 * два дерев'яні блоки за удар, а все збудоване, на що вистачить енергії удару, — і камінь. Кожен зламаний блок трохи гальмує його; сусідні
 * блоки часом обвалюються разом, а те, що лишилось без опори, падає. Земля, природний камінь, метал — ні, як і було; звичайні дерева — теж.
 */
final class Crush {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    static final double MASS = 25;                    // від скількох тонн тіло — велетень (темний дуб ~50, велика ялина ~80, розлогий дуб ~20)
    static final double SPEED = 1.5;                  // удар повільніший (бл./с) нічого не ламає
    static final double COST = 1.5, PER_HARDNESS = 4; // зламати блок коштує енергії 1,5 + 4 × міцність (бруківка ~10, дошки ~10)
    static final float SPLASH = 0.8F;                 // сусідній блок обвалюється разом — з таким шансом (далі від удару — щоразу менший) від удару …
    static final double SPLASH_SPEED = 6;             // … зі швидкістю 6 бл./с (повільніше — менший шанс)
    static final int SPLASH_STEPS = 5;                // … не далі 5 блоків від місця удару
    static final int LOOSE_AFTER = 6;                 // через стільки тіків після останнього зламаного блока падає те, що лишилось без опори
    static final int LOOSE_MAX = 600;                 // більша споруда вважається міцною

    static final double PRESS = 2;                    // сперся поволі — продавлює вагою: блок тримає 2 т × міцність (бруківка й дошки — 4 т) …
    static final int PRESS_TICKS = 6;                 // … і ламається за стільки тіків (просто на землі — не продавлюється)

    private final ServerLevel level;
    private final Map<BlockPos, Double> load = new HashMap<>();      // поштовхи в блок за цей тік
    private final Map<BlockPos, Integer> strained = new HashMap<>();  // скільки тіків поспіль він тримає забагато
    private final Set<BlockPos> holes = new HashSet<>();
    private long last;
    private final Map<BlockPos, Boolean> living = new HashMap<>();   // чи ця колода — з дерева, що росте (огляд недешевий)

    Crush(ServerLevel level) { this.level = level; }

    /** Скільки енергії коштує зламати збудоване; −1 — не ламається */
    double cost(PhysicsWorld world, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (s.isAir()) return -1;
        float hard = s.getDestroySpeed(level, pos);
        if (hard < 0 || s.is(Felling.FELLING_CUT.get()) || s.getBlock() instanceof LeavesBlock) return -1;
        if (s.is(BlockTags.LOGS)) {
            if (FallenLogs.get(level).isFallen(level, pos)) return -1;
            return living.computeIfAbsent(pos.immutable(), p -> TreeShape.woodOf(s) == null ? grows(p) : Felling.isTrunk(level, p)) ? -1 : COST + PER_HARDNESS * hard;
        }
        if (world.cost(pos) >= 0) return COST + PER_HARDNESS * hard;
        return s.is(BlockTags.MINEABLE_WITH_PICKAXE) && !PhysicsWorld.ground(s) && s.getSoundType() != SoundType.METAL && s.getSoundType() != SoundType.COPPER
                ? COST + PER_HARDNESS * hard : -1;
    }

    /** Береза, акація та інші, яких ще не валимо: поруч є природне листя — росте */
    private boolean grows(BlockPos p) {
        for (int y = 0; y < 12; y++) for (Direction d : Direction.values()) {
            BlockState s = level.getBlockState(p.above(y).relative(d));
            if (s.getBlock() instanceof LeavesBlock && !s.getValue(LeavesBlock.PERSISTENT)) return true;
        }
        return false;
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
                if (!tried.add(n) || level.random.nextFloat() >= chance || cost(world, n) < 0) continue;
                level.destroyBlock(n, true);
                next.add(n);
            }
            out.addAll(next);
            now = next;
        }
        holes.add(pos.immutable());
        holes.addAll(out);
        last = level.getGameTime();
        return out;
    }

    /** Велетень тисне на блок (поштовх j за підкрок) */
    void press(BlockPos pos, double j) { load.merge(pos.immutable(), j, Double::sum); }

    private void squeeze(PhysicsWorld world) {
        strained.keySet().retainAll(load.keySet());
        for (Map.Entry<BlockPos, Double> e : load.entrySet()) {
            BlockPos p = e.getKey();
            BlockState s = level.getBlockState(p);
            double tons = e.getValue() / 0.05 / PhysicsWorld.GRAVITY;
            if (tons <= PRESS * s.getDestroySpeed(level, p) || PhysicsWorld.ground(level.getBlockState(p.below())) || cost(world, p) < 0) { strained.remove(p); continue; }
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
        living.clear();
        squeeze(world);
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
        return !level.getBlockState(p).getCollisionShape(level, p).isEmpty() && cost(world, p) >= 0;
    }
}
