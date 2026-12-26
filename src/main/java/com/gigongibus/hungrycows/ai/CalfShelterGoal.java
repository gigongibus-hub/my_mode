package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.CowCalfhood;
import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Теля ховається під матір (Fij прийняв ідею, 08.12): дощ падає на нього або холодно (холодний біом уночі) — стає впритул під
 * бік матері, під живіт, і тримається її. Лише мале (новонароджене — і так біля матері; дослідник, дитсадок).
 */
public class CalfShelterGoal extends Goal {
    public static final double RANGE = 16;           // мати ближче 16 бл.
    public static final double SIDE = 0.05;          // впритул до боку: щілина між рамками 0,05 бл.
    public static final double DIRECT = 2.5;         // ближче 2,5 бл. до місця — іде напряму, без пошуку шляху
    public static final float COLD_TEMP = 0.15F;     // біом холодніший — холодно (уночі)
    private final HungryCow cow;
    private HungryCow mother;
    private int ticks;
    private int checkIn = 0;   // перевіряє раз на 10 тіків (canUse кличеться раз на 2 тіки: лічильник, не остача від tickCount)

    public CalfShelterGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private boolean miserable() {
        if (HungryCow.rainReaches(cow.level(), cow.blockPosition())) return true;
        return cow.isNightTime() && cow.level().getBiome(cow.blockPosition()).value().getBaseTemperature() < COLD_TEMP;
    }

    @Override
    public boolean canUse() {
        if (!cow.isBaby() || cow.sleeping || cow.hiding || cow.newbornBusy() || cow.ragdollPhase != 0) return false;
        if (--checkIn > 0) return false;
        checkIn = 5;
        CowCalfhood.Stage st = CowCalfhood.stage(cow);
        if (st != CowCalfhood.Stage.EXPLORER && st != CowCalfhood.Stage.CRECHE) return false;
        if (!miserable()) return false;
        mother = cow.family.findMother();
        return mother != null && cow.distanceTo(mother) < RANGE && !mother.bond.rejects(cow);
    }

    @Override
    public boolean canContinueToUse() {
        return mother != null && mother.isAlive() && cow.distanceTo(mother) < RANGE && (ticks % 40 != 0 || miserable());
    }

    @Override
    public void start() {
        ticks = 0;
    }

    /** Місце під боком матері (з того боку, де теля): gap — щілина між їхніми рамками */
    public static Vec3 belly(HungryCow mother, HungryCow calf, double gap) {
        double side = (mother.getBbWidth() + calf.getBbWidth()) / 2 + gap;
        double r = Math.toRadians(mother.yBodyRot);
        Vec3 s = new Vec3(Math.cos(r), 0, Math.sin(r));
        Vec3 to = calf.position().subtract(mother.position());
        if (to.x * s.x + to.z * s.z < 0) s = s.scale(-1);
        return mother.position().add(s.scale(side));
    }

    @Override
    public void tick() {
        if (mother == null) return;
        ticks++;
        Vec3 p = belly(mother, cow, SIDE);
        double d = Math.hypot(cow.getX() - p.x, cow.getZ() - p.z);
        if (d > 0.3) {
            // далі — дорогою; ближче 2,5 бл. — напряму (дорога до сусідньої клітинки вважається вже пройденою, і теля стояло)
            if (d > DIRECT) { if (ticks % 10 == 1) cow.getNavigation().moveTo(p.x, mother.getY(), p.z, d > 4 ? 1.1 : 0.7); }
            else { cow.getNavigation().stop(); cow.getMoveControl().setWantedPosition(p.x, mother.getY(), p.z, 0.6); }
        } else {
            cow.getNavigation().stop();
            cow.status("Під матір'ю");
        }
    }

    @Override
    public void stop() {
        mother = null;
        cow.getNavigation().stop();
    }
}
