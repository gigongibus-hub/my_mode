package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Прощання з мертвим телям (Fij прийняв ідею, 08.12): мати йде на місце, де воно загинуло, стоїть там 20–40 с, нюхає землю
 * (голова донизу) і тихо мукає раз на 5 с.
 */
public class FarewellGoal extends Goal {
    private static final int MOO_EVERY = 100;
    private final HungryCow cow;
    private int ticks;

    public FarewellGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        return !cow.isBaby() && cow.bond.farewellPos != null && cow.tickCount < cow.bond.farewellUntil;
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public void start() {
        ticks = 0;
    }

    @Override
    public void tick() {
        if (cow.bond.farewellPos == null) return;
        ticks++;
        Vec3 at = Vec3.atBottomCenterOf(cow.bond.farewellPos);
        if (cow.distanceToSqr(at) > 1.8 * 1.8) {
            if (ticks % 20 == 1) cow.getNavigation().moveTo(at.x, at.y, at.z, 0.9);
            return;
        }
        cow.getNavigation().stop();
        cow.graze(at);   // голова донизу, до місця
        if (ticks % 40 == 0) cow.sniff();
        if (ticks % MOO_EVERY == 0) cow.playSound(com.gigongibus.hungrycows.ModSounds.SICK_MOO.get(), 0.6F, 0.85F);
        cow.status("Прощається");
    }

    @Override
    public void stop() {
        cow.getNavigation().stop();
    }
}
