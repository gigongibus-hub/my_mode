package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.CowBond;
import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;

import java.util.EnumSet;

/**
 * Мати шукає теля (Fij, 08.12, крок 4): іде до нього якомога ближче (дорога кінчається біля паркану — стоїть там, дивиться
 * на теля), гучно низько мукає раз на 4 с (теля чує матір і йде на голос). Знайшла — `CowBond.reunion`.
 */
public class SearchCalfGoal extends Goal {
    private static final double SPEED = 1.1;
    private static final int REPATH = 100;          // дорогу перебудовує раз на 5 с
    private final HungryCow cow;
    private HungryCow calf;
    private int ticks;

    public SearchCalfGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private HungryCow findCalf() {
        HungryCow best = null;
        for (HungryCow c : cow.level().getEntitiesOfClass(HungryCow.class, cow.getBoundingBox().inflate(CowBond.MISSING_SCAN),
                c -> c.isAlive() && c.isBaby() && cow.isMotherOf(c) && !cow.bond.rejects(c))) {
            if (best == null || c.distanceToSqr(cow) < best.distanceToSqr(cow)) best = c;
        }
        return best;
    }

    @Override
    public boolean canUse() {
        if (cow.isBaby() || !cow.bond.searching || cow.sleeping) return false;
        calf = findCalf();
        return calf != null;
    }

    @Override
    public boolean canContinueToUse() {
        return cow.bond.searching && calf != null && calf.isAlive();
    }

    @Override
    public void start() {
        ticks = 0;
    }

    @Override
    public void tick() {
        if (calf == null) return;
        ticks++;
        cow.getLookControl().setLookAt(calf, 20F, 20F);
        if (ticks % REPATH == 1) {
            Path p = cow.getNavigation().createPath(calf, 1);
            if (p != null) {
                Node end = p.getEndNode();
                if (end == null || calf.distanceToSqr(end.x + 0.5, end.y, end.z + 0.5) > 4 * 4) cow.status("Мукає біля огорожі");
                cow.getNavigation().moveTo(p, SPEED);
            }
        }
        // дійшла, а теля не видно (за стіною) — стоїть і кличе біля огорожі
        if (ticks % 40 == 0 && cow.getNavigation().isDone() && !cow.vision.canSee(calf)) cow.status("Мукає біля огорожі");
        if (ticks % CowBond.SEARCH_MOO_EVERY == 0) {
            cow.playSound(com.gigongibus.hungrycows.ModSounds.MOO.get(), 1.8F, 0.7F);   // гучно й низько — кличе теля
        }
    }

    @Override
    public void stop() {
        calf = null;
        cow.getNavigation().stop();
    }
}
