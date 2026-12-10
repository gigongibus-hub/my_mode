package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.CowCalfhood;
import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

import java.util.EnumSet;

/**
 * Теля ховається (Fij, 01.12, крок 2; етап «ховається», доби 0,5–3): знаходить поруч укриття (висока трава, папороть, кущі, листя
 * над головою), лягає й лежить тихо — злі моби його не бачать (`ModForgeEvents.onChangeTarget`). Встає, коли прийшла мати, а воно
 * голодне (тоді п'є — `DrinkMilkGoal`), або коли зовсім поруч небезпека (страх — важливіша ціль). Лежить — голод росте вдвічі повільніше.
 */
public class HideGoal extends Goal {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    private static final double ARRIVE = 0.8;        // дійшло до схованки
    private static final double MOTHER_CLOSE = 3.0;  // мати поруч …
    private static final int GET_UP_HUNGER = 15;     // … і теля хоч трохи голодне — встає попити
    private static final int MAX_WALK = 300;         // іде до схованки щонайдовше 15 с

    private final HungryCow cow;
    private BlockPos spot;
    private int walk;

    public HideGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK, Goal.Flag.JUMP));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private boolean motherWants() {
        HungryCow m = cow.family.findMother();
        return m != null && m.distanceTo(cow) < MOTHER_CLOSE && cow.hunger >= GET_UP_HUNGER;
    }

    @Override
    public boolean canUse() {
        if (!cow.isBaby() || CowCalfhood.stage(cow) != CowCalfhood.Stage.HIDING || cow.ragdollPhase != 0 || cow.newbornBusy()) return false;
        if (cow.family.findMother() == null || motherWants() || cow.isInWater()) return false;
        if (cow.getRandom().nextInt(10) != 0) return false;   // не одразу після того, як попило
        spot = findSpot();
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return cow.isBaby() && CowCalfhood.stage(cow) == CowCalfhood.Stage.HIDING && cow.ragdollPhase == 0
                && !motherWants() && !cow.isInWater();
    }

    @Override
    public void start() {
        walk = 0;
        cow.hiding = false;
    }

    @Override
    public void tick() {
        if (spot == null) spot = cow.blockPosition();
        if (!cow.hiding) {
            cow.goingToHide = true;   // іде в схованку — не спотикається (інакше падало посеред дороги й лягало на видноті)
            double d = Math.sqrt(cow.distanceToSqr(spot.getX() + 0.5, cow.getY(), spot.getZ() + 0.5));
            if (d > ARRIVE && walk++ < MAX_WALK) {
                if (walk % 20 == 1) cow.getNavigation().moveTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 0.6);
                return;
            }
            cow.goingToHide = false;
            cow.hiding = true;   // лягає (лежить, як уві сні, але очі відкриті)
            cow.status("лежить у схованці");
        }
        cow.getNavigation().stop();
        cow.setDeltaMovement(cow.getDeltaMovement().multiply(0, 1, 0));
    }

    @Override
    public void stop() {
        cow.goingToHide = false;
        cow.hiding = false;
        spot = null;
    }

    /** Найкраще укриття в 8 бл.: висока трава / папороть / кущі довкола й листя над головою; немає — де стоїть */
    private BlockPos findSpot() {
        BlockPos here = cow.blockPosition(), best = here;
        int bestScore = cover(here) * 3;
        int r = (int) CowCalfhood.HIDE_SEARCH;
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) for (int dy = -2; dy <= 2; dy++) {
            if (dx * dx + dz * dz > r * r) continue;
            BlockPos p = here.offset(dx, dy, dz);
            if (WalkNodeEvaluator.getBlockPathTypeStatic(cow.level(), p.mutable()) != BlockPathTypes.WALKABLE) continue;
            int c = cover(p);
            if (c == 0) continue;
            int sc = c * 3 - (int) Math.sqrt(p.distSqr(here));
            if (sc > bestScore) { bestScore = sc; best = p; }
        }
        return best;
    }

    private int cover(BlockPos p) {
        int c = 0;
        for (int ex = -1; ex <= 1; ex++) for (int ez = -1; ez <= 1; ez++) for (int ey = 0; ey <= 1; ey++) {
            BlockState s = cow.level().getBlockState(p.offset(ex, ey, ez));
            if (s.is(Blocks.TALL_GRASS) || s.is(Blocks.LARGE_FERN) || s.is(Blocks.FERN) || s.is(BlockTags.LEAVES)
                    || s.is(Blocks.AZALEA) || s.is(Blocks.FLOWERING_AZALEA) || s.is(Blocks.DEAD_BUSH) || s.is(BlockTags.TALL_FLOWERS)) c++;
        }
        for (int up = 2; up <= 5; up++) if (cow.level().getBlockState(p.above(up)).is(BlockTags.LEAVES)) { c += 2; break; }
        return c;
    }
}
