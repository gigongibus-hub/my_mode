package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.CowCalfhood;
import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Мати й новонароджене (Fij, 01.12, крок 2): мати стоїть біля теляти, обнюхує його (від голови до хвоста), вилизує (теля сохне
 * швидше) і тихо мукає; пастися не йде, доки теля новонароджене (хіба що сама дуже голодна).
 */
public class NewbornCareGoal extends Goal {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    private static final double FIND = 16;          // своє новонароджене — у 16 бл.
    private static final double STAND = 1.6;        // стоїть на 1,6 бл. від теляти
    private static final int SWITCH_MIN = 40, SWITCH_MAX = 100;   // нюхає / лиже по 2–5 с по черзі
    private static final int MOO_EVERY = 300;       // тихо мукає раз на ~15 с
    private static final int HUNGRY_BREAK = 70;     // дуже голодна — йде поїсти
    // Fij (02.12: «мати, вилизуючи, час від часу різко повертає голову»): голова водить уздовж теляти від голови до хвоста й назад
    private static final int LICK_SWEEP_TICKS = 120;   // за 6 с — від голови до хвоста й назад
    private static final float LICK_POINT_SMOOTH = 0.15F;  // точка, куди дивиться, наздоганяє за кадр на 15% (без ривків)

    private final HungryCow cow;
    private HungryCow calf;
    private int ticks, nextSwitch, mooAt;
    private boolean licking;
    private net.minecraft.world.phys.Vec3 lookPoint;

    public NewbornCareGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        if (cow.isBaby() || cow.hunger >= HUNGRY_BREAK || cow.tickCount < cow.nurseUntil || cow.sleeping) return false;
        calf = CowCalfhood.ownCalf(cow, FIND, CowCalfhood.Stage.NEWBORN);
        return calf != null;
    }

    @Override
    public boolean canContinueToUse() {
        return calf != null && calf.isAlive() && CowCalfhood.stage(calf) == CowCalfhood.Stage.NEWBORN
                && cow.hunger < HUNGRY_BREAK + 10 && cow.tickCount >= cow.nurseUntil;
    }

    @Override
    public void start() {
        ticks = 0;
        nextSwitch = 0;
        lookPoint = null;
        mooAt = cow.tickCount + 40;
    }

    @Override
    public void tick() {
        if (calf == null) return;
        ticks++;
        // куди тягнеться мордою: точка вздовж теляти (голова ↔ хвіст), плавно
        double r = Math.toRadians(calf.yBodyRot), half = calf.getBbWidth() * 0.6;
        double t = Math.sin(ticks * Math.PI * 2 / LICK_SWEEP_TICKS);
        net.minecraft.world.phys.Vec3 want = calf.position().add(-Math.sin(r) * half * t, calf.getBbHeight() * 0.6, Math.cos(r) * half * t);
        lookPoint = lookPoint == null ? want : lookPoint.add(want.subtract(lookPoint).scale(LICK_POINT_SMOOTH));
        if (cow.distanceTo(calf) > STAND + 0.6) {
            cow.getLookControl().setLookAt(lookPoint.x, lookPoint.y, lookPoint.z, 10F, 40F);
            if (ticks % 10 == 1) cow.getNavigation().moveTo(calf, 0.7);
            return;
        }
        cow.getNavigation().stop();
        if (ticks >= nextSwitch) {
            licking = !licking || cow.getRandom().nextFloat() < 0.4F;
            nextSwitch = ticks + SWITCH_MIN + cow.getRandom().nextInt(SWITCH_MAX - SWITCH_MIN);
            if (!licking) cow.sniff();   // обнюхує (ніс сіпається)
        }
        cow.graze(lookPoint);   // голова донизу, до теляти, плавно
        if (licking && ticks % 20 == 0) {
            calf.lickedByMother();
            if (cow.level() instanceof ServerLevel s)
                s.sendParticles(ParticleTypes.SPLASH, calf.getX(), calf.getY() + calf.getBbHeight() * 0.6, calf.getZ(), 3, 0.15, 0.1, 0.15, 0);
        }
        if (cow.tickCount >= mooAt) {
            mooAt = cow.tickCount + MOO_EVERY + cow.getRandom().nextInt(MOO_EVERY);
            cow.playSound(SoundEvents.COW_AMBIENT, 0.4F, 0.7F);   // тихе низьке мукання
        }
        if (ticks == 1) cow.status("вилизує новонароджене " + calf.family.name);
    }

    @Override
    public void stop() {
        calf = null;
        cow.getNavigation().stop();
    }
}
