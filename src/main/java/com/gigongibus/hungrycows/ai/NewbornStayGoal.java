package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.CowCalfhood;
import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Новонароджене, що щойно встало (Fij, 02.12: «замість того щоб стояти й чекати, поки мама вилиже, ходить кудись і не шукає
 * вим'я»): поки мокре або ще не знайшло вим'я, тримається впритул до матері й стоїть, хитаючись, — мати вилизує, потім воно
 * шукає вим'я (`DrinkMilkGoal`, важливіша ціль). Нікуди не йде.
 */
public class NewbornStayGoal extends Goal {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    private static final double FIND = 16;          // мати в 16 бл.
    private static final double CLOSE = 1.6;        // стоїть не далі 1,6 бл. від матері
    private static final double SPEED = 0.5;        // підходить повільно (ще ледь тримається на ногах) …
    private static final double FAR = 4, FAR_SPEED = 0.9;   // … а від матері далі 4 бл. — поспішає до неї
    private static final int DRY_ENOUGH = 20;       // мокре понад 20 — ще чекає, поки вилиже

    private final HungryCow cow;
    private HungryCow mother;
    private int ticks;

    public NewbornStayGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK, Goal.Flag.JUMP));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private boolean needed() {
        return cow.isBaby() && cow.ragdollPhase == 0 && !cow.newbornBusy() && CowCalfhood.stage(cow) == CowCalfhood.Stage.NEWBORN
                && (!cow.foundUdder || cow.wetNow() > DRY_ENOUGH);
    }

    @Override
    public boolean canUse() {
        if (!needed()) return false;
        mother = cow.family.findMother();
        return mother != null && mother.isAlive() && mother.distanceTo(cow) < FIND;
    }

    @Override
    public boolean canContinueToUse() {
        return needed() && mother != null && mother.isAlive() && mother.distanceTo(cow) < FIND;
    }

    @Override
    public void start() {
        ticks = 0;
        cow.status("тримається біля матері");
    }

    @Override
    public void tick() {
        if (mother == null) return;
        ticks++;
        cow.getLookControl().setLookAt(mother, 20F, 20F);
        if (cow.distanceTo(mother) > CLOSE) {
            if (ticks % 15 == 1) cow.getNavigation().moveTo(mother, cow.distanceTo(mother) > FAR ? FAR_SPEED : SPEED);
        } else {
            cow.getNavigation().stop();
            cow.setDeltaMovement(cow.getDeltaMovement().multiply(0.5, 1, 0.5));
        }
    }

    @Override
    public void stop() {
        mother = null;
        cow.getNavigation().stop();
    }
}
