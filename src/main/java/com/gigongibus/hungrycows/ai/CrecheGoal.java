package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.CowCalfhood;
import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.List;

/**
 * Дитсадок (Fij, 08.12, крок 3): теля дитсадка (~10–35 діб) тримається купки інших таких телят — відійшло далі 5 бл. від її
 * середини, іде назад. Раз на 5 с дивиться, чи є біля купки нянька (`nannyNear`): є — мати може пастися далі (45 бл. замість 25,
 * `CowCalfhood.maxDistance`). Числа — `CowCalfhood` («Крок 3»).
 */
public class CrecheGoal extends Goal {
    private static final double BACK_TO = 3;      // дійшло ближче 3 бл. до середини — досить
    private static final double SPEED = 0.7;

    private final HungryCow cow;
    private int nextCheck = 0, ticks;

    public CrecheGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    /** Перерахувати купку й няньку (раз на 5 с) */
    private void refresh() {
        if (cow.tickCount < nextCheck) return;
        nextCheck = cow.tickCount + CowCalfhood.CRECHE_CHECK;
        if (CowCalfhood.stage(cow) != CowCalfhood.Stage.CRECHE) { cow.crecheCenter = null; cow.nannyNear = false; return; }
        List<HungryCow> calves = CowCalfhood.crecheCalves(cow);
        cow.crecheCenter = CowCalfhood.crecheCenter(calves);
        HungryCow nanny = cow.crecheCenter == null ? null : CowCalfhood.nannyFor(cow.level(), cow.crecheCenter, calves);
        cow.nannyNear = nanny != null && nanny.position().distanceTo(cow.crecheCenter) < CowCalfhood.NANNY_LEASH + 4;
    }

    @Override
    public boolean canUse() {
        refresh();
        if (cow.crecheCenter == null || cow.sleeping || cow.newbornBusy()) return false;
        return cow.position().distanceTo(cow.crecheCenter) > CowCalfhood.CRECHE_CLOSE;
    }

    @Override
    public boolean canContinueToUse() {
        refresh();
        return cow.crecheCenter != null && ticks < 400 && cow.position().distanceTo(cow.crecheCenter) > BACK_TO;
    }

    @Override
    public void start() {
        ticks = 0;
        cow.status("до інших телят");
    }

    @Override
    public void tick() {
        ticks++;
        Vec3 c = cow.crecheCenter;
        if (c != null && ticks % 20 == 1) cow.getNavigation().moveTo(c.x, c.y, c.z, SPEED);
    }

    @Override
    public void stop() {
        cow.getNavigation().stop();
    }
}
