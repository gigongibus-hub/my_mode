package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.CowCalfhood;
import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Мати поглядає на своє теля (Fij, 01.12: «обертається»; і в дитсадку «все одно слідкує»): раз на 20–60 с повертає голову туди, де
 * теля, на 2 с. Лише погляд — пастися й іти не заважає.
 */
public class MotherGlanceGoal extends Goal {
    private static final double FIND = 48;
    private final HungryCow cow;
    private HungryCow calf;
    private int nextAt = 0, ticks;

    public MotherGlanceGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.LOOK));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        if (cow.isBaby() || cow.sleeping || cow.tickCount < nextAt) return false;
        nextAt = cow.tickCount + CowCalfhood.GLANCE_MIN + cow.getRandom().nextInt(CowCalfhood.GLANCE_MAX - CowCalfhood.GLANCE_MIN);
        calf = CowCalfhood.ownCalf(cow, FIND, CowCalfhood.Stage.HIDING, CowCalfhood.Stage.EXPLORER, CowCalfhood.Stage.CRECHE);
        return calf != null && cow.distanceTo(calf) > 3;
    }

    @Override
    public boolean canContinueToUse() {
        return calf != null && calf.isAlive() && ticks < CowCalfhood.GLANCE_TICKS;
    }

    @Override
    public void start() {
        ticks = 0;
        glances++;
    }

    /** Для тестів */
    public static int glances = 0;

    @Override
    public void tick() {
        if (calf == null) return;
        ticks++;
        cow.getLookControl().setLookAt(calf.getX(), calf.getEyeY(), calf.getZ(), 20F, 30F);
    }

    @Override
    public void stop() {
        calf = null;
    }
}
