package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.CowCalfhood;
import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Мати захованого теляти (Fij, 01.12, крок 2): пасеться неподалік (не далі 20 бл. від нього — далі повертається), а 1–6 разів на добу
 * (за материнським інстинктом) сама приходить: тихо кличе, теля встає й п'є, мати обнюхує його й знову йде пастися.
 * Озирання на схованку — `MotherGlanceGoal`.
 */
public class MotherVisitGoal extends Goal {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    private static final double FIND = 48;           // своє заховане теля — у 48 бл.
    private static final double BACK_TO = 12;        // відійшла далі межі — повертається до 12 бл.
    private static final double VISIT_REACH = 2.0;   // підійшла впритул
    private static final int VISIT_STAY = 300;       // біля теляти 15 с (воно п'є)
    private static final int MAX_WALK = 600;

    private final HungryCow cow;
    private HungryCow calf;
    private int nextVisitAt = -1, ticks;
    private boolean visit;

    public MotherVisitGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    /** Для тестів: ≥ 0 — приходить через стільки тіків (інакше за добою) */
    public static int TEST_INTERVAL = -1;

    private int interval() {
        if (TEST_INTERVAL >= 0) return TEST_INTERVAL;
        int perDay = Math.max(1, CowCalfhood.visitsPerDay(cow));
        int base = 24000 / perDay;
        return (int) (base * (0.7 + cow.getRandom().nextDouble() * 0.6));
    }

    @Override
    public boolean canUse() {
        if (cow.isBaby() || cow.sleeping || cow.tickCount < cow.nurseUntil) return false;
        calf = CowCalfhood.ownCalf(cow, FIND, CowCalfhood.Stage.HIDING, CowCalfhood.Stage.CRECHE);   // і в дитсадку (Fij, 08.12)
        if (calf == null) { nextVisitAt = -1; return false; }
        if (nextVisitAt < 0) nextVisitAt = cow.tickCount + interval();
        visit = cow.tickCount >= nextVisitAt;
        return visit || CowCalfhood.stage(calf) == CowCalfhood.Stage.HIDING && cow.distanceTo(calf) > CowCalfhood.MOTHER_STAY;
    }

    @Override
    public boolean canContinueToUse() {
        if (calf == null || !calf.isAlive() || CowCalfhood.stage(calf) != CowCalfhood.Stage.HIDING && CowCalfhood.stage(calf) != CowCalfhood.Stage.CRECHE || ticks > MAX_WALK + VISIT_STAY) return false;
        return visit ? ticks < MAX_WALK + VISIT_STAY : cow.distanceTo(calf) > BACK_TO;
    }

    @Override
    public void start() {
        ticks = 0;
        if (visit) {
            nextVisitAt = cow.tickCount + interval();
            cow.status((CowCalfhood.stage(calf) == CowCalfhood.Stage.HIDING ? "іде до захованого теляти " : "навідує теля ") + calf.family.name);
            visits++;
        }
    }

    /** Для тестів: скільки разів матері приходили */
    public static int visits = 0;

    private int stayed = 0;

    @Override
    public void tick() {
        if (calf == null) return;
        ticks++;
        double d = cow.distanceTo(calf);
        if (!visit) {
            if (ticks % 20 == 1) cow.getNavigation().moveTo(calf, 0.8);
            return;
        }
        if (d > VISIT_REACH) {
            if (ticks % 15 == 1) cow.getNavigation().moveTo(calf, 0.9);
            stayed = 0;
            return;
        }
        cow.getNavigation().stop();
        cow.getLookControl().setLookAt(calf, 30F, 30F);
        if (stayed == 0) {
            cow.playSound(com.gigongibus.hungrycows.ModSounds.HUM.get(), 0.9F, 0.95F);   // тихо кличе — теля встає
            cow.sniff();
        }
        if (stayed % 40 == 20) calf.lickedByMother();
        if (++stayed >= VISIT_STAY) ticks = MAX_WALK + VISIT_STAY;   // попило — іде пастися
    }

    @Override
    public void stop() {
        calf = null;
        stayed = 0;
        visit = false;
        cow.getNavigation().stop();
    }
}
