package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Загублене теля (Fij, 08.12, крок 4): матір не видно й не чути носом — іде туди, де востаннє її бачило, і там блукає,
 * кличучи (клич — `CowHearing`, частіше). Почує мукання матері — піде на голос (`ComeToSoundGoal`).
 */
public class LostCalfGoal extends Goal {
    private static final double SPEED = 1.0;
    private static final double WANDER = 6;          // біля того місця блукає в 6 бл.
    private static final int WANDER_EVERY = 80;      // нове місце раз на 4 с
    private final HungryCow cow;
    private int ticks;

    public LostCalfGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private boolean motherOutOfReach() {
        HungryCow m = cow.family.findMother();
        if (m == null) return false;
        double kr = cow.family.knowRange();
        return cow.distanceToSqr(m) > kr * kr && !cow.smell.smellsMother(m);
    }

    @Override
    public boolean canUse() {
        return cow.isBaby() && cow.bond.lost && cow.bond.lastMotherPos != null && cow.ragdollPhase == 0 && !cow.newbornBusy()
                && motherOutOfReach();
    }

    @Override
    public boolean canContinueToUse() {
        return cow.isBaby() && cow.bond.lost && motherOutOfReach();
    }

    @Override
    public void start() {
        ticks = 0;
        cow.status("Кличе матір");
    }

    @Override
    public void tick() {
        Vec3 c = cow.bond.lastMother();
        if (c == null) return;
        ticks++;
        if (cow.distanceToSqr(c) > WANDER * WANDER) {
            if (ticks % 20 == 1) cow.getNavigation().moveTo(c.x, c.y, c.z, SPEED);
        } else if (ticks % WANDER_EVERY == 0) {
            Vec3 p = DefaultRandomPos.getPosTowards(cow, (int) WANDER, 2, c, Math.PI);
            if (p != null) cow.getNavigation().moveTo(p.x, p.y, p.z, 0.8);
        }
    }

    @Override
    public void stop() {
        cow.getNavigation().stop();
    }
}
