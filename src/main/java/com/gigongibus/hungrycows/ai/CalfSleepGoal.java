package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.CowCalfhood;
import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Теля спить разом з матір'ю (Fij прийняв ідею, 08.12): уночі, коли мати лягла, теля йде до її боку й лягає поруч.
 * Без матері (сирота, мати-гравець) — лягає там, де є. Заховане теля (доби 0,5–3) лежить у схованці — як було.
 * Одна анімація на двох — коли Fij намалює; поки кожна лежить своєю.
 */
public class CalfSleepGoal extends Goal {
    public static final double RANGE = 32;          // мати спить ближче 32 бл.
    public static final double SIDE = 0.1;          // лягає впритул до боку матері (щілина між рамками 0,1 бл.)
    public static final int RECOVER_EVERY = 40, RECOVER = 2;   // утома −2 раз на 2 с
    private final HungryCow cow;
    private HungryCow mother;
    private int ticks;
    private double bestD = Double.MAX_VALUE;
    private int stuckTicks = 0;
    public static final int STUCK = 60;               // 3 с не наближається …
    public static final double CLOSE_ENOUGH = 1.8;    // … і до матері ближче 2,6 бл. — лягає там
    private int checkIn = 0;   // перевіряє раз на 20 тіків (canUse кличеться раз на 2 тіки: лічильник, не остача від tickCount)

    public CalfSleepGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private boolean stageOk() {
        CowCalfhood.Stage st = CowCalfhood.stage(cow);
        return st != CowCalfhood.Stage.NEWBORN && st != CowCalfhood.Stage.HIDING;
    }

    @Override
    public boolean canUse() {
        if (!cow.isBaby() || !cow.isNightTime() || !stageOk() || cow.ragdollPhase != 0 || cow.newbornBusy()) return false;
        if (--checkIn > 0) return false;
        checkIn = 10;
        mother = cow.family.findMother();
        if (mother != null && mother.bond.rejects(cow)) mother = null;
        if (mother != null) return mother.sleeping && cow.distanceTo(mother) < RANGE;
        return cow.family.isOrphan() || cow.family.hasPlayerMother() || CowCalfhood.maxDistance(cow) < 0;
    }

    @Override
    public boolean canContinueToUse() {
        if (!cow.isBaby() || !cow.isNightTime()) return false;
        return mother == null || mother.isAlive() && mother.sleeping && cow.distanceTo(mother) < RANGE;
    }

    @Override
    public void start() {
        ticks = 0;
        bestD = Double.MAX_VALUE;
        stuckTicks = 0;
    }

    @Override
    public void tick() {
        ticks++;
        if (mother != null && !cow.sleeping) {
            Vec3 p = CalfShelterGoal.belly(mother, cow, SIDE);
            double d = Math.hypot(cow.getX() - p.x, cow.getZ() - p.z);
            // не може підійти ближче (тіло матері, сусідка) — 3 с без наближення, і мати поруч, — лягає там, де дійшло
            if (d < bestD - 0.1) { bestD = d; stuckTicks = 0; } else stuckTicks++;
            boolean closeEnough = stuckTicks > STUCK && cow.distanceTo(mother) < CLOSE_ENOUGH;
            if (d > 0.5 && ticks < 600 && !closeEnough) {
                if (d > CalfShelterGoal.DIRECT) { if (ticks % 10 == 1) cow.getNavigation().moveTo(p.x, mother.getY(), p.z, 0.9); }
                else { cow.getNavigation().stop(); cow.getMoveControl().setWantedPosition(p.x, mother.getY(), p.z, 0.5); }
                return;
            }
            // лягає головою туди ж, куди мати
            cow.setYRot(mother.yBodyRot);
            cow.yBodyRot = mother.yBodyRot;
        }
        cow.getNavigation().stop();
        cow.sleeping = true;
        cow.resting = true;
        if (ticks % RECOVER_EVERY == 0) cow.fatigue = Math.max(0, cow.fatigue - RECOVER);
    }

    @Override
    public void stop() {
        cow.sleeping = false;
        cow.resting = false;
        mother = null;
    }
}
