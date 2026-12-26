package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.CowFamily;
import com.gigongibus.hungrycows.CowBrain;
import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;

import java.util.EnumSet;

// Теля тримається біля своєї матері (корови або гравця, що його вигодував), якщо вона ближче 25 блоків
public class FollowMotherGoal extends Goal {
    private static final double START_DISTANCE = 5.0;   // далі цього теля йде до матері
    private static final double STOP_DISTANCE = 3.0;    // ближче цього зупиняється
    private static final double ALWAYS_DISTANCE = 6.0;  // (Fij: теля має ходити за матір'ю, а не навпаки; було 10) // далі цього теля йде до матері за будь-якого рішення мозку
    private static final double BLIND_CLOSER = 0.6;     // сліпе теля тримається ближче до матері (усі відстані ×0,6)
    private final HungryCow cow;
    private LivingEntity mother;

    public FollowMotherGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    // викликати tick() кожного тіку, а не раз на два (інакше частина телят не йде за матір'ю)
    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private LivingEntity findMother() {
        HungryCow m = cow.family.findMother();
        if (m != null) return m;
        Player p = cow.family.findPlayerMother();
        return p != null && !p.isSpectator() ? p : null;
    }

    /** Межа за етапом дитинства (Fij, 01.12): що старше теля, то далі відходить; відлучене — не тримається матері */
    private double far() {
        return com.gigongibus.hungrycows.CowCalfhood.maxDistance(cow);
    }

    private boolean inRange(double dist) {
        if (cow.inbreeding.blind) dist *= BLIND_CLOSER;
        double d = cow.distanceToSqr(mother);
        // далі, ніж бачить, — іде на запах матері (теля запам'ятало його після народження)
        double kr = cow.family.knowRange();
        return (d <= kr * kr || cow.smell.smellsMother(mother)) && d > dist * dist;
    }

    @Override
    public boolean canUse() {
        if (!cow.isBaby()) return false;
        double far = far();
        if (far < 0) return false;   // відлучене — саме по собі (у стаді)
        mother = findMother();
        if (mother == null) return false;
        // межа за віком: новонароджене — як було (5–6 бл.), дослідник 12, дитсадок 25, підліток 40
        double start = Math.max(START_DISTANCE, far), always = Math.max(ALWAYS_DISTANCE, far + 1);
        // з мозком: іде до матері, коли мозок вибрав «до рідних» (і далі за половину межі), або завжди, якщо далі межі
        if (CowBrain.enabled && cow.brain.is(CowBrain.Action.FAMILY)) return inRange(Math.min(start, Math.max(START_DISTANCE, far * 0.5)));
        if (cow.distanceToSqr(mother) < sq(always * (cow.inbreeding.blind ? BLIND_CLOSER : 1))) return false;
        return inRange(start);
    }

    private static double sq(double v) { return v * v; }

    @Override
    public boolean canContinueToUse() {
        return cow.isBaby() && mother != null && mother.isAlive() && far() >= 0
                && inRange(Math.max(STOP_DISTANCE, far() * 0.4));   // старше — не впритул, а ближче половини межі
    }

    @Override
    public void tick() {
        if (cow.tickCount % 10 == 0) cow.getNavigation().moveTo(mother, 1.1);
    }

    @Override
    public void stop() {
        mother = null;
        cow.getNavigation().stop();
    }
}
