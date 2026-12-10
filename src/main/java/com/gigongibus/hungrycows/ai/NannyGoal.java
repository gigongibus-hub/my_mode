package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.CowCalfhood;
import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.List;

/**
 * Корова-нянька (Fij, 08.12, крок 3): біля купки телят дитсадка одна доросла самка — спокійна, сита, з найбільшим материнським
 * інстинктом (мати когось із цих телят — охочіше) — лишається поруч, поки інші матері пасуться далі. Відійшла далі 8 бл. — іде
 * назад. Зголодніла чи злякалась — нянькою стає інша (рахується всіма однаково, `CowCalfhood.nannyFor`).
 */
public class NannyGoal extends Goal {
    private static final double SPEED = 0.7;

    private final HungryCow cow;
    private int nextCheck = 0, ticks;

    public NannyGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private void refresh() {
        if (cow.tickCount < nextCheck) return;
        nextCheck = cow.tickCount + CowCalfhood.CRECHE_CHECK;
        cow.nanny = false;
        if (cow.isBaby() || !cow.repro.isFemale()) return;
        List<HungryCow> calves = cow.level().getEntitiesOfClass(HungryCow.class, cow.getBoundingBox().inflate(CowCalfhood.NANNY_SEARCH),
                c -> c.isAlive() && CowCalfhood.stage(c) == CowCalfhood.Stage.CRECHE);
        Vec3 center = CowCalfhood.crecheCenter(calves);
        if (center == null) return;
        if (CowCalfhood.nannyFor(cow.level(), center, calves) == cow) {
            cow.nanny = true;
            cow.crecheCenter = center;
        }
    }

    @Override
    public boolean canUse() {
        refresh();
        return cow.nanny && cow.crecheCenter != null && !cow.sleeping
                && cow.position().distanceTo(cow.crecheCenter) > CowCalfhood.NANNY_LEASH;
    }

    @Override
    public boolean canContinueToUse() {
        refresh();
        return cow.nanny && cow.crecheCenter != null && ticks < 400
                && cow.position().distanceTo(cow.crecheCenter) > CowCalfhood.NANNY_BACK;
    }

    @Override
    public void start() {
        ticks = 0;
        cow.status("нянчить телят");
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
